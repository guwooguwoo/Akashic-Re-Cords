package com.akashic.records.github.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit

// The remote data model and GitHubRemoteClient interface remain unchanged.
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
    val files: Map<String, String>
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

interface GitHubRemoteClient {
    suspend fun getRepositoryInfo(owner: String, repo: String, accessToken: String): Result<RemoteRepositoryInfo>
    suspend fun fetchBranchSnapshot(owner: String, repo: String, branch: String, accessToken: String): Result<RemoteCommitSnapshot>
    suspend fun pushChanges(request: RemotePushRequest, accessToken: String): Result<RemoteCommitSnapshot>

    companion object {
        fun sanitizeSensitiveMessage(raw: String, token: String?): String {
            var masked = raw
            if (!token.isNullOrBlank()) masked = masked.replace(token, "***[REDACTED_TOKEN]***")
            return masked.replace(
                Regex("""(gh[pousr]_[A-Za-z0-9_]{10,}|github_pat_[A-Za-z0-9_]{15,})"""),
                "***[REDACTED_TOKEN]***"
            )
        }
    }
}

/**
 * GitHub Git Data API 기반 원격 클라이언트.
 * 파일별 Contents API 호출 대신 Blob -> Tree -> Commit -> Ref 순서로
 * 모든 변경을 단일 커밋에 포함한다.
 *
 * RemoteCommitSnapshot은 텍스트 파일 모델이므로 바이너리 blob과 심볼릭 링크는
 * 조용히 누락하거나 손상시키지 않고 명시적으로 실패시킨다.
 */
