package com.akashic.records.core

import com.akashic.records.core.contract.ApprovalPolicyEngine
import com.akashic.records.core.model.Approval
import com.akashic.records.core.model.ApprovalStatus
import com.akashic.records.core.model.Artifact
import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.ChangeProposal
import com.akashic.records.core.model.EditorGroup
import com.akashic.records.core.model.EditorSession
import com.akashic.records.core.model.FileChangeDiff
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.StorageLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CoreSafetyPolicyTest {

    @Test
    fun `내부 저장소와 SAF URI 경로 혼용을 차단한다`() {
        assertFailsWith<IllegalArgumentException> {
            StorageLocation.InternalStorage("content://com.android.externalstorage.documents/tree/primary")
        }
        assertFailsWith<IllegalArgumentException> {
            StorageLocation.SafStorage("/data/user/0/com.akashic.records/files/project")
        }
        assertFailsWith<IllegalArgumentException> {
            FileLocation.InternalFile("/valid/root", "../escape.kt")
        }
    }

    @Test
    fun `편집 세션은 최대 2개의 편집 그룹만 허용한다`() {
        val g1 = EditorGroup(id = "g1", sessionId = "s1", orderIndex = 0)
        val g2 = EditorGroup(id = "g2", sessionId = "s1", orderIndex = 1)
        val g3 = EditorGroup(id = "g3", sessionId = "s1", orderIndex = 2)

        val validSession = EditorSession(
            id = "s1",
            projectId = "p1",
            groups = listOf(g1, g2),
            updatedAtEpochMillis = 1000L
        )
        assertEquals(2, validSession.groups.size)

        assertFailsWith<IllegalArgumentException> {
            EditorSession(
                id = "s1",
                projectId = "p1",
                groups = listOf(g1, g2, g3),
                updatedAtEpochMillis = 1000L
            )
        }
    }

    @Test
    fun `승인 이후 파일 버전이나 패치 해시가 변경되면 승인이 무효화된다`() {
        val engine = ApprovalPolicyEngine()
        val proposal = ChangeProposal(
            id = "prop-1",
            projectId = "proj-1",
            sourceRequestId = "req-1",
            summary = "MainActivity 수정",
            impactScope = listOf("app/MainActivity.kt"),
            fileDiffs = listOf(
                FileChangeDiff(
                    targetRelativePath = "app/MainActivity.kt",
                    operationType = "MODIFY",
                    unifiedDiff = "@@ -1,1 +1,1 @@",
                    expectedBaseFileVersion = 3L,
                    expectedBaseContentHash = "hash-v3"
                )
            ),
            status = ApprovalStatus.APPROVED,
            baseCommitSha = "abc1234",
            createdAtEpochMillis = 1000L
        )
        val approval = Approval(
            id = "app-1",
            proposalId = "prop-1",
            projectId = "proj-1",
            status = ApprovalStatus.APPROVED,
            approvedPatchHash = "patch-sha256",
            approvedAtEpochMillis = 2000L
        )

        val valid = engine.validateForExecution(
            proposal = proposal,
            approval = approval,
            currentPatchHash = "patch-sha256",
            currentCommitSha = "abc1234",
            currentFileVersions = mapOf("app/MainActivity.kt" to 3L)
        )
        assertIs<ApprovalPolicyEngine.ValidationResult.Valid>(valid)

        val invalidatedByFileChange = engine.validateForExecution(
            proposal = proposal,
            approval = approval,
            currentPatchHash = "patch-sha256",
            currentCommitSha = "abc1234",
            currentFileVersions = mapOf("app/MainActivity.kt" to 4L)
        )
        assertIs<ApprovalPolicyEngine.ValidationResult.Invalidated>(invalidatedByFileChange)
    }

    @Test
    fun `AAB 결과물은 Android 직접 설치 가능 APK와 구분된다`() {
        val apk = Artifact(
            id = "art-1",
            buildRecordId = "b-1",
            projectId = "p-1",
            type = ArtifactType.DEBUG_APK,
            versionName = "0.1.0",
            versionCode = 1,
            branch = "main",
            packageName = "com.akashic.records",
            fileStoragePath = "/artifacts/app-debug.apk",
            sizeBytes = 1024L,
            sha256Hash = "sha",
            isSigned = true,
            createdAtEpochMillis = 1000L
        )
        val aab = apk.copy(id = "art-2", type = ArtifactType.RELEASE_AAB, fileStoragePath = "/artifacts/app-release.aab")

        assertTrue(apk.isDirectlyInstallableOnAndroid)
        assertFalse(aab.isDirectlyInstallableOnAndroid)
    }
}
