
package com.akashic.records.github.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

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

/**
 * GitHub 원격 저장소 통신 인터페이스.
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
        fun sanitizeSensitiveMessage(
            raw: String,
            token: String?
        ): String {
            var masked = raw

            if (!token.isNullOrBlank()) {
                masked = masked.replace(
                    token,
                    "***[REDACTED_TOKEN]***"
                )
            }

            return masked.replace(
                Regex(
                    """(gh[pousr]_[A-Za-z0-9_]{10,}|github_pat_[A-Za-z0-9_]{15,})"""
                ),
                "***[REDACTED_TOKEN]***"
            )
        }
    }
}

/**
 * GitHub REST API 기반 실제 원격 저장소 클라이언트.
 *
 * Push 처리 순서:
 * 1. 현재 브랜치 HEAD 확인
 * 2. 변경 파일 Blob 생성
 * 3. 기존 Tree를 기준으로 새 Tree 생성
 * 4. 새 Commit 생성
 * 5. 브랜치 Ref 갱신
 *
 * 여러 파일의 변경과 삭제를 하나의 커밋으로 반영한다.
 */
class HttpGitHubRemoteClient(
    private val apiBaseUrl: String = "https://api.github.com"
) : GitHubRemoteClient {

    override suspend fun getRepositoryInfo(
        owner: String,
        repo: String,
        accessToken: String
    ): Result<RemoteRepositoryInfo> = withContext(Dispatchers.IO) {
        runCatching {
            validateCredentials(owner, repo, accessToken)

            val json = JSONObject(
                executeRequest(
                    method = "GET",
                    path = "/repos/${segment(owner)}/${segment(repo)}",
                    token = accessToken
                )
            )

            RemoteRepositoryInfo(
                owner = json.getString("owner")
                    .let { json.getJSONObject("owner").getString("login") },
                name = json.getString("name"),
                defaultBranch = json.optString("default_branch", "main"),
                isPrivate = json.optBoolean("private", false)
            )
        }.recoverCatching {
            throw sanitizedException(
                it,
                accessToken,
                "저장소 정보 조회 실패"
            )
        }
    }

    override suspend fun fetchBranchSnapshot(
        owner: String,
        repo: String,
        branch: String,
        accessToken: String
    ): Result<RemoteCommitSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            validateCredentials(owner, repo, accessToken)
            require(branch.isNotBlank()) {
                "브랜치 이름이 비어 있습니다."
            }

            fetchSnapshotInternal(
                owner = owner,
                repo = repo,
                branch = branch,
                token = accessToken
            )
        }.recoverCatching {
            throw sanitizedException(
                it,
                accessToken,
                "원격 브랜치 조회 실패"
            )
        }
    }

    override suspend fun pushChanges(
        request: RemotePushRequest,
        accessToken: String
    ): Result<RemoteCommitSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            validateCredentials(
                request.owner,
                request.repo,
                accessToken
            )

            require(request.branch.isNotBlank()) {
                "브랜치 이름이 비어 있습니다."
            }

            require(request.commitMessage.isNotBlank()) {
                "커밋 메시지가 비어 있습니다."
            }

            require(!request.forcePush) {
                "강제 푸시는 보안 정책상 허용되지 않습니다."
            }

            require(
                request.updatedFiles.isNotEmpty() ||
                    request.deletedPaths.isNotEmpty()
            ) {
                "반영할 변경 파일이 없습니다."
            }

            validatePaths(
                request.updatedFiles.keys +
                    request.deletedPaths
            )

            // 1. 현재 원격 브랜치 조회
            val currentSnapshot = fetchSnapshotInternal(
                owner = request.owner,
                repo = request.repo,
                branch = request.branch,
                token = accessToken
            )

            // 2. 예상 부모 커밋과 현재 HEAD 비교
            if (
                request.expectedParentCommitSha != null &&
                request.expectedParentCommitSha != currentSnapshot.commitSha
            ) {
                error(
                    "원격 브랜치가 변경되었습니다. " +
                        "기준 커밋과 현재 원격 커밋이 다릅니다. " +
                        "다시 Pull하고 Diff를 검토해야 합니다."
                )
            }

            // 3. 기존 Tree SHA 조회
            val branchJson = JSONObject(
                executeRequest(
                    method = "GET",
                    path = branchPath(
                        request.owner,
                        request.repo,
                        request.branch
                    ),
                    token = accessToken
                )
            )

            val baseTreeSha = branchJson
                .getJSONObject("commit")
                .getJSONObject("commit")
                .getJSONObject("tree")
                .getString("sha")

            // 4. 변경 파일 Blob 생성
            val treeEntries = JSONArray()

            for ((path, content) in request.updatedFiles) {
                val blobJson = JSONObject()
                    .put("content", content)
                    .put("encoding", "utf-8")

                val createdBlob = JSONObject(
                    executeRequest(
                        method = "POST",
                        path = gitPath(
                            request.owner,
                            request.repo,
                            "blobs"
                        ),
                        token = accessToken,
                        body = blobJson
                    )
                )

                treeEntries.put(
                    JSONObject()
                        .put("path", path)
                        .put("mode", "100644")
                        .put("type", "blob")
                        .put("sha", createdBlob.getString("sha"))
                )
            }

            // 5. 삭제 파일 Tree Entry 생성
            for (path in request.deletedPaths) {
                treeEntries.put(
                    JSONObject()
                        .put("path", path)
                        .put("mode", "100644")
                        .put("type", "blob")
                        .put("sha", JSONObject.NULL)
                )
            }

            // 6. 새 Tree 생성
            val treeBody = JSONObject()
                .put("base_tree", baseTreeSha)
                .put("tree", treeEntries)

            val createdTree = JSONObject(
                executeRequest(
                    method = "POST",
                    path = gitPath(
                        request.owner,
                        request.repo,
                        "trees"
                    ),
                    token = accessToken,
                    body = treeBody
                )
            )

            val newTreeSha = createdTree.getString("sha")

            // 7. 새 Commit 생성
            val commitBody = JSONObject()
                .put("message", request.commitMessage)
                .put("tree", newTreeSha)
                .put(
                    "parents",
                    JSONArray().put(currentSnapshot.commitSha)
                )

            val createdCommit = JSONObject(
                executeRequest(
                    method = "POST",
                    path = gitPath(
                        request.owner,
                        request.repo,
                        "commits"
                    ),
                    token = accessToken,
                    body = commitBody
                )
            )

            val newCommitSha = createdCommit.getString("sha")

            // 8. 브랜치 Ref 갱신
            // force=false이므로 강제 업데이트를 허용하지 않는다.
            val refBody = JSONObject()
                .put("sha", newCommitSha)
                .put("force", false)

            executeRequest(
                method = "PATCH",
                path = refPath(
                    request.owner,
                    request.repo,
                    request.branch
                ),
                token = accessToken,
                body = refBody
            )

            // 9. Push 결과 스냅샷 구성
            val mergedFiles =
                LinkedHashMap(currentSnapshot.files)

            for (path in request.deletedPaths) {
                mergedFiles.remove(path)
            }

            mergedFiles.putAll(request.updatedFiles)

            RemoteCommitSnapshot(
                commitSha = newCommitSha,
                branch = request.branch,
                message = request.commitMessage,
                files = mergedFiles
            )
        }.recoverCatching {
            throw sanitizedException(
                it,
                accessToken,
                "원격 변경 반영 실패"
            )
        }
    }

    /**
     * 브랜치의 전체 파일 내용을 가져온다.
     */
    private fun fetchSnapshotInternal(
        owner: String,
        repo: String,
        branch: String,
        token: String
    ): RemoteCommitSnapshot {

        val branchJson = JSONObject(
            executeRequest(
                method = "GET",
                path = branchPath(owner, repo, branch),
                token = token
            )
        )

        val commit = branchJson.getJSONObject("commit")
        val commitSha = commit.getString("sha")

        val commitData = commit.getJSONObject("commit")
        val commitMessage = commitData.optString("message", "")

        val treeSha = commitData
            .getJSONObject("tree")
            .getString("sha")

        // 전체 Tree 조회
        val treeJson = JSONObject(
            executeRequest(
                method = "GET",
                path = gitPath(
                    owner,
                    repo,
                    "trees/$treeSha?recursive=1"
                ),
                token = token
            )
        )

        require(!treeJson.optBoolean("truncated", false)) {
            "원격 파일 트리가 너무 커서 전체 조회에 실패했습니다."
        }

        val tree = treeJson.getJSONArray("tree")
        val files = LinkedHashMap<String, String>()

        for (index in 0 until tree.length()) {
            val entry = tree.getJSONObject(index)

            if (entry.optString("type") != "blob") {
                continue
            }

            val path = entry.optString("path")
            val blobSha = entry.optString("sha")

            if (path.isBlank() || blobSha.isBlank()) {
                continue
            }

            val blobJson = JSONObject(
                executeRequest(
                    method = "GET",
                    path = gitPath(
                        owner,
                        repo,
                        "blobs/$blobSha"
                    ),
                    token = token
                )
            )

            val encoding = blobJson.optString("encoding")

            require(encoding == "base64") {
                "지원하지 않는 원격 파일 인코딩입니다: $path"
            }

            val encodedContent = blobJson
                .optString("content")
                .replace("\n", "")
                .replace("\r", "")
                .replace(" ", "")

            val bytes = Base64.getDecoder()
                .decode(encodedContent)

            val content = decodeUtf8Strict(bytes, path)

            files[path] = content
        }

        return RemoteCommitSnapshot(
            commitSha = commitSha,
            branch = branch,
            message = commitMessage,
            files = files
        )
    }

    /**
     * 잘못된 UTF-8 또는 바이너리 파일을 텍스트로 오인하지 않는다.
     */
    private fun decodeUtf8Strict(
        bytes: ByteArray,
        path: String
    ): String {
        return try {
            StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (cause: Exception) {
            throw IllegalStateException(
                "텍스트로 처리할 수 없는 바이너리 파일입니다: $path",
                cause
            )
        }
    }

    /**
     * GitHub API 요청 공통 처리.
     */
    private fun executeRequest(
        method: String,
        path: String,
        token: String,
        body: JSONObject? = null
    ): String {
        val normalizedPath = path.trimStart('/')
        val url = URL("$apiBaseUrl/$normalizedPath")

        val connection =
            (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method

                setRequestProperty(
                    "Authorization",
                    "Bearer $token"
                )

                setRequestProperty(
                    "Accept",
                    "application/vnd.github+json"
                )

                setRequestProperty(
                    "X-GitHub-Api-Version",
                    "2022-11-28"
                )

                connectTimeout = 15_000
                readTimeout = 30_000

                if (body != null) {
                    setRequestProperty(
                        "Content-Type",
                        "application/json; charset=UTF-8"
                    )
                    doOutput = true
                }
            }

        try {
            if (body != null) {
                connection.outputStream.use { output ->
                    output.write(
                        body.toString()
                            .toByteArray(StandardCharsets.UTF_8)
                    )
                }
            }

            val responseCode = connection.responseCode

            val responseStream =
                if (responseCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

            val responseText = responseStream?.use { stream ->
                BufferedReader(
                    InputStreamReader(
                        stream,
                        StandardCharsets.UTF_8
                    )
                ).readText()
            }.orEmpty()

            if (responseCode !in 200..299) {
                val safeMessage =
                    GitHubRemoteClient.sanitizeSensitiveMessage(
                        responseText.take(500),
                        token
                    )

                throw IllegalStateException(
                    "GitHub API 오류 (HTTP $responseCode): $safeMessage"
                )
            }

            return responseText
        } finally {
            connection.disconnect()
        }
    }

    private fun validateCredentials(
        owner: String,
        repo: String,
        token: String
    ) {
        require(owner.isNotBlank()) {
            "GitHub 저장소 소유자가 비어 있습니다."
        }

        require(repo.isNotBlank()) {
            "GitHub 저장소 이름이 비어 있습니다."
        }

        require(token.isNotBlank()) {
            "유효한 GitHub 인증 토큰이 필요합니다."
        }

        require(!owner.contains("/") && !repo.contains("/")) {
            "잘못된 저장소 경로입니다."
        }
    }

    private fun validatePaths(paths: Collection<String>) {
        for (path in paths) {
            require(path.isNotBlank()) {
                "파일 경로가 비어 있습니다."
            }

            require(!path.startsWith("/")) {
                "절대 경로는 원격 저장소에 반영할 수 없습니다: $path"
            }

            require(
                path.split("/").none {
                    it == ".." || it == "." || it.isBlank()
                }
            ) {
                "잘못된 상대 파일 경로입니다: $path"
            }

            require(!path.contains("\\")) {
                "파일 경로에는 역슬래시를 사용할 수 없습니다: $path"
            }
        }
    }

    private fun branchPath(
        owner: String,
        repo: String,
        branch: String
    ): String =
        "/repos/${segment(owner)}/${segment(repo)}/branches/${segment(branch)}"

    private fun refPath(
        owner: String,
        repo: String,
        branch: String
    ): String =
        "/repos/${segment(owner)}/${segment(repo)}/git/refs/heads/${branch.split("/").joinToString("/") { segment(it) }}"

    private fun gitPath(
        owner: String,
        repo: String,
        suffix: String
    ): String =
        "/repos/${segment(owner)}/${segment(repo)}/git/$suffix"

    private fun segment(value: String): String =
        URLEncoder.encode(value, "UTF-8")
            .replace("+", "%20")

    private fun sanitizedException(
        cause: Throwable,
        token: String,
        fallback: String
    ): IllegalStateException {
        val message =
            GitHubRemoteClient.sanitizeSensitiveMessage(
                cause.message ?: fallback,
                token
            )

        return IllegalStateException(message, cause)
    }
}

/**
 * JVM 단위 테스트 및 오프라인 검증용 인메모리 클라이언트.
 */
class FakeGitHubRemoteClient : GitHubRemoteClient {

    private val branches =
        LinkedHashMap<String, RemoteCommitSnapshot>()

    var simulateNetworkFailure: Boolean = false

    var pushCallCount: Int = 0
        private set

    fun seedBranch(
        owner: String,
        repo: String,
        snapshot: RemoteCommitSnapshot
    ) {
        branches["$owner/$repo:${snapshot.branch}"] = snapshot
    }

    override suspend fun getRepositoryInfo(
        owner: String,
        repo: String,
        accessToken: String
    ): Result<RemoteRepositoryInfo> = runCatching {
        check(!simulateNetworkFailure) {
            "네트워크 연결이 중단되었습니다."
        }

        require(accessToken.isNotBlank()) {
            "인증 토큰이 필요합니다."
        }

        RemoteRepositoryInfo(
            owner = owner,
            name = repo,
            defaultBranch = "main",
            isPrivate = true
        )
    }

    override suspend fun fetchBranchSnapshot(
        owner: String,
        repo: String,
        branch: String,
        accessToken: String
    ): Result<RemoteCommitSnapshot> = runCatching {
        check(!simulateNetworkFailure) {
            "네트워크 연결이 중단되었습니다."
        }

        require(accessToken.isNotBlank()) {
            "인증 토큰이 필요합니다."
        }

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

        check(!simulateNetworkFailure) {
            "Push 도중 네트워크 연결이 중단되었습니다."
        }

        require(accessToken.isNotBlank()) {
            "인증 토큰이 필요합니다."
        }

        require(!request.forcePush) {
            "강제 푸시는 허용되지 않습니다."
        }

        val key =
            "${request.owner}/${request.repo}:${request.branch}"

        val current = branches[key]

        if (
            current != null &&
            request.expectedParentCommitSha != null &&
            current.commitSha != request.expectedParentCommitSha
        ) {
            throw IllegalStateException(
                "원격 브랜치 HEAD가 기준 커밋과 다릅니다."
            )
        }

        val mergedFiles =
            LinkedHashMap<String, String>()

        if (current != null) {
            mergedFiles.putAll(current.files)
        }

        request.deletedPaths.forEach {
            mergedFiles.remove(it)
        }

        mergedFiles.putAll(request.updatedFiles)

        val newSha = computeDeterministicSha(
            "${request.branch}|${request.commitMessage}|$mergedFiles"
        )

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
        val digest =
            MessageDigest.getInstance("SHA-256")

        return digest.digest(
            seed.toByteArray(StandardCharsets.UTF_8)
        ).joinToString("") {
            "%02x".format(it)
        }.take(12)
    }
}
