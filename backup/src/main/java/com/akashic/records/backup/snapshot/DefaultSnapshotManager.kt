package com.akashic.records.backup.snapshot

import com.akashic.records.core.contract.FileStorageContract
import com.akashic.records.core.contract.SnapshotContract
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.Snapshot
import com.akashic.records.core.model.SnapshotTrigger
import com.akashic.records.data.db.SnapshotDao
import com.akashic.records.data.db.SnapshotEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

/**
 * 자동 스냅샷 생성, 무결성 검증 및 보존 정책(기본 최근 30개, 고정 스냅샷 보호) 관리기.
 * 최종 설계 명세서 13.1항 준수.
 */
class DefaultSnapshotManager(
    private val backupRootDir: File,
    private val fileStorage: FileStorageContract,
    private val snapshotDao: SnapshotDao,
    private val maxUnpinnedSnapshotsPerFile: Int = 30
) : SnapshotContract {

    init {
        backupRootDir.mkdirs()
    }

    override suspend fun createAndVerifySnapshot(
        project: Project,
        location: FileLocation,
        trigger: SnapshotTrigger
    ): Result<Snapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val originalContent = fileStorage.readText(location).getOrElse { cause ->
                throw IllegalStateException("스냅샷 대상 원본 파일을 읽을 수 없어 작업을 차단합니다: ${location.relativePath}", cause)
            }

            val expectedHash = sha256Hex(originalContent)
            val snapshotId = UUID.randomUUID().toString()
            val projectSnapshotDir = File(backupRootDir, "snapshots/${project.id}").apply { mkdirs() }
            val snapshotFile = File(projectSnapshotDir, "$snapshotId.snap")
            val tempFile = File(projectSnapshotDir, ".$snapshotId.snap.tmp")

            try {
                tempFile.writeText(originalContent, StandardCharsets.UTF_8)
                val tempHash = sha256Hex(tempFile.readText(StandardCharsets.UTF_8))
                check(tempHash == expectedHash) { "임시 스냅샷 파일 무결성 해시 검증에 실패했습니다." }

                if (!tempFile.renameTo(snapshotFile)) {
                    snapshotFile.writeText(originalContent, StandardCharsets.UTF_8)
                    tempFile.delete()
                }

                // 최종 스냅샷 파일 재읽기 무결성 검증 (명세서 13.1항)
                check(snapshotFile.exists()) { "스냅샷 파일이 생성되지 않았습니다." }
                val persistedHash = sha256Hex(snapshotFile.readText(StandardCharsets.UTF_8))
                check(persistedHash == expectedHash) { "저장된 스냅샷 무결성 검증 실패로 저장/삭제를 차단합니다." }

                val snapshot = Snapshot(
                    id = snapshotId,
                    projectId = project.id,
                    targetRelativePath = location.relativePath,
                    trigger = trigger,
                    snapshotStoragePath = snapshotFile.absolutePath,
                    contentHash = persistedHash,
                    sizeBytes = snapshotFile.length(),
                    isPinned = false,
                    isIntegrityVerified = true,
                    createdAtEpochMillis = System.currentTimeMillis()
                )

                snapshotDao.insert(SnapshotEntity.fromDomain(snapshot))
                pruneOldUnpinnedSnapshots(project.id, location.relativePath)

                snapshot
            } finally {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }

    private suspend fun pruneOldUnpinnedSnapshots(projectId: String, relativePath: String) {
        val allForFile = snapshotDao.getSnapshotsForFile(projectId, relativePath)
        val unpinned = allForFile.filter { !it.isPinned }
        if (unpinned.size <= maxUnpinnedSnapshotsPerFile) return

        val toDelete = unpinned.drop(maxUnpinnedSnapshotsPerFile)
        for (old in toDelete) {
            val file = File(old.snapshotStoragePath)
            if (file.exists()) {
                file.delete()
            }
            snapshotDao.deleteUnpinnedById(old.id)
        }
    }

    companion object {
        fun sha256Hex(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest(text.toByteArray(StandardCharsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
