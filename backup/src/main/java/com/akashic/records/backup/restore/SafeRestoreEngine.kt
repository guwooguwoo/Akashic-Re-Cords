package com.akashic.records.backup.restore

import com.akashic.records.backup.zip.ZipBackupEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipFile

data class RestoreExecutionResult(
    val restoredFileCount: Int,
    val rollbackBackupDir: File
)

/**
 * 임시 스테이징 검증, 사전 백업 및 실패 시 자동 롤백을 수행하는 안전 복구 엔진 (명세서 13.4항).
 */
class SafeRestoreEngine(
    private val stagingRootDir: File,
    private val zipBackupEngine: ZipBackupEngine = ZipBackupEngine()
) {

    init {
        stagingRootDir.mkdirs()
    }

    /**
     * ZIP 백업 파일을 임시 공간에서 먼저 검증한 뒤, 현재 프로젝트 상태를 사전 백업하고 복원합니다.
     * 복구 실패 시 사전 백업본으로 자동 롤백합니다.
     */
    suspend fun restoreFromZipSafely(
        backupZipFile: File,
        targetProjectDir: File
    ): Result<RestoreExecutionResult> = withContext(Dispatchers.IO) {
        runCatching {
            // 1. 원본에 영향을 주지 않는 임시 공간에서 ZIP 무결성 및 경로 탐색 공격 선검증 (명세서 13.4항)
            zipBackupEngine.verifyZipIntegrity(backupZipFile)

            val runId = UUID.randomUUID().toString()
            val stagingDir = File(stagingRootDir, "stage_$runId").apply { mkdirs() }
            val rollbackDir = File(stagingRootDir, "rollback_$runId").apply { mkdirs() }

            try {
                // 2. 임시 스테이징 공간에 먼저 압축 해제하여 실제 복원 가능성 검증
                val extractedCount = extractZipToDirectory(backupZipFile, stagingDir)
                check(extractedCount > 0) { "복구할 파일이 ZIP 백업에 포함되어 있지 않습니다." }

                // 3. 복구 직전 현재 프로젝트 상태 사전 백업 (롤백용)
                if (targetProjectDir.exists()) {
                    copyDirectoryContents(targetProjectDir, rollbackDir)
                }

                // 4. 검증된 스테이징 파일들을 대상 프로젝트로 반영 (실패 시 자동 롤백)
                try {
                    targetProjectDir.mkdirs()
                    replaceDirectoryContents(stagingDir, targetProjectDir)
                } catch (restoreError: Throwable) {
                    rollbackFromBackup(rollbackDir, targetProjectDir)
                    throw IllegalStateException("복구 적용 중 오류가 발생하여 이전 상태로 롤백했습니다.", restoreError)
                }

                RestoreExecutionResult(
                    restoredFileCount = extractedCount,
                    rollbackBackupDir = rollbackDir
                )
            } finally {
                stagingDir.deleteRecursively()
            }
        }
    }

    private fun extractZipToDirectory(zipFile: File, destDir: File): Int {
        val canonicalDest = destDir.canonicalFile
        val destPrefix = canonicalDest.path.trimEnd(File.separatorChar) + File.separatorChar
        var fileCount = 0

        ZipFile(zipFile).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                ZipBackupEngine.validateSafeZipEntryPath(entry.name)

                val outFile = File(canonicalDest, entry.name).canonicalFile
                require(outFile.path.startsWith(destPrefix)) {
                    "대상 디렉터리 외부로 추출되는 경로는 차단됩니다: ${entry.name}"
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
                    fileCount++
                }
            }
        }
        return fileCount
    }

    private fun copyDirectoryContents(sourceDir: File, destDir: File) {
        destDir.mkdirs()
        sourceDir.walkTopDown().forEach { src ->
            val rel = src.relativeTo(sourceDir)
            if (rel.path.isEmpty()) return@forEach
            val target = File(destDir, rel.path)
            if (src.isDirectory) {
                target.mkdirs()
            } else {
                target.parentFile?.mkdirs()
                src.copyTo(target, overwrite = true)
            }
        }
    }

    private fun replaceDirectoryContents(stagingDir: File, targetDir: File) {
        targetDir.listFiles()?.forEach { child ->
            child.deleteRecursively()
        }
        copyDirectoryContents(stagingDir, targetDir)
    }

    private fun rollbackFromBackup(rollbackDir: File, targetDir: File) {
        if (!rollbackDir.exists()) return
        targetDir.listFiles()?.forEach { it.deleteRecursively() }
        copyDirectoryContents(rollbackDir, targetDir)
    }
}
