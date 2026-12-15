package com.akashic.records.github.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

data class RemoteRepositoryInfo(
    val owner: String,
    val name: String,
    val defaultBranch: String,
    val isPrivate: Boolean
)

data class RemoteCommitSnapshot(
    val commitSha: String,
    val branch: String,
    val message: String,
    val files: Map<String, String> // relativePath -> content
)

data class RemotePushRequest(
    val owner: String,
    val repo: String,
    val branch: String,
    val expectedParentCommitSha: String?,
    val commitMessage: String,
    val updatedFiles: Map<String, String>,
    val deletedPaths: Set<String> = emptySet(),
    val forcePush: Boolean = false
)

/**
 * GitHub 원격 저장소 통신 추상 인터페이스 (명세서 11장).
 * 모든 메서드에서 전달받는 accessToken은 절대 로그나 예외 메시지에 기록하지 않습니다.
 */
interface GitHubRemoteClient {
    suspend fun getRepositoryInfo(
        owner: String,
        repo: String,
        accessToken: String
    ): Result<RemoteRepositoryInfo>

    suspend fun fetchBranchSnapshot(
        owner: String,
        repo: String,
        branch: String,
        accessToken: String
    ): Result<RemoteCommitSnapshot>

    suspend fun pushChanges(
        request: RemotePushRequest,
        accessToken: String
    ): Result<RemoteCommitSnapshot>

    companion object {
        fun sanitizeSensitiveMessage(raw: String, token: String?): String {
            var masked = raw
            if (!token.isNullOrBlank()) {
                masked = masked.replace(token, "***[REDACTED_TOKEN]***")
            }
            return masked.replace(
                Regex("""(gh[pousr]_[A-Za-z0-9_]{10,}|github_pat_[A-Za-z0-9_]{15,})"""),
                "***[REDACTED_TOKEN]***"
            )
        }
    }
}

/**
 * GitHub Git Data API 기반 원격 저장소 클라이언트.
 * 여러 파일 변경을 하나의 커밋으로 생성하고, non-force ref update로 브랜치를 갱신한다.
 */
