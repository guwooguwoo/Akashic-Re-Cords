package com.akashic.records.di

import android.content.Context
import com.akashic.records.ai.context.AiContextBuilder
import com.akashic.records.ai.proposal.AiChangeProposalOrchestrator
import com.akashic.records.analysis.logparser.BuildAndRuntimeLogParser
import com.akashic.records.analysis.staticanalysis.ProjectStaticAnalyzer
import com.akashic.records.backup.snapshot.AutoSnapshotManager
import com.akashic.records.backup.storage.AtomicInternalFileStorage
import com.akashic.records.backup.zip.ZipBackupManager
import com.akashic.records.build.actions.FakeGitHubActionsBuildClient
import com.akashic.records.build.orchestrator.RemoteBuildOrchestrator
import com.akashic.records.build.workflow.WorkflowTemplateGenerator
import com.akashic.records.core.contract.ApprovalPolicyEngine
import com.akashic.records.core.contract.InMemoryFileLockManager
import com.akashic.records.data.db.AkashicDatabase
import com.akashic.records.data.preferences.AppPreferencesStore
import com.akashic.records.data.repository.RoomAuditLogger
import com.akashic.records.data.repository.RoomProjectRepository
import com.akashic.records.data.security.AndroidKeystoreCredentialVault
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.editor.bundle.CodeMirrorBundleInspector
import com.akashic.records.editor.preview.WebPreviewPolicyManager
import com.akashic.records.editor.session.EditorSessionManager
import com.akashic.records.github.auth.GitHubAuthManager
import com.akashic.records.github.client.FakeGitHubApiClient
import com.akashic.records.github.sync.GitHubSyncManager
import com.akashic.records.project.explorer.ProjectFileExplorerService
import com.akashic.records.project.manager.ProjectManager
import java.io.File

/**
 * 10개 멀티모듈(:core, :data, :backup, :project, :editor, :analysis, :ai, :github, :build, :app)을
 * 단일 의존성 그래프에서 안전하게 조립하는 애플리케이션 컨테이너입니다.
 */
class AkashicAppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    // 루트 저장소 디렉터리 분리 (명세서 4.2항)
    val projectsRootDir: File = File(appContext.filesDir, "projects").apply { mkdirs() }
    val snapshotsRootDir: File = File(appContext.filesDir, "snapshots").apply { mkdirs() }
    val backupsRootDir: File = File(appContext.filesDir, "backups").apply { mkdirs() }
    val buildArtifactsRootDir: File = File(appContext.filesDir, "build_artifacts").apply { mkdirs() }

    // :data
    val database: AkashicDatabase = AkashicDatabase.getInstance(appContext)
    val projectRepository: RoomProjectRepository = RoomProjectRepository(database)
    val auditLogger: RoomAuditLogger = RoomAuditLogger(database)
    val preferencesStore: AppPreferencesStore = AppPreferencesStore(appContext)
    val credentialVault: AndroidKeystoreCredentialVault = AndroidKeystoreCredentialVault(appContext)

    // :core 정책 및 잠금
    val fileLockManager: InMemoryFileLockManager = InMemoryFileLockManager()
    val approvalPolicyEngine: ApprovalPolicyEngine = ApprovalPolicyEngine()

    // :backup
    val fileStorage: AtomicInternalFileStorage = AtomicInternalFileStorage()
    val snapshotManager: AutoSnapshotManager = AutoSnapshotManager(
        snapshotsRootDir = snapshotsRootDir,
        fileStorage = fileStorage,
        auditLogger = auditLogger
    )
    val zipBackupManager: ZipBackupManager = ZipBackupManager(
        backupsRootDir = backupsRootDir,
        fileStorage = fileStorage,
        snapshotManager = snapshotManager,
        auditLogger = auditLogger
    )

    // :project
    val projectManager: ProjectManager = ProjectManager(
        projectsRootDir = projectsRootDir,
        fileStorage = fileStorage,
        snapshotManager = snapshotManager,
        auditLogger = auditLogger
    )
    val fileExplorerService: ProjectFileExplorerService = ProjectFileExplorerService(
        fileStorage = fileStorage,
        snapshotManager = snapshotManager,
        auditLogger = auditLogger
    )

    // :editor
    val editorSessionManager: EditorSessionManager = EditorSessionManager()
    val bridgeSecurityValidator: EditorBridgeSecurityValidator = EditorBridgeSecurityValidator()
    val bundleInspector: CodeMirrorBundleInspector = CodeMirrorBundleInspector()
    val webPreviewPolicyManager: WebPreviewPolicyManager = WebPreviewPolicyManager()

    // :analysis
    val staticAnalyzer: ProjectStaticAnalyzer = ProjectStaticAnalyzer()
    val logParser: BuildAndRuntimeLogParser = BuildAndRuntimeLogParser()

    // :ai
    val aiContextBuilder: AiContextBuilder = AiContextBuilder()
    val aiProposalOrchestrator: AiChangeProposalOrchestrator = AiChangeProposalOrchestrator(
        approvalPolicyEngine = approvalPolicyEngine,
        fileLockManager = fileLockManager,
        snapshotManager = snapshotManager,
        fileStorage = fileStorage,
        auditLogger = auditLogger
    )

    // :github
    val githubApiClient: FakeGitHubApiClient = FakeGitHubApiClient()
    val githubAuthManager: GitHubAuthManager = GitHubAuthManager(
        apiClient = githubApiClient,
        credentialVault = credentialVault,
        auditLogger = auditLogger
    )
    val githubSyncManager: GitHubSyncManager = GitHubSyncManager(
        apiClient = githubApiClient,
        authManager = githubAuthManager,
        fileStorage = fileStorage,
        snapshotManager = snapshotManager,
        fileLockManager = fileLockManager,
        auditLogger = auditLogger
    )

    // :build
    val actionsBuildClient: FakeGitHubActionsBuildClient = FakeGitHubActionsBuildClient()
    val workflowTemplateGenerator: WorkflowTemplateGenerator = WorkflowTemplateGenerator()
    val remoteBuildOrchestrator: RemoteBuildOrchestrator = RemoteBuildOrchestrator(
        actionsClient = actionsBuildClient,
        logParser = logParser,
        auditLogger = auditLogger
    )
}
