package com.akashic.records.data

import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.data.db.FileEntryEntity
import com.akashic.records.data.db.ProjectEntity
import com.akashic.records.data.storage.MutexFileLockManager
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class DataStorageSafetyTest {

    @Test
    fun `파일 잠금 관리자는 동일 파일의 동시 수정을 직렬화한다`() = runTest {
        val lockManager = MutexFileLockManager()
        var sharedCounter = 0

        val jobs = (1..10).map { idx ->
            async {
                lockManager.withFileLock("proj-1", "src/Main.kt", "worker-$idx") {
                    val snapshot = sharedCounter
                    delay(5)
                    sharedCounter = snapshot + 1
                }
            }
        }
        jobs.awaitAll()

        assertEquals(10, sharedCounter)
    }

    @Test
    fun `프로젝트와 파일 메타데이터 엔티티 변환이 저장소 유형을 보존한다`() {
        val safProject = Project(
            id = "p-saf",
            name = "ExternalProject",
            type = ProjectType.ANDROID_NATIVE,
            storageLocation = StorageLocation.SafStorage("content://com.android.externalstorage.documents/tree/primary%3AProj"),
            createdAtEpochMillis = 1000L,
            updatedAtEpochMillis = 2000L,
            lastOpenedAtEpochMillis = 3000L
        )

        val restoredProject = ProjectEntity.fromDomain(safProject).toDomain()
        assertEquals(safProject.id, restoredProject.id)
        assertIs<StorageLocation.SafStorage>(restoredProject.storageLocation)

        val entry = FileEntry(
            id = "f-1",
            projectId = "p-saf",
            relativePath = "app/src/Main.kt",
            name = "Main.kt",
            isDirectory = false,
            sizeBytes = 512L,
            contentHash = "abc",
            version = 2L,
            lastModifiedEpochMillis = 2500L
        )
        val restoredEntry = FileEntryEntity.fromDomain(entry).toDomain()
        assertEquals(entry, restoredEntry)
    }
}
