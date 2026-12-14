package com.akashic.records.core.model

/**
 * 8. GitState — 프로젝트별 Git 및 GitHub 저장소 연결 상태 (명세서 11장).
 */
data class GitState(
    val id: String,
    val projectId: String,
    val repositoryOwner: String?,
    val repositoryName: String?,
    val defaultBranch: String = "main",
    val currentBranch: String = "main",
    val headCommitSha: String? = null,
    val hasUncommittedChanges: Boolean = false,
    val hasMergeConflicts: Boolean = false,
    val isDefaultBranchProtected: Boolean = true,
    val updatedAtEpochMillis: Long
)

/**
 * 9. BuildRecord — GitHub Actions 원격 빌드 실행 기록 (명세서 12장).
 */
data class BuildRecord(
    val id: String,
    val projectId: String,
    val workflowName: String,
    val branch: String,
    val commitSha: String?,
    val remoteRunId: Long?,
    val status: BuildStatus,
    val currentStep: String? = null,
    val logStoragePath: String? = null,
    val errorSummary: String? = null,
    val startedAtEpochMillis: Long,
    val finishedAtEpochMillis: Long? = null
)

/**
 * 10. Artifact — 빌드 결과물(APK / AAB) 메타데이터 및 서명 정보 (명세서 12.5항).
 * AAB는 직접 설치 가능한 APK와 명확히 구분합니다.
 */
data class Artifact(
    val id: String,
    val buildRecordId: String,
    val projectId: String,
    val type: ArtifactType,
    val versionName: String,
    val versionCode: Int,
    val branch: String,
    val packageName: String,
    val fileStoragePath: String,
    val sizeBytes: Long,
    val sha256Hash: String,
    val isSigned: Boolean,
    val signingFingerprint: String? = null,
    val isPinned: Boolean = false,
    val createdAtEpochMillis: Long
) {
    val isDirectlyInstallableOnAndroid: Boolean
        get() = type == ArtifactType.DEBUG_APK || type == ArtifactType.RELEASE_APK
}

/**
 * 12. PluginInfo — 플러그인 메타데이터, 신뢰 검증 및 격리 상태 (명세서 16장).
 */
data class PluginInfo(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val isSignatureVerified: Boolean,
    val isEnabled: Boolean,
    val isSafeModeSuspended: Boolean = false,
    val grantedPermissions: List<String> = emptyList(),
    val installedAtEpochMillis: Long
)

/**
 * 13. AuditRecord — 보안 및 중요 작업 불변 감사 로그 (명세서 17장).
 * 토큰, 비밀번호, 비밀 키는 절대 포함하지 않습니다.
 */
data class AuditRecord(
    val id: String,
    val projectId: String?,
    val actor: String,
    val action: String,
    val targetSummary: String,
    val outcome: String,
    val timestampEpochMillis: Long
)

/**
 * 14. PermissionRecord — SAF 폴더, 외부 파일, 플러그인 및 민감정보 전송 권한 기록.
 */
data class PermissionRecord(
    val id: String,
    val projectId: String?,
    val permissionType: String,
    val scopeIdentifier: String,
    val isGranted: Boolean,
    val grantedAtEpochMillis: Long,
    val revokedAtEpochMillis: Long? = null
)

/**
 * 15. SyncHistory — GitHub 동기화(Fetch/Pull/Push) 이력 및 충돌 기록 (명세서 11.6항).
 */
data class SyncHistory(
    val id: String,
    val projectId: String,
    val operation: String,
    val branch: String,
    val beforeCommitSha: String?,
    val afterCommitSha: String?,
    val preSyncSnapshotId: String?,
    val status: TaskStatus,
    val details: String? = null,
    val timestampEpochMillis: Long
)

/**
 * 20. MigrationRecord — 앱 스키마 및 프로젝트 형식 버전 마이그레이션 기록 (명세서 20장).
 */
data class MigrationRecord(
    val id: String,
    val targetType: String,
    val fromVersion: Int,
    val toVersion: Int,
    val preMigrationBackupPath: String?,
    val isSuccess: Boolean,
    val errorMessage: String? = null,
    val migratedAtEpochMillis: Long
)
