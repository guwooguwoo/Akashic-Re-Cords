package com.akashic.records.build.actions

import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.BuildStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicLong

data class WorkflowDispatchRequest(
    val owner: String,
    val repo: String,
    val workflowFileName: String,
    val branch: String,
    val requestedArtifactType: ArtifactType,
    val inputs: Map<String, String> = emptyMap()
)

data class RemoteWorkflowRunInfo(
    val runId: Long,
    val workflowName: String,
    val branch: String,
    val headSha: String?,
    val status: BuildStatus,
    val currentStep: String? = null,
    val htmlUrl: String? = null
)

data class RemoteArtifactInfo(
    val artifactId: Long,
    val name: String,
    val inferredType: ArtifactType,
    val sizeInBytes: Long,
    val isExpired: Boolean = false
)

/**
 * GitHub Actions 원격 빌드 제어 추상 인터페이스 (명세서 12장).
 */
interface GitHubActionsBuildClient {
    suspend fun dispatchWorkflow(
        request: WorkflowDispatchRequest,
        accessToken: String
    ): Result<RemoteWorkflowRunInfo>

    suspend fun getWorkflowRun(
        owner: String,
        repo: String,
        runId: Long,
        accessToken: String
    ): Result<RemoteWorkflowRunInfo>

    suspend fun fetchBuildLog(
        owner: String,
        repo: String,
        runId: Long,
        accessToken: String
    ): Result<String>

    suspend fun listArtifacts(
        owner: String,
        repo: String,
        runId: Long,
        accessToken: String
    ): Result<List<RemoteArtifactInfo>>

    suspend fun downloadArtifactBytes(
        owner: String,
        repo: String,
        artifactId: Long,
        accessToken: String
    ): Result<ByteArray>

    companion object {
        fun sanitizeSensitiveOutput(raw: String, secretsToMask: Collection<String> = emptyList()): String {
            var masked = raw
            for (secret in secretsToMask) {
                if (secret.isNotBlank()) {
                    masked = masked.replace(secret, "***[REDACTED_SECRET]***")
                }
            }
            return masked.replace(
                Regex("""(gh[pousr]_[A-Za-z0-9_]{10,}|github_pat_[A-Za-z0-9_]{15,})"""),
                "***[REDACTED_TOKEN]***"
            )
        }

        fun inferArtifactTypeFromName(artifactName: String): ArtifactType {
            val lower = artifactName.lowercase()
            return when {
                lower.contains("aab") || lower.contains("bundle") -> ArtifactType.RELEASE_AAB
                lower.contains("release") -> ArtifactType.RELEASE_APK
                else -> ArtifactType.DEBUG_APK
            }
        }
    }
}

/**
 * 실제 GitHub Actions REST API v3 클라이언트.
 */
