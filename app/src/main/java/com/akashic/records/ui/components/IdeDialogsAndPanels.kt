package com.akashic.records.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.ui.PendingAiProposalUiState
import com.akashic.records.ui.theme.AkashicTheme

/**
 * MiniHub 스타일 좌측 파일 탐색기 사이드바 (#sidebar):
 * - EXPLORER 헤더 + 새 파일 / 새 폴더 버튼
 * - 프로젝트 루트 배지 + 파일 수 카운트
 * - 접이식 폴더/파일 트리
 * - 하단 프로젝트 ZIP 내보내기 버튼
 */
@Composable
fun MiniHubFileExplorerSidebar(
    activeProject: Project?,
    fileEntries: List<FileEntry>,
    collapsedFolders: Set<String>,
    activeFilePath: String?,
    onToggleFolder: (String) -> Unit,
    onSelectFile: (String) -> Unit,
    onRequestNewFile: (parentFolder: String) -> Unit,
    onRequestNewFolder: (parentFolder: String) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onExportZip: () -> Unit,
    onOpenProjectManager: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AkashicTheme.colors
    val visibleEntries = remember(fileEntries, collapsedFolders) {
        buildVisibleTreeNodes(fileEntries, collapsedFolders)
    }
    val fileCount = remember(fileEntries) { fileEntries.count { !it.isDirectory } }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(colors.editorSidebar)
    ) {
        // EXPLORER 헤더
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "EXPLORER",
                color = colors.editorMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = { onRequestNewFile("") },
                enabled = activeProject != null,
                modifier = Modifier.size(26.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "새 파일",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(
                onClick = { onRequestNewFolder("") },
                enabled = activeProject != null,
                modifier = Modifier.size(26.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CreateNewFolder,
                    contentDescription = "새 폴더",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        // 프로젝트 루트 행
        Surface(
            onClick = onOpenProjectManager,
            color = colors.editorSidebar,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = colors.editorAccent,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = activeProject?.name ?: "프로젝트 선택",
                    color = colors.editorText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = colors.panel,
                    border = BorderStroke(1.dp, colors.editorBorder),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = fileCount.toString(),
                        color = colors.editorMuted,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // 파일 트리 목록
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(visibleEntries, key = { it.entry.relativePath }) { node ->
                val entry = node.entry
                val isSelected = !entry.isDirectory && entry.relativePath == activeFilePath
                val isCollapsed = collapsedFolders.contains(entry.relativePath)
                val displayName = entry.relativePath.substringAfterLast('/')

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(
                            color = if (isSelected) colors.editorAccent.copy(alpha = 0.12f) else colors.editorSidebar,
                            shape = RoundedCornerShape(6.dp)
                        )
                        .clickable {
                            if (entry.isDirectory) {
                                onToggleFolder(entry.relativePath)
                            } else {
                                onSelectFile(entry.relativePath)
                            }
                        }
                        .padding(start = (node.depth * 14 + 8).dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (entry.isDirectory) {
                        Icon(
                            imageVector = if (isCollapsed) Icons.Outlined.ChevronRight else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            tint = colors.editorMuted,
                            modifier = Modifier.size(13.dp)
                        )
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = colors.editorMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        FileExtensionBadge(path = entry.relativePath)
                    }

                    Text(
                        text = displayName,
                        color = if (isSelected) colors.editorAccent else colors.editorMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (entry.isDirectory) {
                        IconButton(
                            onClick = { onRequestNewFile(entry.relativePath) },
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "폴더 내 새 파일",
                                tint = colors.editorMuted,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = { onDeleteEntry(entry.relativePath) },
                        modifier = Modifier.size(22.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "삭제",
                            tint = colors.editorMuted,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }

        // 하단 ZIP 내보내기 및 안내 문구 (MiniHub .sidebar-bottom)
        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onExportZip,
                enabled = activeProject != null,
                border = BorderStroke(1.dp, colors.editorBorder),
                shape = RoundedCornerShape(7.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Outlined.Archive,
                    contentDescription = null,
                    tint = colors.editorMuted,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "프로젝트 ZIP 내보내기",
                    color = colors.editorMuted,
                    fontSize = 11.sp
                )
            }

            Text(
                text = "작은 화면, 무한한 가능성.\n변경사항은 스냅샷과 함께 자동 저장됩니다.",
                color = colors.editorMuted,
                fontSize = 10.sp,
                lineHeight = 15.sp
            )
        }
    }
}

private data class TreeNodeUi(
    val entry: FileEntry,
    val depth: Int
)

private fun buildVisibleTreeNodes(
    entries: List<FileEntry>,
    collapsedFolders: Set<String>
): List<TreeNodeUi> {
    val sorted = entries.sortedWith(
        compareBy<FileEntry> { it.relativePath.substringBeforeLast('/', "") }
            .thenByDescending { it.isDirectory }
            .thenBy { it.relativePath.lowercase() }
    )
    return sorted.mapNotNull { entry ->
        val parts = entry.relativePath.split('/')
        val depth = (parts.size - 1).coerceAtLeast(0)
        var ancestor = ""
        for (i in 0 until parts.size - 1) {
            ancestor = if (ancestor.isEmpty()) parts[i] else "$ancestor/${parts[i]}"
            if (collapsedFolders.contains(ancestor)) {
                return@mapNotNull null
            }
        }
        TreeNodeUi(entry = entry, depth = depth)
    }
}

/**
 * 프로젝트 관리 모달 (목록 선택 / 새 프로젝트 생성 / ZIP 가져오기)
 */
@Composable
fun ProjectManagerModal(
    projects: List<Project>,
    activeProjectId: String?,
    onSelectProject: (Project) -> Unit,
    onOpenNewProject: () -> Unit,
    onRequestImportZip: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AkashicTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.editorHeader,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("워크스페이스 프로젝트", color = colors.editorText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "닫기", tint = colors.editorMuted)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpenNewProject,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.editorAccent,
                            contentColor = colors.editorSidebar
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("새 프로젝트", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onRequestImportZip,
                        border = BorderStroke(1.dp, colors.editorBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = colors.editorText, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ZIP 불러오기", color = colors.editorText, fontSize = 12.sp)
                    }
                }

                HorizontalDivider(color = colors.editorBorder)

                if (projects.isEmpty()) {
                    Text(
                        text = "생성된 프로젝트가 없습니다. 새 프로젝트를 만들거나 ZIP 프로젝트를 불러오세요.",
                        color = colors.editorMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .height(220.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        projects.forEach { proj ->
                            val isCurrent = proj.id == activeProjectId
                            Surface(
                                onClick = {
                                    onSelectProject(proj)
                                    onDismiss()
                                },
                                color = if (isCurrent) colors.editorAccent.copy(alpha = 0.14f) else colors.editorBg,
                                border = BorderStroke(1.dp, if (isCurrent) colors.editorAccent else colors.editorBorder),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(proj.name, color = colors.editorText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                        if (proj.description.isNotBlank()) {
                                            Text(proj.description, color = colors.editorMuted, fontSize = 11.sp, maxLines = 1)
                                        }
                                    }
                                    Text(
                                        text = proj.type.name,
                                        color = colors.editorAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {}
    )
}

@Composable
fun NewProjectModal(
    onCreateProject: (name: String, description: String, type: ProjectType, useTemplate: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AkashicTheme.colors
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(ProjectType.WEB) }
    var useStarterTemplate by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.editorHeader,
        title = { Text("새 프로젝트 생성", color = colors.editorText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("프로젝트 이름") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("설명 (선택)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("프로젝트 유형", color = colors.editorMuted, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProjectType.entries.forEach { type ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                            label = {
                                Text(
                                    when (type) {
                                        ProjectType.WEB -> "Web"
                                        ProjectType.ANDROID_NATIVE -> "Android"
                                        ProjectType.GENERAL_SOURCE -> "General"
                                    },
                                    fontSize = 11.sp
                                )
                            }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("기본 골격 파일 포함", color = colors.editorText, fontSize = 12.sp)
                    Switch(checked = useStarterTemplate, onCheckedChange = { useStarterTemplate = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onCreateProject(name.trim(), description.trim(), selectedType, useStarterTemplate)
                    }
                },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.editorAccent,
                    contentColor = colors.editorSidebar
                )
            ) {
                Text("만들기", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소", color = colors.editorMuted) }
        }
    )
}

@Composable
fun NewPathNodeModal(
    isFolder: Boolean,
    parentFolder: String,
    onCreate: (relativePath: String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AkashicTheme.colors
    var path by remember(parentFolder) {
        mutableStateOf(if (parentFolder.isBlank()) "" else "$parentFolder/")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.editorHeader,
        title = {
            Text(
                text = if (isFolder) "새 폴더" else "새 파일",
                color = colors.editorText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text(if (isFolder) "폴더 경로 (예: src/components)" else "파일 경로 (예: src/app.js)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "프로젝트 기준 상대 경로를 입력하세요.",
                    color = colors.editorMuted,
                    fontSize = 11.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (path.isNotBlank()) {
                        onCreate(path.trim())
                        onDismiss()
                    }
                },
                enabled = path.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.editorAccent,
                    contentColor = colors.editorSidebar
                )
            ) {
                Text("만들기", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소", color = colors.editorMuted) }
        }
    )
}

@Composable
fun AiAssistantModal(
    activeFilePath: String?,
    isBusy: Boolean,
    onRequestProposal: (prompt: String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AkashicTheme.colors
    var prompt by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.editorHeader,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = colors.editorAccent)
                Text("AI 코드 어시스턴트", color = colors.editorText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "대상 파일: ${activeFilePath ?: "열린 파일 없음"}\nAI는 파일을 직접 수정하지 않으며, 변경 제안(Diff)을 생성한 뒤 사용자 승인 후 스냅샷과 함께 반영합니다.",
                    color = colors.editorMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("요청 내용 (예: 반응형 레이아웃 개선)") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (prompt.isNotBlank()) {
                        onRequestProposal(prompt.trim())
                    }
                },
                enabled = !isBusy && activeFilePath != null && prompt.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.editorAccent,
                    contentColor = colors.editorSidebar
                )
            ) {
                Text(if (isBusy) "분석 중…" else "변경 제안 생성", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소", color = colors.editorMuted) }
        }
    )
}

@Composable
fun AiProposalApprovalModal(
    pending: PendingAiProposalUiState,
    isBusy: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val colors = AkashicTheme.colors
    val proposal = pending.proposal

    AlertDialog(
        onDismissRequest = onReject,
        containerColor = colors.editorHeader,
        title = {
            Text("AI 변경 제안 승인 검토", color = colors.editorText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(
                modifier = Modifier
                    .height(280.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (pending.containsSensitiveWarning) {
                    Text(
                        text = "주의: 민감정보 패턴이 자동 마스킹 처리되었습니다.",
                        color = colors.amber,
                        fontSize = 11.sp
                    )
                }
                Text("요약: ${proposal.summary}", color = colors.editorText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("이유: ${proposal.rationale}", color = colors.editorMuted, fontSize = 11.sp)
                proposal.filePatches.forEach { patch ->
                    Surface(
                        color = colors.editorBg,
                        border = BorderStroke(1.dp, colors.editorBorder),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                text = patch.relativePath,
                                color = colors.editorAccent,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = patch.unifiedDiff.take(1200),
                                color = colors.editorText,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onApprove,
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.green,
                    contentColor = colors.editorSidebar
                )
            ) {
                Text("스냅샷 생성 후 승인 적용", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onReject, enabled = !isBusy) {
                Text("거부", color = colors.red)
            }
        }
    )
}

/**
 * MiniHub 스타일 GitHub & Android 빌드 통합 모달 (코드 Push / 원격 빌드 / 토큰 보안)
 */
@Composable
fun GitHubAndBuildModal(
    defaultOwner: String,
    defaultRepo: String,
    defaultBranch: String,
    hasStoredToken: Boolean,
    statusLog: String,
    isBusy: Boolean,
    onSaveToken: (String) -> Unit,
    onPushSingleFile: (owner: String, repo: String, branch: String, message: String) -> Unit,
    onPushWholeProject: (owner: String, repo: String, branch: String, message: String) -> Unit,
    onTriggerBuild: (owner: String, repo: String, branch: String, artifactType: ArtifactType) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AkashicTheme.colors
    var selectedTab by remember { mutableIntStateOf(0) }
    var owner by remember { mutableStateOf(defaultOwner) }
    var repo by remember { mutableStateOf(defaultRepo) }
    var branch by remember { mutableStateOf(defaultBranch.ifBlank { "main" }) }
    var commitMessage by remember { mutableStateOf("Update from Akashic Re Cords") }
    var tokenInput by remember { mutableStateOf("") }
    var selectedArtifactType by remember { mutableStateOf(ArtifactType.DEBUG_APK) }

    AlertDialog(
        onDismissRequest = {
            tokenInput = ""
            onDismiss()
        },
        containerColor = colors.editorHeader,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("GitHub & Android 빌드", color = colors.editorText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = {
                        tokenInput = ""
                        onDismiss()
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "닫기", tint = colors.editorMuted)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = colors.editorHeader,
                    contentColor = colors.editorAccent
                ) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("코드 Push", fontSize = 11.sp) })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("원격 빌드", fontSize = 11.sp) })
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("토큰 보안", fontSize = 11.sp) })
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = owner,
                        onValueChange = { owner = it },
                        label = { Text("Owner") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = repo,
                        onValueChange = { repo = it },
                        label = { Text("Repository") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = branch,
                    onValueChange = { branch = it },
                    label = { Text("브랜치") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                when (selectedTab) {
                    0 -> {
                        OutlinedTextField(
                            value = commitMessage,
                            onValueChange = { commitMessage = it },
                            label = { Text("커밋 메시지") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onPushSingleFile(owner, repo, branch, commitMessage) },
                                enabled = !isBusy && owner.isNotBlank() && repo.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.editorAccent,
                                    contentColor = colors.editorSidebar
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("현재 파일 Push", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { onPushWholeProject(owner, repo, branch, commitMessage) },
                                enabled = !isBusy && owner.isNotBlank() && repo.isNotBlank(),
                                border = BorderStroke(1.dp, colors.editorBorder),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("전체 프로젝트 Push", color = colors.editorText, fontSize = 11.sp)
                            }
                        }
                    }

                    1 -> {
                        Text("산출물 유형", color = colors.editorMuted, fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(ArtifactType.DEBUG_APK, ArtifactType.RELEASE_AAB).forEach { art ->
                                FilterChip(
                                    selected = selectedArtifactType == art,
                                    onClick = { selectedArtifactType = art },
                                    label = { Text(art.name, fontSize = 10.sp) }
                                )
                            }
                        }
                        Button(
                            onClick = { onTriggerBuild(owner, repo, branch, selectedArtifactType) },
                            enabled = !isBusy && owner.isNotBlank() && repo.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.editorAccent,
                                contentColor = colors.editorSidebar
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("GitHub Actions 빌드 실행", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    2 -> {
                        Text(
                            text = if (hasStoredToken) "상태: Keystore에 암호화된 PAT 등록됨" else "상태: 등록된 토큰 없음",
                            color = if (hasStoredToken) colors.green else colors.amber,
                            fontSize = 11.sp
                        )
                        OutlinedTextField(
                            value = tokenInput,
                            onValueChange = { tokenInput = it },
                            label = { Text("Personal Access Token (github_pat_…)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (tokenInput.isNotBlank()) {
                                    onSaveToken(tokenInput)
                                    tokenInput = ""
                                }
                            },
                            enabled = tokenInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.editorAccent,
                                contentColor = colors.editorSidebar
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Android Keystore에 안전 저장", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // 상태 로그 박스 (MiniHub #ghStatus)
                Surface(
                    color = colors.editorBg,
                    border = BorderStroke(1.dp, colors.editorBorder),
                    shape = RoundedCornerShape(7.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusLog,
                        color = colors.editorMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {}
    )
}

/**
 * MiniHub 스타일 워크스페이스 설정 모달 (#settingsModal)
 */
@Composable
fun WorkspaceSettingsModal(
    isDarkTheme: Boolean,
    onToggleTheme: (Boolean) -> Unit,
    onExportZip: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AkashicTheme.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.editorHeader,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Settings, contentDescription = null, tint = colors.editorAccent)
                Text("워크스페이스 설정", color = colors.editorText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("화면 테마", color = colors.editorText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isDarkTheme,
                        onClick = { onToggleTheme(true) },
                        label = { Text("다크 · Midnight", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = !isDarkTheme,
                        onClick = { onToggleTheme(false) },
                        label = { Text("라이트 · Daylight", fontSize = 11.sp) }
                    )
                }
                Surface(
                    color = colors.editorBg,
                    border = BorderStroke(1.dp, colors.editorBorder),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "모든 프로젝트는 앱 내부 전용 저장소와 Room DB에 안전하게 보관되며, 수정·삭제 전 자동 스냅샷이 생성됩니다.",
                        color = colors.editorMuted,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                OutlinedButton(
                    onClick = {
                        onExportZip()
                        onDismiss()
                    },
                    border = BorderStroke(1.dp, colors.editorBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Archive, contentDescription = null, tint = colors.editorText, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("현재 프로젝트 ZIP 백업 내보내기", color = colors.editorText, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("닫기", color = colors.editorAccent)
            }
        }
    )
}
