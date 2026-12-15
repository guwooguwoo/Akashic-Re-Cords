package com.akashic.records.analysis.staticcheck

import com.akashic.records.analysis.diagnostic.DiagnosticHub
import com.akashic.records.core.model.Diagnostic
import com.akashic.records.core.model.DiagnosticSeverity
import com.akashic.records.core.model.DiagnosticSource
import java.util.UUID

/**
 * 외부 서버 없이 오프라인 기기에서 즉시 실행되는 경량 정적 분석 엔진 (명세서 10장).
 * 모든 결과는 DiagnosticSource.STATIC_ANALYSIS로 구분됩니다.
 */
class OfflineStaticAnalyzer {

    fun analyzeFile(
        projectId: String,
        fileRelativePath: String,
        content: String,
        fileVersion: Long
    ): List<Diagnostic> {
        val now = System.currentTimeMillis()
        val results = mutableListOf<Diagnostic>()
        val ext = fileRelativePath.substringAfterLast('.', "").lowercase()

        // 1. 괄호 및 문자열 리터럴 짝 검증 (공통 코드/설정 파일)
        if (ext in CODE_OR_CONFIG_EXTENSIONS) {
            results.addAll(checkDelimitersAndStrings(projectId, fileRelativePath, content, fileVersion, now))
        }

        // 2. JSON 구문 검증
        if (ext == "json") {
            results.addAll(checkJsonSyntax(projectId, fileRelativePath, content, fileVersion, now))
        }

        // 3. HTML / XML 태그 균형 검증
        if (ext in MARKUP_EXTENSIONS) {
            results.addAll(checkMarkupTags(projectId, fileRelativePath, content, fileVersion, now))
        }

        // 4. TODO / FIXME 주석 마커 수집
        results.addAll(collectTodoMarkers(projectId, fileRelativePath, content, fileVersion, now))

        return results.distinctBy { it.fingerprint }
    }

    private fun checkDelimitersAndStrings(
        projectId: String,
        fileRelativePath: String,
        content: String,
        fileVersion: Long,
        timestamp: Long
    ): List<Diagnostic> {
        data class OpenToken(val ch: Char, val line: Int, val col: Int)

        val stack = ArrayDeque<OpenToken>()
        val diagnostics = mutableListOf<Diagnostic>()
        var line = 1
        var col = 1
        var i = 0
        var inLineComment = false
        var inBlockComment = false
        var stringQuote: Char? = null
        var stringStartLine = 1
        var stringStartCol = 1

        while (i < content.length) {
            val c = content[i]
            val next = content.getOrNull(i + 1)

            if (c == '\n') {
                if (stringQuote != null && stringQuote != '`') {
                    diagnostics.add(
                        createDiagnostic(
                            projectId, fileRelativePath, stringStartLine, stringStartCol,
                            DiagnosticSeverity.ERROR,
                            "닫히지 않은 문자열 리터럴($stringQuote)입니다.",
                            fileVersion, timestamp
                        )
                    )
                    stringQuote = null
                }
                inLineComment = false
                line++
                col = 1
                i++
                continue
            }

            if (inLineComment) {
                col++
                i++
                continue
            }

            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false
                    col += 2
                    i += 2
                } else {
                    col++
                    i++
                }
                continue
            }

            if (stringQuote != null) {
                if (c == '\\') {
                    col += 2
                    i += 2
                    continue
                }
                if (c == stringQuote) {
                    stringQuote = null
                }
                col++
                i++
                continue
            }

            // 주석 시작 판별
            if (c == '/' && next == '/') {
                inLineComment = true
                col += 2
                i += 2
                continue
            }
            if (c == '/' && next == '*') {
                inBlockComment = true
                col += 2
                i += 2
                continue
            }

            // 문자열 시작 판별
            if (c == '"' || c == '\'' || c == '`') {
                stringQuote = c
                stringStartLine = line
                stringStartCol = col
                col++
                i++
                continue
            }

