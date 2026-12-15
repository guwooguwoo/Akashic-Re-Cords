package com.akashic.records.project.importing

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.akashic.records.backup.zip.ZipBackupEngine
import com.akashic.records.core.contract.AuditLogger
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.data.db.FileEntryDao
import com.akashic.records.data.db.FileEntryEntity
import com.akashic.records.data.db.ProjectDao
import com.akashic.records.data.db.ProjectEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

data class ImportAnalysisResult(
    val detectedType: ProjectType,
    val totalFileCount: Int,
    val hasGitHistory: Boolean,
    val samplePaths: List<String>
)

/**
 * 명세서 5.2항: ":project" 단계에서 먼저 정의하는 GitHub 프로젝트 가져오기 공통 인터페이스.
 * 실제 원격 Clone/API 구현은 ":github" 모듈에서 구현하여 연결합니다.
 */
interface GitHubProjectImporterContract {
    suspend fun cloneRepositoryToWorkspace(
        repositoryUrl: String,
        branch: String?,
        targetWorkspaceDir: File,
        preserveGitHistory: Boolean
    ): Result<ImportAnalysisResult>
}

/**
 * ZIP / SAF 폴더 / GitHub(공통 계약) 프로젝트 가져오기 엔진 (명세서 5.2항).
 * 경로 탐색 공격·중복 경로를 차단하며, 실패 시 불완전한 프로젝트를 등록하지 않습니다.
 */
