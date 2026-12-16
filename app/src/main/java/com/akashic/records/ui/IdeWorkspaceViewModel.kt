package com.akashic.records.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.akashic.records.ai.proposal.ProposedFileEdit
import com.akashic.records.ai.provider.AiPromptContextFile
import com.akashic.records.build.actions.WorkflowDispatchRequest
import com.akashic.records.core.model.Artifact
import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.BuildRecord
import com.akashic.records.core.model.ChangeProposal
import com.akashic.records.core.model.Diagnostic
import com.akashic.records.core.model.EditorSession
import com.akashic.records.core.model.EditorSplitOrientation
import com.akashic.records.core.model.EditorTab
import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.GitState
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.Snapshot
import com.akashic.records.core.model.SnapshotTrigger
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.di.AkashicAppContainer
import com.akashic.records.editor.bridge.EditorBridgeAction
import com.akashic.records.editor.bridge.EditorBridgeMessage
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.editor.session.EditorSessionManager
import com.akashic.records.project.create.ProjectCreationRequest
import com.akashic.records.project.create.ProjectTemplateOption
import com.akashic.records.project.manage.FileSortOrder
import com.akashic.records.ui.preview.PreviewViewportPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch


enum class WorkspaceLayoutMode {
    AUTO,
    SMARTPHONE_FOCUS,
    TABLET_SPLIT
}

enum class SmartphoneFocusSection {
    EDITOR,
    EXPLORER,
    PREVIEW,
    CONSOLE
}

data class PendingAiProposalUiState(
    val proposal: ChangeProposal,
    val edits: List<ProposedFileEdit>,
    val includedFiles: List<String>,
    val containsSensitiveWarning: Boolean
)

data class IdeWorkspaceUiState(
    val projects: List<Project> = emptyList(),
    val isProjectsLoaded: Boolean = false,
    val activeProject: Project? = null,
    val fileEntries: List<FileEntry> = emptyList(),
    val showHiddenFiles: Boolean = false,
    val fileSearchQuery: String = "",
    val fileSortOption: FileSortOrder = FileSortOrder.NAME_ASC,
    val editorSession: EditorSession? = null,
    val openFileContents: Map<String, String> = emptyMap(),
    val fileVersions: Map<String, Long> = emptyMap(),
    val isOfflineBundleReady: Boolean = false,
    val bridgeSequence: Int = 0,
    val pendingBridgeDispatch: EditorBridgeMessage? = null,
    val diagnostics: List<Diagnostic> = emptyList(),
    val consoleLogs: List<String> = emptyList(),
    val isConsoleExpanded: Boolean = true,
    val isPreviewVisible: Boolean = false,
    val previewPreset: PreviewViewportPreset = PreviewViewportPreset.PHONE_LARGE,
    val previewRefreshNonce: Int = 0,
    val layoutMode: WorkspaceLayoutMode = WorkspaceLayoutMode.AUTO,
    val smartphoneSection: SmartphoneFocusSection = SmartphoneFocusSection.EDITOR,
    val isExplorerDrawerOpen: Boolean = false,
    val pendingAiProposal: PendingAiProposalUiState? = null,
    val gitState: GitState? = null,
    val latestBuildRecord: BuildRecord? = null,
    val buildArtifacts: List<Artifact> = emptyList(),
    val snapshots: List<Snapshot> = emptyList(),
    val statusBannerMessage: String? = null,
    val isBusy: Boolean = false
) {
    val hasUnsavedChanges: Boolean
        get() = editorSession?.groups?.any { group -> group.tabs.any { it.hasUnsavedDraft } } == true

    val activeTab: EditorTab?
        get() {
            val session = editorSession ?: return null
            val activeGroup = session.groups.firstOrNull { it.id == session.activeGroupId }
                ?: session.groups.firstOrNull()
                ?: return null
            return activeGroup.tabs.firstOrNull { it.id == activeGroup.activeTabId }
                ?: activeGroup.tabs.firstOrNull()
        }
}

