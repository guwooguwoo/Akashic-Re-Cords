
package com.akashic.records.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.StorageLocation
import com.akashic.records.data.preferences.AppGlobalSettings
import com.akashic.records.data.preferences.AppPreferencesRepository
import com.akashic.records.ui.components.NewProjectDialog
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private enum class ProjectListViewMode {
    LIST,
    GRID
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectListScreen(
    projects: List<Project>,
    isProjectsLoaded: Boolean,
    isBusy: Boolean,
    onSelectProject: (Project) -> Unit,
    onCreateProject: (String, String, ProjectType, Boolean) -> Unit
) {
    val context = LocalContext.current
    val preferencesRepository = remember(context) {
        AppPreferencesRepository(context.applicationContext)
    }
    val settings by preferencesRepository.settingsFlow.collectAsState(
        initial = AppGlobalSettings()
    )
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    val viewMode = if (settings.projectListViewMode == "GRID") {
        ProjectListViewMode.GRID
    } else {
        ProjectListViewMode.LIST
    }

    val filteredProjects = remember(projects, searchQuery) {
        val query = searchQuery.trim()

        if (query.isEmpty()) {
            projects
        } else {
            projects.filter {
                it.name.contains(query, ignoreCase = true) ||
                    it.description.contains(query, ignoreCase = true) ||
                    it.type.name.contains(query, ignoreCase = true)
            }
        }
    }.sortedByDescending { it.lastOpenedAtEpochMillis }

    fun updateViewMode(mode: ProjectListViewMode) {
        scope.launch {
            preferencesRepository.updateSettings {
                it.copy(
                    projectListViewMode = mode.name
                )
            }
        }
    }

    if (showCreateDialog) {
        NewProjectDialog(
            onDismiss = { showCreateDialog = false },
            onCreateProject = onCreateProject
        )
    }

    if (showSettingsDialog) {
        ProjectListSettingsDialog(
            settings = settings,
            onDismiss = { showSettingsDialog = false },
            onUpdate = { updated ->
                scope.launch {
                    preferencesRepository.updateSettings {
                        updated.copy(
                            projectListViewMode = it.projectListViewMode
                        )
                    }
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Code,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(27.dp)
                        )

                        Spacer(Modifier.width(10.dp))

                        Column {
                            Text(
                                text = "아카식 레코드",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )

                            Text(
                                text = "통합 개발 작업 공간",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showSettingsDialog = true }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "앱 설정"
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true }
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "추가 메뉴"
                            )
                        }

                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("새 프로젝트 만들기") },
                                leadingIcon = {
                                    Icon(Icons.Default.Add, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showCreateDialog = true
                                }
                            )

                            DropdownMenuItem(
                                text = { Text("앱 설정") },
                                leadingIcon = {
                                    Icon(Icons.Default.Settings, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showSettingsDialog = true
                                }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "새 프로젝트 추가"
                )
            }
        }
    ) { innerPadding ->

        BoxWithProjectWidth(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) { availableWidth ->

            val isTablet = availableWidth >= 600.dp

            val effectiveViewMode = if (isTablet) {
                ProjectListViewMode.GRID
            } else {
                viewMode
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (isTablet) 24.dp else 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "내 프로젝트",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = "등록된 프로젝트 ${projects.size}개",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (!isTablet) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    updateViewMode(ProjectListViewMode.LIST)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ViewList,
                                    contentDescription = "목록형 보기",
                                    tint = if (effectiveViewMode == ProjectListViewMode.LIST) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }

                            IconButton(
                                onClick = {
                                    updateViewMode(ProjectListViewMode.GRID)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.GridView,
                                    contentDescription = "그리드형 보기",
                                    tint = if (effectiveViewMode == ProjectListViewMode.GRID) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text("프로젝트 검색")
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null
                        )
                    }
                )

                when {
                    !isProjectsLoaded || isBusy -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (!isProjectsLoaded) {
                                    "프로젝트 목록 불러오는 중…"
                                } else {
                                    "프로젝트 작업 중…"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    filteredProjects.isEmpty() && projects.isEmpty() -> {
                        EmptyProjectState(
                            onCreateProject = {
                                showCreateDialog = true
                            }
                        )
                    }

                    filteredProjects.isEmpty() -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "검색 결과가 없습니다.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    effectiveViewMode == ProjectListViewMode.LIST -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                top = 4.dp,
                                bottom = 96.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = filteredProjects,
                                key = { it.id }
                            ) { project ->
                                ProjectListCard(
                                    project = project,
                                    onClick = {
                                        onSelectProject(project)
                                    }
                                )
                            }
                        }
                    }

                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(
                                minSize = if (isTablet) 250.dp else 155.dp
                            ),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                top = 4.dp,
                                bottom = 96.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            gridItems(
                                items = filteredProjects,
                                key = { it.id }
                            ) { project ->
                                ProjectGridCard(
                                    project = project,
                                    onClick = {
                                        onSelectProject(project)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxWithProjectWidth(
    modifier: Modifier = Modifier,
    content: @Composable (Dp) -> Unit
) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier
    ) {
        content(maxWidth)
    }
}

@Composable
private fun ProjectListCard(
    project: Project,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProjectIcon()

            Spacer(Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = projectTypeLabel(project.type),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = storageLocationLabel(project.storageLocation),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = "마지막 작업 ${formatTimestamp(project.lastOpenedAtEpochMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ProjectGridCard(
    project: Project,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                ProjectIcon()

                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            }

            Text(
                text = project.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                minLines = 2
            )

            Text(
                text = projectTypeLabel(project.type),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )

            Divider(
                color = MaterialTheme.colorScheme.outlineVariant
            )

            Text(
                text = storageLocationLabel(project.storageLocation),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                minLines = 1
            )

            Text(
                text = "마지막 작업",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = formatTimestamp(project.lastOpenedAtEpochMillis),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProjectIcon() {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Icon(
            imageVector = Icons.Default.Folder,
            contentDescription = null,
            modifier = Modifier
                .padding(12.dp)
                .size(26.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

@Composable
private fun ProjectListSettingsDialog(
    settings: AppGlobalSettings,
    onDismiss: () -> Unit,
    onUpdate: (AppGlobalSettings) -> Unit
) {
    var autoSaveEnabled by remember(settings.autoSaveEnabled) {
        mutableStateOf(settings.autoSaveEnabled)
    }

    var autoSaveInterval by remember(settings.autoSaveIntervalSeconds) {
        mutableStateOf(settings.autoSaveIntervalSeconds.toFloat())
    }

    var tabSize by remember(settings.tabSize) {
        mutableStateOf(settings.tabSize.toFloat())
    }

    var useSpaces by remember(settings.useSpaces) {
        mutableStateOf(settings.useSpaces)
    }

    var showHiddenFiles by remember(settings.showHiddenFiles) {
        mutableStateOf(settings.showHiddenFiles)
    }

    var aiProvider by remember(settings.defaultAiProviderId) {
        mutableStateOf(settings.defaultAiProviderId)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = null
                )
                Spacer(Modifier.width(10.dp))
                Text("앱 설정")
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                SettingSwitchRow(
                    title = "자동 저장",
                    checked = autoSaveEnabled,
                    onCheckedChange = { autoSaveEnabled = it }
                )

                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "자동 저장 간격: ${autoSaveInterval.toInt()}초",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Slider(
                        value = autoSaveInterval,
                        onValueChange = { autoSaveInterval = it },
                        valueRange = 1f..30f,
                        steps = 28,
                        enabled = autoSaveEnabled
                    )
                }

                Divider()

                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "탭 크기: ${tabSize.toInt()}",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Slider(
                        value = tabSize,
                        onValueChange = { tabSize = it },
                        valueRange = 1f..16f,
                        steps = 14
                    )
                }

                SettingSwitchRow(
                    title = "공백으로 들여쓰기",
                    checked = useSpaces,
                    onCheckedChange = { useSpaces = it }
                )

                SettingSwitchRow(
                    title = "숨김 파일 표시",
                    checked = showHiddenFiles,
                    onCheckedChange = { showHiddenFiles = it }
                )

                Divider()

                Text(
                    "기본 AI 제공자",
                    style = MaterialTheme.typography.bodyMedium
                )

                OutlinedTextField(
                    value = aiProvider,
                    onValueChange = { aiProvider = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = {
                        Text("제공자 ID")
                    }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onUpdate(
                        settings.copy(
                            autoSaveEnabled = autoSaveEnabled,
                            autoSaveIntervalSeconds = autoSaveInterval.toInt(),
                            tabSize = tabSize.toInt(),
                            useSpaces = useSpaces,
                            showHiddenFiles = showHiddenFiles,
                            defaultAiProviderId = aiProvider.trim()
                                .ifBlank { "gemini" }
                        )
                    )
                    onDismiss()
                }
            ) {
                Text("저장")
            }
        },
        dismissButton = {
            Button(onClick = onDismiss) {
                Text("취소")
            }
        }
    )
}

@Composable
private fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium
        )

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun EmptyProjectState(
    onCreateProject: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(28.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                modifier = Modifier.size(54.dp),
                tint = MaterialTheme.colorScheme.primary
            )

            Text(
                text = "아직 프로젝트가 없습니다",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "새 프로젝트를 만들거나 프로젝트를 추가하면 이곳에서 관리할 수 있습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(onClick = onCreateProject) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null
                )
                Spacer(Modifier.width(6.dp))
                Text("첫 프로젝트 만들기")
            }
        }
    }
}

private fun projectTypeLabel(type: ProjectType): String =
    when (type) {
        ProjectType.WEB -> "Web 프로젝트"
        ProjectType.ANDROID_NATIVE -> "Android 프로젝트"
        ProjectType.GENERAL_SOURCE -> "일반 소스 프로젝트"
    }

private fun storageLocationLabel(location: StorageLocation): String =
    when (location) {
        is StorageLocation.InternalStorage ->
            "내부 저장소 · ${location.rootAbsolutePath}"

        is StorageLocation.SafStorage ->
            "외부 저장소 · SAF"
    }

private fun formatTimestamp(epochMillis: Long): String {
    if (epochMillis <= 0L) return "기록 없음"

    return DateFormat
        .getDateTimeInstance(
            DateFormat.SHORT,
            DateFormat.SHORT
        )
        .format(Date(epochMillis))
}
