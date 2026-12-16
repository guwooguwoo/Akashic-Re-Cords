package com.akashic.records.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashic.records.ui.components.AiAssistantModal
import com.akashic.records.ui.components.AiProposalApprovalModal
import com.akashic.records.ui.components.GitHubAndBuildModal
import com.akashic.records.ui.components.MiniHubEditorPane
import com.akashic.records.ui.components.MiniHubFileExplorerSidebar
import com.akashic.records.ui.components.MiniHubPreviewAndConsolePane
import com.akashic.records.ui.components.NewPathNodeModal
import com.akashic.records.ui.components.NewProjectModal
import com.akashic.records.ui.components.ProjectManagerModal
import com.akashic.records.ui.components.WorkspaceSettingsModal
import com.akashic.records.ui.theme.AkashicTheme

/**
 * MiniHub의 레이아웃 구조(컴팩트 헤더 + 모바일 2탭 전환 + 슬라이드 탐색기 + 에디터/미리보기 + 하단 상태바)를
 * 모바일(Compact)과 태블릿(Expanded) 화면에 맞게 통합한 Akashic Re Cords 메인 워크스페이스 화면입니다.
 */
@Composable
fun IdeWorkspaceScreen(
    viewModel: IdeWorkspaceViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val colors = AkashicTheme.colors
    val context = LocalContext.current

    val zipPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        var displayName = "imported_project.zip"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                displayName = cursor.getString(idx) ?: displayName
            }
        }
        viewModel.importZipFromUri(context, uri, displayName)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.editorBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        val isWideScreen = maxWidth >= 768.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // 1. MiniHub 스타일 상단 컴팩트 헤더
            MiniHubTopHeader(
                projectName = state.activeProject?.name ?: "프로젝트 선택",
                isWideScreen = isWideScreen,
                isBusy = state.isBusy,
                onToggleSidebar = { viewModel.toggleSidebar() },
                onOpenProjectManager = { viewModel.openModal(ActiveModalDialog.PROJECT_MANAGER) },
                onOpenSettings = { viewModel.openModal(ActiveModalDialog.SETTINGS) },
                onOpenGitHub = { viewModel.openModal(ActiveModalDialog.GITHUB_AND_BUILD) },
                onOpenAi = { viewModel.openModal(ActiveModalDialog.AI_ASSISTANT) },
                onImportZip = { zipPickerLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                onRunPreview = { viewModel.runPreview() }
            )
            HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)

            // 2. 스마트폰 전용 2탭 전환 바 (코드 에디터 / 미리보기)
            if (!isWideScreen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.editorSidebar)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MobileTabButton(
                        label = "코드 에디터",
                        selected = state.mobileTab == MobileWorkspaceTab.EDITOR,
                        onClick = { viewModel.setMobileTab(MobileWorkspaceTab.EDITOR) },
                        modifier = Modifier.weight(1f)
                    )
                    MobileTabButton(
                        label = "미리보기",
                        selected = state.mobileTab == MobileWorkspaceTab.PREVIEW,
                        onClick = { viewModel.setMobileTab(MobileWorkspaceTab.PREVIEW) },
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
            }

            // 3. 메인 워크스페이스 영역
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (isWideScreen) {
                    // 태블릿 / 데스크톱 3단 분할 뷰 (사이드바 + 에디터 + 미리보기)
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (state.isSidebarOpen) {
                            MiniHubFileExplorerSidebar(
                                activeProject = state.activeProject,
                                fileEntries = state.fileEntries,
                                collapsedFolders = state.collapsedFolders,
                                activeFilePath = state.activeFilePath,
                                onToggleFolder = { viewModel.toggleFolderExpanded(it) },
                                onSelectFile = { viewModel.selectFile(it) },
                                onRequestNewFile = { viewModel.openModal(ActiveModalDialog.NEW_FILE, it) },
                                onRequestNewFolder = { viewModel.openModal(ActiveModalDialog.NEW_FOLDER, it) },
                                onDeleteEntry = { viewModel.deleteEntry(it) },
                                onExportZip = { viewModel.exportProjectZip() },
                                onOpenProjectManager = { viewModel.openModal(ActiveModalDialog.PROJECT_MANAGER) },
                                modifier = Modifier.width(235.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(colors.editorBorder)
                            )
                        }

                        MiniHubEditorPane(
                            activeProject = state.activeProject,
                            openTabs = state.openTabs,
                            dirtyTabs = state.dirtyTabs,
                            activeFilePath = state.activeFilePath,
                            activeFileContent = state.activeFileContent,
                            saveStatusText = state.saveStatusText,
                            isSaving = state.isSaving,
                            isFindBarOpen = state.isFindBarOpen,
                            findQuery = state.findQuery,
                            cursorLine = state.cursorLine,
                            cursorColumn = state.cursorColumn,
                            diagnostics = state.diagnostics,
                            selectedDiagnosticIndex = state.selectedDiagnosticIndex,
                            bridgeSequence = state.bridgeSequence,
                            pendingBridgeDispatch = state.pendingBridgeDispatch,
                            onSelectTab = { viewModel.selectFile(it) },
                            onCloseTab = { viewModel.closeTab(it) },
                            onToggleFindBar = { viewModel.toggleFindBar() },
                            onUpdateFindQuery = { viewModel.updateFindQuery(it) },
                            onFindNext = { viewModel.findNextMatch() },
                            onClearEditor = { viewModel.clearActiveEditorContent() },
                            onInsertSymbol = { snippet, offset -> viewModel.insertSymbolSnippet(snippet, offset) },
                            onJumpError = { viewModel.jumpToError(it) },
                            onBridgeMessageReceived = { raw, origin, mainFrame ->
                                viewModel.onEditorBridgeMessage(raw, origin, mainFrame)
                            },
                            onNotify = {},
                            modifier = Modifier.weight(1f)
                        )

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(colors.editorBorder)
                        )

                        MiniHubPreviewAndConsolePane(
                            activeProject = state.activeProject,
                            activeFilePath = state.activeFilePath,
                            isMobilePreviewFrame = state.isMobilePreviewFrame,
                            isConsoleExpanded = state.isConsoleExpanded,
                            consoleLogs = state.consoleLogs,
                            previewRefreshNonce = state.previewRefreshNonce,
                            onToggleMobileFrame = { viewModel.toggleMobilePreviewFrame() },
                            onRefreshPreview = { viewModel.refreshPreviewOnly() },
                            onBackToEditor = { viewModel.setMobileTab(MobileWorkspaceTab.EDITOR) },
                            onToggleConsole = { viewModel.toggleConsoleExpanded() },
                            onClearConsole = { viewModel.clearConsoleLogs() },
                            onConsoleCaptured = { level, msg, line ->
                                viewModel.appendConsoleLog(level, msg, line)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    // 스마트폰 집중형 뷰 + 좌측 오버레이 파일 탐색기 드로어
                    if (state.mobileTab == MobileWorkspaceTab.EDITOR) {
                        MiniHubEditorPane(
                            activeProject = state.activeProject,
                            openTabs = state.openTabs,
                            dirtyTabs = state.dirtyTabs,
                            activeFilePath = state.activeFilePath,
                            activeFileContent = state.activeFileContent,
                            saveStatusText = state.saveStatusText,
                            isSaving = state.isSaving,
                            isFindBarOpen = state.isFindBarOpen,
                            findQuery = state.findQuery,
                            cursorLine = state.cursorLine,
                            cursorColumn = state.cursorColumn,
                            diagnostics = state.diagnostics,
                            selectedDiagnosticIndex = state.selectedDiagnosticIndex,
                            bridgeSequence = state.bridgeSequence,
                            pendingBridgeDispatch = state.pendingBridgeDispatch,
                            onSelectTab = { viewModel.selectFile(it) },
                            onCloseTab = { viewModel.closeTab(it) },
                            onToggleFindBar = { viewModel.toggleFindBar() },
                            onUpdateFindQuery = { viewModel.updateFindQuery(it) },
                            onFindNext = { viewModel.findNextMatch() },
                            onClearEditor = { viewModel.clearActiveEditorContent() },
                            onInsertSymbol = { snippet, offset -> viewModel.insertSymbolSnippet(snippet, offset) },
                            onJumpError = { viewModel.jumpToError(it) },
                            onBridgeMessageReceived = { raw, origin, mainFrame ->
                                viewModel.onEditorBridgeMessage(raw, origin, mainFrame)
                            },
                            onNotify = {},
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        MiniHubPreviewAndConsolePane(
                            activeProject = state.activeProject,
                            activeFilePath = state.activeFilePath,
                            isMobilePreviewFrame = state.isMobilePreviewFrame,
                            isConsoleExpanded = state.isConsoleExpanded,
                            consoleLogs = state.consoleLogs,
                            previewRefreshNonce = state.previewRefreshNonce,
                            onToggleMobileFrame = { viewModel.toggleMobilePreviewFrame() },
                            onRefreshPreview = { viewModel.refreshPreviewOnly() },
                            onBackToEditor = { viewModel.setMobileTab(MobileWorkspaceTab.EDITOR) },
                            onToggleConsole = { viewModel.toggleConsoleExpanded() },
                            onClearConsole = { viewModel.clearConsoleLogs() },
                            onConsoleCaptured = { level, msg, line ->
                                viewModel.appendConsoleLog(level, msg, line)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // 모바일 슬라이드 사이드바 배경 오버레이
                    AnimatedVisibility(
                        visible = state.isSidebarOpen,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f))
                                .clickable { viewModel.closeSidebar() }
                        )
                    }

                    // 모바일 슬라이드 파일 탐색기
                    AnimatedVisibility(
                        visible = state.isSidebarOpen,
                        enter = slideInHorizontally { -it },
                        exit = slideOutHorizontally { -it }
                    ) {
                        Row(modifier = Modifier.fillMaxHeight()) {
                            MiniHubFileExplorerSidebar(
                                activeProject = state.activeProject,
                                fileEntries = state.fileEntries,
                                collapsedFolders = state.collapsedFolders,
                                activeFilePath = state.activeFilePath,
                                onToggleFolder = { viewModel.toggleFolderExpanded(it) },
                                onSelectFile = { viewModel.selectFile(it) },
                                onRequestNewFile = { viewModel.openModal(ActiveModalDialog.NEW_FILE, it) },
                                onRequestNewFolder = { viewModel.openModal(ActiveModalDialog.NEW_FOLDER, it) },
                                onDeleteEntry = { viewModel.deleteEntry(it) },
                                onExportZip = { viewModel.exportProjectZip() },
                                onOpenProjectManager = {
                                    viewModel.closeSidebar()
                                    viewModel.openModal(ActiveModalDialog.PROJECT_MANAGER)
                                },
                                modifier = Modifier.width(250.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(colors.editorBorder)
                            )
                        }
                    }
                }

                // 하단 토스트 알림 배너 (MiniHub .toast-stack)
                state.statusBannerMessage?.let { msg ->
                    Surface(
                        onClick = { viewModel.dismissBanner() },
                        color = colors.panel,
                        border = BorderStroke(1.dp, colors.editorBorder),
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(18.dp)
                                    .background(colors.editorAccent, RoundedCornerShape(2.dp))
                            )
                            Text(
                                text = msg,
                                color = colors.editorText,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // 4. MiniHub 스타일 최하단 상태바 (.bottom-status)
            HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .background(colors.editorSidebar)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "⑂ ${state.gitState?.currentBranch ?: "local"}",
                    color = colors.editorMuted,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(text = "│", color = colors.editorBorder, fontSize = 9.sp)
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (state.isSaving) colors.amber else colors.green)
                )
                Text(
                    text = if (state.isSaving) "변경사항 저장 중…" else "모든 변경사항 저장됨",
                    color = colors.editorMuted,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = String.format("%.1f KB", state.totalProjectBytes / 1024.0),
                    color = colors.editorMuted,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "Akashic Re Cords",
                    color = colors.editorMuted,
                    fontSize = 9.sp
                )
            }
        }

        // --- 모달 다이얼로그 영역 ---
        when (state.activeModal) {
            ActiveModalDialog.PROJECT_MANAGER -> {
                ProjectManagerModal(
                    projects = state.projects,
                    activeProjectId = state.activeProject?.id,
                    onSelectProject = { viewModel.openProject(it) },
                    onOpenNewProject = { viewModel.openModal(ActiveModalDialog.NEW_PROJECT) },
                    onRequestImportZip = {
                        zipPickerLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                    },
                    onDismiss = { viewModel.closeModal() }
                )
            }

            ActiveModalDialog.NEW_PROJECT -> {
                NewProjectModal(
                    onCreateProject = { name, desc, type, template ->
                        viewModel.createProject(name, desc, type, template)
                    },
                    onDismiss = { viewModel.closeModal() }
                )
            }

            ActiveModalDialog.NEW_FILE -> {
                NewPathNodeModal(
                    isFolder = false,
                    parentFolder = state.newNodeParentFolder,
                    onCreate = { viewModel.createNewFile(it) },
                    onDismiss = { viewModel.closeModal() }
                )
            }

            ActiveModalDialog.NEW_FOLDER -> {
                NewPathNodeModal(
                    isFolder = true,
                    parentFolder = state.newNodeParentFolder,
                    onCreate = { viewModel.createNewFolder(it) },
                    onDismiss = { viewModel.closeModal() }
                )
            }

            ActiveModalDialog.AI_ASSISTANT -> {
                AiAssistantModal(
                    activeFilePath = state.activeFilePath,
                    isBusy = state.isBusy,
                    onRequestProposal = { viewModel.requestAiProposal(it) },
                    onDismiss = { viewModel.closeModal() }
                )
            }

            ActiveModalDialog.GITHUB_AND_BUILD -> {
                GitHubAndBuildModal(
                    defaultOwner = state.gitState?.repositoryOwner ?: "",
                    defaultRepo = state.gitState?.repositoryName ?: "",
                    defaultBranch = state.gitState?.currentBranch ?: "main",
                    hasStoredToken = state.hasGitHubToken,
                    statusLog = state.operationStatusLog,
                    isBusy = state.isBusy,
                    onSaveToken = { viewModel.saveGitHubToken(it) },
                    onPushSingleFile = { owner, repo, branch, msg ->
                        viewModel.pushCurrentOrProjectToGitHub(owner, repo, branch, msg, pushAllProjectFiles = false)
                    },
                    onPushWholeProject = { owner, repo, branch, msg ->
                        viewModel.pushCurrentOrProjectToGitHub(owner, repo, branch, msg, pushAllProjectFiles = true)
                    },
                    onTriggerBuild = { owner, repo, branch, artType ->
                        viewModel.triggerRemoteAndroidBuild(owner, repo, branch, artType)
                    },
                    onDismiss = { viewModel.closeModal() }
                )
            }

            ActiveModalDialog.SETTINGS -> {
                WorkspaceSettingsModal(
                    isDarkTheme = state.isDarkTheme,
                    onToggleTheme = { viewModel.setDarkTheme(it) },
                    onExportZip = { viewModel.exportProjectZip() },
                    onDismiss = { viewModel.closeModal() }
                )
            }

            ActiveModalDialog.NONE -> Unit
        }

        // AI 변경 제안 승인 검토 모달
        state.pendingAiProposal?.let { pending ->
            AiProposalApprovalModal(
                pending = pending,
                isBusy = state.isBusy,
                onApprove = { viewModel.approvePendingAiProposal() },
                onReject = { viewModel.rejectPendingAiProposal() }
            )
        }
    }
}

