package com.akashic.records.ui.components

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Monitor
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.akashic.records.core.model.Diagnostic
import com.akashic.records.core.model.DiagnosticSeverity
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.editor.bridge.EditorBridgeMessage
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.ui.ConsoleLogEntry
import com.akashic.records.ui.theme.AkashicTheme
import java.io.File

/**
 * MiniHub 스타일 코드 편집기 영역:
 * 상단 파일 탭바 -> 접이식 검색바 -> 격리된 CodeMirror 6 WebView -> 커서/진단 바 -> 모바일 심볼 툴바
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MiniHubEditorPane(
    activeProject: Project?,
    openTabs: List<String>,
    dirtyTabs: Set<String>,
    activeFilePath: String?,
    activeFileContent: String,
    saveStatusText: String,
    isSaving: Boolean,
    isFindBarOpen: Boolean,
    findQuery: String,
    cursorLine: Int,
    cursorColumn: Int,
    diagnostics: List<Diagnostic>,
    selectedDiagnosticIndex: Int,
    bridgeSequence: Int,
    pendingBridgeDispatch: EditorBridgeMessage?,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onToggleFindBar: () -> Unit,
    onUpdateFindQuery: (String) -> Unit,
    onFindNext: () -> Unit,
    onClearEditor: () -> Unit,
    onInsertSymbol: (String, Int) -> Unit,
    onJumpError: (Int) -> Unit,
    onBridgeMessageReceived: (String, String, Boolean) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AkashicTheme.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var replyProxy by remember { mutableStateOf<JavaScriptReplyProxy?>(null) }
    var isEditorReady by remember { mutableStateOf(false) }

    val errorDiagnostics = remember(diagnostics) {
        diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.editorBg)
    ) {
        // 1. MiniHub 상단 파일 탭 바 (.editor-tabs-bar)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(colors.editorSidebar)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                openTabs.forEach { path ->
                    val isSelected = path == activeFilePath
                    val isDirty = path in dirtyTabs
                    val fileName = path.substringAfterLast('/')

                    Surface(
                        onClick = { onSelectTab(path) },
                        color = if (isSelected) colors.editorBg else Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) colors.editorBorder else Color.Transparent
                        ),
                        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = null,
                                tint = fileExtAccentColor(fileName),
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = fileName,
                                color = if (isSelected) colors.editorText else colors.editorMuted,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                            if (isDirty) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(colors.amber)
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "탭 닫기",
                                tint = colors.editorMuted,
                                modifier = Modifier
                                    .size(12.dp)
                                    .clickable { onCloseTab(path) }
                            )
                        }
                    }
                }
            }

            // 저장 상태 뱃지
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (isSaving) colors.amber else colors.green)
                )
                Text(
                    text = saveStatusText,
                    color = colors.editorMuted,
                    fontSize = 9.sp,
                    maxLines = 1
                )
            }

            // 검색 / 복사 / 전체 지우기 액션
            IconButton(onClick = onToggleFindBar, modifier = Modifier.size(26.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = "코드 검색",
                    tint = if (isFindBarOpen) colors.editorAccent else colors.editorMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(activeFileContent))
                    onNotify("코드를 클립보드에 복사했습니다.")
                },
                modifier = Modifier.size(26.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "전체 복사",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
            IconButton(onClick = onClearEditor, modifier = Modifier.size(26.dp)) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "내용 비우기",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)

        // 2. 접이식 코드 검색 바 (.editor-find-bar)
        if (isFindBarOpen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.editorHeader)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = findQuery,
                    onValueChange = onUpdateFindQuery,
                    placeholder = { Text("코드 내 텍스트 검색…", fontSize = 11.sp, color = colors.editorMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.editorAccent,
                        unfocusedBorderColor = colors.editorBorder,
                        focusedTextColor = colors.editorText,
                        unfocusedTextColor = colors.editorText
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                )
                Surface(
                    onClick = onFindNext,
                    color = colors.editorAccent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, colors.editorAccent.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "다음 찾기",
                        color = colors.editorAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                IconButton(onClick = onToggleFindBar, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "검색 닫기",
                        tint = colors.editorMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
        }

        // 3. 오프라인 CodeMirror 6 격리 WebView (.cm-scroller)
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
                        return request.url.host != EditorBridgeSecurityValidator.VIRTUAL_HOST
                    }
                }
            }
        }

        DisposableEffect(webView) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                WebViewCompat.addWebMessageListener(
                    webView,
                    EditorBridgeSecurityValidator.BRIDGE_JS_OBJECT_NAME,
                    setOf(EditorBridgeSecurityValidator.DEFAULT_ALLOWED_ORIGIN)
                ) { _, message, sourceOrigin, isMainFrame, proxy ->
                    replyProxy = proxy
                    val data = message.data ?: return@addWebMessageListener
                    if (data.contains("\"EDITOR_READY\"")) {
                        isEditorReady = true
                    }
                    onBridgeMessageReceived(data, sourceOrigin.toString(), isMainFrame)
                }
            }
            webView.loadUrl(EditorBridgeSecurityValidator.EDITOR_ENTRY_URL)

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

        LaunchedEffect(isEditorReady, bridgeSequence, pendingBridgeDispatch) {
            val payload = pendingBridgeDispatch ?: return@LaunchedEffect
            val proxy = replyProxy ?: return@LaunchedEffect
            if (isEditorReady) {
                proxy.postMessage(payload.toJsonString())
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (activeFilePath == null) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Code,
                        contentDescription = null,
                        tint = colors.editorMuted,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "좌측 탐색기에서 편집할 파일을 선택하세요",
                        color = colors.editorMuted,
                        fontSize = 12.sp
                    )
                }
            } else {
                AndroidView(
                    factory = { webView },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 4. 커서 좌표 및 오류 점프 미니 바
        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .background(colors.editorSidebar)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Ln $cursorLine, Col $cursorColumn",
                color = colors.editorMuted,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = activeFilePath?.substringAfterLast('.')?.uppercase() ?: "TXT",
                color = colors.editorAccent,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(Modifier.weight(1f))
            if (errorDiagnostics.isNotEmpty()) {
                Surface(
                    onClick = { onJumpError(1) },
                    color = colors.red.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = "오류 ${errorDiagnostics.size}건 (${selectedDiagnosticIndex + 1}/${errorDiagnostics.size}) ▾",
                        color = colors.red,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
            } else {
                Text(
                    text = "구문 정상",
                    color = colors.green,
                    fontSize = 9.sp
                )
            }
        }

        // 5. MiniHub 모바일 코드 기호 툴바 (.mobile-symbol-bar)
        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(colors.editorHeader)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val symbols = listOf(
                "Tab" to ("  " to 0),
                "<" to ("<>" to -1),
                ">" to (">" to 0),
                "/" to ("/" to 0),
                "{" to ("{}" to -1),
                "}" to ("}" to 0),
                "(" to ("()" to -1),
                ")" to (")" to 0),
                ";" to (";" to 0),
                "=" to ("=" to 0),
                "\"" to ("\"\"" to -1),
                "'" to ("''" to -1),
                ":" to (":" to 0),
                "#" to ("#" to 0),
                "." to ("." to 0)
            )
            symbols.forEach { (label, pair) ->
                Surface(
                    onClick = { onInsertSymbol(pair.first, pair.second) },
                    color = colors.panel,
                    border = BorderStroke(1.dp, colors.editorBorder),
                    shape = RoundedCornerShape(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .height(26.dp)
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = colors.editorText,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

/**
 * MiniHub 스타일 실시간 미리보기 & 접이식 콘솔 패널
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MiniHubPreviewAndConsolePane(
    activeProject: Project?,
    activeFilePath: String?,
    isMobilePreviewFrame: Boolean,
    isConsoleExpanded: Boolean,
    consoleLogs: List<ConsoleLogEntry>,
    previewRefreshNonce: Int,
    onToggleMobileFrame: () -> Unit,
    onRefreshPreview: () -> Unit,
    onBackToEditor: () -> Unit,
    onToggleConsole: () -> Unit,
    onClearConsole: () -> Unit,
    onConsoleCaptured: (String, String, Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AkashicTheme.colors
    val context = LocalContext.current
    val gridLineColor = colors.editorText.copy(alpha = 0.04f)

    val projectDir = remember(activeProject) {
        val loc = activeProject?.storageLocation as? StorageLocation.InternalStorage
        loc?.let { File(it.rootAbsolutePath) }
    }

    val entryHtmlFile = remember(activeProject, activeFilePath, projectDir) {
        val root = projectDir ?: return@remember "index.html"
        if (activeFilePath != null && activeFilePath.endsWith(".html", ignoreCase = true)) {
            activeFilePath
        } else if (File(root, "index.html").exists()) {
            "index.html"
        } else {
            root.walkTopDown().firstOrNull { it.isFile && it.extension.equals("html", ignoreCase = true) }
                ?.relativeTo(root)?.path?.replace('\\', '/')
                ?: "index.html"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.editorBg)
    ) {
        // 1. MiniHub 상단 가상 브라우저 헤더 (.preview-header)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .background(colors.editorSidebar)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // URL 주소 바 (.preview-url-bar)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.editorBg)
                    .border(1.dp, colors.editorBorder, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = colors.green,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = "localhost:3000/$entryHtmlFile",
                    color = colors.editorMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 데스크톱 / 모바일 390px 프레임 전환
            IconButton(onClick = onToggleMobileFrame, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = if (isMobilePreviewFrame) Icons.Outlined.PhoneAndroid else Icons.Outlined.Monitor,
                    contentDescription = "뷰포트 프레임 전환",
                    tint = colors.editorAccent,
                    modifier = Modifier.size(15.dp)
                )
            }

            // 새로고침
            IconButton(onClick = onRefreshPreview, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "미리보기 새로고침",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(15.dp)
                )
            }

            // 코드로 복귀 버튼
            Surface(
                onClick = onBackToEditor,
                color = colors.panel,
                border = BorderStroke(1.dp, colors.editorBorder),
                shape = RoundedCornerShape(6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = null,
                        tint = colors.editorText,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "코드",
                        color = colors.editorText,
                        fontSize = 10.sp
                    )
                }
            }
        }

        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)

        // 2. 격리된 Preview WebView 영역 (브리지 미노출 + 모눈 배경)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 18.dp.toPx()
                val dash = PathEffect.dashPathEffect(floatArrayOf(2f, step - 2f), 0f)
                var y = 0f
                while (y < size.height) {
                    drawLine(
                        color = gridLineColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dash
                    )
                    y += step
                }
            }

            if (projectDir != null) {
                val previewLoader = remember(context, projectDir) {
                    WebViewAssetLoader.Builder()
                        .setDomain("preview.akashic.local")
                        .addPathHandler(
                            "/project/",
                            WebViewAssetLoader.InternalStoragePathHandler(context, projectDir)
                        )
                        .build()
                }

                val previewWebView = remember(context, projectDir) {
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        @Suppress("DEPRECATION")
                        settings.allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        settings.allowUniversalAccessFromFileURLs = false
                        settings.cacheMode = WebSettings.LOAD_NO_CACHE

                        // 브리지 비노출 격리 원칙 준수 + 단방향 console 캡처
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onLog(level: String, msg: String, line: Int) {
                                    post {
                                        onConsoleCaptured(
                                            level,
                                            msg,
                                            if (line > 0) line else null
                                        )
                                    }
                                }
                            },
                            "__AkashicPreviewConsole"
                        )

                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                consoleMessage?.let {
                                    val lvl = when (it.messageLevel()) {
                                        ConsoleMessage.MessageLevel.ERROR -> "error"
                                        ConsoleMessage.MessageLevel.WARNING -> "warn"
                                        else -> "info"
                                    }
                                    onConsoleCaptured(lvl, it.message(), it.lineNumber())
                                }
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView,
                                request: WebResourceRequest
                            ): WebResourceResponse? {
                                return previewLoader.shouldInterceptRequest(request.url)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest
                            ): Boolean {
                                return request.url.host != "preview.akashic.local"
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                view?.evaluateJavascript(
                                    """
                                    (function(){
                                      if(window.__akashicHooked) return;
                                      window.__akashicHooked = true;
                                      window.addEventListener('error', function(e){
                                        if(window.__AkashicPreviewConsole){
                                          window.__AkashicPreviewConsole.onLog('error', e.message || 'Runtime Error', e.lineno || 0);
                                        }
                                      });
                                    })();
                                    """.trimIndent(),
                                    null
                                )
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

                LaunchedEffect(projectDir, entryHtmlFile, previewRefreshNonce) {
                    val encoded = entryHtmlFile.split('/')
                        .joinToString("/") { Uri.encode(it) }
                    previewWebView.loadUrl("https://preview.akashic.local/project/$encoded?v=$previewRefreshNonce")
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(if (isMobilePreviewFrame) 12.dp else 0.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = Color.White,
                        border = if (isMobilePreviewFrame) BorderStroke(1.dp, colors.editorBorder) else null,
                        shape = if (isMobilePreviewFrame) RoundedCornerShape(16.dp) else RoundedCornerShape(0.dp),
                        modifier = if (isMobilePreviewFrame) {
                            Modifier
                                .width(390.dp)
                                .fillMaxHeight()
                        } else {
                            Modifier.fillMaxSize()
                        }
                    ) {
                        AndroidView(
                            factory = { previewWebView },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // 3. MiniHub 접이식 하단 콘솔 패널 (.console-pane)
        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .background(colors.editorSidebar)
                .clickable { onToggleConsole() }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Terminal,
                contentDescription = null,
                tint = colors.editorMuted,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = "CONSOLE",
                color = colors.editorMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
            Surface(
                color = colors.panel,
                shape = RoundedCornerShape(4.dp)
            ) {
                Text(
                    text = "${consoleLogs.size}",
                    color = colors.editorText,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onClearConsole, modifier = Modifier.size(22.dp)) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "콘솔 지우기",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(13.dp)
                )
            }
            Icon(
                imageVector = if (isConsoleExpanded) Icons.Outlined.KeyboardArrowDown else Icons.Outlined.KeyboardArrowUp,
                contentDescription = "콘솔 펼치기/접기",
                tint = colors.editorMuted,
                modifier = Modifier.size(15.dp)
            )
        }

        if (isConsoleExpanded) {
            HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(125.dp)
                    .background(colors.editorBg)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                items(consoleLogs) { log ->
                    val logColor = when (log.level) {
                        "error" -> colors.red
                        "warn" -> colors.amber
                        else -> colors.editorText
                    }
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = log.timestampText,
                            color = colors.editorMuted,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = if (log.lineNumber != null) "${log.message} (L${log.lineNumber})" else log.message,
                            color = logColor,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun fileExtAccentColor(fileName: String): Color {
    val colors = AkashicTheme.colors
    return when (fileName.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> colors.syntaxHtml
        "css", "scss" -> colors.syntaxCss
        "js", "jsx", "ts", "tsx" -> colors.syntaxJs
        "json" -> colors.syntaxJson
        "kt", "kts", "java" -> colors.syntaxKt
        else -> colors.editorMuted
    }
}
