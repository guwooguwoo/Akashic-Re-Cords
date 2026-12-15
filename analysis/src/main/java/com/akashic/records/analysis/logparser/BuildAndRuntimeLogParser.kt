package com.akashic.records.analysis.logparser

import com.akashic.records.analysis.diagnostic.DiagnosticHub
import com.akashic.records.core.model.Diagnostic
import com.akashic.records.core.model.DiagnosticSeverity
import com.akashic.records.core.model.DiagnosticSource
import java.util.UUID

/**
 * Gradle / Kotlin 컴파일 로그 및 웹 미리보기 콘솔 오류를 파일·줄·열 기반 Diagnostic으로 변환합니다 (명세서 7.3, 10장).
 * 모든 결과는 DiagnosticSource.BUILD_RUNTIME으로 구분됩니다.
 */
class BuildAndRuntimeLogParser {

    /**
     * Gradle / Kotlin / Java 빌드 출력 로그에서 파일 경로·줄·열·심각도·메시지를 추출합니다.
     */
    fun parseBuildLog(
        projectId: String,
        rawBuildLog: String,
        projectRootMarker: String = "",
        fileVersions: Map<String, Long> = emptyMap()
    ): List<Diagnostic> {
        val now = System.currentTimeMillis()
        val diagnostics = mutableListOf<Diagnostic>()

        for (line in rawBuildLog.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val parsed = parseKotlinCompilerLine(trimmed, projectRootMarker)
                ?: parseGenericCompilerLine(trimmed, projectRootMarker)
                ?: continue

            val (relPath, lineNum, colNum, severity, message) = parsed
            val version = fileVersions[relPath] ?: 1L
            diagnostics.add(
                Diagnostic(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    fileRelativePath = relPath,
                    line = lineNum.coerceAtLeast(1),
                    column = colNum.coerceAtLeast(1),
                    severity = severity,
                    message = message,
                    source = DiagnosticSource.BUILD_RUNTIME,
                    fileVersion = version,
                    fingerprint = DiagnosticHub.computeFingerprint(
                        projectId, relPath, DiagnosticSource.BUILD_RUNTIME, lineNum, colNum, message
                    ),
                    createdAtEpochMillis = now
                )
            )
        }

        return diagnostics.distinctBy { it.fingerprint }
    }

    /**
     * 웹 미리보기 콘솔 오류를 BUILD_RUNTIME 진단으로 변환합니다.
     */
    fun parseWebPreviewError(
        projectId: String,
        sourceUrlOrPath: String,
        lineNumber: Int,
        message: String,
        isErrorLevel: Boolean,
        fileVersions: Map<String, Long> = emptyMap()
    ): Diagnostic {
        val relPath = normalizeLogPath(sourceUrlOrPath, "")
            .ifBlank { "index.html" }
        val severity = if (isErrorLevel) DiagnosticSeverity.ERROR else DiagnosticSeverity.WARNING
        val safeLine = lineNumber.coerceAtLeast(1)
        val version = fileVersions[relPath] ?: 1L

        return Diagnostic(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            fileRelativePath = relPath,
            line = safeLine,
            column = 1,
            severity = severity,
            message = message.trim(),
            source = DiagnosticSource.BUILD_RUNTIME,
            fileVersion = version,
            fingerprint = DiagnosticHub.computeFingerprint(
                projectId, relPath, DiagnosticSource.BUILD_RUNTIME, safeLine, 1, message.trim()
            ),
            createdAtEpochMillis = System.currentTimeMillis()
        )
    }

    private data class ParsedLogItem(
        val relativePath: String,
        val line: Int,
        val column: Int,
        val severity: DiagnosticSeverity,
        val message: String
    )

    // 예: e: file:///workspace/app/src/Main.kt:12:5: Unresolved reference: foo
    // 또는 w: /workspace/app/src/Main.kt:8:10: Variable 'x' is never used
    private fun parseKotlinCompilerLine(line: String, rootMarker: String): ParsedLogItem? {
        val regex = Regex("""^([ew]):\s+(?:file://)?([^\s:]+):(\d+):(\d+):?\s*(.+)$""")
        val match = regex.find(line) ?: return null
        val level = match.groupValues[1]
        val rawPath = match.groupValues[2]
        val lineNum = match.groupValues[3].toIntOrNull() ?: return null
        val colNum = match.groupValues[4].toIntOrNull() ?: 1
        val msg = match.groupValues[5].trim()

        val relPath = normalizeLogPath(rawPath, rootMarker)
        if (relPath.isBlank()) return null

        val severity = if (level == "e") DiagnosticSeverity.ERROR else DiagnosticSeverity.WARNING
        return ParsedLogItem(relPath, lineNum, colNum, severity, msg)
    }

    // 예: app/src/Main.java:24: error: ';' expected
    private fun parseGenericCompilerLine(line: String, rootMarker: String): ParsedLogItem? {
        val regex = Regex("""^([^\s:]+\.[a-zA-Z0-9]+):(\d+):(?:(\d+):)?\s*(error|warning):\s*(.+)$""", RegexOption.IGNORE_CASE)
        val match = regex.find(line) ?: return null
        val rawPath = match.groupValues[1]
        val lineNum = match.groupValues[2].toIntOrNull() ?: return null
        val colNum = match.groupValues[3].toIntOrNull() ?: 1
        val level = match.groupValues[4].lowercase()
        val msg = match.groupValues[5].trim()

        val relPath = normalizeLogPath(rawPath, rootMarker)
        if (relPath.isBlank()) return null

        val severity = if (level == "error") DiagnosticSeverity.ERROR else DiagnosticSeverity.WARNING
        return ParsedLogItem(relPath, lineNum, colNum, severity, msg)
    }

    private fun normalizeLogPath(rawPath: String, rootMarker: String): String {
        var cleaned = rawPath.replace('\\', '/')
        if (cleaned.startsWith("https://preview.akashic.local/project/")) {
            cleaned = cleaned.removePrefix("https://preview.akashic.local/project/")
        }
        if (rootMarker.isNotBlank()) {
            val normMarker = rootMarker.replace('\\', '/').trimEnd('/') + "/"
            val idx = cleaned.indexOf(normMarker)
            if (idx >= 0) {
                cleaned = cleaned.substring(idx + normMarker.length)
            }
        }
        return cleaned.trimStart('/')
    }
}
