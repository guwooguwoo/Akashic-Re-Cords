package com.akashic.records.editor.session

import com.akashic.records.core.model.EditorGroup
import com.akashic.records.core.model.EditorSession
import com.akashic.records.core.model.EditorSplitOrientation
import com.akashic.records.core.model.EditorTab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class SharedDocumentState(
    val projectId: String,
    val relativePath: String,
    val content: String,
    val baseFileVersion: Long,
    val isDirty: Boolean = false,
    val isLargeFileWarning: Boolean = false
)

/**
 * 다중 탭, 최대 2분할 그룹, 닫은 탭 복원 및 단일 원본 문서 버퍼를 관리하는 편집기 세션 관리자 (명세서 6.3, 6.4항).
 */
class EditorSessionManager(
    projectId: String,
    private val largeFileThresholdBytes: Long = 1024L * 1024L // 기본 1MB
) {
    private val initialGroupId = UUID.randomUUID().toString()
    private val _sessionFlow = MutableStateFlow(
        EditorSession(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            splitOrientation = EditorSplitOrientation.NONE,
            groups = listOf(
                EditorGroup(
                    id = initialGroupId,
                    sessionId = "session-$projectId",
                    orderIndex = 0
                )
            ),
            activeGroupId = initialGroupId,
            updatedAtEpochMillis = System.currentTimeMillis()
        )
    )
    val sessionFlow: StateFlow<EditorSession> = _sessionFlow.asStateFlow()

    // 동일 파일을 두 그룹에 열어도 원본 버퍼는 하나만 유지 (명세서 6.3항)
    private val sharedBuffers = LinkedHashMap<String, SharedDocumentState>()
    private val closedTabHistory = ArrayDeque<EditorTab>()

    fun getDocumentState(relativePath: String): SharedDocumentState? = sharedBuffers[relativePath]

    fun isLargeFile(sizeBytes: Long): Boolean = sizeBytes >= largeFileThresholdBytes

    /**
     * 지정된 그룹(없으면 활성 그룹)에 파일을 엽니다. 이미 열려 있으면 해당 탭으로 전환합니다.
     */
    fun openFileTab(
        relativePath: String,
        content: String,
        baseFileVersion: Long = 1L,
        targetGroupId: String? = null
    ): EditorTab {
        val currentSession = _sessionFlow.value
        val group = currentSession.groups.firstOrNull { it.id == (targetGroupId ?: currentSession.activeGroupId) }
            ?: currentSession.groups.first()

        val existingDoc = sharedBuffers[relativePath]
        if (existingDoc == null) {
            val sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong()
            sharedBuffers[relativePath] = SharedDocumentState(
                projectId = currentSession.projectId,
                relativePath = relativePath,
                content = content,
                baseFileVersion = baseFileVersion,
                isDirty = false,
                isLargeFileWarning = isLargeFile(sizeBytes)
            )
        }

        val existingTab = group.tabs.firstOrNull { it.fileRelativePath == relativePath }
        if (existingTab != null) {
            val updatedGroups = currentSession.groups.map { g ->
                if (g.id == group.id) g.copy(activeTabId = existingTab.id) else g
            }
            _sessionFlow.value = currentSession.copy(
                groups = updatedGroups,
                activeGroupId = group.id,
                updatedAtEpochMillis = System.currentTimeMillis()
            )
            return existingTab
        }

        val newTab = EditorTab(
            id = UUID.randomUUID().toString(),
            groupId = group.id,
            projectId = currentSession.projectId,
            fileRelativePath = relativePath,
            baseFileVersion = baseFileVersion,
            openedAtEpochMillis = System.currentTimeMillis()
        )
        val updatedGroups = currentSession.groups.map { g ->
            if (g.id == group.id) {
                g.copy(tabs = g.tabs + newTab, activeTabId = newTab.id)
            } else {
                g
            }
        }
        _sessionFlow.value = currentSession.copy(
            groups = updatedGroups,
            activeGroupId = group.id,
            updatedAtEpochMillis = System.currentTimeMillis()
        )
        return newTab
    }

    /**
     * 문서 내용 변경을 반영하고 모든 그룹 내 동일 파일 탭의 미저장 상태를 동기화합니다.
     */
    fun updateDocumentContent(relativePath: String, newContent: String) {
        val existing = sharedBuffers[relativePath] ?: return
        sharedBuffers[relativePath] = existing.copy(
            content = newContent,
            isDirty = true
        )
        val currentSession = _sessionFlow.value
        val updatedGroups = currentSession.groups.map { group ->
            group.copy(
                tabs = group.tabs.map { tab ->
                    if (tab.fileRelativePath == relativePath) tab.copy(hasUnsavedDraft = true) else tab
                }
            )
        }
        _sessionFlow.value = currentSession.copy(
            groups = updatedGroups,
            updatedAtEpochMillis = System.currentTimeMillis()
        )
    }

    /**
     * 저장 완료 시 dirty 해제 및 새 파일 버전을 반영합니다.
     */
    fun markDocumentSaved(relativePath: String, newFileVersion: Long) {
        val existing = sharedBuffers[relativePath] ?: return
        sharedBuffers[relativePath] = existing.copy(
            baseFileVersion = newFileVersion,
            isDirty = false
        )
        val currentSession = _sessionFlow.value
        val updatedGroups = currentSession.groups.map { group ->
            group.copy(
                tabs = group.tabs.map { tab ->
                    if (tab.fileRelativePath == relativePath) {
                        tab.copy(hasUnsavedDraft = false, baseFileVersion = newFileVersion)
                    } else {
                        tab
                    }
                }
            )
        }
        _sessionFlow.value = currentSession.copy(
            groups = updatedGroups,
            updatedAtEpochMillis = System.currentTimeMillis()
        )
    }

    /**
     * 커서, 선택 영역, 스크롤 위치, 코드 접기 상태를 탭에 보존합니다.
     */
    fun updateTabViewportState(
        tabId: String,
        cursorLine: Int,
        cursorColumn: Int,
        selectionStart: Int,
        selectionEnd: Int,
        scrollOffsetY: Int,
        foldedRanges: List<IntRange>
    ) {
        val currentSession = _sessionFlow.value
        val updatedGroups = currentSession.groups.map { group ->
            group.copy(
                tabs = group.tabs.map { tab ->
                    if (tab.id == tabId) {
                        tab.copy(
                            cursorLine = cursorLine.coerceAtLeast(1),
                            cursorColumn = cursorColumn.coerceAtLeast(1),
                            selectionStartOffset = selectionStart.coerceAtLeast(0),
                            selectionEndOffset = selectionEnd.coerceAtLeast(0),
                            scrollOffsetY = scrollOffsetY.coerceAtLeast(0),
                            foldedRanges = foldedRanges
                        )
                    } else {
                        tab
                    }
                }
            )
        }
        _sessionFlow.value = currentSession.copy(
            groups = updatedGroups,
            updatedAtEpochMillis = System.currentTimeMillis()
        )
    }

    /**
     * 가로/세로 2분할 전환 (최대 2개 편집 그룹 유지).
     */
    fun setSplitOrientation(orientation: EditorSplitOrientation) {
        val currentSession = _sessionFlow.value
        if (orientation == EditorSplitOrientation.NONE) {
            val primary = currentSession.groups.first()
            val mergedTabs = currentSession.groups.flatMap { it.tabs }.distinctBy { it.fileRelativePath }
            val singleGroup = primary.copy(
                tabs = mergedTabs,
                activeTabId = primary.activeTabId ?: mergedTabs.firstOrNull()?.id
            )
            _sessionFlow.value = currentSession.copy(
                splitOrientation = EditorSplitOrientation.NONE,
                groups = listOf(singleGroup),
                activeGroupId = singleGroup.id,
                updatedAtEpochMillis = System.currentTimeMillis()
            )
            return
        }

        val groups = if (currentSession.groups.size < 2) {
            val secondGroup = EditorGroup(
                id = UUID.randomUUID().toString(),
                sessionId = currentSession.id,
                orderIndex = 1
            )
            currentSession.groups + secondGroup
        } else {
            currentSession.groups.take(2)
        }

        _sessionFlow.value = currentSession.copy(
            splitOrientation = orientation,
            groups = groups,
            updatedAtEpochMillis = System.currentTimeMillis()
        )
    }

    /**
     * 탭 닫기 및 최근 닫은 탭 히스토리 적재.
     */
    fun closeTab(groupId: String, tabId: String) {
        val currentSession = _sessionFlow.value
        val targetGroup = currentSession.groups.firstOrNull { it.id == groupId } ?: return
        val closingTab = targetGroup.tabs.firstOrNull { it.id == tabId } ?: return

        closedTabHistory.addLast(closingTab)
        if (closedTabHistory.size > 20) {
            closedTabHistory.removeFirst()
        }

        val remainingTabs = targetGroup.tabs.filterNot { it.id == tabId }
        val nextActiveId = if (targetGroup.activeTabId == tabId) {
            remainingTabs.lastOrNull()?.id
        } else {
            targetGroup.activeTabId
        }

        val updatedGroups = currentSession.groups.map { g ->
            if (g.id == groupId) g.copy(tabs = remainingTabs, activeTabId = nextActiveId) else g
        }
        _sessionFlow.value = currentSession.copy(
            groups = updatedGroups,
            updatedAtEpochMillis = System.currentTimeMillis()
        )

        val stillOpenElsewhere = updatedGroups.any { g ->
            g.tabs.any { it.fileRelativePath == closingTab.fileRelativePath }
        }
        if (!stillOpenElsewhere && sharedBuffers[closingTab.fileRelativePath]?.isDirty == false) {
            sharedBuffers.remove(closingTab.fileRelativePath)
        }
    }

    /**
     * 마지막으로 닫은 탭 복원.
     */
    fun reopenLastClosedTab(): EditorTab? {
        val lastClosed = closedTabHistory.removeLastOrNull() ?: return null
        val content = sharedBuffers[lastClosed.fileRelativePath]?.content ?: ""
        return openFileTab(
            relativePath = lastClosed.fileRelativePath,
            content = content,
            baseFileVersion = lastClosed.baseFileVersion,
            targetGroupId = lastClosed.groupId
        )
    }
}
