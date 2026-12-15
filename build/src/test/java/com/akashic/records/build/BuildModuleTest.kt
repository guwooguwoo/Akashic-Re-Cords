package com.akashic.records.build

import com.akashic.records.build.actions.FakeGitHubActionsBuildClient
import com.akashic.records.build.actions.GitHubActionsBuildClient
import com.akashic.records.build.actions.RemoteArtifactInfo
import com.akashic.records.build.actions.WorkflowDispatchRequest
import com.akashic.records.build.orchestrator.RemoteBuildOrchestrator
import com.akashic.records.build.workflow.WorkflowTemplateGenerator
import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.BuildStatus
import com.akashic.records.core.model.DiagnosticSource
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BuildModuleTest {

    @Test
    fun `워크플로 템플릿 생성기는 서명 빌드에 Secrets 참조와 if always 임시 키스토어 삭제를 포함한다`() {
        val generator = WorkflowTemplateGenerator()
        val aabYaml = generator.generateAndroidWorkflowYaml(ArtifactType.RELEASE_AAB)

        assertTrue(aabYaml.contains("bundleRelease"))
        assertTrue(aabYaml.contains("secrets.ANDROID_KEYSTORE_BASE64"))
        assertTrue(aabYaml.contains("if: always()"))
        assertTrue(aabYaml.contains("rm -f \"\$RUNNER_TEMP/release-signing.jks\""))
    }

    @Test
    fun `원격 빌드 요청과 완료를 구분하고 AAB 서명 검증 및 Debug APK 5개 보관 정책을 적용한다`() = runTest {
        val tempRoot = Files.createTempDirectory("akashic_build_test").toFile()
        try {
            val client = FakeGitHubActionsBuildClient()
            val orchestrator = RemoteBuildOrchestrator(actionsClient = client)
            val secretToken = "ghp_secret_build_token_9876543210"

            // 1. 빌드 요청 직후는 QUEUED 상태이며 SUCCESS가 아님
            val requested = orchestrator.requestRemoteBuild(
                projectId = "proj-build",
                request = WorkflowDispatchRequest(
                    owner = "akashic-dev",
                    repo = "mobile-ide",
                    workflowFileName = "release-aab.yml",
                    branch = "main",
                    requestedArtifactType = ArtifactType.RELEASE_AAB
                ),
                accessToken = secretToken
            ).getOrThrow()

            assertEquals(BuildStatus.QUEUED, requested.status)
            assertNotNull(requested.remoteRunId)

            // 2. 원격 빌드 성공 및 RELEASE_AAB 산출물 검증
            val runId = requested.remoteRunId!!
            val fakeAabBytes = "PK\u0003\u0004FAKE_SIGNED_AAB_CONTENT".toByteArray()
            client.configureRunOutcome(
                runId = runId,
                status = BuildStatus.SUCCESS,
                step = "Upload Release Artifact",
                logText = "BUILD SUCCESSFUL in 42s (token: $secretToken)",
                artifacts = listOf(
                    RemoteArtifactInfo(
                        artifactId = 501L,
                        name = "app-release-aab",
                        inferredType = ArtifactType.RELEASE_AAB,
                        sizeInBytes = fakeAabBytes.size.toLong()
                    ) to fakeAabBytes
                )
            )

            val syncResult = orchestrator.syncBuildExecution(
                owner = "akashic-dev",
                repo = "mobile-ide",
                currentRecord = requested,
                accessToken = secretToken,
                artifactStorageDir = tempRoot,
                isReleaseSigningConfigured = true
            ).getOrThrow()

            assertEquals(BuildStatus.SUCCESS, syncResult.buildRecord.status)
            assertEquals(1, syncResult.verifiedArtifacts.size)
            val aabArtifact = syncResult.verifiedArtifacts.first()
            assertEquals(ArtifactType.RELEASE_AAB, aabArtifact.type)
            assertTrue(aabArtifact.isSigned)
            assertFalse(aabArtifact.isDirectlyInstallableOnAndroid)
            assertEquals(64, aabArtifact.sha256Hash.length)

            // 로그 파일에 토큰 원문이 마스킹되었는지 확인
            val savedLog = File(syncResult.buildRecord.logStoragePath!!).readText()
            val expectedMaskedToken = GitHubActionsBuildClient.sanitizeSensitiveOutput(
                secretToken,
                listOf(secretToken)
            )
            assertFalse(savedLog.contains(secretToken))
            assertTrue(savedLog.contains(expectedMaskedToken))

            // 3. Debug APK 6개 + Release AAB 1개 보관 정책 검증 (Debug는 최근 5개만 유지, AAB는 보존)
            val debugList = (1..6).map { idx ->
                val f = File(tempRoot, "debug-$idx.apk").apply { writeText("apk-$idx") }
                aabArtifact.copy(
                    id = "dbg-$idx",
                    type = ArtifactType.DEBUG_APK,
                    fileStoragePath = f.absolutePath,
                    isPinned = false,
                    createdAtEpochMillis = idx * 1000L
                )
            }
            val pruned = orchestrator.applyRetentionPolicy(debugList + aabArtifact)
            assertEquals(1, pruned.size)
            assertEquals("dbg-1", pruned.first().id)
            assertTrue(File(aabArtifact.fileStoragePath).exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `원격 빌드 실패 시 로그에서 BUILD_RUNTIME 진단을 추출한다`() = runTest {
        val tempRoot = Files.createTempDirectory("akashic_build_fail_test").toFile()
        try {
            val client = FakeGitHubActionsBuildClient()
            val orchestrator = RemoteBuildOrchestrator(actionsClient = client)
            val token = "ghp_fail_token_1234567890"

            val requested = orchestrator.requestRemoteBuild(
                projectId = "proj-fail",
                request = WorkflowDispatchRequest(
                    owner = "akashic-dev",
                    repo = "mobile-ide",
                    workflowFileName = "android-build.yml",
                    branch = "feature/test",
                    requestedArtifactType = ArtifactType.DEBUG_APK
                ),
                accessToken = token
            ).getOrThrow()

            client.configureRunOutcome(
                runId = requested.remoteRunId!!,
                status = BuildStatus.FAILED,
                step = "Compile Kotlin",
                logText = """
                    > Task :app:compileDebugKotlin FAILED
                    e: file:///workspace/app/src/main/java/App.kt:42:13: Unresolved reference: missingSymbol
                """.trimIndent()
            )

            val failedSync = orchestrator.syncBuildExecution(
                owner = "akashic-dev",
                repo = "mobile-ide",
                currentRecord = requested,
                accessToken = token,
                artifactStorageDir = tempRoot,
                projectRootMarker = "/workspace"
            ).getOrThrow()

            assertEquals(BuildStatus.FAILED, failedSync.buildRecord.status)
            assertEquals(1, failedSync.buildDiagnostics.size)
            assertEquals(DiagnosticSource.BUILD_RUNTIME, failedSync.buildDiagnostics.first().source)
            assertEquals("app/src/main/java/App.kt", failedSync.buildDiagnostics.first().fileRelativePath)
            assertEquals(42, failedSync.buildDiagnostics.first().line)
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
