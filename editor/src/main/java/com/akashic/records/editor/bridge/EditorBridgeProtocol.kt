package com.akashic.records.editor.bridge

import org.json.JSONObject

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
        val json = JSONObject()
        json.put("action", action.name)
        json.put("projectId", projectId)
        if (relativePath != null) json.put("relativePath", relativePath)
        if (content != null) json.put("content", content)
        if (language != null) json.put("language", language)
        if (cursorLine != null) json.put("cursorLine", cursorLine)
        if (cursorColumn != null) json.put("cursorColumn", cursorColumn)
        if (scrollOffsetY != null) json.put("scrollOffsetY", scrollOffsetY)
        if (errorMessage != null) json.put("errorMessage", errorMessage)
        return json.toString()
    }
}

/**
 * WebViewCompat.addWebMessageListener 수신 메시지의 출처, 메인 프레임 여부, 프로젝트 경계 및 경로 안전성을 검증합니다.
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

        // 3. JSON 구조 및 화이트리스트 액션 파싱
        val json = runCatching { JSONObject(rawPayload) }.getOrElse {
            return ValidationOutcome.Rejected("잘못된 JSON 메시지 형식입니다.")
        }

        val actionName = json.optString("action", "")
        val action = runCatching { EditorBridgeAction.valueOf(actionName) }.getOrElse {
            return ValidationOutcome.Rejected("허용되지 않은 브리지 액션입니다: $actionName")
        }

        // 4. 활성 프로젝트 경계 검증
        val msgProjectId = json.optString("projectId", "")
        if (msgProjectId.isBlank() || msgProjectId != expectedProjectId) {
            return ValidationOutcome.Rejected("활성 프로젝트 ID와 일치하지 않는 메시지입니다.")
        }

        // 5. 파일 경로가 포함된 경우 경로 이탈(../, 절대 경로) 차단
        val relPath = if (json.has("relativePath") && !json.isNull("relativePath")) {
            json.optString("relativePath", "")
        } else {
            null
        }

        if (relPath != null && !isSafeProjectRelativePath(relPath)) {
            return ValidationOutcome.Rejected("프로젝트 외부 또는 비정상 경로 접근이 차단되었습니다: $relPath")
        }

        val message = EditorBridgeMessage(
            action = action,
            projectId = msgProjectId,
            relativePath = relPath,
            content = if (json.has("content") && !json.isNull("content")) json.optString("content") else null,
            language = if (json.has("language") && !json.isNull("language")) json.optString("language") else null,
            cursorLine = if (json.has("cursorLine")) json.optInt("cursorLine", 1) else null,
            cursorColumn = if (json.has("cursorColumn")) json.optInt("cursorColumn", 1) else null,
            scrollOffsetY = if (json.has("scrollOffsetY")) json.optInt("scrollOffsetY", 0) else null,
            errorMessage = if (json.has("errorMessage") && !json.isNull("errorMessage")) json.optString("errorMessage") else null
        )

        return ValidationOutcome.Accepted(message)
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
