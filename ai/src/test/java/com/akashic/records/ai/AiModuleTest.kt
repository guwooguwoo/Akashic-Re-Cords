package com.akashic.records.ai

import com.akashic.records.ai.privacy.AiContextPrivacyFilter
import com.akashic.records.ai.proposal.AiChangeProposalOrchestrator
import com.akashic.records.ai.proposal.ProposedFileEdit
import com.akashic.records.ai.provider.AiCompletionResponse
import com.akashic.records.ai.provider.AiPromptContextFile
import com.akashic.records.core.contract.FileStorageContract
import com.akashic.records.core.contract.SnapshotContract
import com.akashic.records.core.model.ApprovalStatus
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.Snapshot
import com.akashic.records.core.model.SnapshotTrigger
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.data.storage.MutexFileLockManager
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiModuleTest {

    @Test
    fun `개인정보 필터는 민감 파일을 제외하고 본문 비밀 토큰을 마스킹한다`() {
        val filter = AiContextPrivacyFilter()
        val files = listOf(
            AiPromptContextFile(
                relativePath = ".env",
                content = "SECRET=1234",
                fileVersion = 1L
            ),
            AiPromptContextFile(
                relativePath = "src/Config.kt",
                content = """
                    const val GEMINI_KEY = "AIzaSyDummySecretKeyValue1234567890"
                    const val GH_TOKEN = "ghp_1234567890abcdefghijklmnop"
                """.trimIndent(),
                fileVersion = 1L
            )
        )

        val result = filter.prepareSafeContext(files)
        assertTrue(result.hasSensitiveWarning)
        assertEquals(listOf(".env"), result.excludedSensitiveFiles)
        assertEquals(2, result.maskedSecretCount)
        assertEquals(1, result.sanitizedFiles.size)
        assertFalse(result.sanitizedFiles.first().content.contains("AIzaSyDummySecretKeyValue1234567890"))
        assertTrue(result.sanitizedFiles.first().content.contains("***[REDACTED_SECRET]***"))
    }

    @Test
    fun `불완전한 AI 응답과 승인 후 파일 변경 시 패치 적용을 차단한다`() = runTest {
        val tempRoot = Files.createTempDirectory("akashic_ai_test").toFile()
        try {
            val projDir = File(tempRoot, "AiProj").apply { mkdirs() }
            val targetFile = File(projDir, "Main.kt").apply { writeText("val v = 1") }

            val project = Project(
                id = "p-ai",
                name = "AiProj",
                type = ProjectType.GENERAL_SOURCE,
                storageLocation = StorageLocation.InternalStorage(projDir.absolutePath),
                createdAtEpochMillis = 1000L,
                updatedAtEpochMillis = 1000L,
                lastOpenedAtEpochMillis = 1000L
            )

            var snapshotCount = 0
            val snapshotContract = object : SnapshotContract {
                override suspend fun createAndVerifySnapshot(
                    project: Project,
                    location: FileLocation,
                    trigger: SnapshotTrigger
                ): Result<Snapshot> {
                    snapshotCount++
                    return Result.success(
                        Snapshot(
                            id = "snap-$snapshotCount",
                            projectId = project.id,
                            targetRelativePath = location.relativePath,
                            trigger = trigger,
                            snapshotStoragePath = "/tmp/snap",
                            contentHash = "hash",
                            sizeBytes = 10L,
                            isIntegrityVerified = true,
                            createdAtEpochMillis = 1000L
                        )
                    )
                }
            }

            val orchestrator = AiChangeProposalOrchestrator(
                fileLockManager = MutexFileLockManager(),
                snapshotManager = snapshotContract,
                fileStorage = JvmTestFileStorage()
            )

            // 1. 절단된 AI 응답 차단 검증
            val tripleBacktick = "\u0060\u0060\u0060"
            val truncatedResp = AiCompletionResponse(
                rawText = "${tripleBacktick}kotlin\nfun incomplete() {",
                promptTokens = 10,
                completionTokens = 20,
                finishReason = "MAX_TOKENS"
            )
            assertTrue(orchestrator.validateCompleteResponse(truncatedResp).isFailure)

            // 2. 정상 응답 기반 변경 제안 생성 (아직 파일 미수정)
            val edits = listOf(
                ProposedFileEdit(
                    targetRelativePath = "Main.kt",
                    operationType = "MODIFY",
                    unifiedDiff = "@@ -1,1 +1,1 @@\n-val v = 1\n+val v = 2",
                    proposedFullContent = "val v = 2",
                    expectedBaseFileVersion = 1L
                )
            )
            val proposal = orchestrator.createPendingProposal(
                projectId = project.id,
                sourceRequestId = "req-1",
                summary = "버전 상수 업데이트",
                edits = edits,
                baseCommitSha = "sha-1"
            ).getOrThrow()
            assertEquals(ApprovalStatus.PENDING, proposal.status)
            assertEquals("val v = 1", targetFile.readText())

            // 3. 승인 후 파일 버전이 2로 바뀌면 적용 차단 검증
            val approval = orchestrator.approveProposal(proposal)
            val blockedByStaleVersion = orchestrator.applyApprovedProposal(
                project = project,
                proposal = proposal,
                approval = approval,
                approvedEdits = edits,
                currentCommitSha = "sha-1",
                currentFileVersions = mapOf("Main.kt" to 2L)
            )
            assertTrue(blockedByStaleVersion.isFailure)
            assertEquals("val v = 1", targetFile.readText())

            // 4. 파일 버전이 일치할 때는 사전 스냅샷 생성 후 정상 반영
            val applied = orchestrator.applyApprovedProposal(
                project = project,
                proposal = proposal,
                approval = approval,
                approvedEdits = edits,
                currentCommitSha = "sha-1",
                currentFileVersions = mapOf("Main.kt" to 1L)
            )
            assertTrue(applied.isSuccess)
            assertEquals(1, snapshotCount)
            assertEquals("val v = 2", targetFile.readText())
        } finally {
            tempRoot.deleteRecursively()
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
