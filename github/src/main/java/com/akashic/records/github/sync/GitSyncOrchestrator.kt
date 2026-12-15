package com.akashic.records.github.sync

import com.akashic.records.core.contract.AuditLogger
import com.akashic.records.core.contract.FileLockManager
import com.akashic.records.core.contract.FileStorageContract
import com.akashic.records.core.contract.SnapshotContract
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.GitState
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.SnapshotTrigger
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.core.model.SyncHistory
import com.akashic.records.core.model.TaskStatus
import com.akashic.records.github.branch.GitBranchGuardPolicy
import com.akashic.records.github.client.GitHubRemoteClient
import com.akashic.records.github.client.RemotePushRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class ConflictResolutionStrategy {
    KEEP_LOCAL,
    USE_REMOTE,
    MANUAL_MERGED
}

data class MergeConflictItem(
    val relativePath: String,
    val baseContent: String?,
    val localContent: String?,
    val remoteContent: String?
)

data class UserConflictResolution(
    val relativePath: String,
    val strategy: ConflictResolutionStrategy,
    val manualMergedContent: String? = null
)

sealed interface GitSyncOutcome {
    data class Success(
        val updatedGitState: GitState,
        val history: SyncHistory,
        val createdSnapshotIds: List<String> = emptyList()
    ) : GitSyncOutcome

    data class ConflictDetected(
        val conflicts: List<MergeConflictItem>,
        val remoteCommitSha: String,
        val history: SyncHistory
    ) : GitSyncOutcome
}

/**
 * GitHub Pull/Push 동기화 오케스트레이터 (명세서 11.2, 11.3, 11.4, 11.6항).
 */
