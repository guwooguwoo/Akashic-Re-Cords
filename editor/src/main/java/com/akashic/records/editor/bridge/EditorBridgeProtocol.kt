package com.akashic.records.editor.bridge

/**
 * CodeMirror 6 WebView와 Android 네이티브 간 허용된 메시지 액션 화이트리스트 (명세서 6.4항).
 */
enum class EditorBridgeAction {
    EDITOR_READY,
    OPEN_FILE,
    CONTENT_CHANGED,
    SAVE_REQUEST,
    SAVE_COMPLETED,
    VIEWPORT_CHANGED,
    EDITOR_ERROR
}

data class EditorBridgeMessage(
    val action: EditorBridgeAction,
    val projectId: String,
    val relativePath: String? = null,
    val content: String? = null,
    val language: String? = null,
    val cursorLine: Int? = null,
    val cursorColumn: Int? = null,
    val scrollOffsetY: Int? = null,
    val errorMessage: String? = null
) {
    fun toJsonString(): String {
        val fields = mutableListOf<String>()
        fields.add("\"action\":\"${escapeJson(action.name)}\"")
        fields.add("\"projectId\":\"${escapeJson(projectId)}\"")
        if (relativePath != null) fields.add("\"relativePath\":\"${escapeJson(relativePath)}\"")
        if (content != null) fields.add("\"content\":\"${escapeJson(content)}\"")
        if (language != null) fields.add("\"language\":\"${escapeJson(language)}\"")
        if (cursorLine != null) fields.add("\"cursorLine\":$cursorLine")
        if (cursorColumn != null) fields.add("\"cursorColumn\":$cursorColumn")
        if (scrollOffsetY != null) fields.add("\"scrollOffsetY\":$scrollOffsetY")
        if (errorMessage != null) fields.add("\"errorMessage\":\"${escapeJson(errorMessage)}\"")
        return "{${fields.joinToString(",")}}"
    }

    companion object {
        private fun escapeJson(value: String): String = buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }
    }
}

/**
 * WebViewCompat.addWebMessageListener 수신 메시지의 출처, 메인 프레임 여부, 프로젝트 경계 및 경로 안전성을 검증합니다.
 * 순수 Kotlin JSON 파서를 사용하여 Android 런타임과 JVM 단위 테스트 모두에서 외부 의존성 없이 동작합니다.
 */