class IdeWorkspaceViewModel(
    private val container: AkashicAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(IdeWorkspaceUiState())
    val uiState: StateFlow<IdeWorkspaceUiState> = _uiState.asStateFlow()

    /** 편집 버퍼와 탭 상태는 프로젝트마다 별도 관리한다. */
    private var editorSessionManager: EditorSessionManager? = null

    init {
        initializeWorkspace()
    }

    private fun initializeWorkspace() {
        viewModelScope.launch {
            // 실제 Room 메타데이터를 사용한다. 디렉터리 이름으로 가짜 프로젝트 ID를 만들지 않는다.
            val initialProjects = container.database.projectDao()
                .observeAllProjects()
                .first()
                .map { it.toDomain() }

            _uiState.update {
                it.copy(
                    projects = initialProjects,
                    isProjectsLoaded = true,
                    isOfflineBundleReady = false
                )
            }
            appendLog("SYSTEM", "프로젝트 메타데이터 로드 완료: ${initialProjects.size}개")
            appendLog("SYSTEM", "오프라인 편집기 번들은 별도 검증 전까지 준비 완료로 표시하지 않습니다.")

            // 앱 시작 시 프로젝트를 자동 생성하거나 임의로 열지 않는다.
            // 사용자가 프로젝트 목록에서 직접 선택한 경우에만 IDE로 진입한다.

            container.database.projectDao().observeAllProjects().collect { entities ->
                val projects = entities.map { it.toDomain() }
                _uiState.update { it.copy(projects = projects) }
            }
        }
    }

    fun createProject(
        name: String,
        description: String,
        type: ProjectType,
        useTemplate: Boolean
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val request = ProjectCreationRequest(
                name = name,
                description = description,
                type = type,
                templateOption = if (useTemplate) {
                    ProjectTemplateOption.STARTER_TEMPLATE
                } else {
                    ProjectTemplateOption.EMPTY
                },
                useInternalStorage = true
            )
            container.projectCreator.createProject(request)
                .onSuccess { created ->
                    _uiState.update { state ->
                        state.copy(
                            projects = (state.projects.filterNot { it.id == created.id } + created),
                            isBusy = false,
                            statusBannerMessage = "프로젝트 생성 완료: ${created.name}"
                        )
                    }
                    appendLog("INFO", "프로젝트 생성 완료: ${created.name} (${created.type})")
                    selectProject(created)
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isBusy = false, statusBannerMessage = "프로젝트 생성 실패: ${error.message}")
                    }
                    appendLog("ERROR", "프로젝트 생성 실패: ${error.message}")
                }
        }
    }

    fun selectProject(project: Project) {
        val manager = container.createEditorSessionManager(project.id)
        editorSessionManager = manager
        _uiState.update {
            it.copy(
                activeProject = project,
                editorSession = manager.sessionFlow.value,
                openFileContents = emptyMap(),
                fileVersions = emptyMap(),
                diagnostics = emptyList(),
                gitState = null,
                buildArtifacts = emptyList(),
                latestBuildRecord = null,
                pendingAiProposal = null,
                statusBannerMessage = "프로젝트 열림: ${project.name}"
            )
        }
        appendLog("INFO", "프로젝트 열기: ${project.name}")
        refreshFileTree()
    }

    fun refreshFileTree() {
        val project = _uiState.value.activeProject ?: return
        viewModelScope.launch {
            runCatching {
                container.projectFileManager.searchEntries(
                    projectId = project.id,
                    query = _uiState.value.fileSearchQuery,
                    includeHidden = _uiState.value.showHiddenFiles,
                    sortOrder = _uiState.value.fileSortOption
                )
            }.onSuccess { entries ->
                _uiState.update { it.copy(fileEntries = entries) }
            }.onFailure { error ->
                appendLog("ERROR", "파일 목록 조회 실패: ${error.message}")
            }
        }
    }

    fun updateFileSearchQuery(query: String) {
        _uiState.update { it.copy(fileSearchQuery = query) }
        refreshFileTree()
    }

    fun toggleShowHiddenFiles() {
        _uiState.update { it.copy(showHiddenFiles = !it.showHiddenFiles) }
        refreshFileTree()
    }

    fun openFileInEditor(relativePath: String) {
        val project = _uiState.value.activeProject ?: return
        val root = project.storageLocation as? StorageLocation.InternalStorage ?: run {
            appendLog("WARNING", "현재 편집기는 내부 저장소 프로젝트만 파일 열기를 지원합니다.")
            return
        }
        val manager = editorSessionManager ?: return

        viewModelScope.launch {
            val cached = manager.getDocumentState(relativePath)?.content
                ?: _uiState.value.openFileContents[relativePath]
            val content = cached ?: container.fileStorage.readText(
                FileLocation.InternalFile(root.rootAbsolutePath, relativePath)
            ).getOrElse { error ->
                appendLog("ERROR", "파일 열기 실패($relativePath): ${error.message}")
                return@launch
            }
            val version = _uiState.value.fileVersions[relativePath]
                ?: _uiState.value.fileEntries.firstOrNull { it.relativePath == relativePath }?.version
                ?: 1L

            manager.openFileTab(relativePath, content, version)
            val session = manager.sessionFlow.value
            val nextSequence = _uiState.value.bridgeSequence + 1
            _uiState.update {
                it.copy(
                    editorSession = session,
                    openFileContents = it.openFileContents + (relativePath to content),
                    fileVersions = it.fileVersions + (relativePath to version),
                    bridgeSequence = nextSequence,
                    pendingBridgeDispatch = EditorBridgeMessage(
                        action = EditorBridgeAction.OPEN_FILE,
                        projectId = project.id,
                        relativePath = relativePath,
                        content = content,
                        language = languageForPath(relativePath)
                    ),
                    smartphoneSection = SmartphoneFocusSection.EDITOR,
                    isExplorerDrawerOpen = false
                )
            }
            runStaticAnalysisForFile(relativePath, content, version)
        }
    }

    fun selectTab(groupId: String, tabId: String) {
        val manager = editorSessionManager ?: return
        val project = _uiState.value.activeProject ?: return
        val currentSession = manager.sessionFlow.value
        val tab = currentSession.groups.firstOrNull { it.id == groupId }
            ?.tabs?.firstOrNull { it.id == tabId } ?: return
        val content = manager.getDocumentState(tab.fileRelativePath)?.content
            ?: _uiState.value.openFileContents[tab.fileRelativePath].orEmpty()
        manager.openFileTab(tab.fileRelativePath, content, tab.baseFileVersion, groupId)
        val activeTab = manager.sessionFlow.value.groups
            .firstOrNull { it.id == groupId }?.tabs?.firstOrNull { it.fileRelativePath == tab.fileRelativePath }
        _uiState.update {
            it.copy(
                editorSession = manager.sessionFlow.value,
                bridgeSequence = it.bridgeSequence + 1,
                pendingBridgeDispatch = if (activeTab != null) {
                    EditorBridgeMessage(
                        action = EditorBridgeAction.OPEN_FILE,
                        projectId = project.id,
                        relativePath = tab.fileRelativePath,
                        content = content,
                        language = languageForPath(tab.fileRelativePath),
                        cursorLine = tab.cursorLine,
                        cursorColumn = tab.cursorColumn,
                        scrollOffsetY = tab.scrollOffsetY
                    )
                } else it.pendingBridgeDispatch
            )
        }
    }

    fun closeTab(groupId: String, tabId: String) {
        val manager = editorSessionManager ?: return
        manager.closeTab(groupId, tabId)
        _uiState.update { it.copy(editorSession = manager.sessionFlow.value) }
    }

    fun toggleSplitEditor() {
        val manager = editorSessionManager ?: return
        val current = manager.sessionFlow.value.splitOrientation
        val next = when (current) {
            EditorSplitOrientation.NONE -> EditorSplitOrientation.HORIZONTAL
            EditorSplitOrientation.HORIZONTAL -> EditorSplitOrientation.VERTICAL
            EditorSplitOrientation.VERTICAL -> EditorSplitOrientation.NONE
        }
        manager.setSplitOrientation(next)
        _uiState.update {
            it.copy(editorSession = manager.sessionFlow.value, statusBannerMessage = "편집기 분할 모드: $next")
        }
    }

    /** 화면 방향에 맞는 편집기 분할을 지정한다. 이미 같은 방향이면 세션을 변경하지 않는다. */
    fun setEditorSplitOrientation(orientation: EditorSplitOrientation) {
        val manager = editorSessionManager ?: return
        if (manager.sessionFlow.value.splitOrientation == orientation) return
        manager.setSplitOrientation(orientation)
        _uiState.update {
            it.copy(editorSession = manager.sessionFlow.value, statusBannerMessage = "편집기 배치: $orientation")
        }
    }

    fun onCodeEdited(
        relativePath: String,
        newContent: String,
        cursorLine: Int = 1,
        cursorColumn: Int = 1,
        scrollOffsetY: Int = 0
    ) {
        val manager = editorSessionManager ?: return
        manager.updateDocumentContent(relativePath, newContent)
        manager.sessionFlow.value.groups
            .flatMap { it.tabs }
            .filter { it.fileRelativePath == relativePath }
            .forEach { tab ->
                manager.updateTabViewportState(
                    tabId = tab.id,
                    cursorLine = cursorLine,
                    cursorColumn = cursorColumn,
                    selectionStart = tab.selectionStartOffset,
                    selectionEnd = tab.selectionEndOffset,
                    scrollOffsetY = scrollOffsetY,
                    foldedRanges = tab.foldedRanges
                )
            }
        _uiState.update {
            it.copy(
                editorSession = manager.sessionFlow.value,
                openFileContents = it.openFileContents + (relativePath to newContent)
            )
        }
        val version = _uiState.value.fileVersions[relativePath] ?: 1L
        runStaticAnalysisForFile(relativePath, newContent, version)
    }

    fun onWebBridgePayloadReceived(rawPayload: String, sourceOrigin: String, isMainFrame: Boolean) {
        val project = _uiState.value.activeProject ?: return
        val manager = editorSessionManager ?: return
        when (val outcome = container.bridgeValidator.validateIncomingMessage(
            rawPayload = rawPayload,
            sourceOrigin = sourceOrigin,
            isMainFrame = isMainFrame,
            expectedProjectId = project.id
        )) {
            is EditorBridgeSecurityValidator.ValidationOutcome.Rejected -> {
                appendLog("WARNING", "Editor Bridge 보안 차단: ${outcome.reason}")
            }
            is EditorBridgeSecurityValidator.ValidationOutcome.Accepted -> {
                val message = outcome.message
                when (message.action) {
                    EditorBridgeAction.EDITOR_READY -> {
                        val tab = _uiState.value.activeTab ?: return
                        val content = _uiState.value.openFileContents[tab.fileRelativePath].orEmpty()
                        _uiState.update {
                            it.copy(
                                bridgeSequence = it.bridgeSequence + 1,
                                pendingBridgeDispatch = EditorBridgeMessage(
                                    action = EditorBridgeAction.OPEN_FILE,
                                    projectId = project.id,
                                    relativePath = tab.fileRelativePath,
                                    content = content,
                                    language = languageForPath(tab.fileRelativePath)
                                )
                            )
                        }
                    }
                    EditorBridgeAction.CONTENT_CHANGED -> {
                        val path = message.relativePath ?: return
                        val content = message.content ?: return
                        onCodeEdited(
                            relativePath = path,
                            newContent = content,
                            cursorLine = message.cursorLine ?: 1,
                            cursorColumn = message.cursorColumn ?: 1,
                            scrollOffsetY = message.scrollOffsetY ?: 0
                        )
                    }
                    EditorBridgeAction.SAVE_REQUEST -> {
                        val path = message.relativePath ?: return
                        message.content?.let { onCodeEdited(path, it) }
                        saveFile(path)
                    }
                    EditorBridgeAction.VIEWPORT_CHANGED -> {
                        val tab = _uiState.value.activeTab ?: return
                        manager.updateTabViewportState(
                            tabId = tab.id,
                            cursorLine = message.cursorLine ?: tab.cursorLine,
                            cursorColumn = message.cursorColumn ?: tab.cursorColumn,
                            selectionStart = tab.selectionStartOffset,
                            selectionEnd = tab.selectionEndOffset,
                            scrollOffsetY = message.scrollOffsetY ?: tab.scrollOffsetY,
                            foldedRanges = tab.foldedRanges
                        )
                        _uiState.update { it.copy(editorSession = manager.sessionFlow.value) }
                    }
                    EditorBridgeAction.EDITOR_ERROR -> {
                        appendLog("ERROR", "편집기 WebView 오류: ${message.errorMessage ?: "알 수 없는 오류"}")
                    }
                    else -> Unit
                }
            }
        }
    }

    fun saveActiveFile() {
        _uiState.value.activeTab?.let { saveFile(it.fileRelativePath) }
    }

    fun saveFile(relativePath: String) {
        val project = _uiState.value.activeProject ?: return
        val root = project.storageLocation as? StorageLocation.InternalStorage ?: run {
            appendLog("ERROR", "현재 저장 기능은 내부 저장소 프로젝트만 지원합니다.")
            return
        }
        val content = _uiState.value.openFileContents[relativePath] ?: return
        val location = FileLocation.InternalFile(root.rootAbsolutePath, relativePath)

        viewModelScope.launch {
            container.fileLockManager.withFileLock<Unit>(project.id, relativePath, "ManualSave") {
                if (container.fileStorage.exists(location)) {
                    val snapshotResult = container.snapshotManager.createAndVerifySnapshot(
                        project = project,
                        location = location,
                        trigger = SnapshotTrigger.AUTO_SAVE
                    )
                    if (snapshotResult.isFailure) {
                        appendLog(
                            "ERROR",
                            "스냅샷 생성 실패로 저장이 중단되었습니다: ${snapshotResult.exceptionOrNull()?.message}"
                        )
                        return@withFileLock
                    }
                    snapshotResult.getOrNull()?.let { snapshot ->
                        _uiState.update { it.copy(snapshots = listOf(snapshot) + it.snapshots.take(29)) }
                    }
                }

                container.fileStorage.writeTextSafely(location, content)
                    .onSuccess {
                        val nextVersion = (_uiState.value.fileVersions[relativePath] ?: 1L) + 1L
                        editorSessionManager?.markDocumentSaved(relativePath, nextVersion)
                        _uiState.update {
                            it.copy(
                                editorSession = editorSessionManager?.sessionFlow?.value,
                                fileVersions = it.fileVersions + (relativePath to nextVersion),
                                previewRefreshNonce = it.previewRefreshNonce + 1,
                                statusBannerMessage = "저장 완료: $relativePath (v$nextVersion)"
                            )
                        }
                        appendLog("INFO", "파일 안전 저장 완료: $relativePath (v$nextVersion)")
                        refreshFileTree()
                    }
                    .onFailure { error -> appendLog("ERROR", "파일 저장 실패($relativePath): ${error.message}") }
                Unit
            }
        }
    }

    fun createNewFile(relativePath: String) {
        val project = _uiState.value.activeProject ?: return
        viewModelScope.launch {
            container.projectFileManager.createFile(project, relativePath, "")
                .onSuccess {
                    appendLog("INFO", "새 파일 생성: $relativePath")
                    refreshFileTree()
                    openFileInEditor(relativePath)
                }
                .onFailure { error -> appendLog("ERROR", "파일 생성 실패: ${error.message}") }
        }
    }

    fun deleteFileWithSnapshot(relativePath: String) {
        val project = _uiState.value.activeProject ?: return
        viewModelScope.launch {
            container.projectFileManager.deleteSafelyWithBackup(project, relativePath)
                .onSuccess { report ->
                    val removedPaths = report.affectedFilePaths.toSet()
                    _uiState.update { state ->
                        state.copy(
                            openFileContents = state.openFileContents - removedPaths,
                            fileVersions = state.fileVersions - removedPaths,
                            diagnostics = state.diagnostics.filterNot { it.fileRelativePath in removedPaths }
                        )
                    }
                    appendLog("INFO", "사전 백업 후 삭제 완료: $relativePath (${report.affectedFilePaths.size}개 파일)")
                    refreshFileTree()
                }
                .onFailure { error -> appendLog("ERROR", "파일 삭제 실패: ${error.message}") }
        }
    }

    private fun runStaticAnalysisForFile(relativePath: String, content: String, fileVersion: Long) {
        val project = _uiState.value.activeProject ?: return
        val fileDiagnostics = container.staticAnalyzer.analyzeFile(
            projectId = project.id,
            fileRelativePath = relativePath,
            content = content,
            fileVersion = fileVersion
        )
        _uiState.update { state ->
            val otherFiles = state.diagnostics.filterNot { it.fileRelativePath == relativePath }
            state.copy(diagnostics = otherFiles + fileDiagnostics)
        }
    }

    /**
     * 현재 소스에는 실제 API 호출을 수행하는 AiProviderAdapter 구현체가 등록되어 있지 않다.
     * 따라서 임의의 주석/가짜 diff를 AI 제안으로 만들지 않고, 안전한 컨텍스트만 준비한 뒤 연결 상태를 알린다.
     */
    fun generateAiImprovementProposal(userPrompt: String) {
        val project = _uiState.value.activeProject ?: return
        val tab = _uiState.value.activeTab ?: run {
            _uiState.update { it.copy(statusBannerMessage = "AI 요청 전에 편집할 파일을 열어 주세요.") }
            return
        }
        if (userPrompt.isBlank()) {
            _uiState.update { it.copy(statusBannerMessage = "AI 요청 내용을 입력해 주세요.") }
            return
        }

        val currentContent = _uiState.value.openFileContents[tab.fileRelativePath].orEmpty()
        val currentVersion = _uiState.value.fileVersions[tab.fileRelativePath] ?: tab.baseFileVersion
        val safeContext = runCatching {
            container.aiContextPrivacyFilter.prepareSafeContext(
                selectedFiles = listOf(
                    AiPromptContextFile(
                        relativePath = tab.fileRelativePath,
                        content = currentContent,
                        fileVersion = currentVersion
                    )
                )
            )
        }.getOrElse { error ->
            _uiState.update { it.copy(statusBannerMessage = "AI 컨텍스트 준비 실패: ${error.message}") }
            appendLog("ERROR", "AI 컨텍스트 준비 실패: ${error.message}")
            return
        }

        val warningParts = buildList {
            if (safeContext.excludedSensitiveFiles.isNotEmpty()) {
                add("민감 파일 제외 ${safeContext.excludedSensitiveFiles.size}개")
            }
            if (safeContext.maskedSecretCount > 0) add("비밀값 마스킹 ${safeContext.maskedSecretCount}개")
            if (safeContext.truncatedFiles.isNotEmpty()) add("길이 제한 파일 ${safeContext.truncatedFiles.size}개")
        }
        val detail = if (warningParts.isEmpty()) "컨텍스트 보안 검사 완료" else warningParts.joinToString(", ")
        val message = "AI 제공자 어댑터가 아직 연결되지 않아 요청을 전송하거나 변경 제안을 생성하지 않았습니다. ($detail)"
        _uiState.update {
            it.copy(
                pendingAiProposal = null,
                statusBannerMessage = message
            )
        }
        appendLog("WARNING", "$message 프로젝트=${project.name}, 요청=${userPrompt.trim().take(120)}")
    }

    fun approveAndApplyAiProposal() {
        val project = _uiState.value.activeProject ?: return
        val pending = _uiState.value.pendingAiProposal ?: return
        val manager = editorSessionManager

        viewModelScope.launch {
            val approval = container.aiProposalOrchestrator.approveProposal(pending.proposal)
            val result = container.aiProposalOrchestrator.applyApprovedProposal(
                project = project,
                proposal = pending.proposal,
                approval = approval,
                approvedEdits = pending.edits,
                currentCommitSha = _uiState.value.gitState?.headCommitSha,
                currentFileVersions = _uiState.value.fileVersions
            )
            result.onSuccess {
                pending.edits.forEach { edit ->
                    val nextVersion = (_uiState.value.fileVersions[edit.targetRelativePath] ?: 1L) + 1L
                    manager?.openFileTab(edit.targetRelativePath, edit.proposedFullContent, nextVersion)
                    manager?.updateDocumentContent(edit.targetRelativePath, edit.proposedFullContent)
                    manager?.markDocumentSaved(edit.targetRelativePath, nextVersion)
                    _uiState.update { state ->
                        state.copy(
                            openFileContents = state.openFileContents + (edit.targetRelativePath to edit.proposedFullContent),
                            fileVersions = state.fileVersions + (edit.targetRelativePath to nextVersion),
                            bridgeSequence = state.bridgeSequence + 1,
                            pendingBridgeDispatch = EditorBridgeMessage(
                                action = EditorBridgeAction.OPEN_FILE,
                                projectId = project.id,
                                relativePath = edit.targetRelativePath,
                                content = edit.proposedFullContent,
                                language = languageForPath(edit.targetRelativePath)
                            )
                        )
                    }
                    runStaticAnalysisForFile(edit.targetRelativePath, edit.proposedFullContent, nextVersion)
                }
                _uiState.update {
                    it.copy(
                        editorSession = manager?.sessionFlow?.value,
                        pendingAiProposal = null,
                        previewRefreshNonce = it.previewRefreshNonce + 1,
                        statusBannerMessage = "AI 변경 제안 승인 및 안전 적용 완료"
                    )
                }
                appendLog("INFO", "사용자 승인 AI 변경 제안 적용 완료")
                refreshFileTree()
            }.onFailure { error ->
                _uiState.update {
                    it.copy(pendingAiProposal = null, statusBannerMessage = "AI 변경 적용 차단: ${error.message}")
                }
                appendLog("ERROR", "AI 변경 적용 차단: ${error.message}")
            }
        }
    }

    fun rejectAiProposal() {
        _uiState.update {
            it.copy(
                pendingAiProposal = null,
                statusBannerMessage = "AI 변경 제안이 거부되었습니다. 원본 파일은 변경되지 않았습니다."
            )
        }
        appendLog("INFO", "사용자가 AI 변경 제안을 거부했습니다.")
    }

    /** 저장소 연결 정보 설정 UI가 아직 없으므로 임의의 owner/repository를 만들지 않는다. */
    fun triggerGitHubSync(commitMessage: String) {
        val project = _uiState.value.activeProject ?: return
        val git = _uiState.value.gitState
        if (git?.repositoryOwner.isNullOrBlank() || git?.repositoryName.isNullOrBlank()) {
            val message = "GitHub 저장소가 설정되지 않았습니다. 저장소 owner/repository 연결 기능을 먼저 설정해야 합니다."
            _uiState.update { it.copy(statusBannerMessage = message) }
            appendLog("WARNING", message)
            return
        }

        viewModelScope.launch {
            val token = container.gitHubAuthManager.getPersonalAccessToken().getOrElse { error ->
                val message = "GitHub 인증 토큰을 찾을 수 없습니다: ${error.message}"
                _uiState.update { it.copy(statusBannerMessage = message) }
                appendLog("ERROR", message)
                return@launch
            }
            val message = "GitHub Push는 변경 diff를 사용자에게 표시하고 명시적으로 검토받는 UI가 준비된 뒤 사용할 수 있습니다."
            _uiState.update { it.copy(statusBannerMessage = message) }
            appendLog("WARNING", "$message (프로젝트=${project.name}, 토큰은 저장소에서만 읽음)")
            // GitSyncOrchestrator는 isDiffReviewedByUser=true인 경우에만 Push를 허용한다.
            // 현재 화면에는 diff 검토/승인 절차가 없으므로 원격 변경을 전송하지 않는다.
            // 토큰은 보안 저장소에서 읽었으며 로그나 UI 상태에는 노출하지 않는다.
            @Suppress("UNUSED_VARIABLE") val authenticatedToken = token
        }
    }

    /** 원격 빌드 요청은 실제 저장소 연결이 설정된 경우에만 실행하고, QUEUED를 성공으로 취급하지 않는다. */
    fun triggerRemoteBuild(artifactType: ArtifactType) {
        val project = _uiState.value.activeProject ?: return
        val git = _uiState.value.gitState
        if (git?.repositoryOwner.isNullOrBlank() || git?.repositoryName.isNullOrBlank()) {
            val message = "원격 빌드에 사용할 GitHub 저장소가 설정되지 않았습니다."
            _uiState.update { it.copy(statusBannerMessage = message) }
            appendLog("WARNING", message)
            return
        }

        if (artifactType != ArtifactType.DEBUG_APK) {
            val message = "현재 저장소에 등록된 android-build.yml은 Debug APK 빌드만 지원합니다. RELEASE APK/AAB 워크플로를 추가하기 전에는 요청할 수 없습니다."
            _uiState.update { it.copy(statusBannerMessage = message) }
            appendLog("WARNING", message)
            return
        }

        viewModelScope.launch {
            val token = container.gitHubAuthManager.getPersonalAccessToken().getOrElse { error ->
                val message = "원격 빌드 인증 토큰을 찾을 수 없습니다: ${error.message}"
                _uiState.update { it.copy(statusBannerMessage = message) }
                appendLog("ERROR", message)
                return@launch
            }
            val repository = git ?: return@launch
            val workflowName = "android-build.yml"
            val request = WorkflowDispatchRequest(
                owner = repository.repositoryOwner!!,
                repo = repository.repositoryName!!,
                workflowFileName = workflowName,
                branch = repository.currentBranch,
                requestedArtifactType = artifactType
            )
            val requested = container.remoteBuildOrchestrator.requestRemoteBuild(
                projectId = project.id,
                request = request,
                accessToken = token
            ).getOrElse { error ->
                val message = "원격 빌드 요청 실패: ${error.message}"
                _uiState.update { it.copy(statusBannerMessage = message) }
                appendLog("ERROR", message)
                return@launch
            }
            _uiState.update {
                it.copy(
                    latestBuildRecord = requested,
                    statusBannerMessage = "원격 빌드가 접수되었습니다. 현재 상태: ${requested.status}"
                )
            }
            appendLog("BUILD", "원격 빌드 접수: ${requested.status} / $workflowName")

            val syncResult = container.remoteBuildOrchestrator.syncBuildExecution(
                owner = repository.repositoryOwner!!,
                repo = repository.repositoryName!!,
                currentRecord = requested,
                accessToken = token,
                artifactStorageDir = container.artifactsRootDir,
                existingProjectArtifacts = _uiState.value.buildArtifacts
            )
            syncResult.onSuccess { snapshot ->
                val status = snapshot.buildRecord.status
                _uiState.update {
                    it.copy(
                        latestBuildRecord = snapshot.buildRecord,
                        buildArtifacts = it.buildArtifacts + snapshot.verifiedArtifacts,
                        diagnostics = it.diagnostics + snapshot.buildDiagnostics,
                        statusBannerMessage = "원격 빌드 상태: $status"
                    )
                }
                appendLog("BUILD", "원격 빌드 상태 동기화: $status / 검증 산출물 ${snapshot.verifiedArtifacts.size}개")
            }.onFailure { error ->
                val message = "빌드 상태 동기화 실패: ${error.message}"
                _uiState.update { it.copy(statusBannerMessage = message) }
                appendLog("ERROR", message)
            }
        }
    }

    fun togglePreviewPanel() {
        _uiState.update {
            val next = !it.isPreviewVisible
            it.copy(
                isPreviewVisible = next,
                smartphoneSection = if (next) SmartphoneFocusSection.PREVIEW else SmartphoneFocusSection.EDITOR
            )
        }
    }

    fun setPreviewPreset(preset: PreviewViewportPreset) {
        _uiState.update { it.copy(previewPreset = preset) }
    }

    fun refreshPreview() {
        _uiState.update { it.copy(previewRefreshNonce = it.previewRefreshNonce + 1) }
    }

    fun cycleLayoutMode() {
        _uiState.update {
            val next = when (it.layoutMode) {
                WorkspaceLayoutMode.AUTO -> WorkspaceLayoutMode.SMARTPHONE_FOCUS
                WorkspaceLayoutMode.SMARTPHONE_FOCUS -> WorkspaceLayoutMode.TABLET_SPLIT
                WorkspaceLayoutMode.TABLET_SPLIT -> WorkspaceLayoutMode.AUTO
            }
            it.copy(layoutMode = next, statusBannerMessage = "레이아웃 모드: $next")
        }
    }

    fun setSmartphoneSection(section: SmartphoneFocusSection) {
        _uiState.update {
            it.copy(
                smartphoneSection = section,
                isPreviewVisible = section == SmartphoneFocusSection.PREVIEW
            )
        }
    }

    fun setExplorerDrawerOpen(open: Boolean) {
        _uiState.update { it.copy(isExplorerDrawerOpen = open) }
    }

    fun toggleConsoleExpanded() {
        _uiState.update { it.copy(isConsoleExpanded = !it.isConsoleExpanded) }
    }

    fun clearConsoleLogs() {
        _uiState.update { it.copy(consoleLogs = emptyList()) }
    }

    fun onPreviewJsError(message: String) {
        appendLog("ERROR", "[Preview JS] $message")
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    private fun languageForPath(relativePath: String): String {
        return when (relativePath.substringAfterLast('.', "").lowercase()) {
            "kt", "kts" -> "kotlin"
            "java" -> "java"
            "js", "mjs", "cjs" -> "javascript"
            "ts", "tsx" -> "typescript"
            "jsx" -> "javascript"
            "html", "htm" -> "html"
            "css", "scss", "less" -> "css"
            "json" -> "json"
            "xml" -> "xml"
            "md", "markdown" -> "markdown"
            "py" -> "python"
            "sh", "bash" -> "shell"
            "yml", "yaml" -> "yaml"
            "sql" -> "sql"
            "gradle" -> "groovy"
            else -> "plaintext"
        }
    }

    private fun appendLog(level: String, message: String) {
        _uiState.update {
            it.copy(consoleLogs = (it.consoleLogs + "[$level] $message").takeLast(200))
        }
    }

    class Factory(private val container: AkashicAppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return IdeWorkspaceViewModel(container) as T
        }
    }
}
