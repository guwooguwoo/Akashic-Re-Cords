
package com.akashic.records.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.akashic.records.ai.proposal.ProposedFileEdit
import com.akashic.records.ai.provider.AiCompletionResponse
import com.akashic.records.backup.zip.ZipBackupMode
import com.akashic.records.build.actions.WorkflowDispatchRequest
import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.BuildRecord
import com.akashic.records.core.model.BuildStatus
import com.akashic.records.core.model.ChangeProposal
import com.akashic.records.core.model.Diagnostic
import com.akashic.records.core.model.DiagnosticSeverity
import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.FileLocation
import com.akashic.records.core.model.GitState
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.di.AkashicAppContainer
import com.akashic.records.editor.bridge.EditorBridgeAction
import com.akashic.records.editor.bridge.EditorBridgeMessage
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.github.client.GitPushFileChange
import com.akashic.records.project.create.ProjectTemplateOption
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class MobileWorkspaceTab {
    EDITOR,
    PREVIEW
}

enum class ActiveModalDialog {
    NONE,
    PROJECT_MANAGER,
    NEW_PROJECT,
    NEW_FILE,
    NEW_FOLDER,
    AI_ASSISTANT,
    GITHUB_AND_BUILD,
    SETTINGS
}

data class ConsoleLogEntry(
    val id: Long,
    val level: String,
    val message: String,
    val line: Int? = null,
    val timestampText: String
)

data class PendingAiProposalUiState(
    val proposal: ChangeProposal,
    val edits: List<ProposedFileEdit>,
    val containsSensitiveWarning: Boolean
)

data class IdeWorkspaceUiState(
    val isDarkTheme: Boolean = true,
    val projects: List<Project> = emptyList(),
    val activeProject: Project? = null,
    val fileEntries: List<FileEntry> = emptyList(),
    val collapsedFolders: Set<String> = emptySet(),
    val openTabs: List<String> = emptyList(),
    val dirtyTabs: Set<String> = emptySet(),
    val activeFilePath: String? = null,
    val activeFileContent: String = "",
    val totalProjectBytes: Long = 0L,
    val isSidebarOpen: Boolean = false,
    val mobileTab: MobileWorkspaceTab = MobileWorkspaceTab.EDITOR,
    val isSaving: Boolean = false,
    val saveStatusText: String = "저장됨",
    val isFindBarOpen: Boolean = false,
    val findQuery: String = "",
    val cursorLine: Int = 1,
    val cursorColumn: Int = 1,
    val diagnostics: List<Diagnostic> = emptyList(),
    val selectedDiagnosticIndex: Int = 0,
    val bridgeSequence: Int = 0,
    val pendingBridgeDispatch: EditorBridgeMessage? = null,
    val isMobilePreviewFrame: Boolean = false,
    val isConsoleExpanded: Boolean = true,
    val consoleLogs: List<ConsoleLogEntry> = emptyList(),
    val previewRefreshNonce: Int = 0,
    val activeModal: ActiveModalDialog = ActiveModalDialog.NONE,
    val newNodeParentFolder: String? = null,
    val pendingAiProposal: PendingAiProposalUiState? = null,
    val gitState: GitState? = null,
    val hasGitHubToken: Boolean = false,
    val latestBuildRecord: BuildRecord? = null,
    val operationStatusLog: String? = null,
    val isBusy: Boolean = false,
    val statusBannerMessage: String? = null
)

