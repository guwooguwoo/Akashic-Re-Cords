package com.akashic.records.editor

import com.akashic.records.core.model.EditorSplitOrientation
import com.akashic.records.editor.bridge.EditorBridgeAction
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.editor.session.EditorSessionManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EditorModuleTest {

    @Test
    fun `편집기 세션은 최대 2분할과 동일 파일 단일 원본 버퍼 및 닫은 탭 복원을 지원한다`() {
        val manager = EditorSessionManager(projectId = "proj-1", largeFileThresholdBytes = 100L)

        val tab1 = manager.openFileTab("src/Main.kt", "fun main() {}", baseFileVersion = 1L)
        assertFalse(manager.getDocumentState("src/Main.kt")!!.isLargeFileWarning)

        // 대용량 파일 경고 판정 (100바이트 초과)
        val largeContent = "a".repeat(150)
        manager.openFileTab("src/Large.kt", largeContent, baseFileVersion = 1L)
        assertTrue(manager.getDocumentState("src/Large.kt")!!.isLargeFileWarning)

        // 세로 2분할 전환 후 두 번째 그룹에 동일 파일 열기
        manager.setSplitOrientation(EditorSplitOrientation.VERTICAL)
        val sessionAfterSplit = manager.sessionFlow.value
        assertEquals(2, sessionAfterSplit.groups.size)

        val secondGroupId = sessionAfterSplit.groups[1].id
        manager.openFileTab("src/Main.kt", "fun main() {}", targetGroupId = secondGroupId)

        // 원본 버퍼에서 내용 수정 시 양쪽 그룹의 동일 파일 탭 모두 미저장 상태로 동기화
        manager.updateDocumentContent("src/Main.kt", "fun main() { println(1) }")
        val updatedGroups = manager.sessionFlow.value.groups
        assertTrue(updatedGroups[0].tabs.first { it.id == tab1.id }.hasUnsavedDraft)
        assertTrue(updatedGroups[1].tabs.first { it.fileRelativePath == "src/Main.kt" }.hasUnsavedDraft)

        // 탭 닫기 후 복원 검증
        val firstGroupId = updatedGroups[0].id
        manager.closeTab(firstGroupId, tab1.id)
        val reopened = manager.reopenLastClosedTab()
        assertNotNull(reopened)
        assertEquals("src/Main.kt", reopened.fileRelativePath)
    }

    @Test
    fun `브리지 보안 검증기는 비인가 출처와 하위 프레임 및 경로 탈출을 차단한다`() {
        val validator = EditorBridgeSecurityValidator()
        val validPayload = """
            {
              "action": "SAVE_REQUEST",
              "projectId": "proj-1",
              "relativePath": "src/App.kt",
              "content": "val x = 1"
            }
        """.trimIndent()

        // 1. 정상 요청 통과
        val accepted = validator.validateIncomingMessage(
            rawPayload = validPayload,
            sourceOrigin = EditorBridgeSecurityValidator.DEFAULT_ALLOWED_ORIGIN,
            isMainFrame = true,
            expectedProjectId = "proj-1"
        )
        assertIs<EditorBridgeSecurityValidator.ValidationOutcome.Accepted>(accepted)
        assertEquals(EditorBridgeAction.SAVE_REQUEST, accepted.message.action)

        // 2. 하위 iframe 차단
        val rejectedIframe = validator.validateIncomingMessage(
            rawPayload = validPayload,
            sourceOrigin = EditorBridgeSecurityValidator.DEFAULT_ALLOWED_ORIGIN,
            isMainFrame = false,
            expectedProjectId = "proj-1"
        )
        assertIs<EditorBridgeSecurityValidator.ValidationOutcome.Rejected>(rejectedIframe)

        // 3. 외부 출처 차단
        val rejectedOrigin = validator.validateIncomingMessage(
            rawPayload = validPayload,
            sourceOrigin = "https://evil.example.com",
            isMainFrame = true,
            expectedProjectId = "proj-1"
        )
        assertIs<EditorBridgeSecurityValidator.ValidationOutcome.Rejected>(rejectedOrigin)

        // 4. 경로 탐색 공격(../) 차단
        val traversalPayload = """
            {
              "action": "OPEN_FILE",
              "projectId": "proj-1",
              "relativePath": "../secret.key"
            }
        """.trimIndent()
        val rejectedPath = validator.validateIncomingMessage(
            rawPayload = traversalPayload,
            sourceOrigin = EditorBridgeSecurityValidator.DEFAULT_ALLOWED_ORIGIN,
            isMainFrame = true,
            expectedProjectId = "proj-1"
        )
        assertIs<EditorBridgeSecurityValidator.ValidationOutcome.Rejected>(rejectedPath)
    }
}
