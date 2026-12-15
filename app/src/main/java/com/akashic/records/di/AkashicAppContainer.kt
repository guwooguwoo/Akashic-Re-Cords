
package com.akashic.records.di

import android.content.Context
import com.akashic.records.ai.privacy.AiContextPrivacyFilter
import com.akashic.records.ai.proposal.AiChangeProposalOrchestrator
import com.akashic.records.analysis.logparser.BuildAndRuntimeLogParser
import com.akashic.records.analysis.staticcheck.OfflineStaticAnalyzer
import com.akashic.records.backup.snapshot.DefaultSnapshotManager
import com.akashic.records.backup.zip.ZipBackupEngine
import com.akashic.records.build.actions.HttpGitHubActionsBuildClient
import com.akashic.records.build.orchestrator.RemoteBuildOrchestrator
import com.akashic.records.build.workflow.WorkflowTemplateGenerator
import com.akashic.records.core.contract.ApprovalPolicyEngine
import com.akashic.records.data.db.AkashicDatabase
import com.akashic.records.data.db.RoomAuditLogger
import com.akashic.records.data.preferences.AppPreferencesRepository
import com.akashic.records.data.security.KeystoreSecretStorage
import com.akashic.records.data.storage.AndroidFileStorage
import com.akashic.records.data.storage.MutexFileLockManager
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.editor.session.EditorSessionManager
import com.akashic.records.github.auth.GitHubAuthManager
import com.akashic.records.github.client.HttpGitHubRemoteClient
import com.akashic.records.github.sync.GitSyncOrchestrator
import com.akashic.records.project.create.ProjectCreator
import com.akashic.records.project.manage.ProjectFileManager
import java.io.File

/**
 * 현재 모듈에 실제 구현된 서비스를 조립하는 애플리케이션 컨테이너.
 * 외부 계정 정보, GitHub 저장소 정보 및 인증 토큰은 여기서 임의 생성하지 않는다.
 */
class AkashicAppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val projectsRootDir: File =
        File(appContext.filesDir, "projects").apply { mkdirs() }

    val snapshotsRootDir: File =
        File(appContext.filesDir, "snapshots").apply { mkdirs() }

    val backupsRootDir: File =
        File(appContext.filesDir, "backups").apply { mkdirs() }

    val artifactsRootDir: File =
        File(appContext.filesDir, "build_artifacts").apply { mkdirs() }

    // Data / persistence
    val database: AkashicDatabase =
        AkashicDatabase.create(appContext)

    val auditLogger: RoomAuditLogger =
        RoomAuditLogger(database.auditRecordDao())

    val credentialStorage: KeystoreSecretStorage =
        KeystoreSecretStorage(appContext)

    val preferencesRepository: AppPreferencesRepository =
        AppPreferencesRepository(appContext)

    // Core / storage
    val fileLockManager: MutexFileLockManager =
        MutexFileLockManager()

    val approvalPolicyEngine: ApprovalPolicyEngine =
        ApprovalPolicyEngine()

    val fileStorage: AndroidFileStorage =
        AndroidFileStorage(appContext)

    // Backup
    val snapshotManager: DefaultSnapshotManager =
        DefaultSnapshotManager(
            backupRootDir = snapshotsRootDir,
            fileStorage = fileStorage,
            snapshotDao = database.snapshotDao()
        )

    val zipBackupEngine: ZipBackupEngine =
        ZipBackupEngine()

    // Project
    val projectCreator: ProjectCreator =
        ProjectCreator(
            internalProjectsRootDir = projectsRootDir,
            fileStorage = fileStorage,
            projectDao = database.projectDao(),
            fileEntryDao = database.fileEntryDao(),
            auditLogger = auditLogger
        )

    val projectFileManager: ProjectFileManager =
        ProjectFileManager(
            fileStorage = fileStorage,
            fileLockManager = fileLockManager,
            snapshotManager = snapshotManager,
            projectDao = database.projectDao(),
            fileEntryDao = database.fileEntryDao(),
            auditLogger = auditLogger
        )

    // Editor
    val bridgeValidator: EditorBridgeSecurityValidator =
        EditorBridgeSecurityValidator()

    /**
     * 편집 세션은 프로젝트별로 별도 생성한다.
     */
    fun createEditorSessionManager(
        projectId: String
    ): EditorSessionManager {
        require(projectId.isNotBlank()) {
            "편집 세션을 만들 프로젝트 ID가 필요합니다."
        }

        return EditorSessionManager(
            projectId = projectId
        )
    }

    // Analysis
    val staticAnalyzer: OfflineStaticAnalyzer =
        OfflineStaticAnalyzer()

    val buildLogParser: BuildAndRuntimeLogParser =
        BuildAndRuntimeLogParser()

    // AI
    val aiContextPrivacyFilter: AiContextPrivacyFilter =
        AiContextPrivacyFilter()

    val aiProposalOrchestrator: AiChangeProposalOrchestrator =
        AiChangeProposalOrchestrator(
            approvalPolicyEngine = approvalPolicyEngine,
            fileLockManager = fileLockManager,
            snapshotManager = snapshotManager,
            fileStorage = fileStorage,
            auditLogger = auditLogger
        )

    // GitHub
    val gitHubAuthManager: GitHubAuthManager =
        GitHubAuthManager(
            credentialStorage = credentialStorage,
            auditLogger = auditLogger
        )

    val gitHubRemoteClient: HttpGitHubRemoteClient =
        HttpGitHubRemoteClient()

    val gitSyncOrchestrator: GitSyncOrchestrator =
        GitSyncOrchestrator(
            remoteClient = gitHubRemoteClient,
            fileLockManager = fileLockManager,
            snapshotManager = snapshotManager,
            fileStorage = fileStorage,
            auditLogger = auditLogger
        )

    // GitHub Actions remote build
    val workflowTemplateGenerator: WorkflowTemplateGenerator =
        WorkflowTemplateGenerator()

    val actionsClient: HttpGitHubActionsBuildClient =
        HttpGitHubActionsBuildClient()

    val remoteBuildOrchestrator: RemoteBuildOrchestrator =
        RemoteBuildOrchestrator(
            actionsClient = actionsClient,
            logParser = buildLogParser,
            auditLogger = auditLogger
        )
}
