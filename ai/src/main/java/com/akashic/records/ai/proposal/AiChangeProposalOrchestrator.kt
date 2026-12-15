package com.akashic.records.ai.proposal

import com.akashic.records.ai.provider.AiCompletionResponse
import com.akashic.records.core.contract.ApprovalPolicyEngine
import com.akashic.records.core.contract.AuditLogger
import com.akashic.records.core.contract.FileLockManager
import com.akashic.records.core.contract.FileStorageContract
import com.akashic.records.core.contract.SnapshotContract
import com.akashic.records.core.model.Approval
import com.akashic.records.core.model.ApprovalStatus
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.core.model.ChangeProposal
import com.akashic.records.core.model.FileChangeDiff
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.SnapshotTrigger
import com.akashic.records.core.model.StorageLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

data class ProposedFileEdit(
    val targetRelativePath: String,
    val operationType: String, // "CREATE", "MODIFY", "DELETE"
    val unifiedDiff: String,
    val proposedFullContent: String,
    val expectedBaseFileVersion: Long,
    val expectedBaseContentHash: String? = null
)

/**
 * AI 응답 완결성 검증, 변경 제안 생성, 사용자 승인 재검증, 사전 스냅샷 및 파일 적용 오케스트레이터 (명세서 9.4, 9.6항).
 */