class HttpGitHubRemoteClient(
    private val apiBaseUrl: String = "https://api.github.com"
) : GitHubRemoteClient {

    private val apiRoot = apiBaseUrl.trimEnd('/')

    override suspend fun getRepositoryInfo(
        owner: String,
        repo: String,
        accessToken: String
    ): Result<RemoteRepositoryInfo> = withContext(Dispatchers.IO) {
        runCatching {
            requireValidToken(accessToken)
            val json = JSONObject(executeGet(repoUrl(owner, repo), accessToken))
            RemoteRepositoryInfo(
                owner = owner,
                name = json.optString("name", repo),
                defaultBranch = json.optString("default_branch").takeIf { it.isNotBlank() }
                    ?: error("기본 브랜치 정보를 확인할 수 없습니다."),
                isPrivate = json.optBoolean("private", false)
            )
        }.mapFailure(accessToken, "저장소 정보 조회 실패")
    }

    override suspend fun fetchBranchSnapshot(
        owner: String,
        repo: String,
        branch: String,
        accessToken: String
    ): Result<RemoteCommitSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            requireValidToken(accessToken)
            val branchJson = JSONObject(executeGet(
                "${repoUrl(owner, repo)}/branches/${segment(branch)}", accessToken
            ))
            val commitObject = branchJson.getJSONObject("commit")
            val commitSha = commitObject.getString("sha")
            val commitJson = JSONObject(executeGet(
                "${repoUrl(owner, repo)}/git/commits/${segment(commitSha)}", accessToken
            ))
            val treeSha = commitJson.getJSONObject("tree").getString("sha")
            val treeJson = JSONObject(executeGet(
                "${repoUrl(owner, repo)}/git/trees/${segment(treeSha)}?recursive=1", accessToken
            ))
            check(!treeJson.optBoolean("truncated", false)) {
                "원격 Git Tree가 너무 커서 전체 파일을 안전하게 가져올 수 없습니다."
            }

            val files = LinkedHashMap<String, String>()
            val entries = treeJson.optJSONArray("tree") ?: JSONArray()
            for (index in 0 until entries.length()) {
                val entry = entries.getJSONObject(index)
                val entryType = entry.optString("type")
                if (entryType == "tree") continue
                check(entryType == "blob" && entry.optString("mode") == "100644") {
                    "현재 텍스트 파일 동기화에서 지원하지 않는 원격 항목입니다: ${entry.optString("path")}"
                }
                val path = entry.getString("path")
                validateRelativePath(path)
                val blobSha = entry.getString("sha")
                val blobJson = JSONObject(executeGet(
                    "${repoUrl(owner, repo)}/git/blobs/${segment(blobSha)}", accessToken
                ))
                val encoding = blobJson.optString("encoding")
                check(encoding == "base64") {
                    "지원하지 않는 원격 Blob 인코딩입니다: $path"
                }
                val encoded = blobJson.getString("content").filterNot(Char::isWhitespace)
                val bytes = Base64.getDecoder().decode(encoded)
                val content = StandardCharsets.UTF_8.newDecoder()
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                files[path] = content
            }
            RemoteCommitSnapshot(
                commitSha = commitSha,
                branch = branch,
                message = commitJson.optString("message"),
                files = files
            )
        }.mapFailure(accessToken, "원격 브랜치 조회 실패")
    }

    override suspend fun pushChanges(
        request: RemotePushRequest,
        accessToken: String
    ): Result<RemoteCommitSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            requireValidToken(accessToken)
            require(!request.forcePush) { "강제 푸시(Force Push)는 보안 정책상 허용되지 않습니다." }
            require(request.updatedFiles.keys.intersect(request.deletedPaths).isEmpty()) {
                "동일 경로가 수정과 삭제 대상으로 중복 지정되었습니다."
            }
            (request.updatedFiles.keys + request.deletedPaths).forEach(::validateRelativePath)
            require(request.updatedFiles.isNotEmpty() || request.deletedPaths.isNotEmpty()) {
                "Push할 파일 변경 사항이 없습니다."
            }
            require(request.expectedParentCommitSha.isNullOrBlank().not()) {
                "기준 원격 커밋 SHA가 없어 안전한 Push를 진행할 수 없습니다. 먼저 Pull 또는 동기화 기준 설정을 해주세요."
            }

            val branchUrl = "${repoUrl(request.owner, request.repo)}/branches/${segment(request.branch)}"
            val latestBranch = JSONObject(executeGet(branchUrl, accessToken))
            val latestSha = latestBranch.getJSONObject("commit").getString("sha")
            check(latestSha == request.expectedParentCommitSha) {
                "원격 브랜치 HEAD가 변경되었습니다. 로컬 변경은 보존되었으며 다시 Pull/검토해야 합니다."
            }

            val parentCommit = JSONObject(executeGet(
                "${repoUrl(request.owner, request.repo)}/git/commits/${segment(latestSha)}", accessToken
            ))
            val baseTreeSha = parentCommit.getJSONObject("tree").getString("sha")
            val treeEntries = JSONArray()

            request.updatedFiles.toSortedMap().forEach { (path, content) ->
                val blobBody = JSONObject()
                    .put("content", content)
                    .put("encoding", "utf-8")
                val blob = JSONObject(executePost(
                    "${repoUrl(request.owner, request.repo)}/git/blobs", accessToken, blobBody
                ))
                treeEntries.put(JSONObject()
                    .put("path", path)
                    .put("mode", "100644")
                    .put("type", "blob")
                    .put("sha", blob.getString("sha")))
            }
            request.deletedPaths.sorted().forEach { path ->
                treeEntries.put(JSONObject()
                    .put("path", path)
                    .put("mode", "100644")
                    .put("type", "blob")
                    .put("sha", JSONObject.NULL))
            }

            val treeBody = JSONObject()
                .put("base_tree", baseTreeSha)
                .put("tree", treeEntries)
            val newTree = JSONObject(executePost(
                "${repoUrl(request.owner, request.repo)}/git/trees", accessToken, treeBody
            ))
            val commitBody = JSONObject()
                .put("message", request.commitMessage.trim())
                .put("tree", newTree.getString("sha"))
                .put("parents", JSONArray().put(latestSha))
            val newCommit = JSONObject(executePost(
                "${repoUrl(request.owner, request.repo)}/git/commits", accessToken, commitBody
            ))
            val newCommitSha = newCommit.getString("sha")

            // force=false: 서버가 fast-forward가 아닌 갱신을 거부하도록 한다.
            val refBody = JSONObject().put("sha", newCommitSha).put("force", false)
            executePatch(
                "${repoUrl(request.owner, request.repo)}/git/refs/heads/${segment(request.branch)}",
                accessToken,
                refBody
            )

            // 실제 갱신된 트리 전체를 다시 조회해 반환한다.
            fetchBranchSnapshot(owner = request.owner, repo = request.repo,
                branch = request.branch, accessToken = accessToken).getOrThrow()
        }.mapFailure(accessToken, "원격 변경 반영 실패")
    }

    private fun requireValidToken(token: String) {
        require(token.isNotBlank()) { "유효한 GitHub 인증 토큰이 필요합니다." }
    }

    private fun repoUrl(owner: String, repo: String): String =
        "$apiRoot/repos/${segment(owner)}/${segment(repo)}"

    private fun segment(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun validateRelativePath(path: String) {
        require(path.isNotBlank() && !path.startsWith("/") && '\\' !in path) {
            "유효하지 않은 저장소 상대 경로입니다: $path"
        }
        require(path.split('/').none { it.isBlank() || it == "." || it == ".." }) {
            "유효하지 않은 저장소 상대 경로입니다: $path"
        }
    }

    private fun <T> Result<T>.mapFailure(token: String, fallback: String): Result<T> =
        recoverCatching { cause ->
            throw IllegalStateException(
                GitHubRemoteClient.sanitizeSensitiveMessage(cause.message ?: fallback, token),
                cause
            )
        }

    private fun executeGet(urlString: String, token: String): String =
        execute(urlString, "GET", token, null)

    private fun executePost(urlString: String, token: String, body: JSONObject): String =
        execute(urlString, "POST", token, body.toString())

    private fun executePatch(urlString: String, token: String, body: JSONObject): String =
        execute(urlString, "PATCH", token, body.toString())

    private fun execute(urlString: String, method: String, token: String, body: String?): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (body != null) {
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
            }
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val response = stream?.use {
                BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText()
            }.orEmpty()
            if (code !in 200..299) {
                val safe = GitHubRemoteClient.sanitizeSensitiveMessage(response.take(240), token)
                throw IllegalStateException("GitHub API 오류 (HTTP $code): $safe")
            }
            return response
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * JVM 단위 테스트 및 오프라인 검증용 인메모리 GitHub 원격 저장소 시뮬레이터.
 */
class FakeGitHubRemoteClient : GitHubRemoteClient {
    private val branches = LinkedHashMap<String, RemoteCommitSnapshot>()
    var simulateNetworkFailure: Boolean = false
    var pushCallCount: Int = 0
        private set

    fun seedBranch(owner: String, repo: String, snapshot: RemoteCommitSnapshot) {
        branches["$owner/$repo:${snapshot.branch}"] = snapshot
    }

    override suspend fun getRepositoryInfo(
        owner: String,
        repo: String,
        accessToken: String
    ): Result<RemoteRepositoryInfo> = runCatching {
        check(!simulateNetworkFailure) { "네트워크 연결이 중단되었습니다." }
        require(accessToken.isNotBlank()) { "인증 토큰이 필요합니다." }
        RemoteRepositoryInfo(owner = owner, name = repo, defaultBranch = "main", isPrivate = true)
    }

    override suspend fun fetchBranchSnapshot(
        owner: String,
        repo: String,
        branch: String,
        accessToken: String
    ): Result<RemoteCommitSnapshot> = runCatching {
        check(!simulateNetworkFailure) { "네트워크 연결이 중단되었습니다." }
        require(accessToken.isNotBlank()) { "인증 토큰이 필요합니다." }
        branches["$owner/$repo:$branch"]
            ?: RemoteCommitSnapshot(
                commitSha = "initial-sha",
                branch = branch,
                message = "Initial",
                files = emptyMap()
            )
    }

    override suspend fun pushChanges(
        request: RemotePushRequest,
        accessToken: String
    ): Result<RemoteCommitSnapshot> = runCatching {
        pushCallCount++
        check(!simulateNetworkFailure) { "Push 도중 네트워크 연결이 중단되었습니다." }
        require(accessToken.isNotBlank()) { "인증 토큰이 필요합니다." }
        require(!request.forcePush) { "강제 푸시는 허용되지 않습니다." }

        val key = "${request.owner}/${request.repo}:${request.branch}"
        val current = branches[key]
        if (current != null && request.expectedParentCommitSha != null &&
            current.commitSha != request.expectedParentCommitSha
        ) {
            throw IllegalStateException(
                "원격 브랜치 HEAD(${current.commitSha})가 기준 커밋(${request.expectedParentCommitSha})과 다릅니다."
            )
        }

        val mergedFiles = LinkedHashMap<String, String>()
        if (current != null) mergedFiles.putAll(current.files)
        mergedFiles.putAll(request.updatedFiles)
        request.deletedPaths.forEach { mergedFiles.remove(it) }

        val newSha = computeDeterministicSha("${request.branch}|${request.commitMessage}|$mergedFiles")
        val nextSnapshot = RemoteCommitSnapshot(
            commitSha = newSha,
            branch = request.branch,
            message = request.commitMessage,
            files = mergedFiles
        )
        branches[key] = nextSnapshot
        nextSnapshot
    }

    private fun computeDeterministicSha(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(seed.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(12)
    }
}
