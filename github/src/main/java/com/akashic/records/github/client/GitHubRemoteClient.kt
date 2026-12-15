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
 * 실제 GitHub REST API v3 통신 클라이언트 (Android 표준 HttpURLConnection 기반).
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
            require(accessToken.isNotBlank()) { "유효한 GitHub 인증 토큰이 필요합니다." }
            val json = executeGet("$apiBaseUrl/repos/$owner/$repo", accessToken)
            val defaultBranch = extractJsonString(json, "default_branch") ?: "main"
            val isPrivate = json.contains("\"private\":true")
            RemoteRepositoryInfo(
                owner = owner,
                name = repo,
                defaultBranch = defaultBranch,
                isPrivate = isPrivate
            )
        }.recoverCatching { cause ->
            throw IllegalStateException(
                GitHubRemoteClient.sanitizeSensitiveMessage(
                    cause.message ?: "저장소 정보 조회 실패",
                    accessToken
                )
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
            require(accessToken.isNotBlank()) { "유효한 GitHub 인증 토큰이 필요합니다." }
            val branchJson = executeGet("$apiBaseUrl/repos/$owner/$repo/branches/$branch", accessToken)
            val sha = extractJsonString(branchJson, "sha")
                ?: error("브랜치 커밋 SHA를 확인할 수 없습니다.")
            RemoteCommitSnapshot(
                commitSha = sha,
                branch = branch,
                message = "Fetched remote HEAD $sha",
                files = emptyMap()
            )
        }.recoverCatching { cause ->
            throw IllegalStateException(
                GitHubRemoteClient.sanitizeSensitiveMessage(
                    cause.message ?: "원격 브랜치 조회 실패",
                    accessToken
                )
            )
        }
    }

    override suspend fun pushChanges(
        request: RemotePushRequest,
        accessToken: String
    ): Result<RemoteCommitSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            require(accessToken.isNotBlank()) { "유효한 GitHub 인증 토큰이 필요합니다." }
            require(!request.forcePush) { "강제 푸시(Force Push)는 보안 정책상 허용되지 않습니다." }

            var latestSha = request.expectedParentCommitSha ?: ""
            for ((path, content) in request.updatedFiles) {
                val encoded = Base64.getEncoder().encodeToString(content.toByteArray(StandardCharsets.UTF_8))
                val body = """
                    {"message":"${escapeJson(request.commitMessage)}","content":"$encoded","branch":"${escapeJson(request.branch)}"}
                """.trimIndent()
                val resp = executePut("$apiBaseUrl/repos/${request.owner}/${request.repo}/contents/$path", accessToken, body)
                latestSha = extractJsonString(resp, "sha") ?: latestSha
            }
            RemoteCommitSnapshot(
                commitSha = latestSha.ifBlank { UUID.randomUUID().toString() },
                branch = request.branch,
                message = request.commitMessage,
                files = request.updatedFiles
            )
        }.recoverCatching { cause ->
            throw IllegalStateException(
                GitHubRemoteClient.sanitizeSensitiveMessage(
                    cause.message ?: "원격 변경 반영 실패",
                    accessToken
                )
            )
        }
    }

    private fun executeGet(urlString: String, token: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connectTimeout = 15_000
            readTimeout = 20_000
        }
        return readResponse(conn, token)
    }

    private fun executePut(urlString: String, token: String, jsonBody: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 20_000
        }
        conn.outputStream.use { it.write(jsonBody.toByteArray(StandardCharsets.UTF_8)) }
        return readResponse(conn, token)
    }

    private fun readResponse(conn: HttpURLConnection, token: String): String {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.use {
            BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText()
        }.orEmpty()
        if (code !in 200..299) {
            val safeError = GitHubRemoteClient.sanitizeSensitiveMessage(text.take(240), token)
            throw IllegalStateException("GitHub API 오류 (HTTP $code): $safeError")
        }
        return text
    }

    private fun extractJsonString(json: String, key: String): String? {
        val match = Regex(""""$key"\s*:\s*"([^"]+)"""").find(json)
        return match?.groupValues?.getOrNull(1)
    }

    private fun escapeJson(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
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
