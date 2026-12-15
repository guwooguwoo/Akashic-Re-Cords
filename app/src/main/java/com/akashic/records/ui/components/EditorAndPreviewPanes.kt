package com.akashic.records.ui.components

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.editor.bridge.EditorBridgeMessage
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.ui.preview.PreviewViewportPreset
import com.akashic.records.ui.preview.PreviewDeviceCategory
import java.io.File

/**
 * CodeMirror 6 오프라인 에셋 전용 격리 WebView 편집기 (명세서 6.1, 6.4항).
 * - WebViewAssetLoader를 통해 https://appassets.androidplatform.net/assets/editor/index.html 만 로드합니다.
 * - WebViewCompat.addWebMessageListener로 단일 허용 출처와 화이트리스트 액션만 수신합니다.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun IsolatedCodeEditorPane(
    projectId: String,
    activeFilePath: String?,
    content: String,
    bridgeSequence: Int,
    pendingBridgeDispatch: EditorBridgeMessage?,
    onBridgeMessageReceived: (rawPayload: String, sourceOrigin: String, isMainFrame: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var replyProxyRef by remember { mutableStateOf<JavaScriptReplyProxy?>(null) }

    val assetLoader = remember(context) {
        WebViewAssetLoader.Builder()
            .setDomain(EditorBridgeSecurityValidator.VIRTUAL_HOST)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
    }

    LaunchedEffect(bridgeSequence, pendingBridgeDispatch) {
        val msg = pendingBridgeDispatch ?: return@LaunchedEffect
        val json = msg.toJsonString()
        val proxy = replyProxyRef
        if (proxy != null && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            runCatching { proxy.postMessage(json) }
        } else {
            val escaped = json.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n")
            webViewRef?.evaluateJavascript("window.__akashicReceiveNativeMessage && window.__akashicReceiveNativeMessage('$escaped');", null)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                    runCatching {
                        WebViewCompat.removeWebMessageListener(
                            this,
                            EditorBridgeSecurityValidator.BRIDGE_JS_OBJECT_NAME
                        )
                    }
                }
                stopLoading()
                destroy()
            }
            webViewRef = null
            replyProxyRef = null
        }
    }

    if (activeFilePath == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF121417)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "파일 탐색기에서 편집할 파일을 선택하세요.",
                color = Color(0xFF8B949E),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        return
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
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
                        // 편집기 외부 페이지 이동 완전 차단
                        return request.url.host != EditorBridgeSecurityValidator.VIRTUAL_HOST
                    }
                }

                if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                    WebViewCompat.addWebMessageListener(
                        this,
                        EditorBridgeSecurityValidator.BRIDGE_JS_OBJECT_NAME,
                        setOf(EditorBridgeSecurityValidator.DEFAULT_ALLOWED_ORIGIN)
                    ) { _, message, sourceOrigin, isMainFrame, replyProxy ->
                        replyProxyRef = replyProxy
                        val data = message.data ?: return@addWebMessageListener
                        onBridgeMessageReceived(data, sourceOrigin.toString(), isMainFrame)
                    }
                }

                webViewRef = this
                loadUrl(EditorBridgeSecurityValidator.EDITOR_ENTRY_URL)
            }
        }
    )
}

/**
 * 웹 미리보기 & Android UI 모의 미리보기 패널 (명세서 7.5, 7.6항).
 * - 편집기 WebView와 완전히 분리된 별도 Preview WebView를 사용하며, 네이티브 브리지를 일절 등록하지 않습니다.
 */
