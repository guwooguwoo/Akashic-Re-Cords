package com.akashic.records.data.storage

import android.content.Context
import android.net.Uri
import com.akashic.records.core.contract.FileLockManager
import com.akashic.records.core.contract.FileStorageContract
import com.akashic.records.core.model.FileLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 파일별 동시 수정 충돌을 방지하는 코루틴 Mutex 기반 잠금 관리자 (명세서 4.4항).
 */
class MutexFileLockManager : FileLockManager {
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun key(projectId: String, relativePath: String): String = "$projectId::$relativePath"

    override suspend fun <T> withFileLock(
        projectId: String,
        relativePath: String,
        owner: String,
        action: suspend () -> T
    ): T {
        val mutex = locks.computeIfAbsent(key(projectId, relativePath)) { Mutex() }
        return mutex.withLock(owner = owner) {
            action()
        }
    }

    override fun isLocked(projectId: String, relativePath: String): Boolean {
        return locks[key(projectId, relativePath)]?.isLocked == true
    }
}

/**
 * 내부 저장소 및 SAF 저장소 공통 파일 입출력 구현체 (명세서 4.3, 13.2항).
 */
class AndroidFileStorage(private val context: Context) : FileStorageContract {

    override suspend fun readText(location: FileLocation): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            when (location) {
                is FileLocation.InternalFile -> {
                    val file = resolveInternalFileSafely(location)
                    file.readText(StandardCharsets.UTF_8)
                }
                is FileLocation.SafFile -> {
                    val uri = Uri.parse(location.documentUriString)
                    context.contentResolver.openInputStream(uri)?.bufferedReader(StandardCharsets.UTF_8)?.use {
                        it.readText()
                    } ?: error("SAF 문서를 열 수 없습니다: ${location.relativePath}")
                }
            }
        }
    }

    override suspend fun writeTextSafely(location: FileLocation, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                when (location) {
                    is FileLocation.InternalFile -> {
                        val targetFile = resolveInternalFileSafely(location)
                        targetFile.parentFile?.mkdirs()

                        // 명세서 13.2항: 임시 파일 기록 -> 임시 파일 검증 -> 원본 교체 -> 최종 검증
                        val tempFile = File(
                            targetFile.parentFile,
                            ".${targetFile.name}.${UUID.randomUUID()}.tmp"
                        )
                        try {
                            tempFile.writeText(content, StandardCharsets.UTF_8)
                            val written = tempFile.readText(StandardCharsets.UTF_8)
                            check(written == content) { "임시 파일 검증에 실패했습니다." }

                            if (targetFile.exists() && !tempFile.renameTo(targetFile)) {
                                // renameTo가 원자적으로 동작하지 않는 파일시스템 대비 안전 교체
                                targetFile.writeText(content, StandardCharsets.UTF_8)
                                tempFile.delete()
                            } else if (!targetFile.exists()) {
                                check(tempFile.renameTo(targetFile)) { "원본 파일 생성에 실패했습니다." }
                            }

                            val finalCheck = targetFile.readText(StandardCharsets.UTF_8)
                            check(finalCheck == content) { "최종 저장 결과 검증에 실패했습니다." }
                        } finally {
                            if (tempFile.exists()) {
                                tempFile.delete()
                            }
                        }
                    }
                    is FileLocation.SafFile -> {
                        val uri = Uri.parse(location.documentUriString)
                        // "wt" 모드로 기존 내용을 비우고 기록 (SAF 공급자 제약 대응)
                        context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(StandardCharsets.UTF_8)?.use {
                            it.write(content)
                            it.flush()
                        } ?: error("SAF 문서 쓰기 스트림을 열 수 없습니다: ${location.relativePath}")
                    }
                }
            }
        }

    override suspend fun exists(location: FileLocation): Boolean = withContext(Dispatchers.IO) {
        when (location) {
            is FileLocation.InternalFile -> runCatching {
                resolveInternalFileSafely(location).exists()
            }.getOrDefault(false)
            is FileLocation.SafFile -> runCatching {
                val uri = Uri.parse(location.documentUriString)
                context.contentResolver.openInputStream(uri)?.use { true } ?: false
            }.getOrDefault(false)
        }
    }

    private fun resolveInternalFileSafely(location: FileLocation.InternalFile): File {
        val rootDir = File(location.projectRootPath).canonicalFile
        val resolved = File(rootDir, location.relativePath).canonicalFile
        val rootPathWithSep = rootDir.path.trimEnd(File.separatorChar) + File.separatorChar
        require(resolved.path.startsWith(rootPathWithSep)) {
            "프로젝트 루트 외부 경로 접근이 차단되었습니다: ${location.relativePath}"
        }
        return resolved
    }
}
