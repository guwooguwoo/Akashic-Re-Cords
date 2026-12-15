package com.akashic.records.ui.components

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.akashic.records.core.model.EditorGroup
import com.akashic.records.core.model.EditorSession
import com.akashic.records.core.model.EditorSplitOrientation
import com.akashic.records.core.model.ProjectType
import com.akashic.records.editor.bridge.EditorBridgeAction
import com.akashic.records.editor.bridge.EditorBridgeMessage
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.ui.PreviewDevicePreset
import java.io.File

/**
 * 다중 탭 및 수평/수직 분할 편집기를 렌더링합니다 (명세서 6.3, 6.4항).
 */
@Composable
fun MultiGroupEditorPane(
    projectId: String,
    session: EditorSession?,
    openContents: Map<String, String>,
    dirtyPaths: Set<String>,
    useWebViewEditor: Boolean,
    onSelectTab: (groupId: String, tabId: String) -> Unit,
    onCloseTab: (groupId: String, tabId: String) -> Unit,
    onNativeCodeChanged: (relativePath: String, content: String) -> Unit,
    onWebBridgeMessage: (rawPayload: String, origin: String, isMainFrame: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (session == null || session.groups.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "파일 탐색기에서 파일을 선택해 편집을 시작하세요.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    when (session.splitOrientation) {
        EditorSplitOrientation.NONE -> {
            val primaryGroup = session.groups.first()
            EditorGroupView(
                projectId = projectId,
                group = primaryGroup,
                openContents = openContents,
                dirtyPaths = dirtyPaths,
                useWebViewEditor = useWebViewEditor,
                onSelectTab = onSelectTab,
                onCloseTab = onCloseTab,
                onNativeCodeChanged = onNativeCodeChanged,
                onWebBridgeMessage = onWebBridgeMessage,
                modifier = modifier.fillMaxSize()
            )
        }
        EditorSplitOrientation.VERTICAL -> {
            Row(modifier = modifier.fillMaxSize()) {
                session.groups.forEachIndexed { index, group ->
                    EditorGroupView(
                        projectId = projectId,
                        group = group,
                        openContents = openContents,
                        dirtyPaths = dirtyPaths,
                        useWebViewEditor = useWebViewEditor,
                        onSelectTab = onSelectTab,
                        onCloseTab = onCloseTab,
                        onNativeCodeChanged = onNativeCodeChanged,
                        onWebBridgeMessage = onWebBridgeMessage,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    if (index == 0 && session.groups.size > 1) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                    }
                }
            }
        }
        EditorSplitOrientation.HORIZONTAL -> {
            Column(modifier = modifier.fillMaxSize()) {
                session.groups.forEachIndexed { index, group ->
                    EditorGroupView(
                        projectId = projectId,
                        group = group,
                        openContents = openContents,
                        dirtyPaths = dirtyPaths,
                        useWebViewEditor = useWebViewEditor,
                        onSelectTab = onSelectTab,
                        onCloseTab = onCloseTab,
                        onNativeCodeChanged = onNativeCodeChanged,
                        onWebBridgeMessage = onWebBridgeMessage,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                    if (index == 0 && session.groups.size > 1) {
                        HorizontalDivider(thickness = 2.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorGroupView(
    projectId: String,
    group: EditorGroup,
    openContents: Map<String, String>,
    dirtyPaths: Set<String>,
    useWebViewEditor: Boolean,
    onSelectTab: (groupId: String, tabId: String) -> Unit,
    onCloseTab: (groupId: String, tabId: String) -> Unit,
    onNativeCodeChanged: (relativePath: String, content: String) -> Unit,
    onWebBridgeMessage: (rawPayload: String, origin: String, isMainFrame: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTab = group.tabs.firstOrNull { it.id == group.activeTabId } ?: group.tabs.firstOrNull()

    Column(modifier = modifier) {
        // 상단 파일 탭 바
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            group.tabs.forEach { tab ->
                val isSelected = tab.id == activeTab?.id
                val isDirty = tab.fileRelativePath in dirtyPaths
                val fileName = tab.fileRelativePath.substringAfterLast('/')
                Surface(
                    shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.surface
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    modifier = Modifier
                        .padding(end = 2.dp)
                        .clickable { onSelectTab(group.id, tab.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isDirty) "● $fileName" else fileName,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        IconButton(
                            onClick = { onCloseTab(group.id, tab.id) },
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "탭 닫기",
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider()

        if (activeTab == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("열린 탭이 없습니다.", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            val content = openContents[activeTab.fileRelativePath].orEmpty()
            val supportsWebMessage = remember {
                WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
            }

            if (useWebViewEditor && supportsWebMessage) {
                IsolatedCodeMirrorWebView(
                    projectId = projectId,
                    relativePath = activeTab.fileRelativePath,
                    content = content,
                    onBridgeMessage = onWebBridgeMessage,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // WebMessageListener 미지원 또는 폴백 시 네이티브 Compose 코드 편집기
                OutlinedTextField(
                    value = content,
                    onValueChange = { onNativeCodeChanged(activeTab.fileRelativePath, it) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp),
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                )
            }
        }
    }
}

/**
 * WebViewAssetLoader + WebViewCompat.addWebMessageListener 보안 브리지를 사용하는 편집기 전용 WebView.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun IsolatedCodeMirrorWebView(
    projectId: String,
    relativePath: String,
    content: String,
    onBridgeMessage: (rawPayload: String, origin: String, isMainFrame: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isEditorReady by remember { mutableStateOf(false) }
    var lastSentPath by remember { mutableStateOf("") }
    var lastSentContent by remember { mutableStateOf("") }

    val assetLoader = remember(context) {
        WebViewAssetLoader.Builder()
            .setDomain(EditorBridgeSecurityValidator.VIRTUAL_HOST)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
    }

    LaunchedEffect(isEditorReady, projectId, relativePath, content, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (!isEditorReady) return@LaunchedEffect
        if (lastSentPath == relativePath && lastSentContent == content) return@LaunchedEffect

        val openMsg = EditorBridgeMessage(
            action = EditorBridgeAction.OPEN_FILE,
            projectId = projectId,
            relativePath = relativePath,
            content = content
        ).toJsonString()

        val quotedPayload = org.json.JSONObject.quote(openMsg)
        wv.evaluateJavascript("window.__akashicReceiveFromNative($quotedPayload);", null)
        lastSentPath = relativePath
        lastSentContent = content
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.cacheMode = WebSettings.LOAD_NO_CACHE

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val url = request?.url ?: return null
                        return assetLoader.shouldInterceptRequest(url)
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val host = request?.url?.host ?: return true
                        return host != EditorBridgeSecurityValidator.VIRTUAL_HOST
                    }
                }

                if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                    WebViewCompat.addWebMessageListener(
                        this,
                        EditorBridgeSecurityValidator.BRIDGE_JS_OBJECT_NAME,
                        setOf(EditorBridgeSecurityValidator.DEFAULT_ALLOWED_ORIGIN)
                    ) { _, message, sourceOrigin, isMainFrame, _ ->
                        val data = message.data ?: return@addWebMessageListener
                        if (data.contains("\"EDITOR_READY\"")) {
                            isEditorReady = true
                        }
                        lastSentContent = content
                        onBridgeMessage(data, sourceOrigin.toString(), isMainFrame)
                    }
                }

                loadUrl(EditorBridgeSecurityValidator.EDITOR_ENTRY_URL)
                webViewRef = this
            }
        }
    )
}

/**
 * 웹 프로젝트 미리보기(격리된 Preview WebView, 네이티브 브리지 완전 미노출) 및
 * Android 네이티브 UI 모의 미리보기 컴포넌트 (명세서 7.5, 7.6항).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun IsolatedPreviewPane(
    projectType: ProjectType?,
    projectRootDir: File?,
    preset: PreviewDevicePreset,
    refreshCounter: Int,
    isFullScreen: Boolean,
    onSelectPreset: (PreviewDevicePreset) -> Unit,
    onRefresh: () -> Unit,
    onToggleFullScreen: () -> Unit,
    onPreviewConsoleLog: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        // 미리보기 상단 컨트롤 바
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = if (projectType == ProjectType.ANDROID_NATIVE) "Android UI 모의 미리보기" else "웹 미리보기 (격리)",
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.weight(1f))
            PreviewDevicePreset.entries.forEach { item ->
                FilterChip(
                    selected = preset == item,
                    onClick = { onSelectPreset(item) },
                    label = { Text(item.name, style = MaterialTheme.typography.labelSmall) }
                )
            }
            IconButton(onClick = onRefresh, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.Refresh, contentDescription = "새로고침", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onToggleFullScreen, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = if (isFullScreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    contentDescription = "전체화면 전환",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        HorizontalDivider()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            contentAlignment = Alignment.Center
        ) {
            if (projectType == ProjectType.ANDROID_NATIVE) {
                // 명세서 7.6항: 컴파일 기반 Android Studio Preview를 대체하지 않는 모의 미리보기
                AndroidMockUiPreview(preset = preset)
            } else {
                val indexFile = projectRootDir?.let { File(it, "index.html") }
                if (indexFile == null || !indexFile.exists()) {
                    Text(
                        text = "index.html 파일이 있는 WEB 프로젝트에서 웹 미리보기를 실행할 수 있습니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    val previewUrl = remember(indexFile.absolutePath, refreshCounter) {
                        Uri.fromFile(indexFile).toString()
                    }
                    AndroidView(
                        modifier = Modifier
                            .width(preset.widthDp.dp)
                            .fillMaxHeight()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                // 보안 원칙: Preview WebView에는 addJavascriptInterface / addWebMessageListener 절대 미등록
                                settings.javaScriptEnabled = true
                                settings.allowFileAccess = true
                                settings.allowContentAccess = false
                                webChromeClient = object : WebChromeClient() {
                                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                        if (consoleMessage != null) {
                                            onPreviewConsoleLog(
                                                "[PREVIEW:${consoleMessage.messageLevel()}] ${consoleMessage.message()} (${consoleMessage.lineNumber()}행)"
                                            )
                                        }
                                        return true
                                    }
                                }
                                webViewClient = WebViewClient()
                                loadUrl(previewUrl)
                            }
                        },
                        update = { wv ->
                            wv.loadUrl(previewUrl)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AndroidMockUiPreview(preset: PreviewDevicePreset) {
    Surface(
        modifier = Modifier
            .width(preset.widthDp.dp)
            .fillMaxHeight()
            .padding(12.dp),
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 3.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Compose UI 모의 미리보기 (${preset.label})",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "※ 실제 APK 빌드 및 실기기 검증과 구분되는 레이아웃·구성요소 모의 렌더링입니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider()
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("TopAppBar / MainActivity", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Hello Akashic Re Cords!", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
```

---

### 6. 저장 위치: `app/src/main/java/com/akashic/records/ui/components/IdeDialogsAndPanels.kt` (신규 생성)
```kotlin:IDE Dialogs and Approval Panels:app/src/main/java/com/akashic/records/ui/components/IdeDialogsAndPanels.kt
package com.akashic.records.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.akashic.records.ai.context.AiContextPackage
import com.akashic.records.core.model.Artifact
import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.BuildRecord
import com.akashic.records.core.model.ChangeProposal
import com.akashic.records.core.model.GitState
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.Snapshot
import com.akashic.records.project.manager.ProjectTemplateMode

@Composable
fun CreateProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String, type: ProjectType, mode: ProjectTemplateMode) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(ProjectType.WEB) }
    var selectedMode by remember { mutableStateOf(ProjectTemplateMode.TEMPLATE) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("새 프로젝트 생성") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("프로젝트 이름 (예: my-app)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("설명 (선택)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("프로젝트 유형", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProjectType.entries.forEach { type ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                            label = { Text(type.name) }
                        )
                    }
                }
                Text("초기 구성", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedMode == ProjectTemplateMode.TEMPLATE,
                        onClick = { selectedMode = ProjectTemplateMode.TEMPLATE },
                        label = { Text("기본 템플릿") }
                    )
                    FilterChip(
                        selected = selectedMode == ProjectTemplateMode.EMPTY,
                        onClick = { selectedMode = ProjectTemplateMode.EMPTY },
                        label = { Text("빈 프로젝트") }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onCreate(name.trim(), description.trim(), selectedType, selectedMode)
                        onDismiss()
                    }
                },
                enabled = name.isNotBlank()
            ) {
                Text("생성")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

@Composable
fun CreateFileDialog(
    onDismiss: () -> Unit,
    onCreateFile: (relativePath: String) -> Unit
) {
    var path by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("새 파일 생성") },
        text = {
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                label = { Text("상대 경로 (예: src/main.js)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (path.isNotBlank()) {
                        onCreateFile(path.trim())
                        onDismiss()
                    }
                },
                enabled = path.isNotBlank()
            ) {
                Text("생성")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

/**
 * 명세서 9.4항: AI 변경 제안 요청 및 Diff 검토 후 사용자 명시적 승인 다이얼로그.
 */
@Composable
fun AiAssistantApprovalDialog(
    activeFilePath: String?,
    lastContext: AiContextPackage?,
    pendingProposal: ChangeProposal?,
    onDismiss: () -> Unit,
    onGenerateProposal: (prompt: String) -> Unit,
    onApproveApply: () -> Unit,
    onReject: () -> Unit
) {
    var prompt by remember { mutableStateOf("주석 정리 및 가독성 개선") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI 어시스턴트 & 변경 제안 승인") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "대상 파일: ${activeFilePath ?: "열린 파일 없음"}",
                    style = MaterialTheme.typography.labelLarge
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("AI 작업 지시") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onGenerateProposal(prompt) },
                    enabled = activeFilePath != null && prompt.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("변경 제안(ChangeProposal) 생성")
                }

                if (lastContext != null) {
                    Text(
                        text = "전송 범위: ${lastContext.includedFiles.joinToString()} | 예상 토큰: ~${lastContext.estimatedPromptTokens}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (lastContext.sensitiveWarnings.isNotEmpty()) {
                        Text(
                            text = "민감정보 경고: ${lastContext.sensitiveWarnings.joinToString()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                if (pendingProposal != null) {
                    HorizontalDivider()
                    Text(
                        text = "승인 대기 제안: ${pendingProposal.summary}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    pendingProposal.fileDiffs.forEach { diff ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = diff.unifiedDiff,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onApproveApply,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("승인 후 적용")
                        }
                        OutlinedButton(
                            onClick = onReject,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("거절")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}

@Composable
fun GitHubSyncDialog(
    gitState: GitState?,
    isConnected: Boolean,
    onDismiss: () -> Unit,
    onConnect: (owner: String, repo: String, token: String) -> Unit,
    onPush: (commitMessage: String) -> Unit
) {
    var owner by remember { mutableStateOf(gitState?.repositoryOwner ?: "akashic-dev") }
    var repo by remember { mutableStateOf(gitState?.repositoryName ?: "mobile-ide-project") }
    var token by remember { mutableStateOf("ghp_sample_token_1234567890") }
    var commitMessage by remember { mutableStateOf("Update project files from Akashic Re Cords") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GitHub 연동 및 동기화") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isConnected) {
                        "연결됨: ${gitState?.repositoryOwner}/${gitState?.repositoryName} (${gitState?.currentBranch})"
                    } else {
                        "미연결 (토큰은 Android Keystore로 암호화되어 보관됩니다)"
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(value = owner, onValueChange = { owner = it }, label = { Text("Owner") }, singleLine = true)
                OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("Repository") }, singleLine = true)
                OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("Access Token") }, singleLine = true)
                Button(
                    onClick = { onConnect(owner.trim(), repo.trim(), token.trim()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("저장소 안전 연결")
                }
                HorizontalDivider()
                OutlinedTextField(
                    value = commitMessage,
                    onValueChange = { commitMessage = it },
                    label = { Text("커밋 메시지") },
                    singleLine = true
                )
                Button(
                    onClick = { onPush(commitMessage.trim()) },
                    enabled = isConnected && commitMessage.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("변경 사항 Commit & Push")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}

@Composable
fun RemoteBuildDialog(
    activeBuild: BuildRecord?,
    artifacts: List<Artifact>,
    onDismiss: () -> Unit,
    onTriggerBuild: (ArtifactType) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GitHub Actions 원격 Android 빌드") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onTriggerBuild(ArtifactType.DEBUG_APK) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Debug APK 빌드")
                    }
                    OutlinedButton(
                        onClick = { onTriggerBuild(ArtifactType.RELEASE_AAB) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Release AAB 빌드")
                    }
                }
                if (activeBuild != null) {
                    Text(
                        text = "최근 빌드: ${activeBuild.workflowName} | 상태: ${activeBuild.status} | 단계: ${activeBuild.currentStep ?: "-"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (artifacts.isNotEmpty()) {
                    HorizontalDivider()
                    Text("검증된 빌드 산출물 (${artifacts.size}개)", style = MaterialTheme.typography.labelLarge)
                    artifacts.takeLast(5).forEach { art ->
                        val installLabel = if (art.isDirectlyInstallableOnAndroid) "기기 직접 설치 가능(APK)" else "스토어 배포용 번들(AAB)"
                        Text(
                            text = "• [${art.type}] ${art.sizeBytes}B | 서명:${art.isSigned} | $installLabel\n  SHA-256: ${art.sha256Hash.take(20)}...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}

@Composable
fun BackupAndSnapshotsDialog(
    snapshots: List<Snapshot>,
    lastBackupPath: String?,
    onDismiss: () -> Unit,
    onExportZip: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("스냅샷 & ZIP 백업 관리") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onExportZip, modifier = Modifier.fillMaxWidth()) {
                    Text("현재 프로젝트 표준 ZIP 백업 생성")
                }
                if (lastBackupPath != null) {
                    Text(
                        text = "최근 백업 경로:\n$lastBackupPath",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                HorizontalDivider()
                Text("자동/안전 스냅샷 이력 (${snapshots.size}개)", style = MaterialTheme.typography.labelLarge)
                snapshots.take(8).forEach { snap ->
                    Text(
                        text = "• [${snap.trigger}] ${snap.targetRelativePath ?: "전체"} (${snap.sizeBytes}B)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}
```

---

### 7. 저장 위치: `app/src/main/java/com/akashic/records/ui/IdeWorkspaceScreen.kt` (신규 생성)
```kotlin:Adaptive IDE Workspace Screen:app/src/main/java/com/akashic/records/ui/IdeWorkspaceScreen.kt
package com.akashic.records.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akashic.records.core.model.Diagnostic
import com.akashic.records.core.model.DiagnosticSeverity
import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.Project
import com.akashic.records.ui.components.AiAssistantApprovalDialog
import com.akashic.records.ui.components.BackupAndSnapshotsDialog
import com.akashic.records.ui.components.CreateFileDialog
import com.akashic.records.ui.components.CreateProjectDialog
import com.akashic.records.ui.components.GitHubSyncDialog
import com.akashic.records.ui.components.IsolatedPreviewPane
import com.akashic.records.ui.components.MultiGroupEditorPane
import com.akashic.records.ui.components.RemoteBuildDialog

/**
 * 스마트폰 집중형 / 태블릿 분할형 적응형 모바일 IDE 메인 워크스페이스 (명세서 7장).
 */
@Composable
fun IdeWorkspaceScreen(viewModel: IdeWorkspaceViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showCreateProjectDialog by remember { mutableStateOf(false) }
    var showCreateFileDialog by remember { mutableStateOf(false) }
    var showAiDialog by remember { mutableStateOf(false) }
    var showGitHubDialog by remember { mutableStateOf(false) }
    var showBuildDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTabletLayout = when (state.layoutMode) {
            WorkspaceLayoutMode.AUTO -> maxWidth >= 840.dp
            WorkspaceLayoutMode.TABLET_SPLIT -> true
            WorkspaceLayoutMode.PHONE_FOCUSED -> false
        }

        if (state.isFullScreenPreview) {
            // 전체화면 미리보기 + 하단 콘솔 접근 유지 (명세서 7.4, 7.7항)
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                IsolatedPreviewPane(
                    projectType = state.activeProject?.type,
                    projectRootDir = viewModel.getActiveProjectRootDir(),
                    preset = state.previewPreset,
                    refreshCounter = state.previewRefreshCounter,
                    isFullScreen = true,
                    onSelectPreset = viewModel::setPreviewDevicePreset,
                    onRefresh = viewModel::triggerPreviewRefresh,
                    onToggleFullScreen = { viewModel.setFullScreenPreview(false) },
                    onPreviewConsoleLog = viewModel::appendConsoleLog,
                    modifier = Modifier.weight(1f)
                )
                ConsoleAndDiagnosticsPanel(
                    diagnostics = state.diagnostics,
                    consoleLogs = state.consoleLogs,
                    isExpanded = state.isConsoleExpanded,
                    onToggleExpand = viewModel::toggleConsoleExpanded,
                    onClearLogs = viewModel::clearConsoleLogs,
                    onSelectDiagnostic = { diag ->
                        viewModel.setFullScreenPreview(false)
                        viewModel.openFileInEditor(diag.fileRelativePath)
                    }
                )
            }
        } else {
            Scaffold(
                topBar = {
                    IdeTopCommandBar(
                        projects = state.projects,
                        activeProject = state.activeProject,
                        hasUnsavedChanges = state.dirtyPaths.isNotEmpty(),
                        isTabletLayout = isTabletLayout,
                        onSelectProject = viewModel::openProject,
                        onNewProject = { showCreateProjectDialog = true },
                        onSave = viewModel::saveActiveFile,
                        onTogglePreview = viewModel::togglePreviewPane,
                        onToggleSplitEditor = viewModel::toggleSplitOrientation,
                        onToggleLayoutMode = {
                            val next = if (isTabletLayout) {
                                WorkspaceLayoutMode.PHONE_FOCUSED
                            } else {
                                WorkspaceLayoutMode.TABLET_SPLIT
                            }
                            viewModel.setLayoutMode(next)
                        },
                        onOpenAi = { showAiDialog = true },
                        onOpenGitHub = { showGitHubDialog = true },
                        onOpenBuild = { showBuildDialog = true },
                        onOpenBackup = { showBackupDialog = true }
                    )
                },
                bottomBar = {
                    if (!isTabletLayout) {
                        NavigationBar {
                            NavigationBarItem(
                                selected = state.activeMobilePane == ActiveMobilePane.EXPLORER,
                                onClick = { viewModel.setActiveMobilePane(ActiveMobilePane.EXPLORER) },
                                icon = { Icon(Icons.Default.Folder, contentDescription = "탐색기") },
                                label = { Text("탐색기") }
                            )
                            NavigationBarItem(
                                selected = state.activeMobilePane == ActiveMobilePane.EDITOR,
                                onClick = { viewModel.setActiveMobilePane(ActiveMobilePane.EDITOR) },
                                icon = { Icon(Icons.Default.Code, contentDescription = "편집기") },
                                label = { Text("편집기") }
                            )
                            NavigationBarItem(
                                selected = state.activeMobilePane == ActiveMobilePane.PREVIEW,
                                onClick = { viewModel.setActiveMobilePane(ActiveMobilePane.PREVIEW) },
                                icon = { Icon(Icons.Default.PlayArrow, contentDescription = "미리보기") },
                                label = { Text("미리보기") }
                            )
                            NavigationBarItem(
                                selected = state.activeMobilePane == ActiveMobilePane.CONSOLE,
                                onClick = { viewModel.setActiveMobilePane(ActiveMobilePane.CONSOLE) },
                                icon = { Icon(Icons.Default.Terminal, contentDescription = "콘솔") },
                                label = { Text("콘솔 (${state.diagnostics.size})") }
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    // 상태/오류 배너
                    val bannerMsg = state.errorMessage ?: state.statusMessage
                    if (bannerMsg != null) {
                        Surface(
                            color = if (state.errorMessage != null) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = bannerMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = viewModel::dismissBanner) {
                                    Text("확인")
                                }
                            }
                        }
                    }

                    if (isTabletLayout) {
                        // 태블릿 분할형 모드: 좌측 파일 탐색기 + 중앙 편집기 + 우측 미리보기 + 하단 콘솔
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                if (state.isTabletExplorerVisible) {
                                    FileExplorerPanel(
                                        entries = state.fileEntries,
                                        showHidden = state.showHiddenFiles,
                                        searchQuery = state.fileSearchQuery,
                                        onSearchQueryChange = viewModel::updateFileSearchQuery,
                                        onToggleHidden = viewModel::toggleHiddenFiles,
                                        onCreateFileClick = { showCreateFileDialog = true },
                                        onOpenFile = viewModel::openFileInEditor,
                                        onDeleteFile = viewModel::deleteFileSafely,
                                        modifier = Modifier
                                            .width(250.dp)
                                            .fillMaxHeight()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .fillMaxHeight()
                                            .background(MaterialTheme.colorScheme.outlineVariant)
                                    )
                                }

                                MultiGroupEditorPane(
                                    projectId = state.activeProject?.id.orEmpty(),
                                    session = state.editorSession,
                                    openContents = state.openContents,
                                    dirtyPaths = state.dirtyPaths,
                                    useWebViewEditor = state.isOfflineEditorAssetAvailable,
                                    onSelectTab = viewModel::selectTab,
                                    onCloseTab = viewModel::closeTab,
                                    onNativeCodeChanged = viewModel::onCodeEdited,
                                    onWebBridgeMessage = viewModel::onWebEditorMessageReceived,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )

                                if (state.isPreviewVisible) {
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .fillMaxHeight()
                                            .background(MaterialTheme.colorScheme.outlineVariant)
                                    )
                                    IsolatedPreviewPane(
                                        projectType = state.activeProject?.type,
                                        projectRootDir = viewModel.getActiveProjectRootDir(),
                                        preset = state.previewPreset,
                                        refreshCounter = state.previewRefreshCounter,
                                        isFullScreen = false,
                                        onSelectPreset = viewModel::setPreviewDevicePreset,
                                        onRefresh = viewModel::triggerPreviewRefresh,
                                        onToggleFullScreen = { viewModel.setFullScreenPreview(true) },
                                        onPreviewConsoleLog = viewModel::appendConsoleLog,
                                        modifier = Modifier
                                            .weight(0.9f)
                                            .fillMaxHeight()
                                    )
                                }
                            }

                            ConsoleAndDiagnosticsPanel(
                                diagnostics = state.diagnostics,
                                consoleLogs = state.consoleLogs,
                                isExpanded = state.isConsoleExpanded,
                                onToggleExpand = viewModel::toggleConsoleExpanded,
                                onClearLogs = viewModel::clearConsoleLogs,
                                onSelectDiagnostic = { diag -> viewModel.openFileInEditor(diag.fileRelativePath) }
                            )
                        }
                    } else {
                        // 스마트폰 집중형 모드
                        when (state.activeMobilePane) {
                            ActiveMobilePane.EXPLORER -> {
                                FileExplorerPanel(
                                    entries = state.fileEntries,
                                    showHidden = state.showHiddenFiles,
                                    searchQuery = state.fileSearchQuery,
                                    onSearchQueryChange = viewModel::updateFileSearchQuery,
                                    onToggleHidden = viewModel::toggleHiddenFiles,
                                    onCreateFileClick = { showCreateFileDialog = true },
                                    onOpenFile = viewModel::openFileInEditor,
                                    onDeleteFile = viewModel::deleteFileSafely,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            ActiveMobilePane.EDITOR -> {
                                MultiGroupEditorPane(
                                    projectId = state.activeProject?.id.orEmpty(),
                                    session = state.editorSession,
                                    openContents = state.openContents,
                                    dirtyPaths = state.dirtyPaths,
                                    useWebViewEditor = state.isOfflineEditorAssetAvailable,
                                    onSelectTab = viewModel::selectTab,
                                    onCloseTab = viewModel::closeTab,
                                    onNativeCodeChanged = viewModel::onCodeEdited,
                                    onWebBridgeMessage = viewModel::onWebEditorMessageReceived,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            ActiveMobilePane.PREVIEW -> {
                                IsolatedPreviewPane(
                                    projectType = state.activeProject?.type,
                                    projectRootDir = viewModel.getActiveProjectRootDir(),
                                    preset = state.previewPreset,
                                    refreshCounter = state.previewRefreshCounter,
                                    isFullScreen = false,
                                    onSelectPreset = viewModel::setPreviewDevicePreset,
                                    onRefresh = viewModel::triggerPreviewRefresh,
                                    onToggleFullScreen = { viewModel.setFullScreenPreview(true) },
                                    onPreviewConsoleLog = viewModel::appendConsoleLog,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            ActiveMobilePane.CONSOLE -> {
                                ConsoleAndDiagnosticsPanel(
                                    diagnostics = state.diagnostics,
                                    consoleLogs = state.consoleLogs,
                                    isExpanded = true,
                                    onToggleExpand = {},
                                    onClearLogs = viewModel::clearConsoleLogs,
                                    onSelectDiagnostic = { diag -> viewModel.openFileInEditor(diag.fileRelativePath) },
                                    fullHeight = true
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateProjectDialog) {
        CreateProjectDialog(
            onDismiss = { showCreateProjectDialog = false },
            onCreate = viewModel::createNewProject
        )
    }

    if (showCreateFileDialog) {
        CreateFileDialog(
            onDismiss = { showCreateFileDialog = false },
            onCreateFile = { path -> viewModel.createNewFile(path) }
        )
    }

    if (showAiDialog) {
        AiAssistantApprovalDialog(
            activeFilePath = viewModel.getActiveFilePath(),
            lastContext = state.lastAiContext,
            pendingProposal = state.pendingProposal,
            onDismiss = { showAiDialog = false },
            onGenerateProposal = viewModel::prepareAiChangeProposal,
            onApproveApply = {
                viewModel.approveAndApplyPendingAiProposal()
                showAiDialog = false
            },
            onReject = viewModel::rejectPendingAiProposal
        )
    }

    if (showGitHubDialog) {
        GitHubSyncDialog(
            gitState = state.gitState,
            isConnected = state.isGitHubConnected,
            onDismiss = { showGitHubDialog = false },
            onConnect = viewModel::connectGitHubAccountAndRepo,
            onPush = viewModel::pushCurrentProjectToGitHub
        )
    }

    if (showBuildDialog) {
        RemoteBuildDialog(
            activeBuild = state.activeBuildRecord,
            artifacts = state.buildArtifacts,
            onDismiss = { showBuildDialog = false },
            onTriggerBuild = viewModel::triggerRemoteAndroidBuild
        )
    }

    if (showBackupDialog) {
        BackupAndSnapshotsDialog(
            snapshots = state.recentSnapshots,
            lastBackupPath = state.lastBackupFilePath,
            onDismiss = { showBackupDialog = false },
            onExportZip = viewModel::exportProjectZipBackup
        )
    }
}

@Composable
private fun IdeTopCommandBar(
    projects: List<Project>,
    activeProject: Project?,
    hasUnsavedChanges: Boolean,
    isTabletLayout: Boolean,
    onSelectProject: (Project) -> Unit,
    onNewProject: () -> Unit,
    onSave: () -> Unit,
    onTogglePreview: () -> Unit,
    onToggleSplitEditor: () -> Unit,
    onToggleLayoutMode: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenGitHub: () -> Unit,
    onOpenBuild: () -> Unit,
    onOpenBackup: () -> Unit
) {
    var projectMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                TextButton(onClick = { projectMenuExpanded = true }) {
                    Text(
                        text = activeProject?.name ?: "프로젝트 선택",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                DropdownMenu(
                    expanded = projectMenuExpanded,
                    onDismissRequest = { projectMenuExpanded = false }
                ) {
                    projects.forEach { proj ->
                        DropdownMenuItem(
                            text = { Text("${proj.name} (${proj.type})") },
                            onClick = {
                                projectMenuExpanded = false
                                onSelectProject(proj)
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("+ 새 프로젝트 생성") },
                        onClick = {
                            projectMenuExpanded = false
                            onNewProject()
                        }
                    )
                }
            }

            Badge(
                containerColor = if (hasUnsavedChanges) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                }
            ) {
                Text(
                    text = if (hasUnsavedChanges) "미저장" else "저장됨",
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            IconButton(onClick = onSave) {
                Icon(Icons.Default.Save, contentDescription = "수동 저장")
            }
            IconButton(onClick = onToggleSplitEditor) {
                Icon(Icons.Default.Splitscreen, contentDescription = "분할 편집 전환")
            }
            IconButton(onClick = onTogglePreview) {
                Icon(Icons.Default.PlayArrow, contentDescription = "미리보기")
            }
            IconButton(onClick = onOpenAi) {
                Icon(Icons.Default.AutoAwesome, contentDescription = "AI 어시스턴트")
            }
            IconButton(onClick = onOpenGitHub) {
                Icon(Icons.Default.CloudUpload, contentDescription = "GitHub")
            }
            IconButton(onClick = onOpenBuild) {
                Icon(Icons.Default.Build, contentDescription = "원격 빌드")
            }
            IconButton(onClick = onOpenBackup) {
                Icon(Icons.Default.Backup, contentDescription = "백업")
            }
            FilterChip(
                selected = isTabletLayout,
                onClick = onToggleLayoutMode,
                label = { Text(if (isTabletLayout) "분할형" else "집중형", style = MaterialTheme.typography.labelSmall) }
            )
        }
    }
}

@Composable
private fun FileExplorerPanel(
    entries: List<FileEntry>,
    showHidden: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onToggleHidden: () -> Unit,
    onCreateFileClick: () -> Unit,
    onOpenFile: (String) -> Unit,
    onDeleteFile: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("파일 탐색기", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onToggleHidden, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = if (showHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = "숨김 파일 토글",
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(onClick = onCreateFileClick, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Add, contentDescription = "새 파일", modifier = Modifier.size(18.dp))
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text("파일 검색...", style = MaterialTheme.typography.bodySmall) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
        )

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(entries, key = { it.relativePath }) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !entry.isDirectory) {
                            onOpenFile(entry.relativePath)
                        }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (entry.isDirectory) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = entry.relativePath,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!entry.isDirectory) {
                        IconButton(
                            onClick = { onDeleteFile(entry.relativePath) },
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "안전 삭제",
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleAndDiagnosticsPanel(
    diagnostics: List<Diagnostic>,
    consoleLogs: List<String>,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onClearLogs: () -> Unit,
    onSelectDiagnostic: (Diagnostic) -> Unit,
    fullHeight: Boolean = false
) {
    Surface(
        tonalElevation = 3.dp,
        modifier = if (fullHeight) {
            Modifier.fillMaxSize()
        } else {
            Modifier
                .fillMaxWidth()
                .height(if (isExpanded) 170.dp else 38.dp)
        }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "콘솔 & 진단 (오류/경고 ${diagnostics.size}건)",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onClearLogs) {
                    Text("지우기", style = MaterialTheme.typography.labelSmall)
                }
                if (!fullHeight) {
                    IconButton(onClick = onToggleExpand, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                            contentDescription = "콘솔 접기/펼치기"
                        )
                    }
                }
            }

            if (isExpanded || fullHeight) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    items(diagnostics, key = { it.id }) { diag ->
                        val color = when (diag.severity) {
                            DiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            DiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            DiagnosticSeverity.INFO -> MaterialTheme.colorScheme.primary
                        }
                        Text(
                            text = "[${diag.source}] ${diag.fileRelativePath}:${diag.line}:${diag.column} — ${diag.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = color,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectDiagnostic(diag) }
                                .padding(vertical = 2.dp)
                        )
                    }
                    items(consoleLogs) { logLine ->
                        Text(
                            text = logLine,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}
```

---

### 8. 저장 위치: `app/src/main/java/com/akashic/records/MainActivity.kt` (전체 교체)
```kotlin:Main Activity:app/src/main/java/com/akashic/records/MainActivity.kt
package com.akashic.records

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akashic.records.di.AkashicAppContainer
import com.akashic.records.ui.IdeWorkspaceScreen
import com.akashic.records.ui.IdeWorkspaceViewModel

/**
 * Akashic Re Cords 통합 모바일 IDE 메인 진입점 (10개 모듈 전체 통합).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val container = remember { AkashicAppContainer(applicationContext) }
            val workspaceViewModel: IdeWorkspaceViewModel = viewModel(
                factory = IdeWorkspaceViewModel.Factory(container)
            )
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    IdeWorkspaceScreen(viewModel = workspaceViewModel)
                }
            }
        }
    }
}
```

---

### 10개 멀티모듈 전체 통합 완료 요약
- 총 10개 모듈(`:core`, `:data`, `:backup`, `:project`, `:editor`, `:analysis`, `:ai`, `:github`, `:build`, `:app`)의 전체 구현 및 `:app` 적응형 IDE 워크스페이스 UI 통합 파일 8개가 모두 생성되었습니다.
- 저장소에 반영하신 뒤 GitHub Actions(`Android Debug Build`)에서 전체 단위 테스트 및 `:app:assembleDebug` APK 빌드 결과를 확인해 주세요!
