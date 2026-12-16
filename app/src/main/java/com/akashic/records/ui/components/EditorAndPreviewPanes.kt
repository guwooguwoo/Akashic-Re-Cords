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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.editor.bridge.EditorBridgeMessage
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.ui.ConsoleLogItem
import com.akashic.records.ui.ConsoleLogLevel
import com.akashic.records.ui.theme.AkashicTheme
import java.io.File
import java.io.FileInputStream
import java.net.URLConnection

private data class SymbolKeySpec(
    val label: String,
    val snippet: String,
    val cursorOffset: Int
)

private val MiniHubSymbolKeys = listOf(
    SymbolKeySpec("⇥", "  ", 0),
    SymbolKeySpec("<>", "<>", -1),
    SymbolKeySpec("/", "/", 0),
    SymbolKeySpec("{}", "{}", -1),
    SymbolKeySpec("()", "()", -1),
    SymbolKeySpec("[]", "[]", -1),
    SymbolKeySpec("\"\"", "\"\"", -1),
    SymbolKeySpec("''", "''", -1),
    SymbolKeySpec("=", "=", 0),
    SymbolKeySpec(";", ";", 0),
    SymbolKeySpec(":", ":", 0),
    SymbolKeySpec("#", "#", 0),
    SymbolKeySpec(".", ".", 0),
    SymbolKeySpec("=>", " => ", 0)
)

/**
 * MiniHub 스타일 에디터 패널:
 * 1) 상단 에디터 바 (오류 배지 / 코드 찾기 / 전체 복사 / 비우기)
 * 2) 다중 파일 탭 바 (상단 액센트 바 + 미저장 점)
 * 3) 인라인 찾기 바
 * 4) 경로 및 저장 상태 바
 * 5) 격리된 CodeMirror 호환 WebView 편집기
 * 6) 오류 원인 내비게이션 바
 * 7) 빠른 기호 툴바
 * 8) 에디터 상태바 (언어 · 줄/칸 · UTF-8 · Spaces: 2 · 글자 수)
 */
@SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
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
    onBridgeMessageReceived: (rawPayload: String, sourceOrigin: String, isMainFrame: Boolean) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AkashicTheme.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val errorDiagnostics = remember(diagnostics) {
        diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }
    }

    var replyProxyHolder by remember { mutableStateOf<JavaScriptReplyProxy?>(null) }

    val assetLoader = remember(context) {
        WebViewAssetLoader.Builder()
            .setDomain(EditorBridgeSecurityValidator.TRUSTED_HOST)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
    }

    val webView = remember(context) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                }
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                WebViewCompat.addWebMessageListener(
                    this,
                    EditorBridgeSecurityValidator.BRIDGE_OBJECT_NAME,
                    setOf(EditorBridgeSecurityValidator.TRUSTED_ORIGIN)
                ) { _, message, sourceOrigin, isMainFrame, replyProxy ->
                    replyProxyHolder = replyProxy
                    val raw = message.data ?: return@addWebMessageListener
                    onBridgeMessageReceived(raw, sourceOrigin.toString(), isMainFrame)
                }
            }

            loadUrl("https://${EditorBridgeSecurityValidator.TRUSTED_HOST}/assets/editor/index.html")
        }
    }

    LaunchedEffect(bridgeSequence, pendingBridgeDispatch) {
        val msg = pendingBridgeDispatch ?: return@LaunchedEffect
        val jsonPayload = msg.toJsonString()
        val proxy = replyProxyHolder
        if (proxy != null && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            proxy.postMessage(jsonPayload)
        } else {
            val escaped = jsonPayload
                .replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\n", "\\n")
            webView.evaluateJavascript(
                "if(window.AkashicEditorBridge&&window.AkashicEditorBridge.onmessage){window.AkashicEditorBridge.onmessage({data:'$escaped'});}",
                null
            )
        }
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.editorBg)
    ) {
        // 1. 에디터 상단 패널 헤더
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(colors.editorHeader)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Code,
                contentDescription = null,
                tint = colors.editorMuted,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = "에디터",
                color = colors.editorText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.weight(1f))

            if (errorDiagnostics.isNotEmpty()) {
                Surface(
                    color = colors.red.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = "${errorDiagnostics.size} errors",
                        color = colors.red,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
            }

            IconButton(
                onClick = onToggleFindBar,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = "코드 찾기",
                    tint = if (isFindBarOpen) colors.editorAccent else colors.editorMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(activeFileContent))
                    onNotify("전체 코드를 클립보드에 복사했습니다.")
                },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "전체 복사",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
            IconButton(
                onClick = onClearEditor,
                enabled = activeFilePath != null,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "현재 코드 비우기",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)

        // 2. 다중 파일 탭 바
        if (openTabs.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .background(colors.editorSidebar)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                openTabs.forEach { tabPath ->
                    val isActive = tabPath == activeFilePath
                    val isDirty = dirtyTabs.contains(tabPath)
                    val fileName = tabPath.substringAfterLast('/')

                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .background(if (isActive) colors.editorBg else colors.editorSidebar)
                            .clickable { onSelectTab(tabPath) }
                    ) {
                        if (isActive) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(colors.editorAccent)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(start = 12.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FileExtensionBadge(path = tabPath)
                            Text(
                                text = fileName,
                                color = if (isActive) colors.editorText else colors.editorMuted,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                            if (isDirty) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(colors.editorAccent)
                                )
                            }
                            IconButton(
                                onClick = { onCloseTab(tabPath) },
                                modifier = Modifier.size(20.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "탭 닫기",
                                    tint = colors.editorMuted,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(colors.editorBorder)
                        )
                    }
                }
            }
            HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
        }

        // 3. 인라인 코드 찾기 바
        if (isFindBarOpen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.panel)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TextField(
                    value = findQuery,
                    onValueChange = onUpdateFindQuery,
                    placeholder = { Text("코드에서 찾기…", fontSize = 12.sp, color = colors.editorMuted) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = colors.editorBg,
                        unfocusedContainerColor = colors.editorBg,
                        focusedTextColor = colors.editorText,
                        unfocusedTextColor = colors.editorText,
                        focusedIndicatorColor = colors.editorAccent,
                        unfocusedIndicatorColor = colors.editorBorder
                    ),
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    onClick = onFindNext,
                    color = colors.editorBg,
                    border = BorderStroke(1.dp, colors.editorBorder),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "다음",
                        color = colors.editorText,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                IconButton(onClick = onToggleFindBar, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "찾기 닫기",
                        tint = colors.editorMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
        }

        // 4. 현재 파일 경로 및 저장 상태 바
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .background(colors.editorBg)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Description,
                contentDescription = null,
                tint = colors.editorMuted,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = activeFilePath ?: (activeProject?.name ?: "열린 파일 없음"),
                color = colors.editorMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = saveStatusText,
                color = colors.editorMuted,
                fontSize = 9.sp
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (isSaving) colors.amber else colors.green)
            )
        }

        // 5. 코드 에디터 본문 영역
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AndroidView(
                factory = { webView },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 6. 오류 원인 내비게이션 바 (MiniHub #errorCauseBar)
        if (errorDiagnostics.isNotEmpty()) {
            val currentErr = errorDiagnostics[selectedDiagnosticIndex.coerceIn(0, errorDiagnostics.lastIndex)]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.red.copy(alpha = 0.08f))
                    .border(BorderStroke(1.dp, colors.red.copy(alpha = 0.2f)))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "L${currentErr.line}",
                    color = colors.red,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = currentErr.message,
                    color = colors.red,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { onJumpError(-1) }, modifier = Modifier.size(24.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowUp,
                        contentDescription = "이전 오류",
                        tint = colors.red,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(onClick = { onJumpError(1) }, modifier = Modifier.size(24.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "다음 오류",
                        tint = colors.red,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // 7. 빠른 기호 입력 툴바 (MiniHub #symbolToolbar)
        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.editorHeader)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MiniHubSymbolKeys.forEach { key ->
                Surface(
                    onClick = { onInsertSymbol(key.snippet, key.cursorOffset) },
                    color = colors.editorBg,
                    border = BorderStroke(1.dp, colors.editorBorder),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = key.label,
                            color = colors.editorText,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }

        // 8. 에디터 하단 상태바 (MiniHub .editor-status)
        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .background(colors.editorHeader)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val langLabel = activeFilePath?.substringAfterLast('.', "TEXT")?.uppercase() ?: "TEXT"
            Text(
                text = langLabel,
                color = colors.editorAccent,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Ln $cursorLine, Col $cursorColumn",
                color = colors.editorMuted,
                fontSize = 9.sp
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "UTF-8",
                color = colors.editorMuted,
                fontSize = 9.sp
            )
            Text(
                text = "Spaces: 2",
                color = colors.editorMuted,
                fontSize = 9.sp
            )
            Text(
                text = "${activeFileContent.length} 자",
                color = colors.editorMuted,
                fontSize = 9.sp
            )
        }
    }
}

/**
 * MiniHub 스타일 실시간 미리보기 & 통합 콘솔 드로어 패널:
 * - 상단 미리보기 바 (LIVE 표시 / 모바일 프레임 토글 / 새로고침 / 에디터로 돌아가기)
 * - 자물쇠 주소창 바 (preview / index.html + RESPONSIVE / 390 PX 태그)
 * - 도트 격자 배경 뷰포트 + 격리된 Preview WebView (네이티브 브리지 비노출)
 * - 하단 접이식 콘솔 드로어 (타임스탬프 + 해결 힌트)
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MiniHubPreviewAndConsolePane(
    activeProject: Project?,
    activeFilePath: String?,
    isMobilePreviewFrame: Boolean,
    isConsoleExpanded: Boolean,
    consoleLogs: List<ConsoleLogItem>,
    previewRefreshNonce: Int,
    onToggleMobileFrame: () -> Unit,
    onRefreshPreview: () -> Unit,
    onBackToEditor: () -> Unit,
    onToggleConsole: () -> Unit,
    onClearConsole: () -> Unit,
    onConsoleCaptured: (ConsoleLogLevel, String, Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AkashicTheme.colors
    val context = LocalContext.current

    val rootDir = remember(activeProject) {
        (activeProject?.storageLocation as? StorageLocation.InternalStorage)
            ?.rootAbsolutePath
            ?.let { File(it) }
    }

    val entryHtmlRelPath = remember(activeProject, activeFilePath, rootDir, previewRefreshNonce) {
        when {
            activeFilePath != null && (activeFilePath.endsWith(".html", true) || activeFilePath.endsWith(".htm", true)) ->
                activeFilePath
            rootDir != null && File(rootDir, "index.html").exists() ->
                "index.html"
            rootDir != null ->
                rootDir.walkTopDown().firstOrNull { it.isFile && it.extension.lowercase() in setOf("html", "htm") }
                    ?.relativeTo(rootDir)?.path
            else -> null
        }
    }

    val previewWebView = remember(context) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

            // 미리보기 console.log/warn/error 및 uncaught error 자동 수집
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    consoleMessage ?: return false
                    val level = when (consoleMessage.messageLevel()) {
                        ConsoleMessage.MessageLevel.ERROR -> ConsoleLogLevel.RUNTIME
                        ConsoleMessage.MessageLevel.WARNING -> ConsoleLogLevel.WARN
                        else -> ConsoleLogLevel.INFO
                    }
                    onConsoleCaptured(
                        level,
                        consoleMessage.message(),
                        consoleMessage.lineNumber().takeIf { it > 0 }
                    )
                    return true
                }
            }
        }
    }

    LaunchedEffect(rootDir, entryHtmlRelPath, previewRefreshNonce) {
        if (rootDir == null || activeProject == null) {
            previewWebView.loadDataWithBaseURL(
                "https://preview.akashic.local/",
                "<!DOCTYPE html><meta charset='UTF-8'><body style='font:13px sans-serif;padding:24px;color:#797d94;background:#14151d'>열린 프로젝트가 없습니다. 상단에서 프로젝트를 생성하거나 불러오세요.</body>",
                "text/html",
                "UTF-8",
                null
            )
            return@LaunchedEffect
        }

        if (activeProject.type == ProjectType.ANDROID_NATIVE && entryHtmlRelPath == null) {
            previewWebView.loadDataWithBaseURL(
                "https://preview.akashic.local/",
                buildAndroidNativeSummaryHtml(activeProject, rootDir),
                "text/html",
                "UTF-8",
                null
            )
            return@LaunchedEffect
        }

        if (entryHtmlRelPath == null) {
            previewWebView.loadDataWithBaseURL(
                "https://preview.akashic.local/",
                "<!DOCTYPE html><meta charset='UTF-8'><body style='font:13px sans-serif;padding:24px;color:#797d94;background:#14151d'>미리볼 HTML 파일이 없습니다. index.html 파일을 생성해 주세요.</body>",
                "text/html",
                "UTF-8",
                null
            )
            return@LaunchedEffect
        }

        val canonicalRoot = rootDir.canonicalFile
        previewWebView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val uri = request.url ?: return null
                if (uri.host != "preview.akashic.local") return null
                val rel = uri.path?.trimStart('/').orEmpty().ifEmpty { entryHtmlRelPath }
                val candidate = File(canonicalRoot, rel).canonicalFile
                if (!candidate.path.startsWith(canonicalRoot.path) || !candidate.exists() || candidate.isDirectory) {
                    return null
                }
                val mime = URLConnection.guessContentTypeFromName(candidate.name) ?: "text/plain"
                return WebResourceResponse(mime, "UTF-8", FileInputStream(candidate))
            }
        }
        previewWebView.loadUrl("https://preview.akashic.local/$entryHtmlRelPath")
    }

    DisposableEffect(previewWebView) {
        onDispose {
            previewWebView.stopLoading()
            previewWebView.destroy()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.editorSidebar)
    ) {
        // 1. 미리보기 헤더 바
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(colors.editorHeader)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Monitor,
                contentDescription = null,
                tint = colors.editorMuted,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = "미리보기",
                color = colors.editorText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(colors.green)
                )
                Text(
                    text = "LIVE",
                    color = colors.green,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.weight(1f))

            IconButton(
                onClick = onToggleMobileFrame,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhoneAndroid,
                    contentDescription = "모바일 화면 프레임",
                    tint = if (isMobilePreviewFrame) colors.editorAccent else colors.editorMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(
                onClick = onRefreshPreview,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "새로고침",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(
                onClick = onBackToEditor,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "에디터로 돌아가기",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)

        // 2. 주소창 툴바 (MiniHub .preview-toolbar)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .background(colors.editorHeader)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .background(colors.editorBg, RoundedCornerShape(5.dp))
                    .border(1.dp, colors.editorBorder, RoundedCornerShape(5.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = colors.editorMuted,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = when {
                        activeProject?.type == ProjectType.ANDROID_NATIVE && entryHtmlRelPath == null ->
                            "android-preview / ${activeProject.name}"
                        entryHtmlRelPath != null ->
                            "preview / $entryHtmlRelPath"
                        else ->
                            "HTML 파일 없음"
                    },
                    color = colors.editorMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                color = colors.editorBg,
                border = BorderStroke(1.dp, colors.editorBorder),
                shape = RoundedCornerShape(4.dp)
            ) {
                Text(
                    text = if (isMobilePreviewFrame) "390 PX" else "RESPONSIVE",
                    color = colors.editorMuted,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }
        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)

        // 3. 도트 격자 배경 미리보기 뷰포트
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            val dotColor = colors.editorBorder
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 14.dp.toPx()
                var x = 0f
                while (x < size.width) {
                    var y = 0f
                    while (y < size.height) {
                        drawCircle(color = dotColor, radius = 1f, center = Offset(x, y))
                        y += step
                    }
                    x += step
                }
            }

            val frameModifier = if (isMobilePreviewFrame) {
                Modifier
                    .width(360.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(22.dp))
                    .border(5.dp, Color(0xFF343541), RoundedCornerShape(22.dp))
            } else {
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, colors.editorBorder, RoundedCornerShape(8.dp))
            }

            Box(modifier = frameModifier.background(Color.White)) {
                AndroidView(
                    factory = { previewWebView },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 4. 하단 접이식 콘솔 드로어 (MiniHub .console-heading + #consoleDrawer)
        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(colors.editorHeader)
                .clickable { onToggleConsole() }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Terminal,
                contentDescription = null,
                tint = colors.editorMuted,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "콘솔",
                color = colors.editorMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Surface(
                color = colors.hover,
                shape = RoundedCornerShape(4.dp)
            ) {
                Text(
                    text = consoleLogs.size.toString(),
                    color = colors.editorText,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = onClearConsole,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "콘솔 비우기",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = if (isConsoleExpanded) "⌄" else "⌃",
                color = colors.editorMuted,
                fontSize = 13.sp
            )
        }

        if (isConsoleExpanded) {
            HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
                    .background(colors.editorBg)
            ) {
                if (consoleLogs.isEmpty()) {
                    Text(
                        text = "실행 결과가 여기에 표시됩니다.",
                        color = colors.editorMuted,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(consoleLogs, key = { it.id }) { item ->
                            val entryColor = when (item.level) {
                                ConsoleLogLevel.WARN -> colors.amber
                                ConsoleLogLevel.ERROR, ConsoleLogLevel.RUNTIME -> colors.red
                                ConsoleLogLevel.INFO -> colors.editorText
                            }
                            Column {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = item.timestamp,
                                        color = colors.editorMuted,
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    Text(
                                        text = buildString {
                                            append(item.message)
                                            if (item.lineNumber != null) append(" (L${item.lineNumber})")
                                        },
                                        color = entryColor,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (item.hint != null) {
                                    Text(
                                        text = "해결 힌트 · ${item.hint}",
                                        color = colors.editorMuted,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(start = 52.dp, top = 2.dp)
                                    )
                                }
                                HorizontalDivider(
                                    color = colors.editorBorder.copy(alpha = 0.5f),
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FileExtensionBadge(path: String) {
    val colors = AkashicTheme.colors
    val ext = path.substringAfterLast('.', "").lowercase()
    val (symbol, tint) = when (ext) {
        "html", "htm" -> "◇" to colors.syntaxHtml
        "css" -> "#" to colors.syntaxCss
        "js", "mjs", "cjs", "ts", "tsx" -> "JS" to colors.syntaxJs
        "json" -> "{}" to colors.syntaxJson
        "kt", "kts" -> "KT" to colors.syntaxKt
        "md" -> "M↓" to colors.editorAccent
        "xml" -> "<>" to colors.syntaxHtml
        else -> "≡" to colors.editorMuted
    }
    Text(
        text = symbol,
        color = tint,
        fontSize = 10.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold
    )
}

private fun buildAndroidNativeSummaryHtml(project: Project, rootDir: File): String {
    val files = rootDir.walkTopDown()
        .filter { it.isFile }
        .map { it.relativeTo(rootDir).path }
        .take(30)
        .joinToString("") { "<li>$it</li>" }

    return """
        <!DOCTYPE html>
        <html lang="ko">
        <head><meta charset="UTF-8"><style>
        body { font-family: sans-serif; background: #14151d; color: #d8d9e6; padding: 20px; font-size: 13px; }
        .card { background: #1b1c27; border: 1px solid #292a36; border-radius: 10px; padding: 16px; }
        h2 { margin: 0 0 8px; color: #ab91ff; font-size: 16px; }
        p { color: #797d94; line-height: 1.6; }
        ul { font-family: monospace; font-size: 11px; color: #d8d9e6; padding-left: 18px; }
        </style></head>
        <body>
          <div class="card">
            <h2>Android Native 프로젝트 구조 미리보기</h2>
            <p><b>${project.name}</b> — Android 네이티브 프로젝트는 기기 내 로컬 컴파일 대신 상단 <b>GitHub / 빌드</b> 메뉴에서 GitHub Actions 원격 빌드로 Debug APK 및 서명된 Release AAB를 생성합니다.</p>
            <ul>$files</ul>
          </div>
        </body>
        </html>
    """.trimIndent()
}
