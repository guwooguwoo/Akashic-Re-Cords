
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
 * GitHub Pull/Push 동기화 오케스트레이터.
 *
 * 주요 안전 정책:
 * 1. 중복 동기화 실행 차단
 * 2. Pull 전 사전 스냅샷 생성
 * 3. 3-Way 충돌 감지
 * 4. 사용자 Diff 검토 여부 확인
 * 5. 기본 브랜치 보호 정책 적용
 * 6. 삭제 파일 경로 전달
 * 7. 원격 HEAD 변경 시 Push 차단
 * 8. 강제 Push 금지
 */
class GitSyncOrchestrator(
    private val remoteClient: GitHubRemoteClient,
    private val branchGuardPolicy: GitBranchGuardPolicy =
        GitBranchGuardPolicy(),
    private val fileLockManager: FileLockManager,
    private val snapshotManager: SnapshotContract,
    private val fileStorage: FileStorageContract,
    private val auditLogger: AuditLogger? = null
) {

    private val isSyncInProgress = AtomicBoolean(false)

    /**
     * 원격 변경 사항을 로컬 프로젝트에 Pull한다.
     *
     * 로컬과 원격이 동시에 수정된 파일이 있으면
     * 자동 덮어쓰기를 하지 않고 ConflictDetected를 반환한다.
     *
     * 로컬 파일 변경 전 반드시 사전 스냅샷을 생성한다.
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
                IllegalStateException(
                    "이미 GitHub 동기화 작업이 진행 중입니다. " +
                        "중복 실행이 차단되었습니다."
                )
            )
        }

        try {
            runCatching {
                val rootStorage =
                    project.storageLocation as? StorageLocation.InternalStorage
                        ?: error(
                            "현재 GitHub 동기화는 내부 저장소 프로젝트에서 지원됩니다."
                        )

                val owner = gitState.repositoryOwner
                    ?: error("연결된 GitHub 저장소 소유자가 없습니다.")

                val repo = gitState.repositoryName
                    ?: error("연결된 GitHub 저장소 이름이 없습니다.")

                // 1. 원격 최신 스냅샷 조회
                val remoteSnapshot =
                    remoteClient.fetchBranchSnapshot(
                        owner = owner,
                        repo = repo,
                        branch = gitState.currentBranch,
                        accessToken = accessToken
                    ).getOrElse { cause ->
                        throw IllegalStateException(
                            GitHubRemoteClient.sanitizeSensitiveMessage(
                                "원격 변경 조회 실패(로컬 작업본 보존됨): " +
                                    cause.message,
                                accessToken
                            ),
                            cause
                        )
                    }

                // 2. 3-Way 충돌 감지 및 병합 대상 계산
                val allPaths = (
                    baseFilesAtLastSync.keys +
                        localCurrentFiles.keys +
                        remoteSnapshot.files.keys
                    ).sorted()

                val detectedConflicts =
                    mutableListOf<MergeConflictItem>()

                val plannedWrites =
                    LinkedHashMap<String, String>()

                for (path in allPaths) {
                    val base = baseFilesAtLastSync[path]
                    val local = localCurrentFiles[path]
                    val remote = remoteSnapshot.files[path]

                    if (local == remote) continue

                    val localChanged = local != base
                    val remoteChanged = remote != base

                    when {
                        !localChanged && remoteChanged -> {
                            if (remote != null) {
                                plannedWrites[path] = remote
                            }
                        }

                        localChanged && !remoteChanged -> {
                            // 로컬만 변경됨: 로컬 유지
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
                                        // 로컬 파일을 유지한다.
                                    }

                                    ConflictResolutionStrategy.USE_REMOTE -> {
                                        if (remote != null) {
                                            plannedWrites[path] = remote
                                        }
                                    }

                                    ConflictResolutionStrategy.MANUAL_MERGED -> {
                                        val merged =
                                            resolution.manualMergedContent
                                                ?: error(
                                                    "수동 병합 본문이 비어 있습니다: $path"
                                                )

                                        plannedWrites[path] = merged
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. 미해결 충돌이 있으면 로컬 파일을 변경하지 않는다.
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
                        details =
                            "병합 충돌 ${detectedConflicts.size}건 감지 — 사용자 선택 대기",
                        timestampEpochMillis = System.currentTimeMillis()
                    )

                    return@runCatching GitSyncOutcome.ConflictDetected(
                        conflicts = detectedConflicts,
                        remoteCommitSha = remoteSnapshot.commitSha,
                        history = conflictHistory
                    )
                }

                // 4. 로컬 반영 전 사전 스냅샷 및 안전 쓰기
                val snapshotIds = mutableListOf<String>()

                for ((relPath, nextContent) in plannedWrites) {
                    val location = FileLocation.InternalFile(
                        rootStorage.rootAbsolutePath,
                        relPath
                    )

                    fileLockManager.withFileLock(
                        project.id,
                        relPath,
                        "GitPull:${remoteSnapshot.commitSha}"
                    ) {
                        if (fileStorage.exists(location)) {
                            val snapshot =
                                snapshotManager.createAndVerifySnapshot(
                                    project = project,
                                    location = location,
                                    trigger = SnapshotTrigger.BEFORE_GIT_PULL
                                ).getOrElse { cause ->
                                    throw IllegalStateException(
                                        "Pull 전 사전 스냅샷 생성에 실패하여 " +
                                            "원격 반영을 차단했습니다: $relPath",
                                        cause
                                    )
                                }

                            snapshotIds.add(snapshot.id)
                        }

                        fileStorage.writeTextSafely(
                            location,
                            nextContent
                        ).getOrThrow()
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
                    details =
                        "원격 변경 반영 완료 (${plannedWrites.size}개 파일)",
                    timestampEpochMillis = now
                )

                auditLogger?.append(
                    AuditRecord(
                        id = UUID.randomUUID().toString(),
                        projectId = project.id,
                        actor = "USER",
                        action = "GIT_PULL",
                        targetSummary =
                            "브랜치 '${gitState.currentBranch}' Pull 완료 " +
                                "(${plannedWrites.size}개 파일)",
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
     * Diff 검토 및 브랜치 보호 정책을 통과한 경우에만 Push한다.
     *
     * deletedPaths:
     * 원격 저장소에서 삭제할 파일의 상대 경로.
     *
     * 기존 호출부와의 호환성을 위해 기본값은 빈 Set이다.
     */
    suspend fun pushWithBranchGuard(
        project: Project,
        gitState: GitState,
        accessToken: String,
        commitMessage: String,
        updatedFiles: Map<String, String>,
        isDiffReviewedByUser: Boolean,
        forcePush: Boolean = false,
        deletedPaths: Set<String> = emptySet()
    ): Result<GitSyncOutcome> = withContext(Dispatchers.IO) {

        if (!isSyncInProgress.compareAndSet(false, true)) {
            return@withContext Result.failure(
                IllegalStateException(
                    "이미 GitHub 동기화 작업이 진행 중입니다. " +
                        "중복 실행이 차단되었습니다."
                )
            )
        }

        try {
            runCatching {
                val owner = gitState.repositoryOwner
                    ?: error("연결된 GitHub 저장소 소유자가 없습니다.")

                val repo = gitState.repositoryName
                    ?: error("연결된 GitHub 저장소 이름이 없습니다.")

                require(accessToken.isNotBlank()) {
                    "GitHub 인증 토큰이 등록되지 않았습니다."
                }

                require(commitMessage.isNotBlank()) {
                    "커밋 메시지를 입력해야 합니다."
                }

                require(
                    updatedFiles.isNotEmpty() || deletedPaths.isNotEmpty()
                ) {
                    "Push할 변경 사항이 없습니다."
                }

                // 1. 수정 경로와 삭제 경로의 중복 확인
                val overlappingPaths =
                    updatedFiles.keys.intersect(deletedPaths)

                require(overlappingPaths.isEmpty()) {
                    "동일한 파일을 수정과 삭제 대상으로 동시에 지정할 수 없습니다: " +
                        overlappingPaths.joinToString()
                }

                // 2. 변경 대상 경로 전체 구성
                val changedPaths =
                    (updatedFiles.keys + deletedPaths).distinct().sorted()

                // 3. 기본 브랜치 보호 및 사용자 Diff 검토 확인
                val decision = branchGuardPolicy.validatePush(
                    gitState = gitState,
                    targetBranch = gitState.currentBranch,
                    commitMessage = commitMessage,
                    changedFilePaths = changedPaths,
                    isDiffReviewedByUser = isDiffReviewedByUser,
                    forcePush = forcePush
                )

                if (decision is GitBranchGuardPolicy.GuardDecision.Blocked) {
                    throw IllegalStateException(
                        "Push 차단됨: ${decision.reason}"
                    )
                }

                // 4. GitHub 원격 Push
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

                // 5. 성공한 경우에만 Git 상태 갱신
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
                    details = buildString {
                        append(
                            "브랜치 '${gitState.currentBranch}' Push 완료"
                        )
                        append(" (수정 ${updatedFiles.size}개")
                        append(", 삭제 ${deletedPaths.size}개)")
                    },
                    timestampEpochMillis = now
                )

                auditLogger?.append(
                    AuditRecord(
                        id = UUID.randomUUID().toString(),
                        projectId = project.id,
                        actor = "USER",
                        action = "GIT_PUSH",
                        targetSummary = buildString {
                            append(
                                "브랜치 '${gitState.currentBranch}' Push 완료"
                            )
                            append(" (수정 ${updatedFiles.size}개")
                            append(", 삭제 ${deletedPaths.size}개)")
                        },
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
