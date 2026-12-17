package com.akashic.records.ui

import androidx.compose.runtime.Composable
import com.akashic.records.core.model.Project
import com.akashic.records.ui.components.ProjectManagerModal

/**
 * 구버전 화면 진입점 호환용 래퍼입니다.
 * 실제 프로젝트 관리 UI는 MiniHub 개편 버전의 ProjectManagerModal로 통합되었습니다.
 */
@Composable
fun ProjectListScreen(
    projects: List<Project>,
    activeProjectId: String?,
    onSelectProject: (Project) -> Unit,
    onOpenNewProject: () -> Unit,
    onRequestImportZip: () -> Unit,
    onDismiss: () -> Unit
) {
    ProjectManagerModal(
        projects = projects,
        activeProjectId = activeProjectId,
        onSelectProject = onSelectProject,
        onOpenNewProject = onOpenNewProject,
        onRequestImportZip = onRequestImportZip,
        onDismiss = onDismiss
    )
}