class GitSyncOrchestrator(
    private val remoteClient: GitHubRemoteClient,
    private val branchGuardPolicy: GitBranchGuardPolicy = GitBranchGuardPolicy(),
    private val fileLockManager: FileLockManager,
    private val snapshotManager: SnapshotContract,
    private val fileStorage: FileStorageContract,
    private val auditLogger: AuditLogger? = null
) {
    private val isSyncInProgress = AtomicBoolean(false)

    /**
     * 원격 변경 사항을 로컬로 Pull합니다.
     * - 로컬과 원격이 동시에 수정된 파일이 있으면 덮어쓰지 않고 ConflictDetected를 반환합니다.
     * - 로컬 파일 변경 적용 직전 반드시 BEFORE_GIT_PULL 사전 스냅샷을 생성합니다.
     */
    suspend fun pullWithConflictProtection(
        project: Project,
        gitState: GitState,
        accessToken: String,
        baseFilesAtLastSync: Map<String, String>,
        localCurrentFiles: Map<String, String>,
        userResolutions: Map<String, UserConflictResolution> = emptyMap()
    ): Result<GitSyncOutcome> = withContext(Dispatchers.IO) {
        if (!isSyncInProgress.compareAndSet(false, true)) {
            return@withContext Result.failure(
                IllegalStateException("이미 GitHub 동기화 작업이 진행 중입니다. 중복 실행이 차단되었습니다.")
            )
        }
        try {
            runCatching {
                val rootStorage = project.storageLocation as? StorageLocation.InternalStorage
                    ?: error("현재 GitHub 동기화는 내부 저장소 프로젝트에서 지원됩니다.")
                val owner = gitState.repositoryOwner ?: error("연결된 GitHub 저장소 소유자가 없습니다.")
                val repo = gitState.repositoryName ?: error("연결된 GitHub 저장소 이름이 없습니다.")

                // 1. 원격 최신 스냅샷 조회 (네트워크 실패 시 로컬 파일 전혀 건드리지 않음)
                val remoteSnapshot = remoteClient.fetchBranchSnapshot(
                    owner = owner,
                    repo = repo,
                    branch = gitState.currentBranch,
                    accessToken = accessToken
                ).getOrElse { cause ->
                    throw IllegalStateException(
                        GitHubRemoteClient.sanitizeSensitiveMessage(
                            "원격 변경 조회 실패(로컬 작업본 보존됨): ${cause.message}",
                            accessToken
                        ),
                        cause
                    )
                }

                // 2. 3-Way 충돌 감지 및 병합 대상 계산
                val allPaths = (baseFilesAtLastSync.keys + localCurrentFiles.keys + remoteSnapshot.files.keys).sorted()
                val detectedConflicts = mutableListOf<MergeConflictItem>()
                val plannedWrites = LinkedHashMap<String, String>()

                for (path in allPaths) {
                    val base = baseFilesAtLastSync[path]
                    val local = localCurrentFiles[path]
                    val remote = remoteSnapshot.files[path]

                    if (local == remote) continue // 이미 동일

                    val localChanged = local != base
                    val remoteChanged = remote != base

                    when {
                        !localChanged && remoteChanged -> {
                            if (remote != null) {
                                plannedWrites[path] = remote
                            }
                        }
                        localChanged && !remoteChanged -> {
                            // 로컬만 수정됨 -> 로컬 유지
                        }
                        localChanged && remoteChanged -> {
                            val resolution = userResolutions[path]
                            if (resolution == null) {
                                detectedConflicts.add(
                                    MergeConflictItem(
                                        relativePath = path,
                                        baseContent = base,
                                        localContent = local,
                                        remoteContent = remote
                                    )
                                )
                            } else {
                                when (resolution.strategy) {
                                    ConflictResolutionStrategy.KEEP_LOCAL -> {
                                        if (local != null) plannedWrites[path] = local
                                    }
                                    ConflictResolutionStrategy.USE_REMOTE -> {
                                        if (remote != null) plannedWrites[path] = remote
                                    }
                                    ConflictResolutionStrategy.MANUAL_MERGED -> {
                                        val merged = resolution.manualMergedContent
                                            ?: error("수동 병합 본문이 비어 있습니다: $path")
                                        plannedWrites[path] = merged
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. 미해결 충돌이 1건이라도 있으면 덮어쓰기 차단 및 사용자 선택 요청
                if (detectedConflicts.isNotEmpty()) {
                    val conflictHistory = SyncHistory(
                        id = UUID.randomUUID().toString(),
                        projectId = project.id,
                        operation = "PULL",
                        branch = gitState.currentBranch,
                        beforeCommitSha = gitState.headCommitSha,
                        afterCommitSha = remoteSnapshot.commitSha,
                        preSyncSnapshotId = null,
                        status = TaskStatus.AWAITING_APPROVAL,
                        details = "병합 충돌 ${detectedConflicts.size}건 감지 — 사용자 선택 대기",
                        timestampEpochMillis = System.currentTimeMillis()
                    )
                    return@runCatching GitSyncOutcome.ConflictDetected(
                        conflicts = detectedConflicts,
                        remoteCommitSha = remoteSnapshot.commitSha,
                        history = conflictHistory
                    )
                }

                // 4. 로컬 반영 직전 사전 스냅샷 생성 및 안전 쓰기 (명세서 11.6항)
                val snapshotIds = mutableListOf<String>()
                for ((relPath, nextContent) in plannedWrites) {
                    val location = FileLocation.InternalFile(rootStorage.rootAbsolutePath, relPath)
                    fileLockManager.withFileLock(project.id, relPath, "GitPull:${remoteSnapshot.commitSha}") {
                        if (fileStorage.exists(location)) {
                            val snap = snapshotManager.createAndVerifySnapshot(
                                project = project,
                                location = location,
                                trigger = SnapshotTrigger.BEFORE_GIT_PULL
                            ).getOrElse { cause ->
                                throw IllegalStateException(
                                    "Pull 전 사전 스냅샷 생성에 실패하여 원격 반영을 차단했습니다: $relPath",
                                    cause
                                )
                            }
                            snapshotIds.add(snap.id)
                        }
                        fileStorage.writeTextSafely(location, nextContent).getOrThrow()
                    }
                }

                val now = System.currentTimeMillis()
                val nextGitState = gitState.copy(
                    headCommitSha = remoteSnapshot.commitSha,
                    hasMergeConflicts = false,
                    updatedAtEpochMillis = now
                )
                val history = SyncHistory(
                    id = UUID.randomUUID().toString(),
                    projectId = project.id,
                    operation = "PULL",
                    branch = gitState.currentBranch,
                    beforeCommitSha = gitState.headCommitSha,
                    afterCommitSha = remoteSnapshot.commitSha,
                    preSyncSnapshotId = snapshotIds.firstOrNull(),
                    status = TaskStatus.COMPLETED,
                    details = "원격 변경 반영 완료 (${plannedWrites.size}개 파일)",
                    timestampEpochMillis = now
                )

                auditLogger?.append(
                    AuditRecord(
                        id = UUID.randomUUID().toString(),
                        projectId = project.id,
                        actor = "USER",
                        action = "GIT_PULL",
                        targetSummary = "브랜치 '${gitState.currentBranch}' Pull 완료 (${plannedWrites.size}개 파일)",
                        outcome = "SUCCESS",
                        timestampEpochMillis = now
                    )
                )

                GitSyncOutcome.Success(
                    updatedGitState = nextGitState,
                    history = history,
                    createdSnapshotIds = snapshotIds
                )
            }
        } finally {
            isSyncInProgress.set(false)
        }
    }

    /**
     * 기본 브랜치 보호 정책 및 Diff 검토 완료 여부를 확인한 뒤 원격으로 Push합니다.
     */
    suspend fun pushWithBranchGuard(
        project: Project,
        gitState: GitState,
        accessToken: String,
        commitMessage: String,
        updatedFiles: Map<String, String>,
        isDiffReviewedByUser: Boolean,
        deletedPaths: Set<String> = emptySet(),
        forcePush: Boolean = false
    ): Result<GitSyncOutcome> = withContext(Dispatchers.IO) {
        if (!isSyncInProgress.compareAndSet(false, true)) {
            return@withContext Result.failure(
                IllegalStateException("이미 GitHub 동기화 작업이 진행 중입니다. 중복 실행이 차단되었습니다.")
            )
        }
        try {
            runCatching {
                val owner = gitState.repositoryOwner ?: error("연결된 GitHub 저장소 소유자가 없습니다.")
                val repo = gitState.repositoryName ?: error("연결된 GitHub 저장소 이름이 없습니다.")

                // 추가/수정과 삭제가 동일 경로를 동시에 지정하면 모호하므로 차단합니다.
                val overlappingPaths = updatedFiles.keys intersect deletedPaths
                require(overlappingPaths.isEmpty()) {
                    "동일 파일이 수정과 삭제 대상으로 동시에 지정되었습니다: ${overlappingPaths.sorted().joinToString()}"
                }
                require((updatedFiles.keys + deletedPaths).all { path ->
                    path.isNotBlank() && !path.startsWith("/") &&
                        path.split('/').none { it == ".." || it.isBlank() }
                }) { "유효하지 않은 상대 파일 경로가 포함되어 있습니다." }
                require(updatedFiles.isNotEmpty() || deletedPaths.isNotEmpty()) {
                    "Push할 파일 변경 사항이 없습니다."
                }

                val changedPaths = (updatedFiles.keys + deletedPaths).distinct().sorted()

                // 1. 기본 브랜치 보호 및 Diff 사용자 검토 확인
                val decision = branchGuardPolicy.validatePush(
                    gitState = gitState,
                    targetBranch = gitState.currentBranch,
                    commitMessage = commitMessage,
                    changedFilePaths = changedPaths,
                    isDiffReviewedByUser = isDiffReviewedByUser,
                    forcePush = forcePush
                )
                if (decision is GitBranchGuardPolicy.GuardDecision.Blocked) {
                    throw IllegalStateException("Push 차단됨: ${decision.reason}")
                }

                // 2. 원격 Push 실행 (네트워크 단절 시 로컬 파일 무손상 유지)
                val pushed = remoteClient.pushChanges(
                    request = RemotePushRequest(
                        owner = owner,
                        repo = repo,
                        branch = gitState.currentBranch,
                        expectedParentCommitSha = gitState.headCommitSha,
                        commitMessage = commitMessage.trim(),
                        updatedFiles = updatedFiles,
                        deletedPaths = deletedPaths,
                        forcePush = false
                    ),
                    accessToken = accessToken
                ).getOrElse { cause ->
                    throw IllegalStateException(
                        GitHubRemoteClient.sanitizeSensitiveMessage(
                            "Push 실패(로컬 작업본 보존됨): ${cause.message}",
                            accessToken
                        ),
                        cause
                    )
                }

                val now = System.currentTimeMillis()
                val nextGitState = gitState.copy(
                    headCommitSha = pushed.commitSha,
                    hasUncommittedChanges = false,
                    updatedAtEpochMillis = now
                )
                val history = SyncHistory(
                    id = UUID.randomUUID().toString(),
                    projectId = project.id,
                    operation = "PUSH",
                    branch = gitState.currentBranch,
                    beforeCommitSha = gitState.headCommitSha,
                    afterCommitSha = pushed.commitSha,
                    preSyncSnapshotId = null,
                    status = TaskStatus.COMPLETED,
                    details = "브랜치 '${gitState.currentBranch}' Push 완료 (추가/수정 ${updatedFiles.size}개, 삭제 ${deletedPaths.size}개)",
                    timestampEpochMillis = now
                )

                auditLogger?.append(
                    AuditRecord(
                        id = UUID.randomUUID().toString(),
                        projectId = project.id,
                        actor = "USER",
                        action = "GIT_PUSH",
                        targetSummary = "브랜치 '${gitState.currentBranch}' Push 완료 (${updatedFiles.size}개 파일)",
                        outcome = "SUCCESS",
                        timestampEpochMillis = now
                    )
                )

                GitSyncOutcome.Success(
                    updatedGitState = nextGitState,
                    history = history
                )
            }
        } finally {
            isSyncInProgress.set(false)
        }
    }
}
