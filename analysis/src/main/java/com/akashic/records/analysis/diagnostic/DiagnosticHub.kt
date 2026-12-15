package com.akashic.records.analysis.diagnostic

import com.akashic.records.core.model.Diagnostic
import com.akashic.records.core.model.DiagnosticSeverity
import com.akashic.records.core.model.DiagnosticSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.MessageDigest
import java.nio.charset.StandardCharsets

/**
 * 정적 분석(STATIC_ANALYSIS), 빌드·실행(BUILD_RUNTIME), AI 추론(AI_INFERENCE) 진단을
 * 출처별로 엄격히 구분하고 파일 버전 변경 시 구버전 진단을 자동 만료 처리하는 통합 허브 (명세서 10장).
 */
class DiagnosticHub {

    private val _diagnosticsFlow = MutableStateFlow<List<Diagnostic>>(emptyList())
    val diagnosticsFlow: StateFlow<List<Diagnostic>> = _diagnosticsFlow.asStateFlow()

    /**
     * 특정 프로젝트·파일·출처의 진단 목록을 최신 파일 버전 기준으로 원자적 교체합니다.
     */
    fun replaceDiagnosticsForSource(
        projectId: String,
        fileRelativePath: String,
        source: DiagnosticSource,
        fileVersion: Long,
        incoming: List<Diagnostic>
    ) {
        val deduplicatedIncoming = incoming
            .filter { it.projectId == projectId && it.fileRelativePath == fileRelativePath && it.source == source }
            .map { it.copy(fileVersion = fileVersion) }
            .distinctBy { it.fingerprint }

        _diagnosticsFlow.update { current ->
            val retained = current.filterNot { existing ->
                existing.projectId == projectId &&
                    existing.fileRelativePath == fileRelativePath &&
                    (existing.source == source || existing.fileVersion < fileVersion)
            }
            sortDiagnostics(retained + deduplicatedIncoming)
        }
    }

    /**
     * 빌드 로그 등 여러 파일에 걸친 진단을 일괄 반영합니다.
     */
    fun publishBatch(diagnostics: List<Diagnostic>) {
        if (diagnostics.isEmpty()) return
        _diagnosticsFlow.update { current ->
            val byFingerprint = LinkedHashMap<String, Diagnostic>()
            for (item in current) {
                byFingerprint[item.fingerprint] = item
            }
            for (item in diagnostics) {
                byFingerprint[item.fingerprint] = item
            }
            sortDiagnostics(byFingerprint.values.toList())
        }
    }

    /**
     * 파일이 수정되어 새 버전이 되었을 때 구버전 진단 항목을 즉시 제거합니다.
     */
    fun invalidateStaleDiagnostics(projectId: String, fileRelativePath: String, currentFileVersion: Long) {
        _diagnosticsFlow.update { current ->
            current.filterNot {
                it.projectId == projectId &&
                    it.fileRelativePath == fileRelativePath &&
                    it.fileVersion < currentFileVersion
            }
        }
    }

    fun getDiagnosticsForProject(
        projectId: String,
        sourceFilter: DiagnosticSource? = null,
        severityFilter: DiagnosticSeverity? = null
    ): List<Diagnostic> {
        return _diagnosticsFlow.value.filter { d ->
            d.projectId == projectId &&
                (sourceFilter == null || d.source == sourceFilter) &&
                (severityFilter == null || d.severity == severityFilter)
        }
    }

    fun clearProject(projectId: String) {
        _diagnosticsFlow.update { current -> current.filterNot { it.projectId == projectId } }
    }

    private fun sortDiagnostics(list: List<Diagnostic>): List<Diagnostic> {
        return list.sortedWith(
            compareBy<Diagnostic> { severityRank(it.severity) }
                .thenBy { it.fileRelativePath }
                .thenBy { it.line }
                .thenBy { it.column }
        )
    }

    private fun severityRank(severity: DiagnosticSeverity): Int = when (severity) {
        DiagnosticSeverity.ERROR -> 0
        DiagnosticSeverity.WARNING -> 1
        DiagnosticSeverity.INFO -> 2
    }

    companion object {
        fun computeFingerprint(
            projectId: String,
            fileRelativePath: String,
            source: DiagnosticSource,
            line: Int,
            column: Int,
            message: String
        ): String {
            val raw = "$projectId|$fileRelativePath|${source.name}|$line:$column|$message"
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(raw.toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(24)
        }
    }
}
