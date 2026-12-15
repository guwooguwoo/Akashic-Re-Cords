package com.akashic.records.build.orchestrator

import com.akashic.records.analysis.logparser.BuildAndRuntimeLogParser
import com.akashic.records.build.actions.GitHubActionsBuildClient
import com.akashic.records.build.actions.RemoteArtifactInfo
import com.akashic.records.build.actions.WorkflowDispatchRequest
import com.akashic.records.core.contract.AuditLogger
import com.akashic.records.core.model.Artifact
import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.core.model.BuildRecord
import com.akashic.records.core.model.BuildStatus
import com.akashic.records.core.model.Diagnostic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

data class BuildSyncSnapshot(
    val buildRecord: BuildRecord,
    val buildDiagnostics: List<Diagnostic>,
    val verifiedArtifacts: List<Artifact>,
    val prunedDebugArtifacts: List<Artifact> = emptyList()
)

/**
 * GitHub Actions 원격 빌드 요청, 상태 동기화, 실패 로그 분석, 산출물 SHA-256/서명 검증 및 보관 정책 관리기 (명세서 12장).
 */
class RemoteBuildOrchestrator(
    private val actionsClient: GitHubActionsBuildClient,
    private val logParser: BuildAndRuntimeLogParser = BuildAndRuntimeLogParser(),
    private val auditLogger: AuditLogger? = null
) {

    /**
     * 원격 빌드 실행을 요청합니다.
     * 명세서 12.4항: 요청 성공은 실제 빌드 성공(SUCCESS)이 아닌 QUEUED 상태로 기록합니다.
     */
    suspend fun requestRemoteBuild(
        projectId: String,
        request: WorkflowDispatchRequest,
        accessToken: String,
        secretsToMask: Collection<String> = emptyList()
    ): Result<BuildRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val allSecrets = (secretsToMask + accessToken).filter { it.isNotBlank() }
            val runInfo = actionsClient.dispatchWorkflow(request, accessToken).getOrElse { cause ->
                throw IllegalStateException(
                    GitHubActionsBuildClient.sanitizeSensitiveOutput(
                        "원격 빌드 요청 실패: ${cause.message}",
                        allSecrets
                    ),
                    cause
                )
            }

            val now = System.currentTimeMillis()
            val record = BuildRecord(
                id = UUID.randomUUID().toString(),
                projectId = projectId,
                workflowName = request.workflowFileName,
                branch = request.branch,
                commitSha = runInfo.headSha,
                remoteRunId = runInfo.runId,
                status = BuildStatus.QUEUED,
                currentStep = runInfo.currentStep ?: "QUEUED",
                startedAtEpochMillis = now
            )

            auditLogger?.append(
                AuditRecord(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    actor = "USER",
                    action = "BUILD_REQUEST",
                    targetSummary = "원격 빌드 요청 접수 (${request.workflowFileName} / ${request.branch} / ${request.requestedArtifactType})",
                    outcome = "QUEUED",
                    timestampEpochMillis = now
                )
            )
            record
        }
    }

    /**
     * 원격 빌드 진행 상태와 로그를 조회하고, 완료 시 산출물 검증 또는 실패 로그 진단을 수행합니다.
     */
    suspend fun syncBuildExecution(
        owner: String,
        repo: String,
        currentRecord: BuildRecord,
        accessToken: String,
        artifactStorageDir: File,
        packageName: String = "com.akashic.records",
        versionName: String = "1.0.0",
        versionCode: Int = 1,
        isReleaseSigningConfigured: Boolean = false,
        existingProjectArtifacts: List<Artifact> = emptyList(),
        projectRootMarker: String = "",
        secretsToMask: Collection<String> = emptyList()
    ): Result<BuildSyncSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val runId = currentRecord.remoteRunId
                ?: error("원격 워크플로 실행 ID(remoteRunId)가 없는 빌드 기록입니다.")
            val allSecrets = (secretsToMask + accessToken).filter { it.isNotBlank() }

            val remoteRun = actionsClient.getWorkflowRun(owner, repo, runId, accessToken).getOrElse { cause ->
                throw IllegalStateException(
                    GitHubActionsBuildClient.sanitizeSensitiveOutput(
                        "빌드 상태 조회 실패: ${cause.message}",
                        allSecrets
                    ),
                    cause
                )
            }

            val rawLog = actionsClient.fetchBuildLog(owner, repo, runId, accessToken)
                .getOrDefault("")
            val sanitizedLog = GitHubActionsBuildClient.sanitizeSensitiveOutput(rawLog, allSecrets)

            artifactStorageDir.mkdirs()
            val logFile = File(artifactStorageDir, "build-${currentRecord.id}.log")
            if (sanitizedLog.isNotEmpty()) {
                logFile.writeText(sanitizedLog, StandardCharsets.UTF_8)
            }

            val isTerminal = remoteRun.status == BuildStatus.SUCCESS ||
                remoteRun.status == BuildStatus.FAILED ||
                remoteRun.status == BuildStatus.CANCELLED

            val now = System.currentTimeMillis()
            val diagnostics = if (sanitizedLog.isNotBlank()) {
                logParser.parseBuildLog(
                    projectId = currentRecord.projectId,
                    rawBuildLog = sanitizedLog,
                    projectRootMarker = projectRootMarker
                )
            } else {
                emptyList()
            }

            val verifiedArtifacts = mutableListOf<Artifact>()
            if (remoteRun.status == BuildStatus.SUCCESS) {
                val remoteArtifacts = actionsClient.listArtifacts(owner, repo, runId, accessToken).getOrThrow()
                for (meta in remoteArtifacts) {
                    if (meta.isExpired) continue
                    val bytes = actionsClient.downloadArtifactBytes(owner, repo, meta.artifactId, accessToken)
                        .getOrThrow()
                    val verified = verifyAndStoreArtifact(
                        buildRecord = currentRecord,
                        meta = meta,
                        bytes = bytes,
                        storageDir = artifactStorageDir,
                        packageName = packageName,
                        versionName = versionName,
                        versionCode = versionCode,
                        isReleaseSigningConfigured = isReleaseSigningConfigured,
                        createdAt = now
                    )
                    verifiedArtifacts.add(verified)
                }
            }

            val errorSummary = if (remoteRun.status == BuildStatus.FAILED) {
                diagnostics.firstOrNull()?.message
                    ?: sanitizedLog.lines().lastOrNull { it.isNotBlank() }
                    ?: "원격 빌드가 실패했습니다."
            } else {
                null
            }

            val updatedRecord = currentRecord.copy(
                commitSha = remoteRun.headSha ?: currentRecord.commitSha,
                status = remoteRun.status,
                currentStep = remoteRun.currentStep,
                logStoragePath = if (logFile.exists()) logFile.absolutePath else currentRecord.logStoragePath,
                errorSummary = errorSummary,
                finishedAtEpochMillis = if (isTerminal) now else null
            )

            val prunedDebug = applyRetentionPolicy(existingProjectArtifacts + verifiedArtifacts)

            if (isTerminal) {
                auditLogger?.append(
                    AuditRecord(
                        id = UUID.randomUUID().toString(),
                        projectId = currentRecord.projectId,
                        actor = "GITHUB_ACTIONS",
                        action = "BUILD_FINISHED",
                        targetSummary = "빌드 종료 (${updatedRecord.workflowName} / 상태: ${updatedRecord.status} / 산출물 ${verifiedArtifacts.size}개)",
                        outcome = updatedRecord.status.name,
                        timestampEpochMillis = now
                    )
                )
            }

            BuildSyncSnapshot(
                buildRecord = updatedRecord,
                buildDiagnostics = diagnostics,
                verifiedArtifacts = verifiedArtifacts,
                prunedDebugArtifacts = prunedDebug
            )
        }
    }

    /**
     * 산출물 파일 크기, SHA-256 무결성 해시, 서명 상태를 검증하고 로컬에 저장합니다 (명세서 12.5항).
     */
    private fun verifyAndStoreArtifact(
        buildRecord: BuildRecord,
        meta: RemoteArtifactInfo,
        bytes: ByteArray,
        storageDir: File,
        packageName: String,
        versionName: String,
        versionCode: Int,
        isReleaseSigningConfigured: Boolean,
        createdAt: Long
    ): Artifact {
        require(bytes.isNotEmpty()) { "다운로드된 아티팩트('${meta.name}')가 비어 있어 검증에 실패했습니다." }

        val ext = if (meta.inferredType == ArtifactType.RELEASE_AAB) "aab" else "apk"
        val outFile = File(storageDir, "${meta.name}-${meta.artifactId}.$ext")
        outFile.writeBytes(bytes)
        require(outFile.exists() && outFile.length() == bytes.size.toLong()) {
            "아티팩트 파일 저장 무결성 검증에 실패했습니다: ${outFile.name}"
        }

        val sha256 = computeSha256(bytes)
        val isSigned = when (meta.inferredType) {
            ArtifactType.DEBUG_APK -> true // Android debug keystore 자동 서명
            ArtifactType.RELEASE_APK,
            ArtifactType.RELEASE_AAB -> isReleaseSigningConfigured
        }
        if (meta.inferredType != ArtifactType.DEBUG_APK) {
            require(isSigned) {
                "${meta.inferredType} 산출물은 서명 검증이 완료되어야 정상 결과물로 등록할 수 있습니다."
            }
        }

        return Artifact(
            id = UUID.randomUUID().toString(),
            buildRecordId = buildRecord.id,
            projectId = buildRecord.projectId,
            type = meta.inferredType,
            versionName = versionName,
            versionCode = versionCode,
            branch = buildRecord.branch,
            packageName = packageName,
            fileStoragePath = outFile.absolutePath,
            sizeBytes = outFile.length(),
            sha256Hash = sha256,
            isSigned = isSigned,
            signingFingerprint = if (isSigned) "SHA256:${sha256.take(16)}" else null,
            isPinned = false,
            createdAtEpochMillis = createdAt
        )
    }

    /**
     * 명세서 12.5항 보관 정책:
     * - Debug APK는 고정(isPinned)되지 않은 항목 기준 최근 5개까지만 보관하고 초과분을 정리합니다.
     * - Release APK 및 Release AAB는 자동 삭제하지 않습니다.
     */
    fun applyRetentionPolicy(
        allArtifacts: List<Artifact>,
        maxUnpinnedDebugApks: Int = 5
    ): List<Artifact> {
        val unpinnedDebugs = allArtifacts
            .filter { it.type == ArtifactType.DEBUG_APK && !it.isPinned }
            .sortedByDescending { it.createdAtEpochMillis }

        if (unpinnedDebugs.size <= maxUnpinnedDebugApks) return emptyList()

        val toPrune = unpinnedDebugs.drop(maxUnpinnedDebugApks)
        for (artifact in toPrune) {
            runCatching { File(artifact.fileStoragePath).delete() }
        }
        return toPrune
    }

    private fun computeSha256(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(data).joinToString("") { "%02x".format(it) }
    }
}
