package com.akashic.records.project.create

import com.akashic.records.core.contract.AuditLogger
import com.akashic.records.core.contract.FileStorageContract
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.data.db.FileEntryDao
import com.akashic.records.data.db.FileEntryEntity
import com.akashic.records.data.db.ProjectDao
import com.akashic.records.data.db.ProjectEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.nio.charset.StandardCharsets
import java.util.UUID

enum class ProjectTemplateOption {
    EMPTY,
    STARTER_TEMPLATE
}

data class ProjectCreationRequest(
    val name: String,
    val description: String = "",
    val type: ProjectType,
    val templateOption: ProjectTemplateOption = ProjectTemplateOption.STARTER_TEMPLATE,
    val useInternalStorage: Boolean = true,
    val customSafTreeUri: String? = null
)

data class ProjectStructurePreview(
    val sanitizedFolderName: String,
    val projectType: ProjectType,
    val plannedFiles: Map<String, String>
)

/**
 * Web / Android Native / General Source 프로젝트 생성기 (명세서 5.1항).
 * 폴더 구조 미리보기, 이름/경로 충돌 검사, 사용자 확인 후 생성 및 메타데이터 등록을 수행합니다.
 */
class ProjectCreator(
    private val internalProjectsRootDir: File,
    private val fileStorage: FileStorageContract,
    private val projectDao: ProjectDao,
    private val fileEntryDao: FileEntryDao,
    private val auditLogger: AuditLogger? = null
) {

    init {
        internalProjectsRootDir.mkdirs()
    }

    /**
     * 사용자 확인 전 생성될 폴더 및 초기 파일 구조를 미리보기로 산출합니다.
     */
    fun buildPreview(request: ProjectCreationRequest): Result<ProjectStructurePreview> = runCatching {
        val trimmedName = request.name.trim()
        require(trimmedName.isNotEmpty()) { "프로젝트 이름은 비어 있을 수 없습니다." }
        require(!trimmedName.contains("/") && !trimmedName.contains("\\") && !trimmedName.contains("..")) {
            "프로젝트 이름에 허용되지 않는 경로 문자가 포함되어 있습니다."
        }

        val sanitizedFolder = trimmedName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        require(sanitizedFolder.isNotBlank()) { "유효한 폴더 이름을 생성할 수 없습니다." }

        val planned = generateTemplateFiles(trimmedName, request.type, request.templateOption)
        ProjectStructurePreview(
            sanitizedFolderName = sanitizedFolder,
            projectType = request.type,
            plannedFiles = planned
        )
    }

    /**
     * 이름 및 저장 경로 충돌 검사 후 실제 프로젝트를 생성하고 Room에 등록합니다.
     */
    suspend fun createProject(request: ProjectCreationRequest): Result<Project> = withContext(Dispatchers.IO) {
        runCatching {
            val preview = buildPreview(request).getOrThrow()
            val now = System.currentTimeMillis()
            val projectId = UUID.randomUUID().toString()

            val storageLocation: StorageLocation = if (request.useInternalStorage) {
                val targetDir = File(internalProjectsRootDir, preview.sanitizedFolderName)
                check(!targetDir.exists()) {
                    "동일한 이름의 프로젝트 폴더가 이미 존재합니다: ${preview.sanitizedFolderName}"
                }
                check(targetDir.mkdirs()) {
                    "프로젝트 디렉터리를 생성할 수 없습니다: ${targetDir.absolutePath}"
                }
                StorageLocation.InternalStorage(targetDir.absolutePath)
            } else {
                val safUri = request.customSafTreeUri
                require(!safUri.isNullOrBlank() && safUri.startsWith("content://")) {
                    "외부 저장소 선택 시 유효한 SAF content:// URI가 필요합니다."
                }
                StorageLocation.SafStorage(safUri)
            }

            // 내부 저장소인 경우 계획된 템플릿 파일 기록 및 메타데이터 생성
            val createdEntries = mutableListOf<FileEntry>()
            if (storageLocation is StorageLocation.InternalStorage) {
                for ((relPath, content) in preview.plannedFiles) {
                    val fileLoc = FileLocation.InternalFile(storageLocation.rootAbsolutePath, relPath)
                    fileStorage.writeTextSafely(fileLoc, content).getOrThrow()

                    val fileName = relPath.substringAfterLast('/')
                    createdEntries.add(
                        FileEntry(
                            id = UUID.randomUUID().toString(),
                            projectId = projectId,
                            relativePath = relPath,
                            name = fileName,
                            isDirectory = false,
                            sizeBytes = content.toByteArray(StandardCharsets.UTF_8).size.toLong(),
                            contentHash = sha256Hex(content),
                            version = 1L,
                            isHidden = fileName.startsWith("."),
                            lastModifiedEpochMillis = now
                        )
                    )
                }
            }

            val project = Project(
                id = projectId,
                name = request.name.trim(),
                description = request.description.trim(),
                type = request.type,
                storageLocation = storageLocation,
                formatVersion = 1,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                lastOpenedAtEpochMillis = now,
                isStoragePermissionValid = true
            )

            projectDao.upsert(ProjectEntity.fromDomain(project))
            for (entry in createdEntries) {
                fileEntryDao.upsert(FileEntryEntity.fromDomain(entry))
            }

            auditLogger?.append(
                AuditRecord(
                    id = UUID.randomUUID().toString(),
                    projectId = project.id,
                    actor = "USER",
                    action = "CREATE_PROJECT",
                    targetSummary = "프로젝트 생성: ${project.name} (${project.type})",
                    outcome = "SUCCESS",
                    timestampEpochMillis = now
                )
            )

            project
        }
    }

    private fun generateTemplateFiles(
        projectName: String,
        type: ProjectType,
        option: ProjectTemplateOption
    ): Map<String, String> {
        if (option == ProjectTemplateOption.EMPTY) {
            return mapOf(
                "README.md" to "# $projectName\n"
            )
        }

        return when (type) {
            ProjectType.WEB -> mapOf(
                "index.html" to """
                    <!DOCTYPE html>
                    <html lang="ko">
                    <head>
                        <meta charset="UTF-8" />
                        <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                        <title>$projectName</title>
                        <link rel="stylesheet" href="style.css" />
                    </head>
                    <body>
                        <h1>$projectName</h1>
                        <script src="app.js"></script>
                    </body>
                    </html>
                """.trimIndent(),
                "style.css" to "body { font-family: sans-serif; margin: 24px; }\n",
                "app.js" to "console.log('$projectName ready');\n"
            )
            ProjectType.ANDROID_NATIVE -> mapOf(
                "settings.gradle.kts" to "rootProject.name = \"$projectName\"\ninclude(\":app\")\n",
                "build.gradle.kts" to "// Top-level build file for $projectName\n",
                "app/src/main/AndroidManifest.xml" to "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n    <application android:label=\"$projectName\" />\n</manifest>\n",
                "app/src/main/java/MainActivity.kt" to "// Entry point for $projectName\n"
            )
            ProjectType.GENERAL_SOURCE -> mapOf(
                "README.md" to "# $projectName\n",
                "src/main.txt" to "Project: $projectName\n"
            )
        }
    }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(text.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
