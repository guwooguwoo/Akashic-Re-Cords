package com.akashic.records.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.ViewSidebar
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akashic.records.core.model.Diagnostic
import com.akashic.records.core.model.DiagnosticSeverity
import com.akashic.records.core.model.EditorGroup
import com.akashic.records.core.model.EditorSplitOrientation
import com.akashic.records.core.model.FileEntry
import com.akashic.records.ui.components.AiAssistantPromptDialog
import com.akashic.records.ui.components.AiProposalApprovalDialog
import com.akashic.records.ui.components.GitHubSyncDialog
import com.akashic.records.ui.components.IsolatedCodeEditorPane
import com.akashic.records.ui.components.IsolatedPreviewPane
import com.akashic.records.ui.components.NewFileDialog
import com.akashic.records.ui.components.NewProjectDialog
import com.akashic.records.ui.components.RemoteBuildDialog
import kotlinx.coroutines.launch

/**
 * 스마트폰 집중형 / 태블릿 분할형 적응형 모바일 IDE 메인 워크스페이스 화면 (명세서 7장).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdeWorkspaceScreen(
    viewModel: IdeWorkspaceViewModel
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.activeProject == null) {
        ProjectListScreen(
            projects = state.projects,
            isProjectsLoaded = state.isProjectsLoaded,
            isBusy = state.isBusy,
            onSelectProject = viewModel::selectProject,
            onCreateProject = viewModel::createProject
        )
    } else {
        IdeWorkspaceEditorScreen(viewModel = viewModel)
    }
}

@Composable
private fun IdeWorkspaceEditorScreen(
    viewModel: IdeWorkspaceViewModel
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var showNewProjectDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showAiPromptDialog by remember { mutableStateOf(false) }
    var showGitHubDialog by remember { mutableStateOf(false) }
    var showBuildDialog by remember { mutableStateOf(false) }
    var showProjectMenu by remember { mutableStateOf(false) }

    // AI 변경 제안 대기 상태가 생기면 즉시 사용자 승인 Diff 다이얼로그 표시 (명세서 9.4항)
    state.pendingAiProposal?.let { pending ->
        AiProposalApprovalDialog(
            pending = pending,
            onApprove = viewModel::approveAndApplyAiProposal,
            onReject = viewModel::rejectAiProposal
        )
    }

    if (showNewProjectDialog) {
        NewProjectDialog(
            onDismiss = { showNewProjectDialog = false },
            onCreateProject = viewModel::createProject
        )
    }
    if (showNewFileDialog) {
        NewFileDialog(
            onDismiss = { showNewFileDialog = false },
            onCreateFile = viewModel::createNewFile
        )
    }
    if (showAiPromptDialog) {
        AiAssistantPromptDialog(
            activeFilePath = state.activeTab?.fileRelativePath,
            onDismiss = { showAiPromptDialog = false },
            onRequestProposal = viewModel::generateAiImprovementProposal
        )
    }
    if (showGitHubDialog) {
        GitHubSyncDialog(
            gitState = state.gitState,
            onDismiss = { showGitHubDialog = false },
            onPush = viewModel::triggerGitHubSync
        )
    }
    if (showBuildDialog) {
        RemoteBuildDialog(
            latestBuild = state.latestBuildRecord,
            artifacts = state.buildArtifacts,
            onDismiss = { showBuildDialog = false },
            onTriggerBuild = viewModel::triggerRemoteBuild
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTabletWide = when (state.layoutMode) {
            WorkspaceLayoutMode.AUTO -> maxWidth >= 840.dp
            WorkspaceLayoutMode.SMARTPHONE_FOCUS -> false
            WorkspaceLayoutMode.TABLET_SPLIT -> true
        }

        val drawerState = rememberDrawerState(
            initialValue = if (state.isExplorerDrawerOpen) DrawerValue.Open else DrawerValue.Closed
        )
        LaunchedEffect(state.isExplorerDrawerOpen) {
            if (state.isExplorerDrawerOpen) drawerState.open() else drawerState.close()
        }

        @OptIn(ExperimentalMaterial3Api::class)
        val mainScaffold: @Composable () -> Unit = {
            Scaffold(
                topBar = {
                    TopAppBar(
                        navigationIcon = {
                            if (!isTabletWide) {
                                IconButton(onClick = {
                                    scope.launch { drawerState.open() }
                                }) {
                                    Icon(Icons.Default.Menu, contentDescription = "파일 탐색기 열기")
                                }
                            }
                        },
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box {
                                    TextButton(onClick = { showProjectMenu = true }) {
                                        Text(
                                            text = state.activeProject?.name ?: "프로젝트 선택",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showProjectMenu,
                                        onDismissRequest = { showProjectMenu = false }
                                    ) {
                                        state.projects.forEach { proj ->
                                            DropdownMenuItem(
                                                text = { Text("${proj.name} (${proj.type})") },
                                                onClick = {
                                                    showProjectMenu = false
                                                    viewModel.selectProject(proj)
                                                }
                                            )
                                        }
                                        HorizontalDivider()
                                        DropdownMenuItem(
                                            text = { Text("+ 새 프로젝트 생성") },
                                            onClick = {
                                                showProjectMenu = false
                                                showNewProjectDialog = true
                                            }
                                        )
                                    }
                                }

                                Badge(
                                    containerColor = if (state.hasUnsavedChanges) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    }
                                ) {
                                    Text(
                                        text = if (state.hasUnsavedChanges) "미저장" else "저장됨",
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                }
                            }
                        },
                        actions = {
                            IconButton(onClick = viewModel::saveActiveFile) {
                                Icon(Icons.Default.Save, contentDescription = "저장")
                            }
                            IconButton(onClick = viewModel::togglePreviewPanel) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "실행/미리보기")
                            }
                            IconButton(onClick = { showAiPromptDialog = true }) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = "AI 어시스턴트")
                            }
                            IconButton(onClick = { showGitHubDialog = true }) {
                                Icon(Icons.Default.CloudUpload, contentDescription = "GitHub")
                            }
                            IconButton(onClick = { showBuildDialog = true }) {
                                Icon(Icons.Default.Build, contentDescription = "원격 빌드")
                            }
                            IconButton(onClick = viewModel::toggleSplitEditor) {
                                Icon(Icons.Default.Splitscreen, contentDescription = "분할 편집 전환")
                            }
                            IconButton(onClick = viewModel::cycleLayoutMode) {
                                Icon(Icons.Default.ViewSidebar, contentDescription = "레이아웃 모드 전환")
                            }
                        }
                    )
                },
                bottomBar = {
                    if (!isTabletWide) {
                        NavigationBar {
                            NavigationBarItem(
                                selected = state.smartphoneSection == SmartphoneFocusSection.EDITOR,
                                onClick = { viewModel.setSmartphoneSection(SmartphoneFocusSection.EDITOR) },
                                icon = { Icon(Icons.Default.Code, contentDescription = "편집기") },
                                label = { Text("편집기") }
                            )
                            NavigationBarItem(
                                selected = state.smartphoneSection == SmartphoneFocusSection.EXPLORER,
                                onClick = { viewModel.setSmartphoneSection(SmartphoneFocusSection.EXPLORER) },
                                icon = { Icon(Icons.Default.FolderOpen, contentDescription = "파일") },
                                label = { Text("파일") }
                            )
                            NavigationBarItem(
                                selected = state.smartphoneSection == SmartphoneFocusSection.PREVIEW,
                                onClick = { viewModel.setSmartphoneSection(SmartphoneFocusSection.PREVIEW) },
                                icon = { Icon(Icons.Default.PlayArrow, contentDescription = "미리보기") },
                                label = { Text("미리보기") }
                            )
                            NavigationBarItem(
                                selected = state.smartphoneSection == SmartphoneFocusSection.CONSOLE,
                                onClick = { viewModel.setSmartphoneSection(SmartphoneFocusSection.CONSOLE) },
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
                    state.statusBannerMessage?.let { banner ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = banner,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = viewModel::dismissBanner,
                                    modifier = Modifier.size(20.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "알림 닫기")
                                }
                            }
                        }
                    }

                    if (isTabletWide) {
                        // 태블릿 분할형 레이아웃: 좌측 탐색기 + 중앙 편집기(+분할) + 우측 미리보기 + 하단 콘솔
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            FileExplorerSidebar(
                                entries = state.fileEntries,
                                activeFilePath = state.activeTab?.fileRelativePath,
                                searchQuery = state.fileSearchQuery,
                                showHiddenFiles = state.showHiddenFiles,
                                onSearchQueryChanged = viewModel::updateFileSearchQuery,
                                onToggleHiddenFiles = viewModel::toggleShowHiddenFiles,
                                onNewFileClick = { showNewFileDialog = true },
                                onFileSelected = viewModel::openFileInEditor,
                                onDeleteFile = viewModel::deleteFileWithSnapshot,
                                modifier = Modifier
                                    .width(250.dp)
                                    .fillMaxHeight()
                            )
                            VerticalDivider()
                            EditorAreaWithTabs(
                                state = state,
                                viewModel = viewModel,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                            if (state.isPreviewVisible) {
                                VerticalDivider()
                                IsolatedPreviewPane(
                                    project = state.activeProject,
                                    activeFilePath = state.activeTab?.fileRelativePath,
                                    activeFileContent = state.activeTab?.let { state.openFileContents[it.fileRelativePath] }.orEmpty(),
                                    preset = state.previewPreset,
                                    refreshNonce = state.previewRefreshNonce,
                                    onSelectPreset = viewModel::setPreviewPreset,
                                    onRefresh = viewModel::refreshPreview,
                                    onJsError = viewModel::onPreviewJsError,
                                    modifier = Modifier
                                        .weight(0.85f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                        HorizontalDivider()
                        ConsoleAndDiagnosticsPanel(
                            diagnostics = state.diagnostics,
                            logs = state.consoleLogs,
                            isExpanded = state.isConsoleExpanded,
                            onToggleExpand = viewModel::toggleConsoleExpanded,
                            onClearLogs = viewModel::clearConsoleLogs,
                            onDiagnosticClick = { diag -> viewModel.openFileInEditor(diag.fileRelativePath) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (state.isConsoleExpanded) 170.dp else 40.dp)
                        )
                    } else {
                        // 스마트폰 집중형 레이아웃
                        when (state.smartphoneSection) {
                            SmartphoneFocusSection.EDITOR -> {
                                EditorAreaWithTabs(
                                    state = state,
                                    viewModel = viewModel,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                )
                            }
                            SmartphoneFocusSection.EXPLORER -> {
                                FileExplorerSidebar(
                                    entries = state.fileEntries,
                                    activeFilePath = state.activeTab?.fileRelativePath,
                                    searchQuery = state.fileSearchQuery,
                                    showHiddenFiles = state.showHiddenFiles,
                                    onSearchQueryChanged = viewModel::updateFileSearchQuery,
                                    onToggleHiddenFiles = viewModel::toggleShowHiddenFiles,
                                    onNewFileClick = { showNewFileDialog = true },
                                    onFileSelected = viewModel::openFileInEditor,
                                    onDeleteFile = viewModel::deleteFileWithSnapshot,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                )
                            }
                            SmartphoneFocusSection.PREVIEW -> {
                                IsolatedPreviewPane(
                                    project = state.activeProject,
                                    activeFilePath = state.activeTab?.fileRelativePath,
                                    activeFileContent = state.activeTab?.let { state.openFileContents[it.fileRelativePath] }.orEmpty(),
                                    preset = state.previewPreset,
                                    refreshNonce = state.previewRefreshNonce,
                                    onSelectPreset = viewModel::setPreviewPreset,
                                    onRefresh = viewModel::refreshPreview,
                                    onJsError = viewModel::onPreviewJsError,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                )
                            }
                            SmartphoneFocusSection.CONSOLE -> {
                                ConsoleAndDiagnosticsPanel(
                                    diagnostics = state.diagnostics,
                                    logs = state.consoleLogs,
                                    isExpanded = true,
                                    onToggleExpand = {},
                                    onClearLogs = viewModel::clearConsoleLogs,
                                    onDiagnosticClick = { diag -> viewModel.openFileInEditor(diag.fileRelativePath) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!isTabletWide) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(modifier = Modifier.width(280.dp)) {
                        FileExplorerSidebar(
                            entries = state.fileEntries,
                            activeFilePath = state.activeTab?.fileRelativePath,
                            searchQuery = state.fileSearchQuery,
                            showHiddenFiles = state.showHiddenFiles,
                            onSearchQueryChanged = viewModel::updateFileSearchQuery,
                            onToggleHiddenFiles = viewModel::toggleShowHiddenFiles,
                            onNewFileClick = {
                                scope.launch { drawerState.close() }
                                showNewFileDialog = true
                            },
                            onFileSelected = { path ->
                                scope.launch { drawerState.close() }
                                viewModel.openFileInEditor(path)
                            },
                            onDeleteFile = viewModel::deleteFileWithSnapshot,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                },
                content = mainScaffold
            )
        } else {
            mainScaffold()
        }
    }
}

@Composable
private fun EditorAreaWithTabs(
    state: IdeWorkspaceUiState,
    viewModel: IdeWorkspaceViewModel,
    modifier: Modifier = Modifier
) {
    val session = state.editorSession
    val groups = session?.groups.orEmpty()

    Column(modifier = modifier) {
        if (groups.size <= 1) {
            val singleGroup = groups.firstOrNull()
            EditorGroupTabStrip(
                group = singleGroup,
                onSelectTab = { tabId -> singleGroup?.let { viewModel.selectTab(it.id, tabId) } },
                onCloseTab = { tabId -> singleGroup?.let { viewModel.closeTab(it.id, tabId) } }
            )
            val activeTab = state.activeTab
            IsolatedCodeEditorPane(
                projectId = state.activeProject?.id.orEmpty(),
                activeFilePath = activeTab?.fileRelativePath,
                content = activeTab?.let { state.openFileContents[it.fileRelativePath] }.orEmpty(),
                bridgeSequence = state.bridgeSequence,
                pendingBridgeDispatch = state.pendingBridgeDispatch,
                onBridgeMessageReceived = viewModel::onWebBridgePayloadReceived,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else {
            // 2개 분할 그룹 표시 (가로 또는 세로 분할)
            if (session?.splitOrientation == EditorSplitOrientation.VERTICAL) {
                Column(modifier = Modifier.fillMaxSize()) {
                    groups.forEachIndexed { idx, group ->
                        if (idx > 0) HorizontalDivider()
                        SplitGroupPane(
                            group = group,
                            state = state,
                            viewModel = viewModel,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    }
                }
            } else {
                Row(modifier = Modifier.fillMaxSize()) {
                    groups.forEachIndexed { idx, group ->
                        if (idx > 0) VerticalDivider()
                        SplitGroupPane(
                            group = group,
                            state = state,
                            viewModel = viewModel,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SplitGroupPane(
    group: EditorGroup,
    state: IdeWorkspaceUiState,
    viewModel: IdeWorkspaceViewModel,
    modifier: Modifier = Modifier
) {
    val tab = group.tabs.firstOrNull { it.id == group.activeTabId } ?: group.tabs.firstOrNull()
    Column(modifier = modifier) {
        EditorGroupTabStrip(
            group = group,
            onSelectTab = { tabId -> viewModel.selectTab(group.id, tabId) },
            onCloseTab = { tabId -> viewModel.closeTab(group.id, tabId) }
        )
        IsolatedCodeEditorPane(
            projectId = state.activeProject?.id.orEmpty(),
            activeFilePath = tab?.fileRelativePath,
            content = tab?.let { state.openFileContents[it.fileRelativePath] }.orEmpty(),
            bridgeSequence = state.bridgeSequence,
            pendingBridgeDispatch = state.pendingBridgeDispatch,
            onBridgeMessageReceived = viewModel::onWebBridgePayloadReceived,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )
    }
}

@Composable
private fun EditorGroupTabStrip(
    group: EditorGroup?,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit
) {
    val tabs = group?.tabs.orEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (tabs.isEmpty()) {
            Text(
                text = "열린 탭 없음",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp)
            )
        } else {
            tabs.forEach { tab ->
                val isSelected = tab.id == group?.activeTabId
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    modifier = Modifier.clickable { onSelectTab(tab.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val fileName = tab.fileRelativePath.substringAfterLast('/')
                        Text(
                            text = if (tab.hasUnsavedDraft) "$fileName *" else fileName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "탭 닫기",
                            modifier = Modifier
                                .size(14.dp)
                                .clickable { onCloseTab(tab.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileExplorerSidebar(
    entries: List<FileEntry>,
    activeFilePath: String?,
    searchQuery: String,
    showHiddenFiles: Boolean,
    onSearchQueryChanged: (String) -> Unit,
    onToggleHiddenFiles: () -> Unit,
    onNewFileClick: () -> Unit,
    onFileSelected: (String) -> Unit,
    onDeleteFile: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "파일 탐색기",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onToggleHiddenFiles, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = if (showHiddenFiles) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = "숨김 파일 표시 토글",
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onNewFileClick, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "새 파일",
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChanged,
            placeholder = { Text("파일 검색...", style = MaterialTheme.typography.bodySmall) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
        )

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(entries, key = { it.relativePath }) { entry ->
                val isSelected = entry.relativePath == activeFilePath
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                            RoundedCornerShape(4.dp)
                        )
                        .clickable {
                            if (!entry.isDirectory) {
                                onFileSelected(entry.relativePath)
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = entry.relativePath,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!entry.isDirectory) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "파일 삭제",
                            modifier = Modifier
                                .size(14.dp)
                                .clickable { onDeleteFile(entry.relativePath) },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleAndDiagnosticsPanel(
    diagnostics: List<Diagnostic>,
    logs: List<String>,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onClearLogs: () -> Unit,
    onDiagnosticClick: (Diagnostic) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "콘솔 & 진단 (오류/경고 ${diagnostics.size}건 | 로그 ${logs.size}줄)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onToggleExpand() }
            )
            TextButton(onClick = onClearLogs) {
                Text("로그 지우기", style = MaterialTheme.typography.labelSmall)
            }
        }

        if (isExpanded) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(diagnostics, key = { it.id }) { diag ->
                    val badgeColor = when (diag.severity) {
                        DiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                        DiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                        DiagnosticSeverity.INFO -> MaterialTheme.colorScheme.primary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onDiagnosticClick(diag) }
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "[${diag.source}/${diag.severity}]",
                            color = badgeColor,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${diag.fileRelativePath}:${diag.line} — ${diag.message}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                items(logs) { line ->
                    Text(
                        text = line,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
