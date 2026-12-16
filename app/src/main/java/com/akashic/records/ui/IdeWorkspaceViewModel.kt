package com.akashic.records.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.akashic.records.ai.provider.AiGenerationRequest
import com.akashic.records.ai.provider.AiTaskCategory
import com.akashic.records.backup.zip.ZipBackupMode
import com.akashic.records.build.actions.WorkflowDispatchRequest
import com.akashic.records.core.model.Artifact
import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.BuildRecord
import com.akashic.records.core.model.ChangeProposal
import com.akashic.records.core.model.Diagnostic
import com.akashic.records.core.model.DiagnosticSeverity
import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.GitState
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.di.AkashicAppContainer
import com.akashic.records.editor.bridge.EditorBridgeMessage
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.editor.preview.PreviewViewportPreset
import com.akashic.records.github.client.GitPushFileChange
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class MobileWorkspaceTab {
    EDITOR,
    PREVIEW
}

enum class ConsoleLogLevel {
    INFO,
    WARN,
    ERROR,
    RUNTIME
}

data class ConsoleLogItem(
    val id: Long,
    val timestamp: String,
    val level: ConsoleLogLevel,
    val message: String,
    val lineNumber: Int? = null,
    val hint: String? = null
)

data class PendingAiProposalUiState(
    val proposal: ChangeProposal,
    val containsSensitiveWarning: Boolean,
    val estimatedTokens: Int
)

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

data class IdeWorkspaceUiState(
    // 테마 및 레이아웃 상태 (MiniHub Midnight Dark / Daylight Light)
    val isDarkTheme: Boolean = true,
    val isSidebarOpen: Boolean = false,
    val mobileTab: MobileWorkspaceTab = MobileWorkspaceTab.EDITOR,
    val isConsoleExpanded: Boolean = true,
    val isMobilePreviewFrame: Boolean = false,
    val previewPreset: PreviewViewportPreset = PreviewViewportPreset.DESKTOP_WIDE,

    // 프로젝트 및 파일 트리 상태
    val projects: List<Project> = emptyList(),
    val activeProject: Project? = null,
    val fileEntries: List<FileEntry> = emptyList(),
    val collapsedFolders: Set<String> = emptySet(),
    val openTabs: List<String> = emptyList(),
    val dirtyTabs: Set<String> = emptySet(),
    val activeFilePath: String? = null,
    val activeFileContent: String = "",
    val totalProjectBytes: Long = 0L,

    // 편집기 상태 (MiniHub 스타일 경로바 / 저장상태 / 찾기 / 커서 / 브리지)
    val isSaving: Boolean = false,
    val saveStatusText: String = "저장됨",
    val isFindBarOpen: Boolean = false,
    val findQuery: String = "",
    val cursorLine: Int = 1,
    val cursorColumn: Int = 1,
    val bridgeSequence: Int = 0,
    val pendingBridgeDispatch: EditorBridgeMessage? = null,

    // 정적 진단 및 콘솔 로그
    val diagnostics: List<Diagnostic> = emptyList(),
    val selectedDiagnosticIndex: Int = 0,
    val consoleLogs: List<ConsoleLogItem> = emptyList(),
    val previewRefreshNonce: Int = 0,

    // 모달 및 작업 상태
    val activeModal: ActiveModalDialog = ActiveModalDialog.NONE,
    val newNodeParentFolder: String = "",
    val pendingAiProposal: PendingAiProposalUiState? = null,
    val gitState: GitState? = null,
    val hasGitHubToken: Boolean = false,
    val latestBuild: BuildRecord? = null,
    val artifacts: List<Artifact> = emptyList(),
    val operationStatusLog: String = "준비 완료",
    val isBusy: Boolean = false,
    val statusBannerMessage: String? = null
)

/**
 * MiniHub의 민첩한 모바일 IDE 워크플로우와 아카식 레코드의 안전 규칙(스냅샷 우선 저장,
 * AI Diff 승인 게이트, WebView 출처 격리, Keystore 토큰 보호)을 통합 조율하는 ViewModel입니다.
 */