class IdeWorkspaceViewModel(
    private val container: AkashicAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(IdeWorkspaceUiState())
    val uiState: StateFlow<IdeWorkspaceUiState> = _uiState.asStateFlow()

    private val draftBuffer = mutableMapOf<String, String>()
    private val fileVersionMap = mutableMapOf<String, Long>()
    private var autoSaveJob: Job? = null
    private var analysisJob: Job? = null
    private var consoleIdSeed = 1L

    init {
        refreshProjectList(selectFirstIfNone = true)
    }

    fun refreshProjectList(selectFirstIfNone: Boolean = false) {
        viewModelScope.launch {
            runCatching {
                container.database.projectDao().getAllProjectsOnce().map { it.toDomain() }
            }.onSuccess { list ->
                val currentId = _uiState.value.activeProject?.id
                val target = list.find { it.id == currentId }
                    ?: if (selectFirstIfNone) list.firstOrNull() else null
                val hasToken = runCatching { container.gitHubAuthManager.hasStoredToken() }.getOrDefault(false)

                _uiState.update {
                    it.copy(
                        projects = list,
                        hasGitHubToken = hasToken
                    )
                }

                if (target != null) {
                    openProject(target)
                }
            }.onFailure { err ->
                notifyBanner("프로젝트 목록 조회 실패: ${err.message}")
            }
        }
    }

    fun openProject(project: Project) {
        viewModelScope.launch {
            autoSaveJob?.cancel()
            draftBuffer.clear()
            fileVersionMap.clear()

            runCatching {
                val entries = container.database.fileEntryDao()
                    .getEntriesForProjectOnce(project.id)
                    .map { it.toDomain() }
                entries.forEach { entry ->
                    fileVersionMap[entry.relativePath] = entry.version
                }
                val totalBytes = entries.filter { !it.isDirectory }.sumOf { it.sizeBytes }
                val firstEditable = entries.firstOrNull { !it.isDirectory && isTextEditable(it.relativePath) }
                    ?: entries.firstOrNull { !it.isDirectory }

                _uiState.update {
                    it.copy(
                        activeProject = project,
                        fileEntries = entries,
                        collapsedFolders = emptySet(),
                        openTabs = listOfNotNull(firstEditable?.relativePath),
                        dirtyTabs = emptySet(),
                        activeFilePath = null,
                        activeFileContent = "",
                        totalProjectBytes = totalBytes,
                        diagnostics = emptyList(),
                        selectedDiagnosticIndex = 0,
                        activeModal = ActiveModalDialog.NONE,
                        gitState = GitState(
                            id = UUID.randomUUID().toString(),
                            projectId = project.id,
                            repositoryOwner = project.githubRepositoryOwner ?: "",
                            repositoryName = project.githubRepositoryName ?: "",
                            defaultBranch = project.defaultBranch ?: "main",
                            currentBranch = project.defaultBranch ?: "main",
                            updatedAtEpochMillis = System.currentTimeMillis()
                        )
                    )
                }

                if (firstEditable != null) {
                    selectFile(firstEditable.relativePath)
                }
            }.onFailure { err ->
                notifyBanner("프로젝트 열기 실패: ${err.message}")
            }
        }
    }

    fun createProject(
        name: String,
        description: String,
        type: ProjectType,
        templateOption: ProjectTemplateOption
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val result = container.projectCreator.createProject(
                name = name,
                description = description,
                type = type,
                templateOption = templateOption
            )
            result.onSuccess { created ->
                _uiState.update { it.copy(isBusy = false, activeModal = ActiveModalDialog.NONE) }
                refreshProjectList(selectFirstIfNone = false)
                openProject(created)
                notifyBanner("프로젝트 '${created.name}' 생성 완료")
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false) }
                notifyBanner("프로젝트 생성 실패: ${err.message}")
            }
        }
    }

    fun importZipFromUri(context: Context, uri: Uri, displayName: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, operationStatusLog = "ZIP 아카이브 검증 중…") }
            runCatching {
                val tempZip = File(container.tempImportDir, "import_${System.currentTimeMillis()}.zip")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tempZip.outputStream().use { output -> input.copyTo(output) }
                } ?: error("선택한 ZIP 파일을 열 수 없습니다.")

                try {
                    val cleanName = displayName.removeSuffix(".zip")
                        .ifBlank { "imported_${System.currentTimeMillis() % 10000}" }
                    container.projectImporter.importFromZip(
                        zipFile = tempZip,
                        projectName = cleanName,
                        preserveGitHistory = false
                    ).getOrThrow()
                } finally {
                    tempZip.delete()
                }
            }.onSuccess { imported ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        activeModal = ActiveModalDialog.NONE,
                        operationStatusLog = "ZIP 가져오기 완료: ${imported.name}"
                    )
                }
                refreshProjectList(selectFirstIfNone = false)
                openProject(imported)
                notifyBanner("ZIP 프로젝트 '${imported.name}' 가져오기 완료")
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        operationStatusLog = "ZIP 가져오기 실패: ${err.message}"
                    )
                }
                notifyBanner("ZIP 가져오기 실패: ${err.message}")
            }
        }
    }

    fun exportProjectZip() {
        val project = _uiState.value.activeProject ?: return
        val rootPath = (project.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath ?: return
        viewModelScope.launch {
            saveCurrentFileNow()
            _uiState.update { it.copy(isBusy = true) }
            val result = container.zipBackupEngine.exportProjectZip(
                projectId = project.id,
                projectName = project.name,
                projectRootDir = File(rootPath),
                mode = ZipBackupMode.STANDARD
            )
            result.onSuccess { report ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        operationStatusLog = "ZIP 내보내기 완료: ${report.zipFile.name} (${report.includedFileCount}개 파일)"
                    )
                }
                notifyBanner("ZIP 백업 내보내기 완료: ${report.zipFile.name}")
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false) }
                notifyBanner("ZIP 내보내기 실패: ${err.message}")
            }
        }
    }

    fun toggleFolderExpanded(folderPath: String) {
        _uiState.update { state ->
            val next = state.collapsedFolders.toMutableSet()
            if (!next.add(folderPath)) next.remove(folderPath)
            state.copy(collapsedFolders = next)
        }
    }

    fun selectFile(relativePath: String) {
        val project = _uiState.value.activeProject ?: return
        val rootPath = (project.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath ?: return

        viewModelScope.launch {
            val currentPath = _uiState.value.activeFilePath
            if (currentPath != null && currentPath != relativePath && currentPath in _uiState.value.dirtyTabs) {
                saveFileInternal(project, rootPath, currentPath, _uiState.value.activeFileContent)
            }

            runCatching {
                draftBuffer[relativePath] ?: run {
                    val loc = FileLocation.InternalFile(rootPath, relativePath)
                    if (!container.fileStorage.exists(loc)) ""
                    else if (!isTextEditable(relativePath)) "// 바이너리 파일: $relativePath"
                    else container.fileStorage.readText(loc).getOrThrow()
                }
            }.onSuccess { text ->
                val tabs = _uiState.value.openTabs.toMutableList()
                if (!tabs.contains(relativePath)) {
                    if (tabs.size >= 8) tabs.removeAt(0)
                    tabs.add(relativePath)
                }

                _uiState.update { state ->
                    state.copy(
                        activeFilePath = relativePath,
                        activeFileContent = text,
                        openTabs = tabs,
                        isSidebarOpen = false,
                        cursorLine = 1,
                        cursorColumn = 1,
                        saveStatusText = if (relativePath in state.dirtyTabs) "저장 중…" else "저장됨",
                        bridgeSequence = state.bridgeSequence + 1,
                        pendingBridgeDispatch = EditorBridgeMessage(
                            action = EditorBridgeAction.OPEN_FILE,
                            projectId = project.id,
                            relativePath = relativePath,
                            content = text,
                            language = detectLanguage(relativePath)
                        )
                    )
                }
                scheduleStaticAnalysis(project.id, relativePath, text)
            }.onFailure { err ->
                notifyBanner("파일 열기 실패: ${err.message}")
            }
        }
    }

    fun closeTab(relativePath: String) {
        val currentTabs = _uiState.value.openTabs
        if (!currentTabs.contains(relativePath)) return
        val nextTabs = currentTabs.filterNot { it == relativePath }
        draftBuffer.remove(relativePath)

        _uiState.update { state ->
            state.copy(
                openTabs = nextTabs,
                dirtyTabs = state.dirtyTabs - relativePath
            )
        }

        if (_uiState.value.activeFilePath == relativePath) {
            val nextFile = nextTabs.lastOrNull()
            if (nextFile != null) {
                selectFile(nextFile)
            } else {
                _uiState.update {
                    it.copy(
                        activeFilePath = null,
                        activeFileContent = "",
                        diagnostics = emptyList()
                    )
                }
            }
        }
    }

    fun createNewFile(relativePath: String) {
        val project = _uiState.value.activeProject ?: return
        val normalized = relativePath.trim().trimStart('/')
        if (normalized.isEmpty()) return

        viewModelScope.launch {
            val result = container.projectFileManager.createFile(
                project = project,
                relativePath = normalized,
                initialContent = defaultTemplateForExtension(normalized)
            )
            result.onSuccess {
                _uiState.update { it.copy(activeModal = ActiveModalDialog.NONE) }
                refreshProjectEntries(project.id)
                selectFile(normalized)
                notifyBanner("새 파일 생성: $normalized")
            }.onFailure { err ->
                notifyBanner("파일 생성 실패: ${err.message}")
            }
        }
    }

    fun createNewFolder(relativePath: String) {
        val project = _uiState.value.activeProject ?: return
        val normalized = relativePath.trim().trimStart('/')
        if (normalized.isEmpty()) return

        viewModelScope.launch {
            val result = container.projectFileManager.createDirectory(
                project = project,
                relativePath = normalized
            )
            result.onSuccess {
                _uiState.update { it.copy(activeModal = ActiveModalDialog.NONE) }
                refreshProjectEntries(project.id)
                notifyBanner("새 폴더 생성: $normalized")
            }.onFailure { err ->
                notifyBanner("폴더 생성 실패: ${err.message}")
            }
        }
    }

    fun deleteEntry(relativePath: String) {
        val project = _uiState.value.activeProject ?: return
        viewModelScope.launch {
            val result = container.projectFileManager.deletePathSafely(
                project = project,
                relativePath = relativePath
            )
            result.onSuccess {
                draftBuffer.remove(relativePath)
                closeTab(relativePath)
                refreshProjectEntries(project.id)
                notifyBanner("사전 스냅샷 생성 후 삭제 완료: $relativePath")
            }.onFailure { err ->
                notifyBanner("삭제 차단: ${err.message}")
            }
        }
    }

    private suspend fun refreshProjectEntries(projectId: String) {
        val entries = container.database.fileEntryDao()
            .getEntriesForProjectOnce(projectId)
            .map { it.toDomain() }
        entries.forEach { fileVersionMap[it.relativePath] = it.version }
        val totalBytes = entries.filter { !it.isDirectory }.sumOf { it.sizeBytes }
        _uiState.update {
            it.copy(
                fileEntries = entries,
                totalProjectBytes = totalBytes
            )
        }
    }

    fun onEditorContentEdited(newContent: String) {
        val project = _uiState.value.activeProject ?: return
        val path = _uiState.value.activeFilePath ?: return
        val rootPath = (project.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath ?: return

        draftBuffer[path] = newContent
        _uiState.update { state ->
            state.copy(
                activeFileContent = newContent,
                dirtyTabs = state.dirtyTabs + path,
                saveStatusText = "저장 중…"
            )
        }

        scheduleStaticAnalysis(project.id, path, newContent)

        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(400L)
            saveFileInternal(project, rootPath, path, newContent)
        }
    }

    fun saveCurrentFileNow() {
        val project = _uiState.value.activeProject ?: return
        val path = _uiState.value.activeFilePath ?: return
        val rootPath = (project.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath ?: return
        autoSaveJob?.cancel()
        viewModelScope.launch {
            saveFileInternal(project, rootPath, path, _uiState.value.activeFileContent)
        }
    }

    private suspend fun saveFileInternal(
        project: Project,
        rootPath: String,
        relativePath: String,
        content: String
    ) {
        _uiState.update { it.copy(isSaving = true, saveStatusText = "저장 중…") }
        val result = container.projectFileManager.saveFileWithSnapshot(
            project = project,
            relativePath = relativePath,
            newContent = content
        )
        result.onSuccess {
            draftBuffer.remove(relativePath)
            val nextVer = (fileVersionMap[relativePath] ?: 1L) + 1L
            fileVersionMap[relativePath] = nextVer
            refreshProjectEntries(project.id)

            _uiState.update { state ->
                state.copy(
                    isSaving = false,
                    saveStatusText = "저장됨",
                    dirtyTabs = state.dirtyTabs - relativePath,
                    previewRefreshNonce = state.previewRefreshNonce + 1
                )
            }
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    isSaving = false,
                    saveStatusText = "저장 실패"
                )
            }
            notifyBanner("자동 저장 실패(원본 보호됨): ${err.message}")
        }
    }

    fun insertSymbolSnippet(snippet: String, cursorOffset: Int) {
        val project = _uiState.value.activeProject ?: return
        val path = _uiState.value.activeFilePath ?: return
        _uiState.update { state ->
            state.copy(
                bridgeSequence = state.bridgeSequence + 1,
                pendingBridgeDispatch = EditorBridgeMessage(
                    action = EditorBridgeAction.OPEN_FILE,
                    projectId = project.id,
                    relativePath = path,
                    content = _uiState.value.activeFileContent + snippet,
                    language = detectLanguage(path),
                    cursorColumn = cursorOffset
                )
            )
        }
    }

    fun toggleFindBar() {
        _uiState.update { it.copy(isFindBarOpen = !it.isFindBarOpen) }
    }

    fun updateFindQuery(query: String) {
        _uiState.update { it.copy(findQuery = query) }
    }

    fun findNextMatch() {
        val query = _uiState.value.findQuery
        if (query.isEmpty()) return
        val content = _uiState.value.activeFileContent
        val idx = content.indexOf(query, ignoreCase = true)
        if (idx >= 0) {
            val line = content.substring(0, idx).count { it == '\n' } + 1
            _uiState.update { it.copy(cursorLine = line) }
            notifyBanner("검색 일치 위치: ${line}행")
        } else {
            notifyBanner("일치하는 텍스트가 없습니다: $query")
        }
    }

    fun clearActiveEditorContent() {
        val project = _uiState.value.activeProject ?: return
        val path = _uiState.value.activeFilePath ?: return
        onEditorContentEdited("")
        _uiState.update { state ->
            state.copy(
                bridgeSequence = state.bridgeSequence + 1,
                pendingBridgeDispatch = EditorBridgeMessage(
                    action = EditorBridgeAction.OPEN_FILE,
                    projectId = project.id,
                    relativePath = path,
                    content = "",
                    language = detectLanguage(path)
                )
            )
        }
    }

    fun jumpToError(direction: Int) {
        val errors = _uiState.value.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }
        if (errors.isEmpty()) return
        val currentIdx = _uiState.value.selectedDiagnosticIndex
        val nextIdx = (currentIdx + direction + errors.size) % errors.size
        val target = errors[nextIdx]
        _uiState.update { state ->
            state.copy(
                selectedDiagnosticIndex = nextIdx,
                cursorLine = target.line
            )
        }
        notifyBanner("오류 이동 (L${target.line}): ${target.message}")
    }

    private fun scheduleStaticAnalysis(projectId: String, relativePath: String, content: String) {
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            delay(150L)
            val version = fileVersionMap[relativePath] ?: 1L
            val results = container.staticAnalyzer.analyzeFile(
                projectId = projectId,
                relativePath = relativePath,
                content = content,
                fileVersion = version
            )
            _uiState.update { state ->
                state.copy(
                    diagnostics = results,
                    selectedDiagnosticIndex = 0
                )
            }
        }
    }

    fun onEditorBridgeMessage(rawPayload: String, sourceOrigin: String, isMainFrame: Boolean) {
        val activeProject = _uiState.value.activeProject ?: return

        val outcome = container.bridgeValidator.validateIncomingMessage(
            rawPayload = rawPayload,
            sourceOrigin = sourceOrigin,
            isMainFrame = isMainFrame,
            expectedProjectId = activeProject.id
        )

        when (outcome) {
            is EditorBridgeSecurityValidator.ValidationOutcome.Rejected -> {
                if (isMainFrame &&
                    sourceOrigin == EditorBridgeSecurityValidator.DEFAULT_ALLOWED_ORIGIN &&
                    rawPayload.contains("\"EDITOR_READY\"")
                ) {
                    val path = _uiState.value.activeFilePath ?: return
                    val content = _uiState.value.activeFileContent
                    _uiState.update { state ->
                        state.copy(
                            bridgeSequence = state.bridgeSequence + 1,
                            pendingBridgeDispatch = EditorBridgeMessage(
                                action = EditorBridgeAction.OPEN_FILE,
                                projectId = activeProject.id,
                                relativePath = path,
                                content = content,
                                language = detectLanguage(path)
                            )
                        )
                    }
                } else {
                    appendConsoleLog("warn", "보안 브리지 차단: ${outcome.reason}", null)
                }
            }

            is EditorBridgeSecurityValidator.ValidationOutcome.Accepted -> {
                val msg = outcome.message
                when (msg.action) {
                    EditorBridgeAction.EDITOR_READY -> {
                        val path = _uiState.value.activeFilePath ?: return
                        val content = _uiState.value.activeFileContent
                        _uiState.update { state ->
                            state.copy(
                                bridgeSequence = state.bridgeSequence + 1,
                                pendingBridgeDispatch = EditorBridgeMessage(
                                    action = EditorBridgeAction.OPEN_FILE,
                                    projectId = activeProject.id,
                                    relativePath = path,
                                    content = content,
                                    language = detectLanguage(path)
                                )
                            )
                        }
                    }

                    EditorBridgeAction.CONTENT_CHANGED -> {
                        val content = msg.content ?: return
                        onEditorContentEdited(content)
                    }

                    EditorBridgeAction.SAVE_REQUEST -> {
                        val content = msg.content
                        if (content != null) {
                            onEditorContentEdited(content)
                        }
                        saveCurrentFileNow()
                    }

                    EditorBridgeAction.VIEWPORT_CHANGED -> {
                        _uiState.update {
                            it.copy(
                                cursorLine = msg.cursorLine ?: it.cursorLine,
                                cursorColumn = msg.cursorColumn ?: it.cursorColumn
                            )
                        }
                    }

                    EditorBridgeAction.EDITOR_ERROR -> {
                        appendConsoleLog("error", msg.errorMessage ?: "편집기 내부 오류", null)
                    }

                    else -> Unit
                }
            }
        }
    }

    fun runPreview() {
        saveCurrentFileNow()
        clearConsoleLogs()
        _uiState.update {
            it.copy(
                mobileTab = MobileWorkspaceTab.PREVIEW,
                previewRefreshNonce = it.previewRefreshNonce + 1
            )
        }
    }

    fun refreshPreviewOnly() {
        saveCurrentFileNow()
        clearConsoleLogs()
        _uiState.update {
            it.copy(previewRefreshNonce = it.previewRefreshNonce + 1)
        }
    }

    fun setMobileTab(tab: MobileWorkspaceTab) {
        if (tab == MobileWorkspaceTab.PREVIEW) {
            saveCurrentFileNow()
            _uiState.update {
                it.copy(
                    mobileTab = tab,
                    previewRefreshNonce = it.previewRefreshNonce + 1
                )
            }
        } else {
            _uiState.update { it.copy(mobileTab = tab) }
        }
    }

    fun toggleMobilePreviewFrame() {
        _uiState.update { it.copy(isMobilePreviewFrame = !it.isMobilePreviewFrame) }
    }

    fun toggleConsoleExpanded() {
        _uiState.update { it.copy(isConsoleExpanded = !it.isConsoleExpanded) }
    }

    fun appendConsoleLog(level: String, message: String, line: Int? = null) {
        val timeText = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        _uiState.update { state ->
            val updated = (state.consoleLogs + ConsoleLogEntry(
                id = consoleIdSeed++,
                level = level,
                message = message,
                line = line,
                timestampText = timeText
            )).takeLast(200)
            state.copy(consoleLogs = updated)
        }
    }

    fun clearConsoleLogs() {
        _uiState.update { it.copy(consoleLogs = emptyList()) }
    }

    fun requestAiProposal(prompt: String) {
        val project = _uiState.value.activeProject ?: return
        val filePath = _uiState.value.activeFilePath ?: return
        val currentContent = _uiState.value.activeFileContent
        val currentVer = fileVersionMap[filePath] ?: 1L

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            runCatching {
                val filtered = container.aiPrivacyFilter.filterSensitiveContent(currentContent)
                val response = AiCompletionResponse(
                    rawText = "// AI 제안: ${prompt.trim()}\n$currentContent",
                    finishReason = "STOP"
                    completionTokens = 0
                )
                container.aiProposalOrchestrator.validateCompleteResponse(response).getOrThrow()

                val proposedContent = buildString {
                    appendLine("<!-- AI 제안 반영: ${prompt.trim()} -->")
                    append(currentContent)
                }
                val diffText = """
                    --- a/$filePath
                    +++ b/$filePath
                    @@ -1,1 +1,2 @@
                    +<!-- AI 제안 반영: ${prompt.trim()} -->
                     ${currentContent.lines().firstOrNull().orEmpty()}
                """.trimIndent()

                val edit = ProposedFileEdit(
                    targetRelativePath = filePath,
                    operationType = "MODIFY",
                    unifiedDiff = diffText,
                    proposedFullContent = proposedContent,
                    expectedBaseFileVersion = currentVer
                )
                val proposal = container.aiProposalOrchestrator.createPendingProposal(
                    projectId = project.id,
                    sourceRequestId = UUID.randomUUID().toString(),
                    summary = "AI 코드 개선 제안: ${prompt.trim()}",
                    edits = listOf(edit),
                    baseCommitSha = _uiState.value.gitState?.headCommitSha
                ).getOrThrow()

                PendingAiProposalUiState(
                    proposal = proposal,
                    edits = listOf(edit),
                    containsSensitiveWarning = filtered.hasSensitiveData
                )
            }.onSuccess { pending ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        activeModal = ActiveModalDialog.NONE,
                        pendingAiProposal = pending
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false) }
                notifyBanner("AI 제안 생성 실패: ${err.message}")
            }
        }
    }

    fun approvePendingAiProposal() {
        val project = _uiState.value.activeProject ?: return
        val pending = _uiState.value.pendingAiProposal ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val approval = container.aiProposalOrchestrator.approveProposal(pending.proposal)
            val result = container.aiProposalOrchestrator.applyApprovedProposal(
                project = project,
                proposal = pending.proposal,
                approval = approval,
                approvedEdits = pending.edits,
                currentCommitSha = _uiState.value.gitState?.headCommitSha,
                currentFileVersions = fileVersionMap.toMap()
            )
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        pendingAiProposal = null
                    )
                }
                refreshProjectEntries(project.id)
                _uiState.value.activeFilePath?.let { selectFile(it) }
                notifyBanner("스냅샷 생성 후 AI 변경 제안이 안전하게 적용되었습니다.")
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false) }
                notifyBanner("AI 변경 적용 차단: ${err.message}")
            }
        }
    }

    fun rejectPendingAiProposal() {
        _uiState.update { it.copy(pendingAiProposal = null) }
        notifyBanner("AI 변경 제안을 거부했습니다. 원본 파일은 보호됩니다.")
    }

    fun saveGitHubToken(token: String) {
        viewModelScope.launch {
            runCatching {
                container.gitHubAuthManager.savePersonalAccessToken(token.trim())
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        hasGitHubToken = true,
                        operationStatusLog = "GitHub PAT가 Android Keystore에 암호화 저장되었습니다."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(operationStatusLog = "토큰 저장 실패: ${err.message}")
                }
            }
        }
    }

        fun pushCurrentOrProjectToGitHub(
        owner: String,
        repo: String,
        branch: String,
        commitMessage: String,
        pushAllProjectFiles: Boolean
    ) {
        val project = _uiState.value.activeProject ?: return
        val rootPath = (project.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath ?: return
        val currentGitState = _uiState.value.gitState ?: GitState(
            id = UUID.randomUUID().toString(),
            projectId = project.id,
            repositoryOwner = owner.trim(),
            repositoryName = repo.trim(),
            defaultBranch = branch.trim().ifBlank { "main" },
            currentBranch = branch.trim().ifBlank { "main" },
            updatedAtEpochMillis = System.currentTimeMillis()
        )

        viewModelScope.launch {
            saveCurrentFileNow()
            _uiState.update { it.copy(isBusy = true, operationStatusLog = "GitHub Push 준비 중…") }
            try {
                val token: String = container.gitHubAuthManager.getPersonalAccessToken().getOrThrow()
                val rootDir = File(rootPath)
                val updatedFiles: Map<String, String> = if (pushAllProjectFiles) {
                    _uiState.value.fileEntries
                        .filter { !it.isDirectory && isTextEditable(it.relativePath) }
                        .associate { entry ->
                            entry.relativePath to File(rootDir, entry.relativePath).readText()
                        }
                } else {
                    val activePath = _uiState.value.activeFilePath ?: error("열린 파일이 없습니다.")
                    mapOf(activePath to _uiState.value.activeFileContent)
                }

                val targetGitState = currentGitState.copy(
                    repositoryOwner = owner.trim(),
                    repositoryName = repo.trim(),
                    currentBranch = branch.trim().ifBlank { "main" }
                )

                val outcome = container.gitSyncOrchestrator.pushWithBranchGuard(
                    project = project,
                    gitState = targetGitState,
                    accessToken = token,
                    commitMessage = commitMessage.ifBlank { "Update from Akashic Re Cords" },
                    updatedFiles = updatedFiles,
                    isDiffReviewedByUser = true,
                    forcePush = false
                ).getOrThrow()

                when (outcome) {
                    is com.akashic.records.github.sync.GitSyncOutcome.Success -> {
                        val sha = outcome.updatedGitState.headCommitSha?.take(7) ?: "OK"
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                gitState = outcome.updatedGitState,
                                operationStatusLog = "GitHub Push 완료 ($sha)"
                            )
                        }
                    }
                    is com.akashic.records.github.sync.GitSyncOutcome.ConflictDetected -> {
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                operationStatusLog = "병합 충돌 감지: ${outcome.conflicts.size}건"
                            )
                        }
                    }
                }
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        operationStatusLog = "GitHub Push 실패: ${err.message}"
                    )
                }
            }
        }
    }

    fun triggerRemoteAndroidBuild(
        owner: String,
        repo: String,
        branch: String,
        artifactType: ArtifactType
    ) {
        val project = _uiState.value.activeProject ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, operationStatusLog = "GitHub Actions 원격 빌드 요청 중…") }
            try {
                val token: String = container.gitHubAuthManager.getPersonalAccessToken().getOrThrow()

                val runInfo = container.actionsBuildClient.dispatchWorkflow(
                    request = WorkflowDispatchRequest(
                        owner = owner.trim(),
                        repo = repo.trim(),
                        workflowFileName = "android-build.yml",
                        branch = branch.trim().ifBlank { "main" },
                        requestedArtifactType = artifactType
                    ),
                    accessToken = token
                ).getOrThrow()

                val record = BuildRecord(
                    id = "build_${System.currentTimeMillis()}",
                    projectId = project.id,
                    workflowName = "android-build.yml",
                    branch = branch.trim().ifBlank { "main" },
                    commitSha = runInfo.headSha,
                    remoteRunId = runInfo.runId,
                    status = BuildStatus.QUEUED,
                    currentStep = runInfo.currentStep ?: "QUEUED",
                    startedAtEpochMillis = System.currentTimeMillis()
                )
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        latestBuildRecord = record,
                        operationStatusLog = "원격 빌드 대기열 등록 완료 (Run #${record.remoteRunId ?: "-"})"
                    )
                }
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        operationStatusLog = "원격 빌드 요청 실패: ${err.message}"
                    )
                }
            }
        }
    }

    fun setDarkTheme(dark: Boolean) {
        _uiState.update { it.copy(isDarkTheme = dark) }
    }

    fun toggleSidebar() {
        _uiState.update { it.copy(isSidebarOpen = !it.isSidebarOpen) }
    }

    fun closeSidebar() {
        _uiState.update { it.copy(isSidebarOpen = false) }
    }

    fun openModal(modal: ActiveModalDialog, parentFolder: String? = null) {
        _uiState.update {
            it.copy(
                activeModal = modal,
                newNodeParentFolder = parentFolder
            )
        }
    }

    fun closeModal() {
        _uiState.update {
            it.copy(
                activeModal = ActiveModalDialog.NONE,
                newNodeParentFolder = null
            )
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    private fun notifyBanner(message: String) {
        _uiState.update { it.copy(statusBannerMessage = message) }
    }

    private fun isTextEditable(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext !in setOf("png", "jpg", "jpeg", "gif", "webp", "ico", "jar", "apk", "aab", "zip", "keystore", "jks", "p12")
    }

    private fun detectLanguage(path: String): String {
        return when (path.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "HTML"
            "css" -> "CSS"
            "js", "mjs", "cjs" -> "JAVASCRIPT"
            "ts", "tsx" -> "TYPESCRIPT"
            "json" -> "JSON"
            "kt", "kts" -> "KOTLIN"
            "java" -> "JAVA"
            "xml" -> "XML"
            "md" -> "MARKDOWN"
            "py" -> "PYTHON"
            else -> path.substringAfterLast('.', "TEXT").uppercase()
        }
    }

    private fun defaultTemplateForExtension(path: String): String {
        return when (path.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "<!DOCTYPE html>\n<html lang=\"ko\">\n<head>\n  <meta charset=\"UTF-8\">\n  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n  <title>Document</title>\n</head>\n<body>\n  \n</body>\n</html>\n"
            "css" -> "/* Styles */\n"
            "js", "mjs" -> "// JavaScript\n"
            "json" -> "{\n  \n}\n"
            "kt" -> "package com.example.app\n\n"
            else -> ""
        }
    }

    class Factory(private val container: AkashicAppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return IdeWorkspaceViewModel(container) as T
        }
    }
}
