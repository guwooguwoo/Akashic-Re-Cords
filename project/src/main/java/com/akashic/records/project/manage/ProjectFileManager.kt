package com.akashic.records.project.manage

import com.akashic.records.core.contract.AuditLogger
import com.akashic.records.core.contract.FileLockManager
import com.akashic.records.core.contract.FileStorageContract
import com.akashic.records.core.contract.SnapshotContract
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.SnapshotTrigger
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.data.db.FileEntryDao
import com.akashic.records.data.db.FileEntryEntity
import com.akashic.records.data.db.ProjectDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

enum class FileSortOrder {
    NAME_ASC,
    TYPE_ASC,
    MODIFIED_DESC
}

data class DeletionImpactReport(
    val targetRelativePath: String,
    val affectedFilePaths: List<String>,
    val affectedDirectoryPaths: List<String>,
    val totalSizeBytes: Long
)

/**
 * 프로젝트 내 파일/폴더 관리, 검색, 영향 범위 산출 및 백업 우선 안전 삭제 관리자 (명세서 8장).
 */
class ProjectFileManager(
    private val fileStorage: FileStorageContract,
    private val fileLockManager: FileLockManager,
    private val snapshotManager: SnapshotContract,
    private val projectDao: ProjectDao,
    private val fileEntryDao: FileEntryDao,
    private val auditLogger: AuditLogger? = null
) {

    /**
     * 프로젝트 내 파일 생성 (내부 저장소 기준).
     */
    suspend fun createFile(
        project: Project,
        relativePath: String,
        initialContent: String = ""
    ): Result<FileEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedPath = normalizeRelativePath(relativePath)
            val rootDir = requireInternalRoot(project)

            fileLockManager.withFileLock(project.id, normalizedPath, "ProjectFileManager:create") {
                val targetFile = resolveSafeChild(rootDir, normalizedPath)
                check(!targetFile.exists()) { "이미 동일한 경로의 파일이 존재합니다: $normalizedPath" }

                val location = FileLocation.InternalFile(rootDir.absolutePath, normalizedPath)
                fileStorage.writeTextSafely(location, initialContent).getOrThrow()

                val now = System.currentTimeMillis()
                val entry = FileEntry(
                    id = UUID.randomUUID().toString(),
                    projectId = project.id,
                    relativePath = normalizedPath,
                    name = targetFile.name,
                    isDirectory = false,
                    sizeBytes = targetFile.length(),
                    contentHash = sha256Hex(initialContent),
                    version = 1L,
                    isHidden = targetFile.name.startsWith("."),
                    lastModifiedEpochMillis = now
                )
                fileEntryDao.upsert(FileEntryEntity.fromDomain(entry))
                entry
            }
        }
    }

    /**
     * 폴더 생성.
     */
    suspend fun createDirectory(
        project: Project,
        relativePath: String
    ): Result<FileEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedPath = normalizeRelativePath(relativePath)
            val rootDir = requireInternalRoot(project)
            val targetDir = resolveSafeChild(rootDir, normalizedPath)
            check(!targetDir.exists()) { "이미 동일한 경로가 존재합니다: $normalizedPath" }
            check(targetDir.mkdirs()) { "폴더를 생성할 수 없습니다: $normalizedPath" }

            val now = System.currentTimeMillis()
            val entry = FileEntry(
                id = UUID.randomUUID().toString(),
                projectId = project.id,
                relativePath = normalizedPath,
                name = targetDir.name,
                isDirectory = true,
                sizeBytes = 0L,
                contentHash = null,
                version = 1L,
                isHidden = targetDir.name.startsWith("."),
                lastModifiedEpochMillis = now
            )
            fileEntryDao.upsert(FileEntryEntity.fromDomain(entry))
            entry
        }
    }

    /**
     * 이름 변경 또는 이동.
     */
    suspend fun moveOrRename(
        project: Project,
        sourceRelativePath: String,
        destRelativePath: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val srcNorm = normalizeRelativePath(sourceRelativePath)
            val dstNorm = normalizeRelativePath(destRelativePath)
            val rootDir = requireInternalRoot(project)

            fileLockManager.withFileLock(project.id, srcNorm, "ProjectFileManager:move") {
                val srcFile = resolveSafeChild(rootDir, srcNorm)
                val dstFile = resolveSafeChild(rootDir, dstNorm)
                require(srcFile.exists()) { "대상 파일 또는 폴더가 존재하지 않습니다: $srcNorm" }
                check(!dstFile.exists()) { "이동할 대상 경로가 이미 존재합니다: $dstNorm" }

                dstFile.parentFile?.mkdirs()
                check(srcFile.renameTo(dstFile)) { "파일/폴더 이동 또는 이름 변경에 실패했습니다." }

                fileEntryDao.deleteByPath(project.id, srcNorm)
                val now = System.currentTimeMillis()
                fileEntryDao.upsert(
                    FileEntryEntity(
                        id = UUID.randomUUID().toString(),
                        projectId = project.id,
                        relativePath = dstNorm,
                        name = dstFile.name,
                        isDirectory = dstFile.isDirectory,
                        sizeBytes = if (dstFile.isFile) dstFile.length() else 0L,
                        contentHash = null,
                        version = 1L,
                        isHidden = dstFile.name.startsWith("."),
                        lastModifiedEpochMillis = now
                    )
                )
            }
        }
    }

    /**
     * 명세서 8장: 삭제 전 전체 영향 범위를 미리 산출합니다.
     */
    suspend fun previewDeletionImpact(
        project: Project,
        targetRelativePath: String
    ): Result<DeletionImpactReport> = withContext(Dispatchers.IO) {
        runCatching {
            val norm = normalizeRelativePath(targetRelativePath)
            val rootDir = requireInternalRoot(project)
            val target = resolveSafeChild(rootDir, norm)
            require(target.exists()) { "삭제 대상이 존재하지 않습니다: $norm" }

            val files = mutableListOf<String>()
            val dirs = mutableListOf<String>()
            var totalBytes = 0L

            target.walkTopDown().forEach { item ->
                val rel = item.relativeTo(rootDir).invariantSeparatorsPath
                if (item.isDirectory) {
                    dirs.add(rel)
                } else {
                    files.add(rel)
                    totalBytes += item.length()
                }
            }

            DeletionImpactReport(
                targetRelativePath = norm,
                affectedFilePaths = files,
                affectedDirectoryPaths = dirs,
                totalSizeBytes = totalBytes
            )
        }
    }

    /**
     * 명세서 8장: 삭제 전 백업을 생성 및 검증하고, 백업 실패 시 삭제를 차단합니다.
     */
    suspend fun deleteSafelyWithBackup(
        project: Project,
        targetRelativePath: String
    ): Result<DeletionImpactReport> = withContext(Dispatchers.IO) {
        runCatching {
            val impact = previewDeletionImpact(project, targetRelativePath).getOrThrow()
            val rootDir = requireInternalRoot(project)

            // 1. 삭제 전 영향 범위 내 모든 파일 스냅샷 생성 및 무결성 검증
            for (fileRelPath in impact.affectedFilePaths) {
                val loc = FileLocation.InternalFile(rootDir.absolutePath, fileRelPath)
                snapshotManager.createAndVerifySnapshot(
                    project = project,
                    location = loc,
                    trigger = SnapshotTrigger.BEFORE_DELETE
                ).getOrElse { cause ->
                    throw IllegalStateException(
                        "사전 백업 생성 또는 무결성 검증에 실패하여 삭제를 차단했습니다: $fileRelPath",
                        cause
                    )
                }
            }

            // 2. 백업 검증 완료 후 실제 삭제 및 메타데이터 정리
            val target = resolveSafeChild(rootDir, impact.targetRelativePath)
            check(target.deleteRecursively()) { "파일 또는 폴더 삭제에 실패했습니다: ${impact.targetRelativePath}" }

            for (fileRelPath in impact.affectedFilePaths) {
                fileEntryDao.deleteByPath(project.id, fileRelPath)
            }
            for (dirRelPath in impact.affectedDirectoryPaths) {
                fileEntryDao.deleteByPath(project.id, dirRelPath)
            }

            auditLogger?.append(
                AuditRecord(
                    id = UUID.randomUUID().toString(),
                    projectId = project.id,
                    actor = "USER",
                    action = "DELETE_PATH",
                    targetSummary = "안전 삭제 완료(백업 검증됨): ${impact.targetRelativePath} (${impact.affectedFilePaths.size}개 파일)",
                    outcome = "SUCCESS",
                    timestampEpochMillis = System.currentTimeMillis()
                )
            )

            impact
        }
    }

    /**
     * 명세서 8장: 프로젝트 등록 삭제(실제 파일 보존)와 실제 파일 포함 삭제를 분리합니다.
     */
    suspend fun unregisterProjectOnly(projectId: String) {
        projectDao.deleteRegistrationById(projectId)
    }

    suspend fun searchEntries(
        projectId: String,
        query: String = "",
        extensionFilter: String? = null,
        includeHidden: Boolean = false,
        sortOrder: FileSortOrder = FileSortOrder.NAME_ASC
    ): List<FileEntry> {
        val all = fileEntryDao.getFilesForProject(projectId).map { it.toDomain() }
        val filtered = all.filter { entry ->
            (includeHidden || !entry.isHidden) &&
                (query.isBlank() || entry.name.contains(query, ignoreCase = true) || entry.relativePath.contains(query, ignoreCase = true)) &&
                (extensionFilter.isNullOrBlank() || entry.isDirectory || entry.name.endsWith(".${extensionFilter.trimStart('.')}", ignoreCase = true))
        }

        return when (sortOrder) {
            FileSortOrder.NAME_ASC -> filtered.sortedWith(compareBy<FileEntry> { !it.isDirectory }.thenBy { it.relativePath.lowercase() })
            FileSortOrder.TYPE_ASC -> filtered.sortedWith(compareBy<FileEntry> { !it.isDirectory }.thenBy { it.name.substringAfterLast('.', "").lowercase() }.thenBy { it.name.lowercase() })
            FileSortOrder.MODIFIED_DESC -> filtered.sortedWith(compareBy<FileEntry> { !it.isDirectory }.thenByDescending { it.lastModifiedEpochMillis })
        }
    }

    private fun requireInternalRoot(project: Project): File {
        val loc = project.storageLocation as? StorageLocation.InternalStorage
            ?: error("현재 작업은 내부 저장소 프로젝트에서 지원됩니다.")
        return File(loc.rootAbsolutePath).canonicalFile
    }

    private fun normalizeRelativePath(raw: String): String {
        val trimmed = raw.trim().replace('\\', '/').trim('/')
        require(trimmed.isNotEmpty()) { "상대 경로는 비어 있을 수 없습니다." }
        val segments = trimmed.split('/')
        require(segments.none { it == ".." || it == "." || it.isBlank() }) {
            "허용되지 않은 상대 경로입니다: $raw"
        }
        return trimmed
    }

    private fun resolveSafeChild(rootDir: File, normalizedRelPath: String): File {
        val child = File(rootDir, normalizedRelPath).canonicalFile
        val prefix = rootDir.path.trimEnd(File.separatorChar) + File.separatorChar
        require(child.path.startsWith(prefix)) {
            "프로젝트 루트 외부 경로 접근이 차단되었습니다: $normalizedRelPath"
        }
        return child
    }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(text.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