class ProjectImporter(
    private val internalProjectsRootDir: File,
    private val projectDao: ProjectDao,
    private val fileEntryDao: FileEntryDao,
    private val auditLogger: AuditLogger? = null
) {

    init {
        internalProjectsRootDir.mkdirs()
    }

    /**
     * ZIP 파일을 분석하여 프로젝트 유형과 파일 구성을 사전 탐지합니다.
     */
    suspend fun analyzeZipFile(zipFile: File): Result<ImportAnalysisResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(zipFile.exists() && zipFile.length() > 0L) { "유효하지 않은 ZIP 파일입니다." }
            val seenPaths = HashSet<String>()
            var hasGit = false

            ZipFile(zipFile).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    ZipBackupEngine.validateSafeZipEntryPath(entry.name)
                    val normalized = entry.name.replace('\\', '/').trimEnd('/')
                    if (normalized.isEmpty()) continue

                    require(seenPaths.add(normalized)) {
                        "ZIP 내부에 중복 경로가 존재합니다: $normalized"
                    }
                    if (normalized == ".git" || normalized.startsWith(".git/")) {
                        hasGit = true
                    }
                }
            }

            val detectedType = detectProjectType(seenPaths)
            ImportAnalysisResult(
                detectedType = detectedType,
                totalFileCount = seenPaths.size,
                hasGitHistory = hasGit,
                samplePaths = seenPaths.sorted().take(20)
            )
        }
    }

    /**
     * ZIP 파일을 별도 내부 작업 공간으로 안전 복사하고 검증 완료 후 프로젝트를 등록합니다.
     * 실패 시 임시 추출 폴더를 즉시 삭제하며 프로젝트를 등록하지 않습니다.
     */
    suspend fun importFromZip(
        zipFile: File,
        projectName: String,
        preserveGitHistory: Boolean = false,
        overrideType: ProjectType? = null
    ): Result<Project> = withContext(Dispatchers.IO) {
        val trimmedName = projectName.trim()
        val sanitizedFolder = trimmedName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val targetDir = File(internalProjectsRootDir, sanitizedFolder)

        runCatching {
            require(trimmedName.isNotEmpty() && sanitizedFolder.isNotBlank()) {
                "유효한 프로젝트 이름이 필요합니다."
            }
            check(!targetDir.exists()) {
                "이미 동일한 이름의 프로젝트 폴더가 존재합니다: $sanitizedFolder"
            }

            val analysis = analyzeZipFile(zipFile).getOrThrow()
            check(targetDir.mkdirs()) { "작업 공간 디렉터리를 생성할 수 없습니다." }

            val canonicalTarget = targetDir.canonicalFile
            val targetPrefix = canonicalTarget.path.trimEnd(File.separatorChar) + File.separatorChar

            ZipFile(zipFile).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    ZipBackupEngine.validateSafeZipEntryPath(entry.name)
                    val normalized = entry.name.replace('\\', '/')

                    if (!preserveGitHistory && (normalized == ".git" || normalized.startsWith(".git/"))) {
                        continue
                    }

                    val outFile = File(canonicalTarget, normalized).canonicalFile
                    require(outFile.path.startsWith(targetPrefix)) {
                        "작업 공간 외부 경로 추출이 차단되었습니다: $normalized"
                    }

                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        zf.getInputStream(entry).use { input ->
                            BufferedOutputStream(FileOutputStream(outFile)).use { output ->
                                input.copyTo(output)
                            }
                        }
                    }
                }
            }

            registerImportedWorkspace(
                projectName = trimmedName,
                workspaceDir = canonicalTarget,
                projectType = overrideType ?: analysis.detectedType,
                sourceLabel = "ZIP:${zipFile.name}"
            )
        }.onFailure {
            // 명세서 5.2항: 가져오기에 실패하면 불완전한 프로젝트를 남기거나 등록하지 않음
            if (targetDir.exists()) {
                targetDir.deleteRecursively()
            }
        }
    }

    /**
     * SAF 선택 폴더(content:// tree URI)를 별도 내부 작업 공간으로 복사하고 등록합니다.
     */
    suspend fun importFromSafTree(
        context: Context,
        treeUri: Uri,
        projectName: String,
        preserveGitHistory: Boolean = false,
        overrideType: ProjectType? = null
    ): Result<Project> = withContext(Dispatchers.IO) {
        val trimmedName = projectName.trim()
        val sanitizedFolder = trimmedName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val targetDir = File(internalProjectsRootDir, sanitizedFolder)

        runCatching {
            require(trimmedName.isNotEmpty() && sanitizedFolder.isNotBlank()) {
                "유효한 프로젝트 이름이 필요합니다."
            }
            check(!targetDir.exists()) {
                "이미 동일한 이름의 프로젝트 폴더가 존재합니다: $sanitizedFolder"
            }

            val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
                ?: error("SAF 폴더에 접근할 수 없습니다.")
            require(rootDoc.exists() && rootDoc.isDirectory && rootDoc.canRead()) {
                "SAF 폴더 읽기 권한이 없거나 유효하지 않습니다."
            }

            check(targetDir.mkdirs()) { "작업 공간 디렉터리를 생성할 수 없습니다." }
            val collectedPaths = mutableSetOf<String>()

            copySafDocumentTree(
                context = context,
                currentDoc = rootDoc,
                currentTargetDir = targetDir,
                relativePrefix = "",
                preserveGitHistory = preserveGitHistory,
                collectedPaths = collectedPaths
            )

            val detectedType = overrideType ?: detectProjectType(collectedPaths)
            registerImportedWorkspace(
                projectName = trimmedName,
                workspaceDir = targetDir.canonicalFile,
                projectType = detectedType,
                sourceLabel = "SAF"
            )
        }.onFailure {
            if (targetDir.exists()) {
                targetDir.deleteRecursively()
            }
        }
    }

    private fun copySafDocumentTree(
        context: Context,
        currentDoc: DocumentFile,
        currentTargetDir: File,
        relativePrefix: String,
        preserveGitHistory: Boolean,
        collectedPaths: MutableSet<String>
    ) {
        for (child in currentDoc.listFiles()) {
            val name = child.name ?: continue
            require(!name.contains("/") && !name.contains("\\") && name != "..") {
                "허용되지 않은 파일 이름이 감지되었습니다: $name"
            }
            if (!preserveGitHistory && name == ".git") continue

            val relPath = if (relativePrefix.isEmpty()) name else "$relativePrefix/$name"
            collectedPaths.add(relPath)

            if (child.isDirectory) {
                val subDir = File(currentTargetDir, name).apply { mkdirs() }
                copySafDocumentTree(context, child, subDir, relPath, preserveGitHistory, collectedPaths)
            } else {
                val outFile = File(currentTargetDir, name)
                context.contentResolver.openInputStream(child.uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(outFile)).use { output ->
                        input.copyTo(output)
                    }
                } ?: error("SAF 파일을 읽을 수 없습니다: $relPath")
            }
        }
    }

    private suspend fun registerImportedWorkspace(
        projectName: String,
        workspaceDir: File,
        projectType: ProjectType,
        sourceLabel: String
    ): Project {
        val now = System.currentTimeMillis()
        val projectId = UUID.randomUUID().toString()

        val project = Project(
            id = projectId,
            name = projectName,
            description = "Imported from $sourceLabel",
            type = projectType,
            storageLocation = StorageLocation.InternalStorage(workspaceDir.absolutePath),
            formatVersion = 1,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
            lastOpenedAtEpochMillis = now,
            isStoragePermissionValid = true
        )

        val entries = workspaceDir.walkTopDown()
            .filter { it != workspaceDir }
            .map { file ->
                val relPath = file.relativeTo(workspaceDir).invariantSeparatorsPath
                FileEntry(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    relativePath = relPath,
                    name = file.name,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isFile) file.length() else 0L,
                    contentHash = if (file.isFile) sha256File(file) else null,
                    version = 1L,
                    isHidden = file.name.startsWith("."),
                    lastModifiedEpochMillis = file.lastModified()
                )
            }
            .toList()

        projectDao.upsert(ProjectEntity.fromDomain(project))
        for (entry in entries) {
            fileEntryDao.upsert(FileEntryEntity.fromDomain(entry))
        }

        auditLogger?.append(
            AuditRecord(
                id = UUID.randomUUID().toString(),
                projectId = project.id,
                actor = "USER",
                action = "IMPORT_PROJECT",
                targetSummary = "프로젝트 가져오기 완료($sourceLabel): ${project.name} (${entries.size}개 항목)",
                outcome = "SUCCESS",
                timestampEpochMillis = now
            )
        )

        return project
    }

    companion object {
        fun detectProjectType(relativePaths: Set<String>): ProjectType {
            val lowerPaths = relativePaths.map { it.lowercase() }
            val isAndroid = lowerPaths.any {
                it.endsWith("androidmanifest.xml") ||
                    it == "build.gradle" ||
                    it == "build.gradle.kts" ||
                    it == "settings.gradle" ||
                    it == "settings.gradle.kts"
            }
            if (isAndroid) return ProjectType.ANDROID_NATIVE

            val isWeb = lowerPaths.any {
                it == "index.html" || it.endsWith("/index.html") || it == "package.json"
            }
            if (isWeb) return ProjectType.WEB

            return ProjectType.GENERAL_SOURCE
        }

        private fun sha256File(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                var read = input.read(buffer)
                while (read != -1) {
                    digest.update(buffer, 0, read)
                    read = input.read(buffer)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
