package com.akashic.records.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.akashic.records.core.model.Artifact
import com.akashic.records.core.model.ArtifactType
import com.akashic.records.core.model.BuildRecord
import com.akashic.records.core.model.FileChangeDiff
import com.akashic.records.core.model.GitState
import com.akashic.records.core.model.ProjectType
import com.akashic.records.ui.PendingAiProposalUiState

@Composable
fun NewProjectDialog(
    onDismiss: () -> Unit,
    onCreateProject: (name: String, description: String, type: ProjectType, useTemplate: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(ProjectType.WEB) }
    var useTemplate by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("새 프로젝트 생성 (내부 전용 저장소)") },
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
                Text("프로젝트 유형 (3종 공식 지원)", style = MaterialTheme.typography.labelMedium)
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
                                    }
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
                    Text("기본 템플릿 파일 포함")
                    Switch(checked = useTemplate, onCheckedChange = { useTemplate = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onCreateProject(name.trim(), description.trim(), selectedType, useTemplate)
                        onDismiss()
                    }
                },
                enabled = name.isNotBlank()
            ) {
                Text("생성")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

@Composable
fun NewFileDialog(
    onDismiss: () -> Unit,
    onCreateFile: (relativePath: String) -> Unit
) {
    var path by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("새 파일 생성") },
        text = {
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                label = { Text("상대 경로 (예: src/app.js)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (path.isNotBlank()) {
                        onCreateFile(path.trim())
                        onDismiss()
                    }
                },
                enabled = path.isNotBlank()
            ) {
                Text("생성")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

@Composable
fun AiAssistantPromptDialog(
    activeFilePath: String?,
    onDismiss: () -> Unit,
    onRequestProposal: (prompt: String) -> Unit
) {
    var prompt by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI 코드 어시스턴트 (변경 제안 생성)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "AI는 파일을 직접 수정하지 않으며, Diff 검토 및 사용자 명시적 승인 후 스냅샷 백업과 함께 적용됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "전송 대상 파일: ${activeFilePath ?: "없음"}",
                    style = MaterialTheme.typography.labelMedium
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("요청 내용 입력") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (prompt.isNotBlank() && activeFilePath != null) {
                        onRequestProposal(prompt)
                        onDismiss()
                    }
                },
                enabled = prompt.isNotBlank() && activeFilePath != null
            ) {
                Text("제안 생성")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}

/**
 * 명세서 9.4항: AI 변경 제안 Diff 확인 및 사용자 명시적 승인 다이얼로그.
 */
@Composable
fun AiProposalApprovalDialog(
    pending: PendingAiProposalUiState,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onReject,
        title = { Text("AI 변경 제안 승인 확인") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(pending.proposal.summary, fontWeight = FontWeight.Bold)
                Text(
                    text = "영향 범위: ${pending.proposal.impactScope.joinToString(", ")}",
                    style = MaterialTheme.typography.labelMedium
                )
                if (pending.containsSensitiveWarning) {
                    Text(
                        text = "경고: 문맥 파일에 민감정보 패턴이 감지되었습니다.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                HorizontalDivider()
                pending.proposal.fileDiffs.forEach { diff: FileChangeDiff ->
                    Surface(
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = diff.unifiedDiff,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onApprove) {
                Text("스냅샷 생성 후 승인 적용")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onReject) {
                Text("거부")
            }
        }
    )
}

@Composable
fun GitHubSyncDialog(
    gitState: GitState?,
    onDismiss: () -> Unit,
    onPush: (commitMessage: String) -> Unit
) {
    var commitMessage by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GitHub 저장소 동기화") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("저장소: ${gitState?.repositoryOwner ?: "-"}/${gitState?.repositoryName ?: "-"}")
                Text("브랜치: ${gitState?.currentBranch ?: "main"} (HEAD: ${gitState?.headCommitSha?.take(7) ?: "-"})")
                OutlinedTextField(
                    value = commitMessage,
                    onValueChange = { commitMessage = it },
                    label = { Text("커밋 메시지") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                onPush(commitMessage)
                onDismiss()
            }) {
                Text("Diff 확인 후 Push")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}

@Composable
fun RemoteBuildDialog(
    latestBuild: BuildRecord?,
    artifacts: List<Artifact>,
    onDismiss: () -> Unit,
    onTriggerBuild: (ArtifactType) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GitHub Actions 원격 빌드") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "최근 빌드 상태: ${latestBuild?.status ?: "실행 기록 없음"}",
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onTriggerBuild(ArtifactType.DEBUG_APK) }) {
                        Text("Debug APK 빌드")
                    }
                    OutlinedButton(onClick = { onTriggerBuild(ArtifactType.RELEASE_AAB) }) {
                        Text("Release AAB 빌드")
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text("검증된 산출물 목록 (${artifacts.size}개)", style = MaterialTheme.typography.labelLarge)
                artifacts.forEach { art ->
                    val installLabel = if (art.isDirectlyInstallableOnAndroid) "직접 설치 가능 APK" else "스토어 배포용 AAB (직접 설치 불가)"
                    Text(
                        text = "• ${art.type} | 서명=${art.isSigned} | $installLabel\n  SHA256: ${art.sha256Hash.take(16)}...",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}
