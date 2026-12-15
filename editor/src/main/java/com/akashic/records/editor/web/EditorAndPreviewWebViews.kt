package com.akashic.records.editor.web

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.akashic.records.editor.bridge.EditorBridgeAction
import com.akashic.records.editor.bridge.EditorBridgeMessage
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import java.io.File

/**
 * 오프라인 CodeMirror/웹 코드 편집기용 보안 WebView Compose 컨테이너 (명세서 6.1, 6.4항).
 * WebViewAssetLoader + WebViewCompat.addWebMessageListener 단일 출처 제한을 적용합니다.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CodeEditorWebViewContainer(
    projectId: String,
    activeFilePath: String?,
    activeFileContent: String,
    language: String,
    scrollOffsetY: Int = 0,
    onValidatedMessage: (EditorBridgeMessage) -> Unit,
    onSecurityOrRuntimeError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val validator = remember { EditorBridgeSecurityValidator() }
    var replyProxyRef by remember { mutableStateOf<JavaScriptReplyProxy?>(null) }
    var isEditorReady by remember { mutableStateOf(false) }

    val assetLoader = remember(context) {
        WebViewAssetLoader.Builder()
            .setDomain(EditorBridgeSecurityValidator.VIRTUAL_HOST)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
    }

    val webView = remember(context) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            settings.allowUniversalAccessFromFileURLs = false

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest
                ): Boolean {
                    // 허용된 가상 에셋 출처 외 외부 내비게이션 전면 차단
                    return request.url.host != EditorBridgeSecurityValidator.VIRTUAL_HOST
                }
            }
        }
    }

    DisposableEffect(webView, projectId) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            onSecurityOrRuntimeError("현재 기기의 WebView가 WEB_MESSAGE_LISTENER를 지원하지 않습니다.")
        } else {
            WebViewCompat.addWebMessageListener(
                webView,
                EditorBridgeSecurityValidator.BRIDGE_JS_OBJECT_NAME,
                setOf(EditorBridgeSecurityValidator.DEFAULT_ALLOWED_ORIGIN)
            ) { _, message, sourceOrigin, isMainFrame, replyProxy ->
                replyProxyRef = replyProxy
                val raw = message.data ?: return@addWebMessageListener
                when (val outcome = validator.validateIncomingMessage(
                    rawPayload = raw,
                    sourceOrigin = sourceOrigin.toString(),
                    isMainFrame = isMainFrame,
                    expectedProjectId = projectId
                )) {
                    is EditorBridgeSecurityValidator.ValidationOutcome.Accepted -> {
                        if (outcome.message.action == EditorBridgeAction.EDITOR_READY) {
                            isEditorReady = true
                        }
                        onValidatedMessage(outcome.message)
                    }
                    is EditorBridgeSecurityValidator.ValidationOutcome.Rejected -> {
                        // EDITOR_READY 초기 핸드셰이크는 projectId가 비어 있을 수 있으므로 허용
                        if (isMainFrame &&
                            sourceOrigin.toString() == EditorBridgeSecurityValidator.DEFAULT_ALLOWED_ORIGIN &&
                            raw.contains("\"EDITOR_READY\"")
                        ) {
                            isEditorReady = true
                        } else {
                            onSecurityOrRuntimeError(outcome.reason)
                        }
                    }
                }
            }
            webView.loadUrl(EditorBridgeSecurityValidator.EDITOR_ENTRY_URL)
        }

        onDispose {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                WebViewCompat.removeWebMessageListener(
                    webView,
                    EditorBridgeSecurityValidator.BRIDGE_JS_OBJECT_NAME
                )
            }
            webView.stopLoading()
            webView.destroy()
        }
    }

    LaunchedEffect(isEditorReady, projectId, activeFilePath, activeFileContent, language, scrollOffsetY) {
        val proxy = replyProxyRef ?: return@LaunchedEffect
        if (!isEditorReady || activeFilePath == null) return@LaunchedEffect

        val openMsg = EditorBridgeMessage(
            action = EditorBridgeAction.OPEN_FILE,
            projectId = projectId,
            relativePath = activeFilePath,
            content = activeFileContent,
            language = language,
            scrollOffsetY = scrollOffsetY
        )
        proxy.postMessage(openMsg.toJsonString())
    }

    AndroidView(
        factory = { webView },
        modifier = modifier
    )
}

data class PreviewConsoleEvent(
    val level: String,
    val message: String,
    val sourceId: String,
    val lineNumber: Int
)

/**
 * 웹 프로젝트 미리보기 전용 격리 WebView (명세서 7.5항 & 브리지 격리 원칙).
 * 어떠한 네이티브 브리지(WebMessageListener / JavascriptInterface)도 노출하지 않습니다.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPreviewWebViewContainer(
    projectRootDir: File,
    entryRelativeHtmlPath: String = "index.html",
    reloadTrigger: Int = 0,
    onConsoleEvent: (PreviewConsoleEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val previewHost = "preview.akashic.local"
    val previewOrigin = "https://$previewHost"

    val assetLoader = remember(projectRootDir) {
        WebViewAssetLoader.Builder()
            .setDomain(previewHost)
            .addPathHandler(
                "/project/",
                WebViewAssetLoader.InternalStoragePathHandler(context, projectRootDir)
            )
            .build()
    }

    val previewWebView = remember(context) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            settings.allowUniversalAccessFromFileURLs = false

            // 네이티브 브리지를 일절 등록하지 않고 단방향 콘솔 오류/로그만 수집
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    if (consoleMessage != null) {
                        onConsoleEvent(
                            PreviewConsoleEvent(
                                level = consoleMessage.messageLevel().name,
                                message = consoleMessage.message(),
                                sourceId = consoleMessage.sourceId() ?: "",
                                lineNumber = consoleMessage.lineNumber()
                            )
                        )
                    }
                    return true
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest
                ): Boolean {
                    return request.url.host != previewHost
                }
            }
        }
    }

    DisposableEffect(previewWebView) {
        onDispose {
            previewWebView.stopLoading()
            previewWebView.destroy()
        }
    }

    LaunchedEffect(projectRootDir, entryRelativeHtmlPath, reloadTrigger) {
        val safeRel = entryRelativeHtmlPath.trimStart('/')
        if (EditorBridgeSecurityValidator.isSafeProjectRelativePath(safeRel)) {
            previewWebView.loadUrl("$previewOrigin/project/$safeRel")
        }
    }

    AndroidView(
        factory = { previewWebView },
        modifier = modifier
    )
}
