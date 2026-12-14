package com.akashic.records.core.contract

import com.akashic.records.core.model.Approval
import com.akashic.records.core.model.ApprovalStatus
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.core.model.ChangeProposal
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.Snapshot
import com.akashic.records.core.model.SnapshotTrigger

/**
 * 파일별 동시 수정 충돌 방지를 위한 잠금 관리자 계약 (최종 설계 명세서 4.4항).
 */
interface FileLockManager {
    suspend fun <T> withFileLock(projectId: String, relativePath: String, owner: String, action: suspend () -> T): T
    fun isLocked(projectId: String, relativePath: String): Boolean
}

/**
 * AI 변경 제안 승인 정책 검증기 (최종 설계 명세서 9.4항).
 * AI는 직접 파일을 수정할 수 없으며, 승인 후 기준 파일 상태가 바뀌면 승인을 무효화합니다.
 */
class ApprovalPolicyEngine {

    sealed interface ValidationResult {
        data object Valid : ValidationResult
        data class Invalidated(val reason: String) : ValidationResult
    }

    /**
     * 변경 적용 직전, 승인 상태·패치 해시·기준 커밋·개별 파일 버전 일치 여부를 재검증합니다.
     */
    fun validateForExecution(
        proposal: ChangeProposal,
        approval: Approval,
        currentPatchHash: String,
        currentCommitSha: String?,
        currentFileVersions: Map<String, Long>
    ): ValidationResult {
        if (approval.proposalId != proposal.id) {
            return ValidationResult.Invalidated("승인 기록의 제안 ID가 일치하지 않습니다.")
        }
        if (approval.status != ApprovalStatus.APPROVED) {
            return ValidationResult.Invalidated("사용자 승인 상태가 아닙니다: ${approval.status}")
        }
        if (approval.approvedPatchHash != currentPatchHash) {
            return ValidationResult.Invalidated("승인된 패치 내용이 변경되어 승인이 무효화되었습니다.")
        }
        if (proposal.baseCommitSha != null && proposal.baseCommitSha != currentCommitSha) {
            return ValidationResult.Invalidated("승인 이후 Git 커밋 상태가 변경되었습니다.")
        }
        for (diff in proposal.fileDiffs) {
            val actualVersion = currentFileVersions[diff.targetRelativePath]
            if (actualVersion != null && actualVersion != diff.expectedBaseFileVersion) {
                return ValidationResult.Invalidated(
                    "대상 파일(${diff.targetRelativePath})의 버전이 변경되었습니다 (예상: ${diff.expectedBaseFileVersion}, 현재: $actualVersion)."
                )
            }
        }
        return ValidationResult.Valid
    }
}

/**
 * 보안 및 중요 작업 감사 로그 계약 (최종 설계 명세서 17장).
 */
interface AuditLogger {
    suspend fun append(record: AuditRecord)
}

/**
 * 파일 저장소 공통 계약 (내부 저장소 및 SAF 저장소 공통 추상화).
 */
interface FileStorageContract {
    suspend fun readText(location: FileLocation): Result<String>
    suspend fun writeTextSafely(location: FileLocation, content: String): Result<Unit>
    suspend fun exists(location: FileLocation): Boolean
}

/**
 * 스냅샷 생성 및 무결성 검증 계약 (최종 설계 명세서 13.1항).
 */
interface SnapshotContract {
    suspend fun createAndVerifySnapshot(
        project: Project,
        location: FileLocation,
        trigger: SnapshotTrigger
    ): Result<Snapshot>
}