@Composable
fun IsolatedPreviewPane(
    project: Project?,
    activeFilePath: String?,
    activeFileContent: String,
    preset: PreviewViewportPreset,
    refreshNonce: Int,
    onSelectPreset: (PreviewViewportPreset) -> Unit,
    onRefresh: () -> Unit,
    onJsError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        // 미리보기 상단 컨트롤 바
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = if (project?.type == ProjectType.ANDROID_NATIVE) "Android UI 모의 미리보기" else "웹 미리보기 (격리)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.weight(1f))
            FilterChip(
                selected = preset == PreviewViewportPreset.PHONE_LARGE,
                onClick = { onSelectPreset(PreviewViewportPreset.PHONE_LARGE) },
                label = { Icon(Icons.Default.PhoneAndroid, contentDescription = "모바일") }
            )
            FilterChip(
                selected = preset == PreviewViewportPreset.TABLET_PORTRAIT,
                onClick = { onSelectPreset(PreviewViewportPreset.TABLET_PORTRAIT) },
                label = { Icon(Icons.Default.TabletAndroid, contentDescription = "태블릿") }
            )
            FilterChip(
                selected = preset == PreviewViewportPreset.DESKTOP_WIDE,
                onClick = { onSelectPreset(PreviewViewportPreset.DESKTOP_WIDE) },
                label = { Icon(Icons.Default.Tv, contentDescription = "데스크톱") }
            )
            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = "미리보기 새로고침")
            }
        }

        if (project?.type == ProjectType.ANDROID_NATIVE) {
            AndroidComposeMockPreview(
                fileName = activeFilePath ?: "MainActivity.kt",
                sourceCode = activeFileContent,
                preset = preset,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(12.dp)
            )
        } else {
            IsolatedWebProjectPreview(
                project = project,
                refreshNonce = refreshNonce,
                preset = preset,
                onJsError = onJsError,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(8.dp)
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun IsolatedWebProjectPreview(
    project: Project?,
    refreshNonce: Int,
    preset: PreviewViewportPreset,
    onJsError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val rootPath = (project?.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath
    val projectDir = remember(rootPath) { rootPath?.let { File(it) } }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val previewHost = "preview.akashic.local"
    val previewBaseUrl = "https://$previewHost/index.html"

    val assetLoader = remember(projectDir) {
        if (projectDir != null && projectDir.exists()) {
            WebViewAssetLoader.Builder()
                .setDomain(previewHost)
                .addPathHandler("/", WebViewAssetLoader.InternalStoragePathHandler(
                    // 앱 내부 프로젝트 디렉터리만 격리 마운트
                    android.app.Application(),
                    projectDir
                ))
                .build()
        } else {
            null
        }
    }

    LaunchedEffect(refreshNonce, rootPath) {
        webViewRef?.loadUrl(previewBaseUrl)
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    val frameWidthModifier = when (preset.category) {
        PreviewDeviceCategory.PHONE -> Modifier.width((preset.widthDp ?: 412).dp)
        PreviewDeviceCategory.FOLDABLE -> Modifier.width((preset.widthDp ?: 673).dp)
        PreviewDeviceCategory.TABLET -> Modifier.width((preset.widthDp ?: 800).dp)
        PreviewDeviceCategory.DESKTOP -> Modifier.width((preset.widthDp ?: 1440).dp)
        PreviewDeviceCategory.RESPONSIVE -> Modifier.fillMaxWidth()
    }
    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        Surface(
            modifier = frameWidthModifier
                .fillMaxHeight()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
            shape = RoundedCornerShape(8.dp),
            tonalElevation = 2.dp
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        // 네이티브 브리지(addJavascriptInterface / addWebMessageListener) 일절 등록 금지
                        settings.javaScriptEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        @Suppress("DEPRECATION")
                        settings.allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        settings.allowUniversalAccessFromFileURLs = false

                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                                if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                    onJsError("${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})")
                                }
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView,
                                request: WebResourceRequest
                            ): WebResourceResponse? {
                                if (request.url.host != previewHost || projectDir == null) return null
                                val rel = request.url.path?.trimStart('/')?.ifBlank { "index.html" } ?: "index.html"
                                val target = File(projectDir, rel).canonicalFile
                                if (!target.path.startsWith(projectDir.canonicalPath) || !target.isFile) {
                                    return null
                                }
                                val mime = when (target.extension.lowercase()) {
                                    "html", "htm" -> "text/html"
                                    "css" -> "text/css"
                                    "js" -> "application/javascript"
                                    "json" -> "application/json"
                                    "svg" -> "image/svg+xml"
                                    "png" -> "image/png"
                                    else -> "text/plain"
                                }
                                return WebResourceResponse(mime, "UTF-8", target.inputStream())
                            }
                        }

                        webViewRef = this
                        loadUrl(previewBaseUrl)
                    }
                }
            )
        }
    }
}

/**
 * 명세서 7.6항: 실제 APK 빌드/실행과 명확히 구분되는 Android Compose UI 모의 미리보기.
 */
@Composable
private fun AndroidComposeMockPreview(
    fileName: String,
    sourceCode: String,
    preset: PreviewViewportPreset,
    modifier: Modifier = Modifier
) {
    var mockInputText by remember { mutableStateOf("") }
    var mockClickCount by remember { mutableIntStateOf(0) }

    val extractedStrings = remember(sourceCode) {
        Regex("\"([^\"]{1,60})\"").findAll(sourceCode)
            .map { it.groupValues[1] }
            .filterNot { it.startsWith("com.") || it.contains("/") }
            .distinct()
            .take(5)
            .toList()
    }

    val widthMod = when (preset.category) {
        PreviewDeviceCategory.PHONE -> Modifier.width((preset.widthDp ?: 412).dp)
        PreviewDeviceCategory.FOLDABLE -> Modifier.width((preset.widthDp ?: 673).dp)
        PreviewDeviceCategory.TABLET -> Modifier.width((preset.widthDp ?: 800).dp)
        PreviewDeviceCategory.DESKTOP -> Modifier.width((preset.widthDp ?: 1440).dp)
        PreviewDeviceCategory.RESPONSIVE -> Modifier.fillMaxWidth()
    }

    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        Surface(
            modifier = widthMod
                .fillMaxHeight()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 3.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "모의 미리보기 (실제 APK 실행과 구분됨) — $fileName",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                if (extractedStrings.isEmpty()) {
                    Text(
                        text = "코드 내 Text/Button 문자열이 감지되면 모의 UI 요소가 표시됩니다.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    extractedStrings.forEach { label ->
                        Text(text = label, style = MaterialTheme.typography.titleMedium)
                    }
                }
                OutlinedTextField(
                    value = mockInputText,
                    onValueChange = { mockInputText = it },
                    label = { Text("모의 입력창 (TextField)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = { mockClickCount++ }) {
                    Text("모의 버튼 상호작용 ($mockClickCount 회)")
                }
            }
        }
    }
}
