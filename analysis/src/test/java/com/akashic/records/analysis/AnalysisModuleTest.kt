package com.akashic.records.analysis

import com.akashic.records.analysis.diagnostic.DiagnosticHub
import com.akashic.records.analysis.logparser.BuildAndRuntimeLogParser
import com.akashic.records.analysis.staticcheck.OfflineStaticAnalyzer
import com.akashic.records.core.model.DiagnosticSeverity
import com.akashic.records.core.model.DiagnosticSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnalysisModuleTest {

    @Test
    fun `오프라인 정적 분석기는 괄호와 HTML 태그 불일치를 탐지하고 주석 내 괄호는 무시한다`() {
        val analyzer = OfflineStaticAnalyzer()

        val kotlinCode = """
            // 주석 안의 닫히지 않은 괄호 ( 은 무시되어야 함
            fun broken() {
                val msg = "정상 문자열 { }"
                if (true) {
                    println(msg)
                // 닫는 중괄호 하나 누락
            }
        """.trimIndent()

        val ktDiagnostics = analyzer.analyzeFile("proj-1", "src/Broken.kt", kotlinCode, fileVersion = 1L)
        val errors = ktDiagnostics.filter { it.severity == DiagnosticSeverity.ERROR }
        assertEquals(1, errors.size)
        assertEquals(DiagnosticSource.STATIC_ANALYSIS, errors.first().source)
        assertTrue(errors.first().message.contains("{"))

        val htmlCode = "<div><span>텍스트</div></span>"
        val htmlDiagnostics = analyzer.analyzeFile("proj-1", "index.html", htmlCode, fileVersion = 1L)
        assertTrue(htmlDiagnostics.any { it.severity == DiagnosticSeverity.ERROR && it.message.contains("</span>") })
    }

    @Test
    fun `빌드 로그 파서는 컴파일 오류와 웹 콘솔 오류를 BUILD_RUNTIME 진단으로 변환한다`() {
        val parser = BuildAndRuntimeLogParser()
        val logOutput = """
            > Task :app:compileDebugKotlin FAILED
            e: file:///home/runner/work/MyApp/app/src/MainActivity.kt:14:9: Unresolved reference: unknownCall
            w: file:///home/runner/work/MyApp/app/src/MainActivity.kt:20:13: Parameter 'unused' is never used
        """.trimIndent()

        val parsed = parser.parseBuildLog(
            projectId = "proj-1",
            rawBuildLog = logOutput,
            projectRootMarker = "/home/runner/work/MyApp",
            fileVersions = mapOf("app/src/MainActivity.kt" to 3L)
        )

        assertEquals(2, parsed.size)
        assertEquals("app/src/MainActivity.kt", parsed[0].fileRelativePath)
        assertEquals(14, parsed[0].line)
        assertEquals(9, parsed[0].column)
        assertEquals(DiagnosticSeverity.ERROR, parsed[0].severity)
        assertEquals(DiagnosticSource.BUILD_RUNTIME, parsed[0].source)
        assertEquals(3L, parsed[0].fileVersion)
    }

    @Test
    fun `진단 허브는 파일 버전이 증가하면 구버전 진단을 자동 만료 제거한다`() {
        val hub = DiagnosticHub()
        val analyzer = OfflineStaticAnalyzer()

        val v1Issues = analyzer.analyzeFile("proj-1", "src/App.kt", "fun a() {", fileVersion = 1L)
        hub.replaceDiagnosticsForSource("proj-1", "src/App.kt", DiagnosticSource.STATIC_ANALYSIS, 1L, v1Issues)
        assertEquals(1, hub.getDiagnosticsForProject("proj-1").size)

        // 파일 수정 후 버전 2로 재분석 시 오류가 해결되면 구버전 오류는 사라져야 함
        val v2Issues = analyzer.analyzeFile("proj-1", "src/App.kt", "fun a() {}", fileVersion = 2L)
        hub.replaceDiagnosticsForSource("proj-1", "src/App.kt", DiagnosticSource.STATIC_ANALYSIS, 2L, v2Issues)
        assertEquals(0, hub.getDiagnosticsForProject("proj-1").size)
    }
}
