package com.akashic.records.core.model

/**
 * 1. Project — 통합 모바일 IDE 프로젝트 메타데이터 (명세서 4.1항).
 */
data class Project(
    val id: String,
    val name: String,
    val description: String = "",
    val type: ProjectType,
    val storageLocation: StorageLocation,
    val formatVersion: Int = 1,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val lastOpenedAtEpochMillis: Long,
    val isStoragePermissionValid: Boolean = true
)

/**
 * 2. FileEntry — 프로젝트 내 파일 및 디렉터리 메타데이터 (실제 코드 본문 미포함).
 */
data class FileEntry(
    val id: String,
    val projectId: String,
    val relativePath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val contentHash: String? = null,
    val version: Long = 1L,
    val isHidden: Boolean = name.startsWith("."),
    val lastModifiedEpochMillis: Long
)

/**
 * 3. EditorSession — 활성 편집기 세션 및 분할 상태 보존 모델 (명세서 6.3, 6.4항).
 */
data class EditorSession(
    val id: String,
    val projectId: String,
    val splitOrientation: EditorSplitOrientation = EditorSplitOrientation.NONE,
    val groups: List<EditorGroup> = emptyList(),
    val activeGroupId: String? = null,
    val updatedAtEpochMillis: Long
) {
    init {
        require(groups.size <= 2) { "편집 그룹은 최대 2개까지만 허용됩니다." }
    }
}

/**
 * 17. EditorTab — 개별 열린 파일 탭 및 커서/스크롤/초안 보존 상태.
 */
data class EditorTab(
    val id: String,
    val groupId: String,
    val projectId: String,
    val fileRelativePath: String,
    val cursorLine: Int = 1,
    val cursorColumn: Int = 1,
    val selectionStartOffset: Int = 0,
    val selectionEndOffset: Int = 0,
    val scrollOffsetY: Int = 0,
    val foldedRanges: List<IntRange> = emptyList(),
    val hasUnsavedDraft: Boolean = false,
    val draftStoragePath: String? = null,
    val baseFileVersion: Long = 1L,
    val openedAtEpochMillis: Long
)

/**
 * 18. EditorGroup — 분할 편집 그룹(최대 2개)별 독립 탭 목록.
 */
data class EditorGroup(
    val id: String,
    val sessionId: String,
    val orderIndex: Int,
    val tabs: List<EditorTab> = emptyList(),
    val activeTabId: String? = null
)

/**
 * 16. ProjectSettings — 프로젝트 단위 우선 설정 모델 (명세서 15.1항).
 */
data class ProjectSettings(
    val id: String,
    val projectId: String,
    val autoSaveEnabled: Boolean = true,
    val autoSaveIntervalSeconds: Int = 30,
    val tabSize: Int = 4,
    val useSpaces: Boolean = true,
    val showHiddenFiles: Boolean = false,
    val defaultBuildWorkflow: String? = null,
    val preferredAiProviderId: String? = null,
    val version: Int = 1,
    val updatedAtEpochMillis: Long
)