class IdeWorkspaceViewModel(
    private val container: AkashicAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(IdeWorkspaceUiState())
    val uiState: StateFlow<IdeWorkspaceUiState> = _uiState.asStateFlow()

    private val draftBuffer = mutableMapOf<String, String>()
    private var autoSaveJob: Job? = null
    private var analysisJob: Job? = null
    private var consoleIdSeed = 1L

    init {
        loadInitialWorkspace()
    }

    private fun loadInitialWorkspace() {
        viewModelScope.launch {
            val savedProjects = runCatching {
                container.database.projectDao().observeAll()
            }
            // 초기 프로젝트 목록 로드 (샘플/데모 자동 생성 없음)
            refreshProjectList(selectFirstIfNone = true)
        }
    }

    fun refreshProjectList(selectFirstIfNone: Boolean = false) {
        viewModelScope.launch {
            runCatching {
                container.database.projectDao().getAllProjectsOnce().map { it.toDomain() }
            }.onSuccess { list ->
                val currentActiveId = _uiState.value.activeProject?.id
                val targetProject = list.find { it.id == currentActiveId }
                    ?: if (selectFirstIfNone) list.firstOrNull() else null

                _uiState.update { state ->
                    state.copy(
                        projects = list,
                        hasGitHubToken = runCatching { container.gitHubAuthManager.hasStoredToken() }.getOrDefault(false)
                    )
                }

                if (targetProject != null) {
                    openProject(targetProject)
                } else {
                    _uiState.update {
                        it.copy(
                            activeProject = null,
                            fileEntries = emptyList(),
                            openTabs = emptyList(),
                            dirtyTabs = emptySet(),
                            activeFilePath = null,
                            activeFileContent = "",
                            totalProjectBytes = 0L,
                            diagnostics = emptyList()
                        )
                    }
                }
            }.onFailure { err ->
                notifyBanner("프로젝트 목록 로드 실패: ${err.message}")
            }
        }
    }

    fun openProject(project: Project) {
        viewModelScope.launch {
            autoSaveJob?.cancel()
            draftBuffer.clear()
            runCatching {
                val entries = container.database.fileEntryDao()
                    .getEntriesForProjectOnce(project.id)
                    .map { it.toDomain() }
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
                        gitState = GitState(
                            projectId = project.id,
                            repositoryOwner = project.githubRepositoryOwner ?: "",
                            repositoryName = project.githubRepositoryName ?: "",
                            currentBranch = project.defaultBranch ?: "main"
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
        useStarterTemplate: Boolean
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val result = container.projectCreator.createProject(
                name = name,
                description = description,
                type = type,
                useStarterTemplate = useStarterTemplate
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

    fun importZipFromUri(context: Context, uri: Uri, projectNameHint: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, operationStatusLog = "ZIP 아카이브 검증 및 가져오는 중…") }
            runCatching {
                val tempZip = File(container.tempImportDir, "import_${System.currentTimeMillis()}.zip")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tempZip.outputStream().use { output -> input.copyTo(output) }
                } ?: error("선택한 ZIP 파일을 열 수 없습니다.")

                try {
                    val cleanName = projectNameHint
                        .removeSuffix(".zip")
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
                        operationStatusLog = "ZIP 백업 생성 완료: ${report.zipFile.name} (${report.includedFileCount}개 파일)"
                    )
                }
                notifyBanner("ZIP 내보내기 완료: ${report.zipFile.name}")
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false) }
                notifyBanner("ZIP 내보내기 실패: ${err.message}")
            }
        }
    }

    // --- 파일 트리 & 다중 탭 ---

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
            if (currentPath != null && currentPath != relativePath && _uiState.value.dirtyTabs.contains(currentPath)) {
                saveFileInternal(project, rootPath, currentPath, _uiState.value.activeFileContent)
            }

            runCatching {
                val cached = draftBuffer[relativePath]
                if (cached != null) {
                    cached
                } else {
                    val file = File(rootPath, relativePath)
                    if (!file.exists() || file.isDirectory) ""
                    else if (!isTextEditable(relativePath)) "// 바이너리 파일입니다: $relativePath"
                    else container.fileStorage.readText(file).getOrThrow()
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
                        saveStatusText = if (state.dirtyTabs.contains(relativePath)) "저장 중…" else "저장됨",
                        bridgeSequence = state.bridgeSequence + 1,
                        pendingBridgeDispatch = EditorBridgeMessage.OpenFile(
                            projectId = project.id,
                            relativePath = relativePath,
                            content = text,
                            language = detectLanguage(relativePath),
                            isReadOnly = !isTextEditable(relativePath)
                        )
                    )
                }
                scheduleStaticAnalysis(project.id, relativePath, text)
            }.onFailure { err ->
                notifyBanner("파일 읽기 실패: ${err.message}")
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
        val rootPath = (project.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath ?: return
        val normalized = relativePath.trim().trimStart('/')
        if (normalized.isEmpty()) return

        viewModelScope.launch {
            val initialContent = defaultTemplateForExtension(normalized)
            val result = container.projectFileManager.createFile(
                projectId = project.id,
                projectRootDir = File(rootPath),
                relativePath = normalized,
                initialContent = initialContent
            )
            result.onSuccess {
                refreshProjectEntries(project.id, File(rootPath))
                selectFile(normalized)
                notifyBanner("파일 생성: $normalized")
            }.onFailure { err ->
                notifyBanner("파일 생성 실패: ${err.message}")
            }
        }
    }

    fun createNewFolder(relativePath: String) {
        val project = _uiState.value.activeProject ?: return
        val rootPath = (project.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath ?: return
        val normalized = relativePath.trim().trimStart('/')
        if (normalized.isEmpty()) return

        viewModelScope.launch {
            val result = container.projectFileManager.createDirectory(
                projectId = project.id,
                projectRootDir = File(rootPath),
                relativePath = normalized
            )
            result.onSuccess {
                refreshProjectEntries(project.id, File(rootPath))
                notifyBanner("폴더 생성: $normalized")
            }.onFailure { err ->
                notifyBanner("폴더 생성 실패: ${err.message}")
            }
        }
    }

    fun deleteEntry(relativePath: String) {
        val project = _uiState.value.activeProject ?: return
        val rootPath = (project.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath ?: return

        viewModelScope.launch {
            val result = container.projectFileManager.deletePathSafely(
                projectId = project.id,
                projectRootDir = File(rootPath),
                relativePath = relativePath
            )
            result.onSuccess {
                draftBuffer.remove(relativePath)
                closeTab(relativePath)
                refreshProjectEntries(project.id, File(rootPath))
                notifyBanner("스냅샷 백업 후 삭제 완료: $relativePath")
            }.onFailure { err ->
                notifyBanner("안전 삭제 차단: ${err.message}")
            }
        }
    }

    private suspend fun refreshProjectEntries(projectId: String, rootDir: File) {
        val entries = container.database.fileEntryDao()
            .getEntriesForProjectOnce(projectId)
            .map { it.toDomain() }
        val totalBytes = entries.filter { !it.isDirectory }.sumOf { it.sizeBytes }
        _uiState.update {
            it.copy(
                fileEntries = entries,
                totalProjectBytes = totalBytes
            )
        }
    }

    // --- 편집기 입력, 400ms 디바운스 스냅샷 저장, 기호 툴바 & 찾기 ---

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
            projectId = project.id,
            projectRootDir = File(rootPath),
            relativePath = relativePath,
            newContent = content
        )
        result.onSuccess {
            draftBuffer.remove(relativePath)
            val entries = container.database.fileEntryDao()
                .getEntriesForProjectOnce(project.id)
                .map { it.toDomain() }
            val totalBytes = entries.filter { !it.isDirectory }.sumOf { it.sizeBytes }

            _uiState.update { state ->
                state.copy(
                    isSaving = false,
                    saveStatusText = "저장됨",
                    dirtyTabs = state.dirtyTabs - relativePath,
                    fileEntries = entries,
                    totalProjectBytes = totalBytes,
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
                pendingBridgeDispatch = EditorBridgeMessage.InsertSnippet(
                    projectId = project.id,
                    relativePath = path,
                    snippet = snippet,
                    cursorOffset = cursorOffset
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
        val project = _uiState.value.activeProject ?: return
        val path = _uiState.value.activeFilePath ?: return
        val query = _uiState.value.findQuery
        if (query.isEmpty()) return

        _uiState.update { state ->
            state.copy(
                bridgeSequence = state.bridgeSequence + 1,
                pendingBridgeDispatch = EditorBridgeMessage.FindNext(
                    projectId = project.id,
                    relativePath = path,
                    query = query
                )
            )
        }
    }

    fun clearActiveEditorContent() {
        val project = _uiState.value.activeProject ?: return
        val path = _uiState.value.activeFilePath ?: return
        onEditorContentEdited("")
        _uiState.update { state ->
            state.copy(
                bridgeSequence = state.bridgeSequence + 1,
                pendingBridgeDispatch = EditorBridgeMessage.OpenFile(
                    projectId = project.id,
                    relativePath = path,
                    content = "",
                    language = detectLanguage(path),
                    isReadOnly = false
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
        val project = _uiState.value.activeProject ?: return
        val path = _uiState.value.activeFilePath ?: return

        _uiState.update { state ->
            state.copy(
                selectedDiagnosticIndex = nextIdx,
                bridgeSequence = state.bridgeSequence + 1,
                pendingBridgeDispatch = EditorBridgeMessage.JumpToLine(
                    projectId = project.id,
                    relativePath = path,
                    line = target.line
                )
            )
        }
    }

    private fun scheduleStaticAnalysis(projectId: String, relativePath: String, content: String) {
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            delay(150L)
            val results = container.staticAnalyzer.analyzeFile(
                projectId = projectId,
                relativePath = relativePath,
                content = content
            )
            val errors = results.filter { it.severity == DiagnosticSeverity.ERROR }
            _uiState.update { state ->
                state.copy(
                    diagnostics = results,
                    selectedDiagnosticIndex = 0,
                    bridgeSequence = state.bridgeSequence + 1,
                    pendingBridgeDispatch = EditorBridgeMessage.SetDiagnostics(
                        projectId = projectId,
                        relativePath = relativePath,
                        errorLines = errors.map { it.line },
                        messages = errors.map { "L${it.line}: ${it.message}" }
                    )
                )
            }
        }
    }

    // --- WebView 브리지 보안 수신 ---

    fun onEditorBridgeMessage(rawPayload: String, sourceOrigin: String, isMainFrame: Boolean) {
        val activeProject = _uiState.value.activeProject ?: return
        val activePath = _uiState.value.activeFilePath

        val validation = container.bridgeValidator.validateIncomingMessage(
            rawJson = rawPayload,
            sourceOrigin = sourceOrigin,
            isMainFrame = isMainFrame,
            expectedProjectId = activeProject.id,
            allowedRelativePath = activePath
        )

        if (validation.isFailure) {
            appendConsoleLog(
                ConsoleLogLevel.WARN,
                "보안 브리지 차단: ${validation.exceptionOrNull()?.message}"
            )
            return
        }

        val json = JSONObject(rawPayload)
        when (json.optString("action")) {
            EditorBridgeSecurityValidator.ACTION_EDITOR_READY -> {
                val path = _uiState.value.activeFilePath ?: return
                val content = _uiState.value.activeFileContent
                _uiState.update { state ->
                    state.copy(
                        bridgeSequence = state.bridgeSequence + 1,
                        pendingBridgeDispatch = EditorBridgeMessage.OpenFile(
                            projectId = activeProject.id,
                            relativePath = path,
                            content = content,
                            language = detectLanguage(path),
                            isReadOnly = !isTextEditable(path)
                        )
                    )
                }
            }

            EditorBridgeSecurityValidator.ACTION_CONTENT_CHANGED -> {
                val content = json.optString("content")
                onEditorContentEdited(content)
            }

            EditorBridgeSecurityValidator.ACTION_SAVE_REQUEST -> {
                val content = json.optString("content")
                onEditorContentEdited(content)
                saveCurrentFileNow()
            }

            EditorBridgeSecurityValidator.ACTION_VIEWPORT_CHANGED -> {
                val line = json.optInt("cursorLine", 1)
                val col = json.optInt("cursorColumn", 1)
                _uiState.update {
                    it.copy(cursorLine = line, cursorColumn = col)
                }
            }

            EditorBridgeSecurityValidator.ACTION_EDITOR_ERROR -> {
                val msg = json.optString("errorMessage", "편집기 내부 오류")
                appendConsoleLog(ConsoleLogLevel.ERROR, msg)
            }
        }
    }

    // --- 미리보기 & 콘솔 (MiniHub 스타일 실행 흐름) ---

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
        _uiState.update { state ->
            val nextMobileFrame = !state.isMobilePreviewFrame
            state.copy(
                isMobilePreviewFrame = nextMobileFrame,
                previewPreset = if (nextMobileFrame) {
                    PreviewViewportPreset.MOBILE_PORTRAIT
                } else {
                    PreviewViewportPreset.DESKTOP_WIDE
                }
            )
        }
    }

    fun toggleConsoleExpanded() {
        _uiState.update { it.copy(isConsoleExpanded = !it.isConsoleExpanded) }
    }

    fun appendConsoleLog(level: ConsoleLogLevel, message: String, lineNumber: Int? = null) {
        val timeText = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val hint = if (level == ConsoleLogLevel.RUNTIME || level == ConsoleLogLevel.ERROR) {
            explainRuntimeError(message)
        } else {
            null
        }

        _uiState.update { state ->
            val updated = (state.consoleLogs + ConsoleLogItem(
                id = consoleIdSeed++,
                timestamp = timeText,
                level = level,
                message = message,
                lineNumber = lineNumber,
                hint = hint
            )).takeLast(200)
            state.copy(consoleLogs = updated)
        }
    }

    fun clearConsoleLogs() {
        _uiState.update { it.copy(consoleLogs = emptyList()) }
    }

    private fun explainRuntimeError(message: String): String {
        return when {
            message.contains("is not defined") ->
                "정의되지 않은 식별자입니다. 변수 선언, 철자 및 스크립트 로드 순서를 확인하세요."
            message.contains("Cannot read properties") || message.contains("Cannot read property") ->
                "값이 null 또는 undefined입니다. DOM 선택자와 요소 생성 시점을 확인하세요."
            message.contains("is not a function") ->
                "함수가 아닌 값을 호출했습니다. 함수 이름과 대입된 타입을 확인하세요."
            message.contains("Unexpected token") || message.contains("SyntaxError") ->
                "구문 오류입니다. 괄호, 따옴표, 쉼표가 올바르게 닫혔는지 확인하세요."
            else ->
                "오류 메시지와 해당 코드 줄을 확인하세요. 외부 서버 API 호출은 정적 미리보기에서 제한될 수 있습니다."
        }
    }

    // --- AI 변경 제안 & 승인 워크플로우 ---

    fun requestAiProposal(prompt: String, providerId: String = "gemini") {
        val project = _uiState.value.activeProject ?: return
        val filePath = _uiState.value.activeFilePath ?: return
        val currentContent = _uiState.value.activeFileContent

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            runCatching {
                val filtered = container.aiPrivacyFilter.prepareContext(
                    project = project,
                    files = mapOf(filePath to currentContent)
                )
                val response = container.aiProposalOrchestrator.generateProposal(
                    request = AiGenerationRequest(
                        projectId = project.id,
                        providerId = providerId,
                        category = AiTaskCategory.CODE_EDIT,
                        userPrompt = prompt,
                        contextFiles = filtered.sanitizedFiles
                    )
                ).getOrThrow()

                PendingAiProposalUiState(
                    proposal = response,
                    containsSensitiveWarning = filtered.detectedSensitiveFindings.isNotEmpty(),
                    estimatedTokens = filtered.estimatedTokenCount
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
        val rootPath = (project.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath ?: return
        val pending = _uiState.value.pendingAiProposal ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val result = container.aiProposalOrchestrator.approveAndApplyProposal(
                proposal = pending.proposal,
                projectRootDir = File(rootPath),
                approverNote = "사용자 Diff 검토 후 승인"
            )
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        pendingAiProposal = null
                    )
                }
                refreshProjectEntries(project.id, File(rootPath))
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
        notifyBanner("AI 변경 제안을 거부했습니다. 원본 파일은 변경되지 않았습니다.")
    }

    // --- GitHub & 원격 빌드 ---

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

        viewModelScope.launch {
            saveCurrentFileNow()
            _uiState.update { it.copy(isBusy = true, operationStatusLog = "GitHub Push 준비 중…") }
            runCatching {
                val token = container.gitHubAuthManager.loadPersonalAccessToken()
                    ?: error("저장된 GitHub Personal Access Token이 없습니다.")

                val rootDir = File(rootPath)
                val changes = if (pushAllProjectFiles) {
                    _uiState.value.fileEntries
                        .filter { !it.isDirectory && isTextEditable(it.relativePath) }
                        .map { entry ->
                            GitPushFileChange(
                                relativePath = entry.relativePath,
                                content = File(rootDir, entry.relativePath).readText()
                            )
                        }
                } else {
                    val activePath = _uiState.value.activeFilePath ?: error("열린 파일이 없습니다.")
                    listOf(
                        GitPushFileChange(
                            relativePath = activePath,
                            content = _uiState.value.activeFileContent
                        )
                    )
                }

                container.gitSyncOrchestrator.pushFilesWithConfirmation(
                    projectId = project.id,
                    owner = owner.trim(),
                    repo = repo.trim(),
                    branch = branch.trim().ifBlank { "main" },
                    commitMessage = commitMessage.ifBlank { "Update from Akashic Re Cords" },
                    changes = changes,
                    accessToken = token,
                    userApproved = true
                ).getOrThrow()
            }.onSuccess { history ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        operationStatusLog = "GitHub Push 완료 (${history.commitSha?.take(7) ?: "OK"}) · ${history.summary}"
                    )
                }
            }.onFailure { err ->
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
            runCatching {
                val token = container.gitHubAuthManager.loadPersonalAccessToken()
                    ?: error("GitHub 토큰이 등록되어 있지 않습니다.")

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

                BuildRecord(
                    id = "build_${System.currentTimeMillis()}",
                    projectId = project.id,
                    workflowName = "android-build.yml",
                    branch = branch.trim().ifBlank { "main" },
                    commitSha = runInfo.headSha,
                    remoteRunId = runInfo.runId,
                    status = com.akashic.records.core.model.BuildStatus.QUEUED,
                    currentStep = runInfo.currentStep ?: "QUEUED",
                    startedAtEpochMillis = System.currentTimeMillis()
                )
            }.onSuccess { record ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        latestBuild = record,
                        operationStatusLog = "원격 빌드 대기열 등록 완료 (Run #${record.remoteRunId ?: "-"})"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        operationStatusLog = "원격 빌드 요청 실패: ${err.message}"
                    )
                }
            }
        }
    }

    // --- UI 컨트롤 & 모달 제어 ---

    fun setDarkTheme(dark: Boolean) {
        _uiState.update { state ->
            state.copy(
                isDarkTheme = dark,
                bridgeSequence = state.bridgeSequence + 1,
                pendingBridgeDispatch = EditorBridgeMessage.SetTheme(isDark = dark)
            )
        }
    }

    fun toggleSidebar() {
        _uiState.update { it.copy(isSidebarOpen = !it.isSidebarOpen) }
    }

    fun closeSidebar() {
        _uiState.update { it.copy(isSidebarOpen = false) }
    }

    fun openModal(modal: ActiveModalDialog, parentFolder: String = "") {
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
                newNodeParentFolder = ""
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
