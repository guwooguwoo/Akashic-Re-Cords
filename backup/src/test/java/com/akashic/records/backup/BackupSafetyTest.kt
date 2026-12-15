package com.akashic.records.backup

import com.akashic.records.backup.restore.SafeRestoreEngine
import com.akashic.records.backup.zip.ZipBackupEngine
import com.akashic.records.backup.zip.ZipBackupOptions
import com.akashic.records.core.model.BackupPackageType
import kotlinx.coroutines.test.runTest
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupSafetyTest {

    @Test
    fun `표준 ZIP 백업은 git과 build를 제외하고 숨김파일은 보존하며 민감정보를 경고한다`() = runTest {
        val tempRoot = Files.createTempDirectory("akashic_zip_test").toFile()
        try {
            val projectDir = File(tempRoot, "sample_project").apply { mkdirs() }
            File(projectDir, "src/Main.kt").apply {
                parentFile?.mkdirs()
                writeText("fun main() {}")
            }
            File(projectDir, ".editorconfig").writeText("root = true")
            File(projectDir, ".env").writeText("API_KEY=secret123")
            File(projectDir, ".git/HEAD").apply {
                parentFile?.mkdirs()
                writeText("ref: refs/heads/main")
            }
            File(projectDir, "build/output.apk").apply {
                parentFile?.mkdirs()
                writeText("binary")
            }

            val outZip = File(tempRoot, "backup.zip")
            val engine = ZipBackupEngine()
            val result = engine.createZipBackup(
                projectRootDir = projectDir,
                outputZipFile = outZip,
                options = ZipBackupOptions(packageType = BackupPackageType.STANDARD)
            ).getOrThrow()

            assertEquals(listOf(".env"), result.excludedSensitiveWarnings)

            ZipFile(outZip).use { zf ->
                val names = zf.entries().asSequence().map { it.name }.toSet()
                assertTrue("src/Main.kt" in names)
                assertTrue(".editorconfig" in names)
                assertFalse(".env" in names)
                assertFalse(".git/HEAD" in names)
                assertFalse("build/output.apk" in names)
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `ZIP 경로 탐색 공격 엔트리를 차단한다`() {
        assertFailsWith<IllegalArgumentException> {
            ZipBackupEngine.validateSafeZipEntryPath("../outside.txt")
        }
        assertFailsWith<IllegalArgumentException> {
            ZipBackupEngine.validateSafeZipEntryPath("/etc/passwd")
        }
    }

    @Test
    fun `안전 복구 엔진은 스테이징 검증 후 복원하며 잘못된 ZIP 시 원본을 보호한다`() = runTest {
        val tempRoot = Files.createTempDirectory("akashic_restore_test").toFile()
        try {
            val projectDir = File(tempRoot, "proj").apply { mkdirs() }
            val mainFile = File(projectDir, "Main.kt").apply { writeText("val v = 1") }

            val zipFile = File(tempRoot, "valid.zip")
            val zipEngine = ZipBackupEngine()
            zipEngine.createZipBackup(projectDir, zipFile).getOrThrow()

            // 원본 변경 후 복구 수행
            mainFile.writeText("val v = 999")
            val restoreEngine = SafeRestoreEngine(File(tempRoot, "staging"), zipEngine)
            val restoreResult = restoreEngine.restoreFromZipSafely(zipFile, projectDir).getOrThrow()

            assertEquals(1, restoreResult.restoredFileCount)
            assertEquals("val v = 1", mainFile.readText())

            // 경로 탐색 공격이 담긴 악성 ZIP 생성 시 원본이 보호되는지 검증
            val maliciousZip = File(tempRoot, "malicious.zip")
            ZipOutputStream(FileOutputStream(maliciousZip)).use { zos ->
                zos.putNextEntry(ZipEntry("../evil.txt"))
                zos.write("attack".toByteArray())
                zos.closeEntry()
            }

            val failed = restoreEngine.restoreFromZipSafely(maliciousZip, projectDir)
            assertTrue(failed.isFailure)
            assertEquals("val v = 1", mainFile.readText())
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
