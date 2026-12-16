package com.akashic.records.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.project.create.ProjectTemplateOption
import com.akashic.records.ui.PendingAiProposalUiState
import com.akashic.records.ui.theme.AkashicTheme

/**
 * MiniHub 스타일 좌측 파일 탐색기 사이드바 (.sidebar-pane)
 */
@Composable
fun MiniHubFileExplorerSidebar(
    activeProject: Project?,
    fileEntries: List<FileEntry>,
    collapsedFolders: Set<String>,
    activeFilePath: String?,
    onToggleFolder: (String) -> Unit,
    onSelectFile: (String) -> Unit,
    onRequestNewFile: (String?) -> Unit,
    onRequestNewFolder: (String?) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onExportZip: () -> Unit,
    onOpenProjectManager: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AkashicTheme.colors
    var selectedFolderPath by remember { mutableStateOf<String?>(null) }

    val visibleEntries = remember(fileEntries, collapsedFolders) {
        fileEntries.filter { entry ->
            val parts = entry.relativePath.split('/')
            if (parts.size <= 1) {
                true
            } else {
                var hidden = false
                var acc = ""
                for (i in 0 until parts.size - 1) {
                    acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
                    if (acc in collapsedFolders) {
                        hidden = true
                        break
                    }
                }
                !hidden
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(colors.editorSidebar)
    ) {
        // 탐색기 상단 헤더
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "EXPLORER",
                color = colors.editorMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = { onRequestNewFile(selectedFolderPath) },
                modifier = Modifier.size(26.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.NoteAdd,
                    contentDescription = "새 파일",
                    tint = colors.editorMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
            IconButton(
                onClick = { onRequestNewFolder(selectedFolderPath) },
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

        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)

        // 파일 트리 목록
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            items(visibleEntries, key = { it.relativePath }) { entry ->
                val depth = entry.relativePath.count { it == '/' }
                val isSelected = !entry.isDirectory && entry.relativePath == activeFilePath
                val isCollapsed = entry.isDirectory && entry.relativePath in collapsedFolders

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .background(
                            if (isSelected) colors.editorAccent.copy(alpha = 0.14f) else Color.Transparent
                        )
                        .clickable {
                            if (entry.isDirectory) {
                                selectedFolderPath = entry.relativePath
                                onToggleFolder(entry.relativePath)
                            } else {
                                onSelectFile(entry.relativePath)
                            }
                        }
                        .padding(start = (10 + depth * 12).dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = when {
                            entry.isDirectory && isCollapsed -> Icons.Outlined.Folder
                            entry.isDirectory -> Icons.Outlined.FolderOpen
                            else -> Icons.Outlined.Description
                        },
                        contentDescription = null,
                        tint = if (entry.isDirectory) colors.amber else extColor(entry.name),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = entry.name,
                        color = if (isSelected) colors.editorAccent else colors.editorText,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { onDeleteEntry(entry.relativePath) },
                        modifier = Modifier.size(22.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "삭제",
                            tint = colors.editorMuted.copy(alpha = 0.7f),
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = colors.editorBorder, thickness = 1.dp)

        // 탐색기 하단 빠른 작업 바
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = onExportZip,
                border = BorderStroke(1.dp, colors.editorBorder),
                shape = RoundedCornerShape(7.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Archive,
                    contentDescription = null,
                    tint = colors.editorText,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "ZIP 백업 내보내기",
                    color = colors.editorText,
                    fontSize = 10.sp
                )
            }

            OutlinedButton(
                onClick = onOpenProjectManager,
                border = BorderStroke(1.dp, colors.editorBorder),
                shape = RoundedCornerShape(7.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
            ) {
                Text(
                    text = activeProject?.name ?: "프로젝트 관리",
                    color = colors.editorAccent,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 프로젝트 전환 / 생성 / ZIP 불러오기 관리 모달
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
        containerColor = colors.panel,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "프로젝트 관리",
                    color = colors.editorText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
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
                        colors = ButtonDefaults.buttonColors(containerColor = colors.editorAccent),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, tint = colors.editorSidebar, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("새 프로젝트", color = colors.editorSidebar, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onRequestImportZip,
                        border = BorderStroke(1.dp, colors.editorBorder),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = colors.editorText, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ZIP 불러오기", color = colors.editorText, fontSize = 11.sp)
                    }
                }

                HorizontalDivider(color = colors.editorBorder)

                Column(
                    modifier = Modifier
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (projects.isEmpty()) {
                        Text(
                            text = "생성된 프로젝트가 없습니다.",
                            color = colors.editorMuted,
                            fontSize = 11.sp
                        )
                    } else {
                        projects.forEach { proj ->
                            val isCurrent = proj.id == activeProjectId
                            Surface(
                                onClick = { onSelectProject(proj) },
                                color = if (isCurrent) colors.editorAccent.copy(alpha = 0.14f) else colors.editorBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (isCurrent) colors.editorAccent else colors.editorBorder
                                ),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = proj.name,
                                            color = colors.editorText,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${proj.type.name} • ${proj.description.ifBlank { "로컬 워크스페이스" }}",
                                            color = colors.editorMuted,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isCurrent) {
                                        Icon(
                                            imageVector = Icons.Outlined.CheckCircle,
                                            contentDescription = "현재 선택됨",
                                            tint = colors.editorAccent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("닫기", color = colors.editorMuted)
            }
        }
    )
}

/**
 * 새 프로젝트 생성 모달 (Web / Android Native / General Source)
 */
@Composable
fun NewProjectModal(
    onCreateProject: (String, String, ProjectType, ProjectTemplateOption) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AkashicTheme.colors
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(ProjectType.WEB) }
    var useStarter by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.panel,
        title = {
            Text(
                text = "새 프로젝트 생성",
                color = colors.editorText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("프로젝트 이름", fontSize = 11.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.editorAccent,
                        unfocusedBorderColor = colors.editorBorder,
                        focusedTextColor = colors.editorText,
                        unfocusedTextColor = colors.editorText
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("설명 (선택)", fontSize = 11.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.editorAccent,
                        unfocusedBorderColor = colors.editorBorder,
                        focusedTextColor = colors.editorText,
                        unfocusedTextColor = colors.editorText
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("프로젝트 유형", color = colors.editorMuted, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        ProjectType.WEB to "Web",
                        ProjectType.ANDROID_NATIVE to "Android",
                        ProjectType.GENERAL_SOURCE to "General"
                    ).forEach { (type, label) ->
                        val selected = selectedType == type
                        Surface(
                            onClick = { selectedType = type },
                            color = if (selected) colors.editorAccent.copy(alpha = 0.16f) else colors.editorBg,
                            border = BorderStroke(1.dp, if (selected) colors.editorAccent else colors.editorBorder),
                            shape = RoundedCornerShape(7.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    color = if (selected) colors.editorAccent else colors.editorText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "스타터 템플릿 파일 포함",
                        color = colors.editorText,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = useStarter, onCheckedChange = { useStarter = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onCreateProject(
                            name,
                            description,
                            selectedType,
                            if (useStarter) ProjectTemplateOption.STARTER_TEMPLATE else ProjectTemplateOption.EMPTY
                        )
                    }
                },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = colors.editorAccent)
            ) {
                Text("생성", color = colors.editorSidebar, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소", color = colors.editorMuted)
            }
        }
    )
}

/**
 * 새 파일 또는 새 폴더 생성 모달
 */
@Composable
fun NewPathNodeModal(
    isFolder: Boolean,
    parentFolder: String?,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AkashicTheme.colors
    var inputPath by remember {
        mutableStateOf(
            if (parentFolder.isNullOrBlank()) "" else "$parentFolder/"
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.panel,
        title = {
            Text(
                text = if (isFolder) "새 폴더 생성" else "새 파일 생성",
                color = colors.editorText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            OutlinedTextField(
                value = inputPath,
                onValueChange = { inputPath = it },
                label = {
                    Text(
                        text = if (isFolder) "폴더 경로 (예: src/components)" else "파일 경로 (예: src/app.js)",
                        fontSize = 11.sp
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.editorAccent,
                    unfocusedBorderColor = colors.editorBorder,
                    focusedTextColor = colors.editorText,
                    unfocusedTextColor = colors.editorText
                ),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { if (inputPath.isNotBlank()) onCreate(inputPath) },
                enabled = inputPath.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = colors.editorAccent)
            ) {
                Text("생성", color = colors.editorSidebar, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소", color = colors.editorMuted)
            }
        }
    )
}

/**
 * AI 코드 어시스턴트 요청 모달
 */
@Composable
fun AiAssistantModal(
    activeFilePath: String?,
    isBusy: Boolean,
    onRequestProposal: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AkashicTheme.colors
    var prompt by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.panel,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = colors.editorAccent, modifier = Modifier.size(18.dp))
                Text("AI 코드 제안 생성", color = colors.editorText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "대상 파일: ${activeFilePath ?: "열린 파일 없음"}",
                    color = colors.editorAccent,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "AI는 원본 파일을 즉시 덮어쓰지 않고 Diff 패치를 제안합니다. 사용자 승인 후 스냅샷 백업과 함께 적용됩니다.",
                    color = colors.editorMuted,
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("요청사항 (예: 반응형 레이아웃 개선)", fontSize = 11.sp) },
                    minLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.editorAccent,
                        unfocusedBorderColor = colors.editorBorder,
                        focusedTextColor = colors.editorText,
                        unfocusedTextColor = colors.editorText
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onRequestProposal(prompt) },
                enabled = !isBusy && prompt.isNotBlank() && activeFilePath != null,
                colors = ButtonDefaults.buttonColors(containerColor = colors.editorAccent)
            ) {
                Text("Diff 제안 생성", color = colors.editorSidebar, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("닫기", color = colors.editorMuted)
            }
        }
    )
}

/**
 * AI 변경 제안 승인 및 Diff 검토 모달 (:core ChangeProposal 모델 필드와 100% 정렬)
 */
@Composable
fun AiProposalApprovalModal(
    pending: PendingAiProposalUiState,
    isBusy: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val colors = AkashicTheme.colors
    val diffs = pending.proposal.fileDiffs

    AlertDialog(
        onDismissRequest = onReject,
        containerColor = colors.panel,
        title = {
            Text(
                text = "AI 변경 제안 검토 및 승인",
                color = colors.editorText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = pending.proposal.summary,
                    color = colors.editorText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (pending.proposal.impactScope.isNotEmpty()) {
                    Text(
                        text = "영향 범위: ${pending.proposal.impactScope.joinToString(", ")}",
                        color = colors.editorMuted,
                        fontSize = 11.sp
                    )
                }
                if (pending.containsSensitiveWarning) {
                    Text(
                        text = "주의: 민감정보 패턴이 감지되어 마스킹 필터링되었습니다.",
                        color = colors.amber,
                        fontSize = 11.sp
                    )
                }
                for (diff in diffs) {
                    Surface(
                        color = colors.editorBg,
                        border = BorderStroke(1.dp, colors.editorBorder),
                        shape = RoundedCornerShape(7.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                text = diff.targetRelativePath,
                                color = colors.editorAccent,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = diff.unifiedDiff,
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
                colors = ButtonDefaults.buttonColors(containerColor = colors.green)
            ) {
                Text("스냅샷 생성 후 승인 적용", color = colors.editorSidebar, fontWeight = FontWeight.Bold, fontSize = 11.sp)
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
 * GitHub Push 및 GitHub Actions 원격 Android 빌드 모달
 */
@Composable
fun GitHubAndBuildModal(
    defaultOwner: String,
    defaultRepo: String,
    defaultBranch: String,
    hasStoredToken: Boolean,
    statusLog: String?,
    isBusy: Boolean,
    onSaveToken: (String) -> Unit,
    onPushSingleFile: (String, String, String, String) -> Unit,
    onPushWholeProject: (String, String, String, String) -> Unit,
    onTriggerBuild: (String, String, String, ArtifactType) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AkashicTheme.colors
    var tokenInput by remember { mutableStateOf("") }
    var owner by remember { mutableStateOf(defaultOwner) }
    var repo by remember { mutableStateOf(defaultRepo) }
    var branch by remember { mutableStateOf(defaultBranch.ifBlank { "main" }) }
    var commitMessage by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.panel,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Code, contentDescription = null, tint = colors.editorAccent, modifier = Modifier.size(18.dp))
                Text("GitHub 동기화 & 원격 빌드", color = colors.editorText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = {
                            Text(
                                text = if (hasStoredToken) "GitHub PAT (Keystore 저장됨)" else "GitHub Personal Access Token",
                                fontSize = 10.sp
                            )
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.editorAccent,
                            unfocusedBorderColor = colors.editorBorder,
                            focusedTextColor = colors.editorText,
                            unfocusedTextColor = colors.editorText
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (tokenInput.isNotBlank()) {
                                onSaveToken(tokenInput)
                                tokenInput = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.editorAccent),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text("저장", color = colors.editorSidebar, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = owner,
                        onValueChange = { owner = it },
                        label = { Text("Owner", fontSize = 10.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.editorAccent,
                            unfocusedBorderColor = colors.editorBorder,
                            focusedTextColor = colors.editorText,
                            unfocusedTextColor = colors.editorText
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = repo,
                        onValueChange = { repo = it },
                        label = { Text("Repo", fontSize = 10.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.editorAccent,
                            unfocusedBorderColor = colors.editorBorder,
                            focusedTextColor = colors.editorText,
                            unfocusedTextColor = colors.editorText
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = branch,
                        onValueChange = { branch = it },
                        label = { Text("Branch", fontSize = 10.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.editorAccent,
                            unfocusedBorderColor = colors.editorBorder,
                            focusedTextColor = colors.editorText,
                            unfocusedTextColor = colors.editorText
                        ),
                        modifier = Modifier.weight(0.42f)
                    )
                    OutlinedTextField(
                        value = commitMessage,
                        onValueChange = { commitMessage = it },
                        label = { Text("커밋 메시지", fontSize = 10.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.editorAccent,
                            unfocusedBorderColor = colors.editorBorder,
                            focusedTextColor = colors.editorText,
                            unfocusedTextColor = colors.editorText
                        ),
                        modifier = Modifier.weight(0.58f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { onPushSingleFile(owner, repo, branch, commitMessage) },
                        enabled = !isBusy,
                        border = BorderStroke(1.dp, colors.editorBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.CloudUpload, contentDescription = null, tint = colors.editorText, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("현재 파일 Push", color = colors.editorText, fontSize = 10.sp)
                    }
                    Button(
                        onClick = { onPushWholeProject(owner, repo, branch, commitMessage) },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.editorAccent),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("전체 프로젝트 Push", color = colors.editorSidebar, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }

                HorizontalDivider(color = colors.editorBorder)

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { onTriggerBuild(owner, repo, branch, ArtifactType.DEBUG_APK) },
                        enabled = !isBusy,
                        border = BorderStroke(1.dp, colors.green.copy(alpha = 0.5f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = colors.green, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Debug APK 빌드", color = colors.green, fontSize = 10.sp)
                    }
                    OutlinedButton(
                        onClick = { onTriggerBuild(owner, repo, branch, ArtifactType.RELEASE_AAB) },
                        enabled = !isBusy,
                        border = BorderStroke(1.dp, colors.amber.copy(alpha = 0.5f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Release AAB 빌드", color = colors.amber, fontSize = 10.sp)
                    }
                }

                if (!statusLog.isNullOrBlank()) {
                    Surface(
                        color = colors.editorBg,
                        border = BorderStroke(1.dp, colors.editorBorder),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = statusLog,
                            color = colors.editorText,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("닫기", color = colors.editorMuted)
            }
        }
    )
}

/**
 * 워크스페이스 테마 및 백업 설정 모달 (Midnight Dark / Daylight Light 전환)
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
        containerColor = colors.panel,
        title = {
            Text(
                text = "워크스페이스 설정",
                color = colors.editorText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isDarkTheme) "Midnight Dark 테마" else "Daylight Light 테마",
                            color = colors.editorText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "MiniHub 에디터 컬러 팔레트 전환",
                            color = colors.editorMuted,
                            fontSize = 10.sp
                        )
                    }
                    Switch(
                        checked = isDarkTheme,
                        onCheckedChange = onToggleTheme
                    )
                }

                HorizontalDivider(color = colors.editorBorder)

                OutlinedButton(
                    onClick = onExportZip,
                    border = BorderStroke(1.dp, colors.editorBorder),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Archive, contentDescription = null, tint = colors.editorAccent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("현재 프로젝트 ZIP 아카이브 내보내기", color = colors.editorText, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("확인", color = colors.editorAccent)
            }
        }
    )
}

@Composable
private fun extColor(fileName: String): Color {
    val colors = AkashicTheme.colors
    return when (fileName.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> colors.syntaxHtml
        "css", "scss" -> colors.syntaxCss
        "js", "jsx", "ts", "tsx" -> colors.syntaxJs
        "json" -> colors.syntaxJson
        "kt", "kts", "java" -> colors.syntaxKt
        else -> colors.editorMuted
    }
}
