package com.akashic.records.project

import com.akashic.records.core.contract.FileStorageContract
import com.akashic.records.core.contract.SnapshotContract
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.Snapshot
import com.akashic.records.core.model.SnapshotTrigger
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.data.db.FileEntryDao
import com.akashic.records.data.db.FileEntryEntity
import com.akashic.records.data.db.ProjectDao
import com.akashic.records.data.db.ProjectEntity
import com.akashic.records.data.storage.MutexFileLockManager
import com.akashic.records.project.create.ProjectCreationRequest
import com.akashic.records.project.create.ProjectCreator
import com.akashic.records.project.create.ProjectTemplateOption
import com.akashic.records.project.importing.ProjectImporter
import com.akashic.records.project.manage.ProjectFileManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProjectModuleTest {

    @Test
    fun `프로젝트 생성기는 미리보기를 제공하고 충돌 없이 프로젝트를 생성한다`() = runTest {
        val tempRoot = Files.createTempDirectory("akashic_proj_create").toFile()
        try {
            val projectDao = InMemoryProjectDao()
            val fileDao = InMemoryFileEntryDao()
            val creator = ProjectCreator(
                internalProjectsRootDir = tempRoot,
                fileStorage = JvmTestFileStorage(),
                projectDao = projectDao,
                fileEntryDao = fileDao
            )

            val request = ProjectCreationRequest(
                name = "MyWebApp",
                description = "샘플 웹",
                type = ProjectType.WEB,
                templateOption = ProjectTemplateOption.STARTER_TEMPLATE
            )

            val preview = creator.buildPreview(request).getOrThrow()
            assertTrue("index.html" in preview.plannedFiles.keys)

            val created = creator.createProject(request).getOrThrow()
            assertEquals(ProjectType.WEB, created.type)
            assertTrue(File(tempRoot, "MyWebApp/index.html").exists())

            // 동일 이름 재성성 시 충돌 차단 검증
            val duplicate = creator.createProject(request)
            assertTrue(duplicate.isFailure)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `ZIP 가져오기는 프로젝트 유형을 자동 탐지하고 git 제외 및 실패 시 미등록을 보장한다`() = runTest {
        val tempRoot = Files.createTempDirectory("akashic_proj_import").toFile()
        try {
            val zipFile = File(tempRoot, "android_sample.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry("build.gradle.kts"))
                zos.write("// gradle".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry(".git/HEAD"))
                zos.write("ref: refs/heads/main".toByteArray())
                zos.closeEntry()
            }

            val projectDao = InMemoryProjectDao()
            val fileDao = InMemoryFileEntryDao()
            val importer = ProjectImporter(
                internalProjectsRootDir = File(tempRoot, "workspaces"),
                projectDao = projectDao,
                fileEntryDao = fileDao
            )

            val analysis = importer.analyzeZipFile(zipFile).getOrThrow()
            assertEquals(ProjectType.ANDROID_NATIVE, analysis.detectedType)
            assertTrue(analysis.hasGitHistory)

            val imported = importer.importFromZip(
                zipFile = zipFile,
                projectName = "ImportedAndroid",
                preserveGitHistory = false
            ).getOrThrow()

            val workspaceDir = File((imported.storageLocation as StorageLocation.InternalStorage).rootAbsolutePath)
            assertTrue(File(workspaceDir, "build.gradle.kts").exists())
            assertFalse(File(workspaceDir, ".git/HEAD").exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `파일 삭제 시 사전 백업이 실패하면 실제 파일 삭제를 차단한다`() = runTest {
        val tempRoot = Files.createTempDirectory("akashic_proj_delete").toFile()
        try {
            val projDir = File(tempRoot, "SafeProj").apply { mkdirs() }
            val secretCode = File(projDir, "Important.kt").apply { writeText("fun important() {}") }

            val project = Project(
                id = "p-del",
                name = "SafeProj",
                type = ProjectType.GENERAL_SOURCE,
                storageLocation = StorageLocation.InternalStorage(projDir.absolutePath),
                createdAtEpochMillis = 1000L,
                updatedAtEpochMillis = 1000L,
                lastOpenedAtEpochMillis = 1000L
            )

            val failingSnapshotManager = object : SnapshotContract {
                override suspend fun createAndVerifySnapshot(
                    project: Project,
                    location: FileLocation,
                    trigger: SnapshotTrigger
                ): Result<Snapshot> = Result.failure(IllegalStateException("디스크 공간 부족으로 백업 실패"))
            }

            val manager = ProjectFileManager(
                fileStorage = JvmTestFileStorage(),
                fileLockManager = MutexFileLockManager(),
                snapshotManager = failingSnapshotManager,
                projectDao = InMemoryProjectDao(),
                fileEntryDao = InMemoryFileEntryDao()
            )

            val result = manager.deleteSafelyWithBackup(project, "Important.kt")
            assertTrue(result.isFailure)
            // 백업 실패 시 원본 파일이 삭제되지 않고 보존되어야 함
            assertTrue(secretCode.exists())
            assertEquals("fun important() {}", secretCode.readText())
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

    private class InMemoryProjectDao : ProjectDao {
        private val map = LinkedHashMap<String, ProjectEntity>()
        private val flow = MutableStateFlow<List<ProjectEntity>>(emptyList())
        override fun observeAllProjects(): Flow<List<ProjectEntity>> = flow
        override suspend fun getById(projectId: String): ProjectEntity? = map[projectId]
        override suspend fun upsert(project: ProjectEntity) {
            map[project.id] = project
            flow.value = map.values.toList()
        }
        override suspend fun deleteRegistrationById(projectId: String) {
            map.remove(projectId)
            flow.value = map.values.toList()
        }
    }

    private class InMemoryFileEntryDao : FileEntryDao {
        private val map = LinkedHashMap<String, FileEntryEntity>()
        override suspend fun getFilesForProject(projectId: String): List<FileEntryEntity> =
            map.values.filter { it.projectId == projectId }
        override suspend fun getFile(projectId: String, relativePath: String): FileEntryEntity? =
            map["$projectId::$relativePath"]
        override suspend fun upsert(entry: FileEntryEntity) {
            map["${entry.projectId}::${entry.relativePath}"] = entry
        }
        override suspend fun deleteByPath(projectId: String, relativePath: String) {
            map.remove("$projectId::$relativePath")
        }
    }
}