class HttpGitHubRemoteClient(
    private val apiBaseUrl: String = "https://api.github.com"
) : GitHubRemoteClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    override suspend fun getRepositoryInfo(
        owner: String,
        repo: String,
        accessToken: String
    ): Result<RemoteRepositoryInfo> = withContext(Dispatchers.IO) {
        runCatching {
            require(accessToken.isNotBlank()) { "유효한 GitHub 인증 토큰이 필요합니다." }
            val json = execute("GET", "repos/${segment(owner)}/${segment(repo)}", accessToken)
            RemoteRepositoryInfo(
                owner = json.optJSONObject("owner")?.optString("login")?.takeIf { it.isNotBlank() } ?: owner,
                name = json.optString("name", repo),
                defaultBranch = json.optString("default_branch").ifBlank { "main" },
                isPrivate = json.optBoolean("private", false)
            )
        }.recoverCatching { error ->
            throw safeFailure("저장소 정보 조회 실패", error, accessToken)
        }
    }

    override suspend fun fetchBranchSnapshot(
        owner: String,
        repo: String,
        branch: String,
        accessToken: String
    ): Result<RemoteCommitSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            require(accessToken.isNotBlank()) { "유효한 GitHub 인증 토큰이 필요합니다." }
            loadBranch(owner, repo, branch, accessToken).snapshot
        }.recoverCatching { error ->
            throw safeFailure("원격 브랜치 조회 실패", error, accessToken)
        }
    }

    override suspend fun pushChanges(
        request: RemotePushRequest,
        accessToken: String
    ): Result<RemoteCommitSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            require(accessToken.isNotBlank()) { "유효한 GitHub 인증 토큰이 필요합니다." }
            require(!request.forcePush) { "강제 푸시(Force Push)는 보안 정책상 허용되지 않습니다." }
            require(request.commitMessage.isNotBlank()) { "커밋 메시지를 입력해야 합니다." }
            require(request.updatedFiles.isNotEmpty() || request.deletedPaths.isNotEmpty()) {
                "Push할 파일 변경 사항이 없습니다."
            }

            request.updatedFiles.keys.forEach(::validateRelativePath)
            request.deletedPaths.forEach(::validateRelativePath)
            require(request.updatedFiles.keys.intersect(request.deletedPaths).isEmpty()) {
                "동일한 파일을 수정과 삭제 대상으로 동시에 지정할 수 없습니다."
            }

            // Push 직전 원격 HEAD를 다시 읽어 미리보기 이후의 원격 변경을 감지한다.
            val current = loadBranch(request.owner, request.repo, request.branch, accessToken)
            val expected = request.expectedParentCommitSha
            if (expected != null && expected != current.snapshot.commitSha) {
                throw IllegalStateException(
                    "원격 브랜치가 미리보기 이후 변경되었습니다. 원격 HEAD=${current.snapshot.commitSha}, 기준 HEAD=$expected. 다시 Fetch하고 Diff를 검토해 주세요."
                )
            }

            val treeEntries = JSONArray()

            // 수정/추가 파일마다 Git blob을 만들고 하나의 Tree에 포함한다.
            for ((path, content) in request.updatedFiles.toSortedMap()) {
                val blobJson = execute(
                    "POST",
                    "repos/${segment(request.owner)}/${segment(request.repo)}/git/blobs",
                    accessToken,
                    JSONObject()
                        .put("content", content)
                        .put("encoding", "utf-8")
                )
                val previousMode = current.fileModes[path]
                val mode = if (previousMode == "100755") "100755" else "100644"
                treeEntries.put(
                    JSONObject()
                        .put("path", path)
                        .put("mode", mode)
                        .put("type", "blob")
                        .put("sha", blobJson.getString("sha"))
                )
            }

            // 삭제는 Tree entry의 sha=null로 표현한다.
            for (path in request.deletedPaths.sorted()) {
                treeEntries.put(
                    JSONObject()
                        .put("path", path)
                        .put("mode", "100644")
                        .put("type", "blob")
                        .put("sha", JSONObject.NULL)
                )
            }

            val treeJson = execute(
                "POST",
                "repos/${segment(request.owner)}/${segment(request.repo)}/git/trees",
                accessToken,
                JSONObject()
                    .put("base_tree", current.treeSha)
                    .put("tree", treeEntries)
            )
            val newTreeSha = treeJson.getString("sha")

            val commitJson = execute(
                "POST",
                "repos/${segment(request.owner)}/${segment(request.repo)}/git/commits",
                accessToken,
                JSONObject()
                    .put("message", request.commitMessage.trim())
                    .put("tree", newTreeSha)
                    .put("parents", JSONArray().put(current.snapshot.commitSha))
            )
            val newCommitSha = commitJson.getString("sha")

            // force=false 고정. 원격 HEAD가 이동해 non-fast-forward가 되면 GitHub가 거부한다.
            val refJson = execute(
                "PATCH",
                "repos/${segment(request.owner)}/${segment(request.repo)}/git/refs/heads/${segment(request.branch)}",
                accessToken,
                JSONObject()
                    .put("sha", newCommitSha)
                    .put("force", false)
            )
            val updatedRefSha = refJson.optJSONObject("object")?.optString("sha")
            if (!updatedRefSha.isNullOrBlank() && updatedRefSha != newCommitSha) {
                throw IllegalStateException("GitHub가 반환한 브랜치 HEAD가 생성한 커밋과 일치하지 않습니다.")
            }

            val mergedFiles = LinkedHashMap(current.snapshot.files)
            mergedFiles.putAll(request.updatedFiles)
            request.deletedPaths.forEach(mergedFiles::remove)

            RemoteCommitSnapshot(
                commitSha = newCommitSha,
                branch = request.branch,
                message = request.commitMessage.trim(),
                files = mergedFiles
            )
        }.recoverCatching { error ->
            throw safeFailure("원격 변경 반영 실패", error, accessToken)
        }
    }

    private data class LoadedBranch(
        val snapshot: RemoteCommitSnapshot,
        val treeSha: String,
        val fileModes: Map<String, String>
    )

    private fun loadBranch(
        owner: String,
        repo: String,
        branch: String,
        token: String
    ): LoadedBranch {
        val prefix = "repos/${segment(owner)}/${segment(repo)}"
        val branchJson = execute("GET", "$prefix/branches/${segment(branch)}", token)
        val branchCommit = branchJson.getJSONObject("commit")
        val commitSha = branchCommit.getString("sha")
        val commitDetails = branchCommit.getJSONObject("commit")
        val treeSha = commitDetails.getJSONObject("tree").getString("sha")
        val message = commitDetails.optString("message", "")

        val treeJson = execute("GET", "$prefix/git/trees/${segment(treeSha)}?recursive=1", token)
        check(!treeJson.optBoolean("truncated", false)) {
            "원격 파일 트리가 GitHub API 응답 한도를 초과했습니다. 전체 파일을 안전하게 확인할 수 없어 동기화를 중단했습니다."
        }

        val files = LinkedHashMap<String, String>()
        val modes = LinkedHashMap<String, String>()
        val entries = treeJson.optJSONArray("tree") ?: JSONArray()
        for (index in 0 until entries.length()) {
            val entry = entries.getJSONObject(index)
            if (entry.optString("type") != "blob") continue

            val path = entry.getString("path")
            validateRelativePath(path)
            val mode = entry.optString("mode", "100644")
            check(mode == "100644" || mode == "100755") {
                "지원하지 않는 Git 파일 형식입니다: $path (mode=$mode). 심볼릭 링크는 현재 동기화 모델에서 지원하지 않습니다."
            }

            val blobJson = execute("GET", "$prefix/git/blobs/${segment(entry.getString("sha"))}", token)
            val encoding = blobJson.optString("encoding")
            check(encoding == "base64") { "지원하지 않는 Git blob 인코딩입니다: $path" }
            val encodedContent = blobJson.optString("content")
            val bytes = Base64.getMimeDecoder().decode(encodedContent)
            val text = try {
                StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            } catch (_: Exception) {
                throw IllegalStateException(
                    "바이너리 또는 UTF-8이 아닌 파일은 현재 동기화 모델에서 안전하게 처리할 수 없습니다: $path"
                )
            }
            files[path] = text
            modes[path] = mode
        }

        return LoadedBranch(
            snapshot = RemoteCommitSnapshot(
                commitSha = commitSha,
                branch = branch,
                message = message,
                files = files
            ),
            treeSha = treeSha,
            fileModes = modes
        )
    }

    private fun execute(
        method: String,
        path: String,
        token: String,
        jsonBody: JSONObject? = null
    ): JSONObject {
        val url = "${apiBaseUrl.trimEnd('/')}/${path.trimStart('/')}"
        val body = jsonBody?.toString()?.toRequestBody(JSON_MEDIA_TYPE)
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")

        when (method) {
            "GET" -> builder.get()
            "POST", "PATCH" -> builder.method(method, body ?: "{}".toRequestBody(JSON_MEDIA_TYPE))
            else -> error("지원하지 않는 HTTP 메서드입니다: $method")
        }

        httpClient.newCall(builder.build()).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val safeBody = GitHubRemoteClient.sanitizeSensitiveMessage(responseText.take(300), token)
                throw IllegalStateException("GitHub API 오류 (HTTP ${response.code}): $safeBody")
            }
            return if (responseText.isBlank()) JSONObject() else JSONObject(responseText)
        }
    }

    private fun validateRelativePath(path: String) {
        require(path.isNotBlank()) { "파일 경로가 비어 있습니다." }
        require(!path.startsWith('/') && !path.contains('\\') && !path.contains('\u0000')) {
            "안전하지 않은 상대 파일 경로입니다: $path"
        }
        val segments = path.split('/')
        require(segments.none { it.isBlank() || it == "." || it == ".." || it == ".git" }) {
            "안전하지 않은 상대 파일 경로입니다: $path"
        }
    }

    private fun segment(value: String): String =
        java.net.URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun safeFailure(prefix: String, error: Throwable, token: String): IllegalStateException {
        val raw = error.message?.takeIf { it.isNotBlank() } ?: prefix
        return IllegalStateException(
            GitHubRemoteClient.sanitizeSensitiveMessage("$prefix: $raw", token)
        )
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/** JVM 단위 테스트 및 오프라인 검증용 인메모리 원격 저장소 시뮬레이터. */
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
        RemoteRepositoryInfo(owner, repo, "main", true)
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
            ?: RemoteCommitSnapshot("initial-sha", branch, "Initial", emptyMap())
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
        request.deletedPaths.forEach(mergedFiles::remove)

        val newSha = computeDeterministicSha("${request.branch}|${request.commitMessage}|$mergedFiles")
        val nextSnapshot = RemoteCommitSnapshot(newSha, request.branch, request.commitMessage, mergedFiles)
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