class AiChangeProposalOrchestrator(
    private val approvalPolicyEngine: ApprovalPolicyEngine = ApprovalPolicyEngine(),
    private val fileLockManager: FileLockManager,
    private val snapshotManager: SnapshotContract,
    private val fileStorage: FileStorageContract,
    private val auditLogger: AuditLogger? = null
) {

    /**
     * 명세서 9.6항: 불완전하거나 중간에 절단된 AI 응답을 완료로 취급하지 않고 차단합니다.
     */
    fun validateCompleteResponse(response: AiCompletionResponse): Result<Unit> = runCatching {
        require(response.rawText.isNotBlank()) {
            "AI 응답 본문이 비어 있어 완료로 처리할 수 없습니다."
        }
        require(
            response.finishReason.equals("STOP", ignoreCase = true) ||
                response.finishReason.equals("END_TURN", ignoreCase = true)
        ) {
            "AI 응답이 정상 종료되지 않았습니다 (finishReason=${response.finishReason})."
        }
        val tripleBacktick = "\u0060\u0060\u0060"
        val fenceCount = Regex(Regex.escape(tripleBacktick)).findAll(response.rawText).count()
        require(fenceCount % 2 == 0) {
            "AI 응답의 코드 블록이 닫히지 않아 불완전한 응답으로 판정되었습니다."
        }
    }

    /**
     * AI가 제안한 편집 목록을 사용자 승인 대기(PENDING) 상태의 ChangeProposal로 생성합니다.
     * 이 단계에서는 실제 파일을 절대 수정하지 않습니다.
     */
    fun createPendingProposal(
        projectId: String,
        sourceRequestId: String?,
        summary: String,
        edits: List<ProposedFileEdit>,
        baseCommitSha: String? = null
    ): Result<ChangeProposal> = runCatching {
        require(summary.isNotBlank()) { "변경 제안 요약이 필요합니다." }
        require(edits.isNotEmpty()) { "최소 1개 이상의 파일 변경 항목이 필요합니다." }

        val fileDiffs = edits.map { edit ->
            require(!edit.targetRelativePath.startsWith("/") && !edit.targetRelativePath.contains("..")) {
                "허용되지 않은 대상 경로입니다: ${edit.targetRelativePath}"
            }
            FileChangeDiff(
                targetRelativePath = edit.targetRelativePath,
                operationType = edit.operationType,
                unifiedDiff = edit.unifiedDiff,
                expectedBaseFileVersion = edit.expectedBaseFileVersion,
                expectedBaseContentHash = edit.expectedBaseContentHash
            )
        }

        ChangeProposal(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            sourceRequestId = sourceRequestId,
            summary = summary.trim(),
            impactScope = edits.map { it.targetRelativePath }.distinct(),
            fileDiffs = fileDiffs,
            status = ApprovalStatus.PENDING,
            baseCommitSha = baseCommitSha,
            createdAtEpochMillis = System.currentTimeMillis()
        )
    }

    /**
     * 패치 무결성 해시를 계산하여 사용자 승인 기록(Approval)을 생성합니다.
     */
    fun approveProposal(proposal: ChangeProposal): Approval {
        val patchHash = computeProposalPatchHash(proposal)
        return Approval(
            id = UUID.randomUUID().toString(),
            proposalId = proposal.id,
            projectId = proposal.projectId,
            status = ApprovalStatus.APPROVED,
            approvedPatchHash = patchHash,
            approvedAtEpochMillis = System.currentTimeMillis()
        )
    }

    /**
     * 사용자 승인 검증 -> 파일 상태 재검증 -> 파일 잠금 -> 사전 스냅샷 -> 안전 파일 반영 순서로 실행합니다.
     */
    suspend fun applyApprovedProposal(
        project: Project,
        proposal: ChangeProposal,
        approval: Approval,
        approvedEdits: List<ProposedFileEdit>,
        currentCommitSha: String?,
        currentFileVersions: Map<String, Long>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val rootStorage = project.storageLocation as? StorageLocation.InternalStorage
                ?: error("현재 AI 변경 적용은 내부 저장소 프로젝트에서 지원됩니다.")

            // 1. 승인 상태 및 기준 파일 버전/커밋/패치 해시 재검증 (명세서 9.4항)
            val currentPatchHash = computeProposalPatchHash(proposal)
            val validation = approvalPolicyEngine.validateForExecution(
                proposal = proposal,
                approval = approval,
                currentPatchHash = currentPatchHash,
                currentCommitSha = currentCommitSha,
                currentFileVersions = currentFileVersions
            )
            if (validation is ApprovalPolicyEngine.ValidationResult.Invalidated) {
                throw IllegalStateException("AI 변경 적용이 차단되었습니다: ${validation.reason}")
            }

            require(proposal.fileDiffs.size == approvedEdits.size) {
                "승인된 패치 항목 수와 실제 적용 대상 수가 일치하지 않습니다."
            }

            // 2. 파일별 잠금 -> 기존 파일 존재 시 사전 스냅샷 -> 안전 쓰기
            for (edit in approvedEdits) {
                val relPath = edit.targetRelativePath
                val location = FileLocation.InternalFile(rootStorage.rootAbsolutePath, relPath)

                fileLockManager.withFileLock(project.id, relPath, "AiProposal:${proposal.id}") {
                    if (fileStorage.exists(location)) {
                        snapshotManager.createAndVerifySnapshot(
                            project = project,
                            location = location,
                            trigger = SnapshotTrigger.BEFORE_AI_APPLY
                        ).getOrElse { cause ->
                            throw IllegalStateException(
                                "AI 변경 적용 전 스냅샷 백업에 실패하여 변경을 차단했습니다: $relPath",
                                cause
                            )
                        }
                    }

                    fileStorage.writeTextSafely(location, edit.proposedFullContent).getOrThrow()
                }
            }

            auditLogger?.append(
                AuditRecord(
                    id = UUID.randomUUID().toString(),
                    projectId = project.id,
                    actor = "USER_APPROVED_AI",
                    action = "APPLY_AI_PROPOSAL",
                    targetSummary = "AI 변경 제안 적용 완료: ${proposal.summary} (${approvedEdits.size}개 파일)",
                    outcome = "SUCCESS",
                    timestampEpochMillis = System.currentTimeMillis()
                )
            )
            Unit
        }
    }

    companion object {
        fun computeProposalPatchHash(proposal: ChangeProposal): String {
            val canonical = buildString {
                append(proposal.id).append('|')
                append(proposal.projectId).append('|')
                for (diff in proposal.fileDiffs) {
                    append(diff.targetRelativePath).append(':')
                    append(diff.operationType).append(':')
                    append(diff.expectedBaseFileVersion).append(':')
                    append(diff.unifiedDiff).append(';')
                }
            }
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(canonical.toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }
}