class HttpGitHubActionsBuildClient(
    private val apiBaseUrl: String = "https://api.github.com"
) : GitHubActionsBuildClient {

    override suspend fun dispatchWorkflow(
        request: WorkflowDispatchRequest,
        accessToken: String
    ): Result<RemoteWorkflowRunInfo> = withContext(Dispatchers.IO) {
        runCatching {
            require(accessToken.isNotBlank()) { "유효한 GitHub 인증 토큰이 필요합니다." }
            val inputEntries = LinkedHashMap<String, String>(request.inputs)
            inputEntries.putIfAbsent("artifact_type", request.requestedArtifactType.name)

            val inputsJson = inputEntries.entries.joinToString(",") { (k, v) ->
                "\"${escapeJson(k)}\":\"${escapeJson(v)}\""
            }
            val payload = """{"ref":"${escapeJson(request.branch)}","inputs":{$inputsJson}}"""

            executeRequest(
                urlString = "$apiBaseUrl/repos/${request.owner}/${request.repo}/actions/workflows/${request.workflowFileName}/dispatches",
                method = "POST",
                token = accessToken,
                jsonBody = payload
            )

            // dispatch 성공은 실제 빌드 성공이 아닌 QUEUED(요청 접수) 상태임 (명세서 12.4항)
            val runsJson = executeRequest(
                urlString = "$apiBaseUrl/repos/${request.owner}/${request.repo}/actions/runs?branch=${request.branch}&per_page=1",
                method = "GET",
                token = accessToken
            )
            val runId = extractJsonLong(runsJson, "id") ?: System.currentTimeMillis()
            val headSha = extractJsonString(runsJson, "head_sha")

            RemoteWorkflowRunInfo(
                runId = runId,
                workflowName = request.workflowFileName,
                branch = request.branch,
                headSha = headSha,
                status = BuildStatus.QUEUED,
                currentStep = "워크플로 실행 대기 중(QUEUED)"
            )
        }.recoverCatching { cause ->
            throw IllegalStateException(
                GitHubActionsBuildClient.sanitizeSensitiveOutput(
                    cause.message ?: "워크플로 실행 요청 실패",
                    listOf(accessToken)
                )
            )
        }
    }

    override suspend fun getWorkflowRun(
        owner: String,
        repo: String,
        runId: Long,
        accessToken: String
    ): Result<RemoteWorkflowRunInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val json = executeRequest(
                urlString = "$apiBaseUrl/repos/$owner/$repo/actions/runs/$runId",
                method = "GET",
                token = accessToken
            )
            val rawStatus = extractJsonString(json, "status").orEmpty()
            val conclusion = extractJsonString(json, "conclusion")
            val mappedStatus = mapGitHubRunStatus(rawStatus, conclusion)

            RemoteWorkflowRunInfo(
                runId = runId,
                workflowName = extractJsonString(json, "name") ?: "workflow",
                branch = extractJsonString(json, "head_branch") ?: "main",
                headSha = extractJsonString(json, "head_sha"),
                status = mappedStatus,
                currentStep = conclusion ?: rawStatus,
                htmlUrl = extractJsonString(json, "html_url")
            )
        }
    }

    override suspend fun fetchBuildLog(
        owner: String,
        repo: String,
        runId: Long,
        accessToken: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = executeRequest(
                urlString = "$apiBaseUrl/repos/$owner/$repo/actions/runs/$runId/logs",
                method = "GET",
                token = accessToken
            )
            GitHubActionsBuildClient.sanitizeSensitiveOutput(raw, listOf(accessToken))
        }
    }

    override suspend fun listArtifacts(
        owner: String,
        repo: String,
        runId: Long,
        accessToken: String
    ): Result<List<RemoteArtifactInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val json = executeRequest(
                urlString = "$apiBaseUrl/repos/$owner/$repo/actions/runs/$runId/artifacts",
                method = "GET",
                token = accessToken
            )
            val id = extractJsonLong(json, "id") ?: return@runCatching emptyList()
            val name = extractJsonString(json, "name") ?: "artifact"
            val size = extractJsonLong(json, "size_in_bytes") ?: 0L
            listOf(
                RemoteArtifactInfo(
                    artifactId = id,
                    name = name,
                    inferredType = GitHubActionsBuildClient.inferArtifactTypeFromName(name),
                    sizeInBytes = size
                )
            )
        }
    }

    override suspend fun downloadArtifactBytes(
        owner: String,
        repo: String,
        artifactId: Long,
        accessToken: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("$apiBaseUrl/repos/$owner/$repo/actions/artifacts/$artifactId/zip").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("아티팩트 다운로드 실패 (HTTP $code)")
            }
            conn.inputStream.use { it.readBytes() }
        }
    }

    private fun mapGitHubRunStatus(status: String, conclusion: String?): BuildStatus {
        return when (status.lowercase()) {
            "queued", "waiting", "pending", "requested" -> BuildStatus.QUEUED
            "in_progress" -> BuildStatus.RUNNING
            "completed" -> when (conclusion?.lowercase()) {
                "success" -> BuildStatus.SUCCESS
                "cancelled", "skipped" -> BuildStatus.CANCELLED
                else -> BuildStatus.FAILED
            }
            else -> BuildStatus.FAILED
        }
    }

    private fun executeRequest(
        urlString: String,
        method: String,
        token: String,
        jsonBody: String? = null
    ): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connectTimeout = 15_000
            readTimeout = 20_000
            if (jsonBody != null) {
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
            }
        }
        if (jsonBody != null) {
            conn.outputStream.use { it.write(jsonBody.toByteArray(StandardCharsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.use {
            BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText()
        }.orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException("GitHub Actions API 오류 (HTTP $code): ${text.take(200)}")
        }
        return text
    }

    private fun extractJsonString(json: String, key: String): String? =
        Regex(""""$key"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.getOrNull(1)

    private fun extractJsonLong(json: String, key: String): Long? =
        Regex(""""$key"\s*:\s*(\d+)""").find(json)?.groupValues?.getOrNull(1)?.toLongOrNull()

    private fun escapeJson(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")
}

/**
 * JVM 단위 테스트 및 오프라인 시뮬레이션용 GitHub Actions 클라이언트.
 */
class FakeGitHubActionsBuildClient : GitHubActionsBuildClient {
    private val runSeq = AtomicLong(1000L)
    private val runs = LinkedHashMap<Long, RemoteWorkflowRunInfo>()
    private val logs = LinkedHashMap<Long, String>()
    private val artifactsByRun = LinkedHashMap<Long, List<RemoteArtifactInfo>>()
    private val artifactBlobs = LinkedHashMap<Long, ByteArray>()

    fun configureRunOutcome(
        runId: Long,
        status: BuildStatus,
        step: String,
        logText: String,
        artifacts: List<Pair<RemoteArtifactInfo, ByteArray>> = emptyList()
    ) {
        val existing = runs[runId] ?: RemoteWorkflowRunInfo(
            runId = runId,
            workflowName = "android-build.yml",
            branch = "main",
            headSha = "abc1234",
            status = status
        )
        runs[runId] = existing.copy(status = status, currentStep = step)
        logs[runId] = logText
        artifactsByRun[runId] = artifacts.map { it.first }
        for ((meta, bytes) in artifacts) {
            artifactBlobs[meta.artifactId] = bytes
        }
    }

    override suspend fun dispatchWorkflow(
        request: WorkflowDispatchRequest,
        accessToken: String
    ): Result<RemoteWorkflowRunInfo> = runCatching {
        require(accessToken.isNotBlank()) { "인증 토큰이 필요합니다." }
        val id = runSeq.incrementAndGet()
        val info = RemoteWorkflowRunInfo(
            runId = id,
            workflowName = request.workflowFileName,
            branch = request.branch,
            headSha = "head-$id",
            status = BuildStatus.QUEUED,
            currentStep = "QUEUED"
        )
        runs[id] = info
        info
    }

    override suspend fun getWorkflowRun(
        owner: String,
        repo: String,
        runId: Long,
        accessToken: String
    ): Result<RemoteWorkflowRunInfo> = runCatching {
        runs[runId] ?: error("존재하지 않는 워크플로 실행 ID입니다: $runId")
    }

    override suspend fun fetchBuildLog(
        owner: String,
        repo: String,
        runId: Long,
        accessToken: String
    ): Result<String> = runCatching {
        logs[runId].orEmpty()
    }

    override suspend fun listArtifacts(
        owner: String,
        repo: String,
        runId: Long,
        accessToken: String
    ): Result<List<RemoteArtifactInfo>> = runCatching {
        artifactsByRun[runId].orEmpty()
    }

    override suspend fun downloadArtifactBytes(
        owner: String,
        repo: String,
        artifactId: Long,
        accessToken: String
    ): Result<ByteArray> = runCatching {
        artifactBlobs[artifactId] ?: error("아티팩트 바이너리를 찾을 수 없습니다: $artifactId")
    }
}
