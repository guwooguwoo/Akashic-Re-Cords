
package com.akashic.records.di

import android.content.Context
import androidx.room.Room
import com.akashic.records.ai.privacy.AiContextPrivacyFilter
import com.akashic.records.ai.proposal.AiChangeProposalOrchestrator
import com.akashic.records.analysis.diagnostic.DiagnosticHub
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
 * Akashic Re Cords 애플리케이션 의존성 컨테이너.
 *
 * 실제 프로젝트에 존재하는 클래스만 연결한다.
 * 프로젝트별 상태를 가지는 EditorSessionManager는 프로젝트마다 생성한다.
 */
class AkashicAppContainer(context: Context) {

    private val appContext = context.applicationContext

    // ---------------------------------------------------------
    // 내부 저장소 디렉터리
    // ---------------------------------------------------------

    val projectsRootDir: File =
        File(appContext.filesDir, "projects").apply {
            mkdirs()
        }

    val snapshotsRootDir: File =
        File(appContext.filesDir, "snapshots").apply {
            mkdirs()
        }

    val backupsRootDir: File =
        File(appContext.filesDir, "backups").apply {
            mkdirs()
        }

    val artifactsRootDir: File =
        File(appContext.filesDir, "build_artifacts").apply {
            mkdirs()
        }

    // ---------------------------------------------------------
    // DATA
    // ---------------------------------------------------------

    val database: AkashicDatabase =
        Room.databaseBuilder(
            appContext,
            AkashicDatabase::class.java,
            "akashic_records.db"
        ).build()

    val auditLogger =
        RoomAuditLogger(database.auditRecordDao())

    val credentialStorage =
        KeystoreSecretStorage(appContext)

    val preferencesRepository =
        AppPreferencesRepository(appContext)

    val projectDao =
        database.projectDao()

    val fileEntryDao =
        database.fileEntryDao()

    val snapshotDao =
        database.snapshotDao()

    // ---------------------------------------------------------
    // CORE / STORAGE
    // ---------------------------------------------------------

    val fileLockManager =
        MutexFileLockManager()

    val approvalPolicyEngine =
        ApprovalPolicyEngine()

    val fileStorage =
        AndroidFileStorage(appContext)

    // ---------------------------------------------------------
    // BACKUP / SNAPSHOT
    // ---------------------------------------------------------

    val snapshotManager =
        DefaultSnapshotManager(
            backupRootDir = backupsRootDir,
            fileStorage = fileStorage,
            snapshotDao = snapshotDao
        )

    val zipBackupEngine =
        ZipBackupEngine()

    // ---------------------------------------------------------
    // PROJECT
    // ---------------------------------------------------------

    val projectCreator =
        ProjectCreator(
            internalProjectsRootDir = projectsRootDir,
            fileStorage = fileStorage,
            projectDao = projectDao,
            fileEntryDao = fileEntryDao,
            auditLogger = auditLogger
        )

    val projectFileManager =
        ProjectFileManager(
            fileStorage = fileStorage,
            fileLockManager = fileLockManager,
            snapshotManager = snapshotManager,
            projectDao = projectDao,
            fileEntryDao = fileEntryDao,
            auditLogger = auditLogger
        )

    // ---------------------------------------------------------
    // EDITOR
    // ---------------------------------------------------------

    val bridgeValidator =
        EditorBridgeSecurityValidator()

    /**
     * 편집기 세션은 프로젝트별로 독립 생성한다.
     */
    fun createEditorSessionManager(projectId: String): EditorSessionManager {
        return EditorSessionManager(projectId)
    }

    // ---------------------------------------------------------
    // ANALYSIS
    // ---------------------------------------------------------

    val staticAnalyzer =
        OfflineStaticAnalyzer()

    val diagnosticHub =
        DiagnosticHub()

    val buildLogParser =
        BuildAndRuntimeLogParser()

    // ---------------------------------------------------------
    // AI
    // ---------------------------------------------------------

    val aiContextPrivacyFilter =
        AiContextPrivacyFilter()

    val aiProposalOrchestrator =
        AiChangeProposalOrchestrator(
            approvalPolicyEngine = approvalPolicyEngine,
            fileLockManager = fileLockManager,
            snapshotManager = snapshotManager,
            fileStorage = fileStorage,
            auditLogger = auditLogger
        )

    // ---------------------------------------------------------
    // GITHUB
    // ---------------------------------------------------------

    val gitHubAuthManager =
        GitHubAuthManager(
            credentialStorage = credentialStorage,
            auditLogger = auditLogger
        )

    val gitHubRemoteClient =
        HttpGitHubRemoteClient()

    val gitSyncOrchestrator =
        GitSyncOrchestrator(
            remoteClient = gitHubRemoteClient,
            fileLockManager = fileLockManager,
            snapshotManager = snapshotManager,
            fileStorage = fileStorage,
            auditLogger = auditLogger
        )

    // ---------------------------------------------------------
    // BUILD
    // ---------------------------------------------------------

    val workflowTemplateGenerator =
        WorkflowTemplateGenerator()

    /**
     * 테스트용 Fake가 아닌 실제 GitHub Actions REST 클라이언트.
     */
    val actionsClient =
        HttpGitHubActionsBuildClient()

    val remoteBuildOrchestrator =
        RemoteBuildOrchestrator(
            actionsClient = actionsClient,
            logParser = buildLogParser,
            auditLogger = auditLogger
        )
}
