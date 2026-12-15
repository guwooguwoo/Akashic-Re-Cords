package com.akashic.records.backup.zip

import com.akashic.records.core.model.BackupPackageType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ZipBackupOptions(
    val packageType: BackupPackageType = BackupPackageType.STANDARD,
    val includeSensitiveFiles: Boolean = false,
    val customIncludedPrefixes: Set<String> = emptySet()
)

data class ZipBackupResult(
    val zipFile: File,
    val includedEntryCount: Int,
    val excludedSensitiveWarnings: List<String>
)

/**
 * 표준/전체/사용자 지정 ZIP 백업, 민감정보 경고 및 ZIP 경로 탐색 방어 엔진 (명세서 13.3항).
 */
class ZipBackupEngine {

    suspend fun createZipBackup(
        projectRootDir: File,
        outputZipFile: File,
        options: ZipBackupOptions = ZipBackupOptions()
    ): Result<ZipBackupResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(projectRootDir.exists() && projectRootDir.isDirectory) {
                "백업할 프로젝트 디렉터리가 존재하지 않습니다: ${projectRootDir.path}"
            }
            outputZipFile.parentFile?.mkdirs()

            val tempZip = File(outputZipFile.parentFile, ".${outputZipFile.name}.tmp")
            val excludedSensitive = mutableListOf<String>()
            var entryCount = 0

            try {
                ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip))).use { zos ->
                    projectRootDir.walkTopDown()
                        .filter { it.isFile }
                        .forEach { file ->
                            val relPath = file.relativeTo(projectRootDir).invariantSeparatorsPath
                            validateSafeZipEntryPath(relPath)

                            if (shouldExcludeByType(relPath, options)) {
                                return@forEach
                            }

                            if (!options.includeSensitiveFiles && isSensitiveFile(relPath)) {
                                excludedSensitive.add(relPath)
                                return@forEach
                            }

                            val entry = ZipEntry(relPath).apply {
                                time = file.lastModified()
                            }
                            zos.putNextEntry(entry)
                            BufferedInputStream(FileInputStream(file)).use { bis ->
                                bis.copyTo(zos)
                            }
                            zos.closeEntry()
                            entryCount++
                        }
                }

                verifyZipIntegrity(tempZip)

                if (outputZipFile.exists()) {
                    outputZipFile.delete()
                }
                check(tempZip.renameTo(outputZipFile)) { "최종 ZIP 백업 파일 교체에 실패했습니다." }
                verifyZipIntegrity(outputZipFile)

                ZipBackupResult(
                    zipFile = outputZipFile,
                    includedEntryCount = entryCount,
                    excludedSensitiveWarnings = excludedSensitive
                )
            } finally {
                if (tempZip.exists()) {
                    tempZip.delete()
                }
            }
        }
    }

    /**
     * ZIP 파일 내 모든 엔트리의 경로 탐색 공격 여부와 압축 해제를 검증합니다.
     */
    fun verifyZipIntegrity(zipFile: File): Int {
        require(zipFile.exists() && zipFile.length() > 0L) { "유효하지 않은 ZIP 파일입니다." }
        var count = 0
        ZipFile(zipFile).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                validateSafeZipEntryPath(entry.name)
                if (!entry.isDirectory) {
                    zf.getInputStream(entry).use { input ->
                        val buffer = ByteArray(4096)
                        while (input.read(buffer) != -1) {
                            // 스트림 무결성 검증
                        }
                    }
                }
                count++
            }
        }
        return count
    }

    private fun shouldExcludeByType(relPath: String, options: ZipBackupOptions): Boolean {
        return when (options.packageType) {
            BackupPackageType.STANDARD -> {
                isGitPath(relPath) || isBuildArtifactPath(relPath)
            }
            BackupPackageType.FULL -> {
                // 전체 백업에서도 빌드 캐시 산출물은 기본 제외 (명세서 13.3항)
                isBuildArtifactPath(relPath)
            }
            BackupPackageType.CUSTOM -> {
                options.customIncludedPrefixes.isNotEmpty() &&
                    options.customIncludedPrefixes.none { prefix ->
                        relPath == prefix || relPath.startsWith("${prefix.trimEnd('/')}/")
                    }
            }
        }
    }

    private fun isGitPath(relPath: String): Boolean =
        relPath == ".git" || relPath.startsWith(".git/")

    private fun isBuildArtifactPath(relPath: String): Boolean {
        val segments = relPath.split("/")
        return segments.any { it == "build" || it == ".gradle" || it == "node_modules" }
    }

    companion object {
        fun validateSafeZipEntryPath(entryName: String) {
            require(entryName.isNotBlank()) { "빈 ZIP 엔트리 경로입니다." }
            require(!entryName.startsWith("/") && !entryName.startsWith("\\")) {
                "절대 경로 ZIP 엔트리는 차단됩니다: $entryName"
            }
            val segments = entryName.replace('\\', '/').split('/')
            require(segments.none { it == ".." }) {
                "ZIP 경로 탐색 공격(../)이 차단되었습니다: $entryName"
            }
        }

        fun isSensitiveFile(relPath: String): Boolean {
            val fileName = relPath.substringAfterLast('/')
            return fileName == ".env" ||
                fileName.startsWith(".env.") ||
                fileName == "local.properties" ||
                fileName.endsWith(".keystore") ||
                fileName.endsWith(".jks") ||
                fileName.endsWith(".p12")
        }
    }
}
