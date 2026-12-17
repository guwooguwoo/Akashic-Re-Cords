package com.akashic.records.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
 * MiniHub 스타일 적응형 메인 IDE 워크스페이스 화면입니다.
 * - 스마트폰 (< 840dp): 코드 / 미리보기 탭 전환 + 슬라이드 파일 탐색기
 * - 태블릿 (>= 840dp): 좌측 탐색기 + 중앙 편집기 + 우측 미리보기 분할 레이아웃
 */
@Composable
fun IdeWorkspaceScreen(viewModel: IdeWorkspaceViewModel) {
    val state by viewModel.uiState.collectAsState()
    val colors = AkashicTheme.colors
    val context = LocalContext.current

    val zipImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var displayName = "imported_project.zip"
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            displayName = cursor.getString(idx) ?: displayName
                        }
                    }
                }
            viewModel.importZipFromUri(context, uri, displayName)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.editorBg)
            .statusBarsPadding()
    ) {
        val isWideScreen = maxWidth >= 840.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // 1. MiniHub 상단 헤더 바
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(colors.editorHeader)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = { viewModel.toggleSidebar() },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Menu,
                        contentDescription = "탐색기 토글",
                        tint = if (state.isSidebarOpen) colors.editorAccent else colors.editorText,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // 프로젝트 선택 버튼
                Surface(
                    onClick = { viewModel.openModal(ActiveModalDialog.PROJECT_MANAGER) },
                    color = colors.panel,
                    border = BorderStroke(1.dp, colors.editorBorder),
                    shape = RoundedCornerShape(7.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = colors.editorAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = state.activeProject?.name ?: "프로젝트 선택",
                            color = colors.editorText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // 저장
                IconButton(
                    onClick = { viewModel.saveCurrentFileNow() },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Save,
                        contentDescription = "저장",
                        tint = if (state.dirtyTabs.isNotEmpty()) colors.amber else colors.editorMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }

                // AI 제안
                IconButton(
                    onClick = { viewModel.openModal(ActiveModalDialog.AI_ASSISTANT) },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = "AI 코드 제안",
                        tint = colors.editorAccent,
                        modifier = Modifier.size(16.dp)
                    )
                }

                // GitHub / 원격 빌드
                IconButton(
                    onClick = { viewModel.openModal(ActiveModalDialog.GITHUB_AND_BUILD) },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Code,
                        contentDescription = "GitHub 및 빌드",
                        tint = colors.editorText,
                        modifier = Modifier.size(16.dp)
                    )
                }

                // 실행 (미리보기)
                Surface(
                    onClick = { viewModel.runPreview() },
                    color = colors.green.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, colors.green.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = "미리보기 실행",
                            tint = colors.green,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "실행",
                            color = colors.green,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // 테마 전환
                IconButton(
                    onClick = { viewModel.setDarkTheme(!state.isDarkTheme) },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = if (state.isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        contentDescription = "테마 전환",
                        tint = colors.editorMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }

                // 설정
                IconButton(
                    onClick = { viewModel.openModal(ActiveModalDialog.SETTINGS) },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "설정",
                        tint = colors.editorMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            if (state.isBusy) {
                LinearProgressIndicator(
                    color = colors.editorAccent,
                    trackColor = colors.editorBorder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                )
            } else {
                HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
            }

            // 상태 알림 배너
            AnimatedVisibility(visible = !state.statusBannerMessage.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.editorAccent.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.statusBannerMessage.orEmpty(),
                        color = colors.editorText,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "닫기",
                        tint = colors.editorMuted,
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { viewModel.dismissBanner() }
                    )
                }
            }

            // 2. 스마트폰 전용 코드/미리보기 전환 탭
            if (!isWideScreen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(colors.editorSidebar)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val isEditor = state.mobileTab == MobileWorkspaceTab.EDITOR
                    Surface(
                        onClick = { viewModel.setMobileTab(MobileWorkspaceTab.EDITOR) },
                        color = if (isEditor) colors.editorBg else Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            if (isEditor) colors.editorBorder else Color.Transparent
                        ),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Code,
                                contentDescription = null,
                                tint = if (isEditor) colors.editorAccent else colors.editorMuted,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "코드",
                                color = if (isEditor) colors.editorText else colors.editorMuted,
                                fontSize = 11.sp,
                                fontWeight = if (isEditor) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }

                    val isPreview = state.mobileTab == MobileWorkspaceTab.PREVIEW
                    Surface(
                        onClick = { viewModel.setMobileTab(MobileWorkspaceTab.PREVIEW) },
                        color = if (isPreview) colors.editorBg else Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            if (isPreview) colors.editorBorder else Color.Transparent
                        ),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Visibility,
                                contentDescription = null,
                                tint = if (isPreview) colors.editorAccent else colors.editorMuted,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "미리보기",
                                color = if (isPreview) colors.editorText else colors.editorMuted,
                                fontSize = 11.sp,
                                fontWeight = if (isPreview) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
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
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (state.isSidebarOpen) {
                            MiniHubFileExplorerSidebar(
                                activeProject = state.activeProject,
                                fileEntries = state.fileEntries,
                                collapsedFolders = state.collapsedFolders,
                                activeFilePath = state.activeFilePath,
                                onToggleFolder = { viewModel.toggleFolderExpanded(it) },
                                onSelectFile = { viewModel.selectFile(it) },
                                onRequestNewFile = { parent ->
                                    viewModel.openModal(ActiveModalDialog.NEW_FILE, parent)
                                },
                                onRequestNewFolder = { parent ->
                                    viewModel.openModal(ActiveModalDialog.NEW_FOLDER, parent)
                                },
                                onDeleteEntry = { viewModel.deleteEntry(it) },
                                onExportZip = { viewModel.exportProjectZip() },
                                onOpenProjectManager = {
                                    viewModel.openModal(ActiveModalDialog.PROJECT_MANAGER)
                                },
                                modifier = Modifier.width(230.dp)
                            )
                            VerticalDivider(color = colors.editorBorder, thickness = 1.dp)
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
                            onInsertSymbol = { snippet, offset ->
                                viewModel.insertSymbolSnippet(snippet, offset)
                            },
                            onJumpError = { viewModel.jumpToError(it) },
                            onBridgeMessageReceived = { raw, origin, isMain ->
                                viewModel.onEditorBridgeMessage(raw, origin, isMain)
                            },
                            onNotify = { msg -> viewModel.appendConsoleLog("info", msg, null) },
                            modifier = Modifier.weight(1.05f)
                        )

                        VerticalDivider(color = colors.editorBorder, thickness = 1.dp)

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
                            modifier = Modifier.weight(0.95f)
                        )
                    }
                } else {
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
                            onInsertSymbol = { snippet, offset ->
                                viewModel.insertSymbolSnippet(snippet, offset)
                            },
                            onJumpError = { viewModel.jumpToError(it) },
                            onBridgeMessageReceived = { raw, origin, isMain ->
                                viewModel.onEditorBridgeMessage(raw, origin, isMain)
                            },
                            onNotify = { msg -> viewModel.appendConsoleLog("info", msg, null) },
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

                    // 스마트폰 오버레이 파일 탐색기 드로어
                    if (state.isSidebarOpen) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f))
                                .clickable { viewModel.closeSidebar() }
                        )
                        MiniHubFileExplorerSidebar(
                            activeProject = state.activeProject,
                            fileEntries = state.fileEntries,
                            collapsedFolders = state.collapsedFolders,
                            activeFilePath = state.activeFilePath,
                            onToggleFolder = { viewModel.toggleFolderExpanded(it) },
                            onSelectFile = { viewModel.selectFile(it) },
                            onRequestNewFile = { parent ->
                                viewModel.openModal(ActiveModalDialog.NEW_FILE, parent)
                            },
                            onRequestNewFolder = { parent ->
                                viewModel.openModal(ActiveModalDialog.NEW_FOLDER, parent)
                            },
                            onDeleteEntry = { viewModel.deleteEntry(it) },
                            onExportZip = { viewModel.exportProjectZip() },
                            onOpenProjectManager = {
                                viewModel.openModal(ActiveModalDialog.PROJECT_MANAGER)
                            },
                            modifier = Modifier
                                .width(260.dp)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }
    }

    // 4. 모달 다이얼로그 연결
    when (state.activeModal) {
        ActiveModalDialog.PROJECT_MANAGER -> {
            ProjectManagerModal(
                projects = state.projects,
                activeProjectId = state.activeProject?.id,
                onSelectProject = { viewModel.openProject(it) },
                onOpenNewProject = { viewModel.openModal(ActiveModalDialog.NEW_PROJECT) },
                onRequestImportZip = {
                    zipImportLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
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
                onCreate = { path -> viewModel.createNewFile(path) },
                onDismiss = { viewModel.closeModal() }
            )
        }

        ActiveModalDialog.NEW_FOLDER -> {
            NewPathNodeModal(
                isFolder = true,
                parentFolder = state.newNodeParentFolder,
                onCreate = { path -> viewModel.createNewFolder(path) },
                onDismiss = { viewModel.closeModal() }
            )
        }

        ActiveModalDialog.AI_ASSISTANT -> {
            AiAssistantModal(
                activeFilePath = state.activeFilePath,
                isBusy = state.isBusy,
                onRequestProposal = { prompt -> viewModel.requestAiProposal(prompt) },
                onDismiss = { viewModel.closeModal() }
            )
        }

        ActiveModalDialog.GITHUB_AND_BUILD -> {
            GitHubAndBuildModal(
                defaultOwner = state.gitState?.repositoryOwner.orEmpty(),
                defaultRepo = state.gitState?.repositoryName.orEmpty(),
                defaultBranch = state.gitState?.currentBranch ?: "main",
                hasStoredToken = state.hasGitHubToken,
                statusLog = state.operationStatusLog,
                isBusy = state.isBusy,
                onSaveToken = { viewModel.saveGitHubToken(it) },
                onPushSingleFile = { owner, repo, branch, msg ->
                    viewModel.pushCurrentOrProjectToGitHub(
                        owner = owner,
                        repo = repo,
                        branch = branch,
                        commitMessage = msg,
                        pushAllProjectFiles = false
                    )
                },
                onPushWholeProject = { owner, repo, branch, msg ->
                    viewModel.pushCurrentOrProjectToGitHub(
                        owner = owner,
                        repo = repo,
                        branch = branch,
                        commitMessage = msg,
                        pushAllProjectFiles = true
                    )
                },
                onTriggerBuild = { owner, repo, branch, artifactType ->
                    viewModel.triggerRemoteAndroidBuild(owner, repo, branch, artifactType)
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

    // AI 변경 제안 승인 Diff 모달
    val pendingAi = state.pendingAiProposal
    if (pendingAi != null) {
        AiProposalApprovalModal(
            pending = pendingAi,
            isBusy = state.isBusy,
            onApprove = { viewModel.approvePendingAiProposal() },
            onReject = { viewModel.rejectPendingAiProposal() }
        )
    }
}
