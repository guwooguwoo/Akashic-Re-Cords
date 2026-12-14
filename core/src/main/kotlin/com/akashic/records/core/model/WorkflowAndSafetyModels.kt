package com.akashic.records.core.model

/**
 * 4. Task — 통합 비동기 작업 및 상태 모델 (명세서 14장).
 */
data class Task(
    val id: String,
    val projectId: String?,
    val category: String,
    val title: String,
    val status: TaskStatus,
    val priority: Int = 0,
    val progressPercent: Int? = null,
    val errorMessage: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long
)

/**
 * 변경 제안 내 개별 파일 패치 단위.
 */
data class FileChangeDiff(
    val targetRelativePath: String,
    val operationType: String,
    val unifiedDiff: String,
    val expectedBaseFileVersion: Long,
    val expectedBaseContentHash: String?
)

/**
 * 5. ChangeProposal — AI 또는 자동화 엔진의 변경 제안 (명세서 9.4항).
 * AI는 직접 파일을 수정할 수 없으며, 반드시 ChangeProposal과 Approval을 거쳐야 합니다.
 */
data class ChangeProposal(
    val id: String,
    val projectId: String,
    val sourceRequestId: String?,
    val summary: String,
    val impactScope: List<String>,
    val fileDiffs: List<FileChangeDiff>,
    val status: ApprovalStatus = ApprovalStatus.PENDING,
    val baseCommitSha: String? = null,
    val createdAtEpochMillis: Long,
    val expiresAtEpochMillis: Long? = null
)

/**
 * 6. Approval — 사용자의 명시적 변경 승인 기록 및 무효화 추적 (명세서 9.4항).
 */
data class Approval(
    val id: String,
    val proposalId: String,
    val projectId: String,
    val status: ApprovalStatus,
    val approvedPatchHash: String,
    val approvedAtEpochMillis: Long,
    val invalidatedReason: String? = null,
    val invalidatedAtEpochMillis: Long? = null
)

/**
 * 7. Snapshot — 자동 저장/삭제/AI 적용/Pull/복구 전 생성되는 복구 스냅샷 (명세서 13.1항).
 */
data class Snapshot(
    val id: String,
    val projectId: String,
    val targetRelativePath: String?,
    val trigger: SnapshotTrigger,
    val snapshotStoragePath: String,
    val contentHash: String,
    val sizeBytes: Long,
    val isPinned: Boolean = false,
    val isIntegrityVerified: Boolean = false,
    val createdAtEpochMillis: Long
)

/**
 * 11. Diagnostic — 정적 분석, 빌드 오류, AI 추론 진단 통합 모델 (명세서 10장).
 */
data class Diagnostic(
    val id: String,
    val projectId: String,
    val fileRelativePath: String,
    val line: Int,
    val column: Int,
    val severity: DiagnosticSeverity,
    val message: String,
    val source: DiagnosticSource,
    val fileVersion: Long,
    val fingerprint: String,
    val createdAtEpochMillis: Long
)

/**
 * 19. AIRequest — AI 호출, 전송 범위, 토큰 및 비용 추적 모델 (명세서 9.3, 9.5항).
 */
data class AIRequest(
    val id: String,
    val projectId: String,
    val conversationId: String,
    val providerId: String,
    val modelName: String,
    val includedFiles: List<String>,
    val containsSensitiveWarning: Boolean,
    val status: TaskStatus,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val estimatedCostUsd: Double = 0.0,
    val isCompleteResponse: Boolean = false,
    val createdAtEpochMillis: Long,
    val completedAtEpochMillis: Long? = null
)