            // 여는/닫는 괄호 판별
            when (c) {
                '(', '{', '[' -> stack.addLast(OpenToken(c, line, col))
                ')', '}', ']' -> {
                    val expectedOpen = matchingOpen(c)
                    val top = stack.lastOrNull()
                    if (top == null) {
                        diagnostics.add(
                            createDiagnostic(
                                projectId, fileRelativePath, line, col,
                                DiagnosticSeverity.ERROR,
                                "대응하는 여는 괄호 없이 닫는 괄호 '$c'가 나타났습니다.",
                                fileVersion, timestamp
                            )
                        )
                    } else if (top.ch != expectedOpen) {
                        diagnostics.add(
                            createDiagnostic(
                                projectId, fileRelativePath, line, col,
                                DiagnosticSeverity.ERROR,
                                "괄호 짝이 일치하지 않습니다: '${top.ch}'(${top.line}행)에 대해 '$c'가 발견되었습니다.",
                                fileVersion, timestamp
                            )
                        )
                        stack.removeLast()
                    } else {
                        stack.removeLast()
                    }
                }
            }

            col++
            i++
        }

        if (stringQuote != null) {
            diagnostics.add(
                createDiagnostic(
                    projectId, fileRelativePath, stringStartLine, stringStartCol,
                    DiagnosticSeverity.ERROR,
                    "파일 끝까지 닫히지 않은 문자열 리터럴($stringQuote)입니다.",
                    fileVersion, timestamp
                )
            )
        }

        while (stack.isNotEmpty()) {
            val unclosed = stack.removeLast()
            diagnostics.add(
                createDiagnostic(
                    projectId, fileRelativePath, unclosed.line, unclosed.col,
                    DiagnosticSeverity.ERROR,
                    "닫히지 않은 여는 괄호 '${unclosed.ch}'가 남아 있습니다.",
                    fileVersion, timestamp
                )
            )
        }

        return diagnostics
    }

    private fun checkJsonSyntax(
        projectId: String,
        fileRelativePath: String,
        content: String,
        fileVersion: Long,
        timestamp: Long
    ): List<Diagnostic> {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            return listOf(
                createDiagnostic(
                    projectId, fileRelativePath, 1, 1,
                    DiagnosticSeverity.ERROR,
                    "JSON 파일 내용이 비어 있습니다.",
                    fileVersion, timestamp
                )
            )
        }
        if ((!trimmed.startsWith("{") || !trimmed.endsWith("}")) &&
            (!trimmed.startsWith("[") || !trimmed.endsWith("]"))
        ) {
            return listOf(
                createDiagnostic(
                    projectId, fileRelativePath, 1, 1,
                    DiagnosticSeverity.ERROR,
                    "JSON 루트는 객체('{...}') 또는 배열('[...]')이어야 합니다.",
                    fileVersion, timestamp
                )
            )
        }
        return emptyList()
    }

    private fun checkMarkupTags(
        projectId: String,
        fileRelativePath: String,
        content: String,
        fileVersion: Long,
        timestamp: Long
    ): List<Diagnostic> {
        data class TagInfo(val name: String, val line: Int, val col: Int)

        val stack = ArrayDeque<TagInfo>()
        val diagnostics = mutableListOf<Diagnostic>()
        val tagRegex = Regex("<(/?)([a-zA-Z][a-zA-Z0-9:-]*)([^<>]*?)(/?)>")

        for (match in tagRegex.findAll(content)) {
            val isClosing = match.groupValues[1] == "/"
            val tagName = match.groupValues[2].lowercase()
            val isSelfClosing = match.groupValues[4] == "/" || tagName in HTML_VOID_TAGS

            val prefix = content.substring(0, match.range.first)
            val line = prefix.count { it == '\n' } + 1
            val col = match.range.first - prefix.lastIndexOf('\n')

            if (isSelfClosing && !isClosing) continue

            if (!isClosing) {
                stack.addLast(TagInfo(tagName, line, col))
            } else {
                val top = stack.lastOrNull()
                if (top == null) {
                    diagnostics.add(
                        createDiagnostic(
                            projectId, fileRelativePath, line, col,
                            DiagnosticSeverity.ERROR,
                            "여는 태그 없이 닫는 태그 </$tagName>가 발견되었습니다.",
                            fileVersion, timestamp
                        )
                    )
                } else if (top.name != tagName) {
                    diagnostics.add(
                        createDiagnostic(
                            projectId, fileRelativePath, line, col,
                            DiagnosticSeverity.ERROR,
                            "태그 짝 불일치: <${top.name}>(${top.line}행)이 닫히기 전에 </$tagName>가 나왔습니다.",
                            fileVersion, timestamp
                        )
                    )
                    stack.removeLast()
                } else {
                    stack.removeLast()
                }
            }
        }

        while (stack.isNotEmpty()) {
            val unclosed = stack.removeLast()
            diagnostics.add(
                createDiagnostic(
                    projectId, fileRelativePath, unclosed.line, unclosed.col,
                    DiagnosticSeverity.WARNING,
                    "닫히지 않은 태그 <${unclosed.name}>가 있습니다.",
                    fileVersion, timestamp
                )
            )
        }

        return diagnostics
    }

    private fun collectTodoMarkers(
        projectId: String,
        fileRelativePath: String,
        content: String,
        fileVersion: Long,
        timestamp: Long
    ): List<Diagnostic> {
        val list = mutableListOf<Diagnostic>()
        content.lines().forEachIndexed { idx, lineText ->
            val todoIdx = lineText.indexOf("TODO")
            val fixmeIdx = lineText.indexOf("FIXME")
            val foundIdx = listOf(todoIdx, fixmeIdx).filter { it >= 0 }.minOrNull()
            if (foundIdx != null) {
                list.add(
                    createDiagnostic(
                        projectId = projectId,
                        fileRelativePath = fileRelativePath,
                        line = idx + 1,
                        column = foundIdx + 1,
                        severity = DiagnosticSeverity.INFO,
                        message = lineText.substring(foundIdx).trim(),
                        fileVersion = fileVersion,
                        timestamp = timestamp
                    )
                )
            }
        }
        return list
    }

    private fun matchingOpen(closing: Char): Char = when (closing) {
        ')' -> '('
        '}' -> '{'
        ']' -> '['
        else -> closing
    }

    private fun createDiagnostic(
        projectId: String,
        fileRelativePath: String,
        line: Int,
        column: Int,
        severity: DiagnosticSeverity,
        message: String,
        fileVersion: Long,
        timestamp: Long
    ): Diagnostic {
        val safeLine = line.coerceAtLeast(1)
        val safeCol = column.coerceAtLeast(1)
        return Diagnostic(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            fileRelativePath = fileRelativePath,
            line = safeLine,
            column = safeCol,
            severity = severity,
            message = message,
            source = DiagnosticSource.STATIC_ANALYSIS,
            fileVersion = fileVersion,
            fingerprint = DiagnosticHub.computeFingerprint(
                projectId, fileRelativePath, DiagnosticSource.STATIC_ANALYSIS, safeLine, safeCol, message
            ),
            createdAtEpochMillis = timestamp
        )
    }

    companion object {
        private val CODE_OR_CONFIG_EXTENSIONS = setOf(
            "kt", "kts", "java", "js", "ts", "jsx", "tsx", "css", "json", "gradle"
        )
        private val MARKUP_EXTENSIONS = setOf("html", "htm", "xml")
        private val HTML_VOID_TAGS = setOf(
            "area", "base", "br", "col", "embed", "hr", "img", "input",
            "link", "meta", "param", "source", "track", "wbr"
        )
    }
}
