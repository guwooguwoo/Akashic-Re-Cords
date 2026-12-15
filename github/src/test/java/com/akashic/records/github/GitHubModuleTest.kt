package com.akashic.records.github

import com.akashic.records.core.contract.FileStorageContract
import com.akashic.records.core.contract.SnapshotContract
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.GitState
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.Snapshot
import com.akashic.records.core.model.SnapshotTrigger
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.data.storage.MutexFileLockManager
import com.akashic.records.github.client.FakeGitHubRemoteClient
import com.akashic.records.github.client.GitHubRemoteClient
import com.akashic.records.github.client.RemoteCommitSnapshot
import com.akashic.records.github.sync.ConflictResolutionStrategy
import com.akashic.records.github.sync.GitSyncOrchestrator
import com.akashic.records.github.sync.GitSyncOutcome
import com.akashic.records.github.sync.UserConflictResolution
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GitHubModuleTest {

    @Test
    fun `보호된 기본 브랜치 직접 Push와 Force Push를 차단하고 작업 브랜치 Push만 허용한다`() = runTest {
        val tempRoot = Files.createTempDirectory("akashic_git_branch_test").toFile()
        try {
            val remote = FakeGitHubRemoteClient()
            val orchestrator = GitSyncOrchestrator(
                remoteClient = remote,
                fileLockManager = MutexFileLockManager(),
                snapshotManager = NoOpTestSnapshotManager(),
                fileStorage = JvmTestFileStorage()
            )

            val project = Project(
                id = "p-git",
                name = "GitProj",
                type = ProjectType.WEB,
                storageLocation = StorageLocation.InternalStorage(tempRoot.absolutePath),
                createdAtEpochMillis = 1000L,
                updatedAtEpochMillis = 1000L,
                lastOpenedAtEpochMillis = 1000L
            )

            val mainState = GitState(
                id = "gs-1",
                projectId = project.id,
                repositoryOwner = "akashic-dev",
                repositoryName = "sample-repo",
                defaultBranch = "main",
                currentBranch = "main",
                headCommitSha = "initial-sha",
                isDefaultBranchProtected = true,
                updatedAtEpochMillis = 1000L
            )

            // 1. main 브랜치 직접 Push 차단
            val blockedMain = orchestrator.pushWithBranchGuard(
                project = project,
                gitState = mainState,
                accessToken = "ghp_secret_token_1234567890",
                commitMessage = "Update index.html",
                updatedFiles = mapOf("index.html" to "<h1>Hello</h1>"),
                isDiffReviewedByUser = true
            )
            assertTrue(blockedMain.isFailure)

            // 2. 작업 브랜치 전환 후 Diff 미검토 Push 차단
            val featureState = mainState.copy(currentBranch = "feature/update-home")
            val blockedUnreviewed = orchestrator.pushWithBranchGuard(
                project = project,
                gitState = featureState,
                accessToken = "ghp_secret_token_1234567890",
                commitMessage = "Update index.html",
                updatedFiles = mapOf("index.html" to "<h1>Hello</h1>"),
                isDiffReviewedByUser = false
            )
            assertTrue(blockedUnreviewed.isFailure)

            // 3. 작업 브랜치 + Diff 검토 완료 시 정상 Push 성공
            val allowedPush = orchestrator.pushWithBranchGuard(
                project = project,
                gitState = featureState,
                accessToken = "ghp_secret_token_1234567890",
                commitMessage = "Update index.html",
                updatedFiles = mapOf("index.html" to "<h1>Hello</h1>"),
                isDiffReviewedByUser = true
            )
            assertTrue(allowedPush.isSuccess)
            val successOutcome = allowedPush.getOrThrow() as GitSyncOutcome.Success
            assertFalse(successOutcome.updatedGitState.headCommitSha.isNullOrBlank())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `Pull 시 3-Way 충돌을 감지해 덮어쓰기를 차단하고 사용자 해결 후 사전 스냅샷을 생성한다`() = runTest {
        val tempRoot = Files.createTempDirectory("akashic_git_pull_test").toFile()
        try {
            val localFile = File(tempRoot, "app.js").apply { writeText("console.log('local');") }
            val remote = FakeGitHubRemoteClient().apply {
                seedBranch(
                    owner = "akashic-dev",
                    repo = "sample-repo",
                    snapshot = RemoteCommitSnapshot(
                        commitSha = "remote-sha-2",
                        branch = "feature/sync",
                        message = "Remote change",
                        files = mapOf("app.js" to "console.log('remote');")
                    )
                )
            }

            val snapshotManager = NoOpTestSnapshotManager()
            val orchestrator = GitSyncOrchestrator(
                remoteClient = remote,
                fileLockManager = MutexFileLockManager(),
                snapshotManager = snapshotManager,
                fileStorage = JvmTestFileStorage()
            )

            val project = Project(
                id = "p-pull",
                name = "PullProj",
                type = ProjectType.WEB,
                storageLocation = StorageLocation.InternalStorage(tempRoot.absolutePath),
                createdAtEpochMillis = 1000L,
                updatedAtEpochMillis = 1000L,
                lastOpenedAtEpochMillis = 1000L
            )
            val gitState = GitState(
                id = "gs-2",
                projectId = project.id,
                repositoryOwner = "akashic-dev",
                repositoryName = "sample-repo",
                defaultBranch = "main",
                currentBranch = "feature/sync",
                headCommitSha = "base-sha-1",
                updatedAtEpochMillis = 1000L
            )

            val baseFiles = mapOf("app.js" to "console.log('base');")
            val localFiles = mapOf("app.js" to "console.log('local');")

            // 1. 무승인 Pull 시 충돌 감지 및 로컬 파일 무손상 유지
            val firstPull = orchestrator.pullWithConflictProtection(
                project = project,
                gitState = gitState,
                accessToken = "ghp_secret_token_1234567890",
                baseFilesAtLastSync = baseFiles,
                localCurrentFiles = localFiles
            ).getOrThrow()

            assertTrue(firstPull is GitSyncOutcome.ConflictDetected)
            assertEquals("console.log('local');", localFile.readText())
            assertEquals(0, snapshotManager.createdCount)

            // 2. 사용자 수동 병합 해결 제출 후 재실행 -> 사전 스냅샷 생성 후 반영
            val resolutions = mapOf(
                "app.js" to UserConflictResolution(
                    relativePath = "app.js",
                    strategy = ConflictResolutionStrategy.MANUAL_MERGED,
                    manualMergedContent = "console.log('local + remote');"
                )
            )
            val resolvedPull = orchestrator.pullWithConflictProtection(
                project = project,
                gitState = gitState,
                accessToken = "ghp_secret_token_1234567890",
                baseFilesAtLastSync = baseFiles,
                localCurrentFiles = localFiles,
                userResolutions = resolutions
            ).getOrThrow()

            assertTrue(resolvedPull is GitSyncOutcome.Success)
            assertEquals(1, snapshotManager.createdCount)
            assertEquals("console.log('local + remote');", localFile.readText())

            // 3. 토큰 마스킹 검증
            val leaked = "Authorization failed for ghp_secret_token_1234567890"
            val masked = GitHubRemoteClient.sanitizeSensitiveMessage(leaked, "ghp_secret_token_1234567890")
            assertFalse(masked.contains("ghp_secret_token_1234567890"))
            assertTrue(masked.contains("***[REDACTED_TOKEN]***"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    private class NoOpTestSnapshotManager : SnapshotContract {
        var createdCount = 0
        override suspend fun createAndVerifySnapshot(
            project: Project,
            location: FileLocation,
            trigger: SnapshotTrigger
        ): Result<Snapshot> {
            createdCount++
            return Result.success(
                Snapshot(
                    id = "snap-$createdCount",
                    projectId = project.id,
                    targetRelativePath = location.relativePath,
                    trigger = trigger,
                    snapshotStoragePath = "/tmp/snap-$createdCount",
                    contentHash = "hash",
                    sizeBytes = 20L,
                    isIntegrityVerified = true,
                    createdAtEpochMillis = 1000L
                )
            )
        }
    }

    private class JvmTestFileStorage : FileStorageContract {
        override suspend fun readText(location: FileLocation): Result<String> = runCatching {
            val internal = location as FileLocation.InternalFile
            File(internal.projectRootPath, internal.relativePath).readText(StandardCharsets.UTF_8)
        }

        override suspend fun writeTextSafely(location: FileLocation, content: String): Result<Unit> = runCatching {
            val internal = location as FileLocation.InternalFile
            val f = File(internal.projectRootPath, internal.relativePath)
            f.parentFile?.mkdirs()
            f.writeText(content, StandardCharsets.UTF_8)
        }

        override suspend fun exists(location: FileLocation): Boolean {
            val internal = location as FileLocation.InternalFile
            return File(internal.projectRootPath, internal.relativePath).exists()
        }
    }
}