@Composable
private fun MiniHubTopHeader(
    projectName: String,
    isWideScreen: Boolean,
    isBusy: Boolean,
    onToggleSidebar: () -> Unit,
    onOpenProjectManager: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGitHub: () -> Unit,
    onOpenAi: () -> Unit,
    onImportZip: () -> Unit,
    onRunPreview: () -> Unit
) {
    val colors = AkashicTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(colors.editorSidebar)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 탐색기 토글 버튼
        IconButton(
            onClick = onToggleSidebar,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Menu,
                contentDescription = "파일 탐색기 열기/닫기",
                tint = colors.editorMuted,
                modifier = Modifier.size(19.dp)
            )
        }

        // 브랜드 마크 </>
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.editorAccent),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "</>",
                color = colors.editorSidebar,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace
            )
        }

        // 프로젝트 선택 드롭다운 버튼
        Surface(
            onClick = onOpenProjectManager,
            color = Color.Transparent,
            shape = RoundedCornerShape(6.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = projectName,
                    color = colors.editorText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = "프로젝트 전환",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        Spacer(Modifier.weight(1f))

        // 설정 아이콘
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = "설정",
                tint = colors.editorMuted,
                modifier = Modifier.size(17.dp)
            )
        }

        // AI 어시스턴트 아이콘
        IconButton(onClick = onOpenAi, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = "AI 코드 제안",
                tint = colors.editorAccent,
                modifier = Modifier.size(17.dp)
            )
        }

        // GitHub & 빌드 아이콘
        IconButton(onClick = onOpenGitHub, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Outlined.Code,
                contentDescription = "GitHub & Android 빌드",
                tint = colors.editorMuted,
                modifier = Modifier.size(17.dp)
            )
        }

        // ZIP 불러오기 버튼
        IconButton(onClick = onImportZip, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Outlined.UploadFile,
                contentDescription = "ZIP 불러오기",
                tint = colors.editorMuted,
                modifier = Modifier.size(17.dp)
            )
        }

        // 실행(Run) 강조 버튼
        Surface(
            onClick = onRunPreview,
            enabled = !isBusy,
            color = colors.editorAccent,
            shape = RoundedCornerShape(7.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = if (isWideScreen) 12.dp else 9.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.PlayArrow,
                    contentDescription = "실행",
                    tint = colors.editorSidebar,
                    modifier = Modifier.size(16.dp)
                )
                if (isWideScreen) {
                    Text(
                        text = "실행",
                        color = colors.editorSidebar,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AkashicTheme.colors
    Surface(
        onClick = onClick,
        color = if (selected) colors.editorAccent.copy(alpha = 0.12f) else Color.Transparent,
        border = BorderStroke(1.dp, if (selected) colors.editorAccent.copy(alpha = 0.25f) else Color.Transparent),
        shape = RoundedCornerShape(7.dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) colors.editorAccent else colors.editorMuted,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        }
    }
}