class EditorBridgeSecurityValidator(
    private val allowedOrigin: String = DEFAULT_ALLOWED_ORIGIN
) {

    sealed interface ValidationOutcome {
        data class Accepted(val message: EditorBridgeMessage) : ValidationOutcome
        data class Rejected(val reason: String) : ValidationOutcome
    }

    fun validateIncomingMessage(
        rawPayload: String,
        sourceOrigin: String,
        isMainFrame: Boolean,
        expectedProjectId: String
    ): ValidationOutcome {
        // 1. 메인 프레임 검증 (하위 iframe 차단)
        if (!isMainFrame) {
            return ValidationOutcome.Rejected("하위 프레임(iframe)에서 전송된 브리지 메시지는 차단됩니다.")
        }

        // 2. 단일 허용 출처 검증
        if (sourceOrigin != allowedOrigin) {
            return ValidationOutcome.Rejected("허용되지 않은 출처(origin)입니다: $sourceOrigin")
        }

        // 3. JSON 객체 파싱 및 화이트리스트 액션 검증
        val parsed = parseFlatJsonObject(rawPayload)
            ?: return ValidationOutcome.Rejected("잘못된 JSON 메시지 형식입니다.")

        val actionName = parsed["action"] as? String ?: ""
        val action = runCatching { EditorBridgeAction.valueOf(actionName) }.getOrElse {
            return ValidationOutcome.Rejected("허용되지 않은 브리지 액션입니다: $actionName")
        }

        // 4. 활성 프로젝트 경계 검증
        val msgProjectId = parsed["projectId"] as? String ?: ""
        if (msgProjectId.isBlank() || msgProjectId != expectedProjectId) {
            return ValidationOutcome.Rejected("활성 프로젝트 ID와 일치하지 않는 메시지입니다.")
        }

        // 5. 파일 경로가 포함된 경우 경로 이탈(../, 절대 경로) 차단
        val relPath = parsed["relativePath"] as? String
        if (relPath != null && !isSafeProjectRelativePath(relPath)) {
            return ValidationOutcome.Rejected("프로젝트 외부 또는 비정상 경로 접근이 차단되었습니다: $relPath")
        }

        val message = EditorBridgeMessage(
            action = action,
            projectId = msgProjectId,
            relativePath = relPath,
            content = parsed["content"] as? String,
            language = parsed["language"] as? String,
            cursorLine = (parsed["cursorLine"] as? Number)?.toInt(),
            cursorColumn = (parsed["cursorColumn"] as? Number)?.toInt(),
            scrollOffsetY = (parsed["scrollOffsetY"] as? Number)?.toInt(),
            errorMessage = parsed["errorMessage"] as? String
        )

        return ValidationOutcome.Accepted(message)
    }

    private fun parseFlatJsonObject(raw: String): Map<String, Any?>? {
        val text = raw.trim()
        if (!text.startsWith("{") || !text.endsWith("}")) return null
        val result = LinkedHashMap<String, Any?>()
        var idx = 1
        val end = text.length - 1

        fun skipWs() {
            while (idx < end && text[idx].isWhitespace()) idx++
        }

        fun readString(): String? {
            if (idx >= end || text[idx] != '"') return null
            idx++ // skip opening quote
            val sb = StringBuilder()
            while (idx < end) {
                val c = text[idx++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    if (idx >= end) return null
                    when (val esc = text[idx++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'u' -> {
                            if (idx + 4 > end) return null
                            val hex = text.substring(idx, idx + 4)
                            val code = hex.toIntOrNull(16) ?: return null
                            sb.append(code.toChar())
                            idx += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return null
        }

        skipWs()
        if (idx == end) return result

        while (idx < end) {
            skipWs()
            val key = readString() ?: return null
            skipWs()
            if (idx >= end || text[idx] != ':') return null
            idx++ // skip ':'
            skipWs()
            if (idx >= end) return null

            val value: Any? = when {
                text[idx] == '"' -> readString() ?: return null
                text.startsWith("null", idx) -> {
                    idx += 4
                    null
                }
                text.startsWith("true", idx) -> {
                    idx += 4
                    true
                }
                text.startsWith("false", idx) -> {
                    idx += 5
                    false
                }
                text[idx] == '-' || text[idx].isDigit() -> {
                    val startNum = idx
                    if (text[idx] == '-') idx++
                    while (idx < end && (text[idx].isDigit() || text[idx] == '.')) idx++
                    val numStr = text.substring(startNum, idx)
                    numStr.toLongOrNull() ?: numStr.toDoubleOrNull() ?: return null
                }
                else -> return null
            }
            result[key] = value
            skipWs()
            if (idx < end) {
                if (text[idx] != ',') return null
                idx++
            }
        }
        return result
    }

    companion object {
        const val VIRTUAL_HOST = "appassets.androidplatform.net"
        const val DEFAULT_ALLOWED_ORIGIN = "https://$VIRTUAL_HOST"
        const val EDITOR_ENTRY_URL = "$DEFAULT_ALLOWED_ORIGIN/assets/editor/index.html"
        const val BRIDGE_JS_OBJECT_NAME = "AkashicEditorBridge"

        fun isSafeProjectRelativePath(path: String): Boolean {
            if (path.isBlank()) return false
            if (path.startsWith("/") || path.startsWith("\\") || path.startsWith("content://")) return false
            val segments = path.replace('\\', '/').split('/')
            return segments.none { it == ".." || it == "." || it.isBlank() }
        }
    }
}
