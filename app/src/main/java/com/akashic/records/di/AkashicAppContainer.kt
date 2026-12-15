
package com.akashic.records.di

import android.content.Context
import androidx.room.Room

import com.akashic.records.ai.context.AiContextBuilder
import com.akashic.records.ai.proposal.AiChangeProposalOrchestrator

import com.akashic.records.analysis.logparser.BuildAndRuntimeLogParser
import com.akashic.records.analysis.staticanalyzer.MultiLanguageStaticAnalyzer

import com.akashic.records.backup.snapshot.AtomicFileStorageManager
import com.akashic.records.backup.snapshot.SnapshotManager
import com.akashic.records.backup.zip.ZipBackupManager

import com.akashic.records.build.actions.FakeGitHubActionsBuildClient
import com.akashic.records.build.orchestrator.RemoteBuildOrchestrator
import com.akashic.records.build.workflow.WorkflowTemplateGenerator

import com.akashic.records.core.contract.ApprovalPolicyEngine
import com.akashic.records.core.contract.InMemoryFileLockManager

import com.akashic.records.data.db.AkashicDatabase
import com.akashic.records.data.db.RoomAuditLogger
import com.akashic.records.data.preferences.AppPreferencesManager
import com.akashic.records.data.repository.RoomMetadataRepository
import com.akashic.records.data.security.KeystoreSecretStorage

import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.editor.bundle.CodeMirrorBundleManager
import com.akashic.records.editor.preview.PreviewSecurityPolicy
import com.akashic.records.editor.session.EditorSessionController

import com.akashic.records.github.auth.GitHubAuthManager
import com.akashic.records.github.client.HttpGitHubRemoteClient
import com.akashic.records.github.sync.GitSyncOrchestrator

import com.akashic.records.project.explorer.FileExplorerService
import com.akashic.records.project.manager.ProjectManager

import java.io.File

/**
 * 10개 멀티모듈의 핵심 서비스를 조립하는 애플리케이션 컨테이너.
 *
 * 모듈:
 * :core, :data, :backup, :project, :editor,
 * :analysis, :ai, :github, :build, :app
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
    // :data 계층
    // ---------------------------------------------------------

    val database: AkashicDatabase =
        Room.databaseBuilder(
            appContext,
            AkashicDatabase::class.java,
            "akashic_records.db"
        ).build()

    val auditLogger =
        RoomAuditLogger(database.auditDao())

    val metadataRepository =
        RoomMetadataRepository(database)

    val credentialStorage =
        KeystoreSecretStorage(appContext)

    val preferencesManager =
        AppPreferencesManager(appContext)

    // ---------------------------------------------------------
    // :core 계층
    // ---------------------------------------------------------

    val fileLockManager =
        InMemoryFileLockManager()

    val approvalPolicyEngine =
        ApprovalPolicyEngine()

    // ---------------------------------------------------------
    // :backup 계층
    // ---------------------------------------------------------

    val fileStorage =
        AtomicFileStorageManager()

    val snapshotManager =
        SnapshotManager(
            snapshotRootDir = snapshotsRootDir,
            fileStorage = fileStorage,
            auditLogger = auditLogger
        )

    val zipBackupManager =
        ZipBackupManager(
            fileStorage = fileStorage,
            snapshotManager = snapshotManager,
            auditLogger = auditLogger
        )

    // ---------------------------------------------------------
    // :project 계층
    // ---------------------------------------------------------

    val projectManager =
        ProjectManager(
            internalProjectsRootDir = projectsRootDir,
            fileStorage = fileStorage,
            snapshotManager = snapshotManager,
            fileLockManager = fileLockManager,
            auditLogger = auditLogger
        )

    val fileExplorerService =
        FileExplorerService(
            fileStorage = fileStorage,
            snapshotManager = snapshotManager,
            fileLockManager = fileLockManager,
            auditLogger = auditLogger
        )

    // ---------------------------------------------------------
    // :editor 계층
    // ---------------------------------------------------------

    val bundleManager =
        CodeMirrorBundleManager()

    val bridgeValidator =
        EditorBridgeSecurityValidator()

    val previewPolicy =
        PreviewSecurityPolicy()

    val editorSessionController =
        EditorSessionController()

    // ---------------------------------------------------------
    // :analysis 계층
    // ---------------------------------------------------------

    val staticAnalyzer =
        MultiLanguageStaticAnalyzer()

    val buildLogParser =
        BuildAndRuntimeLogParser()

    // ---------------------------------------------------------
    // :ai 계층
    // ---------------------------------------------------------

    val aiContextBuilder =
        AiContextBuilder()

    val aiProposalOrchestrator =
        AiChangeProposalOrchestrator(
            approvalPolicyEngine = approvalPolicyEngine,
            fileLockManager = fileLockManager,
            snapshotManager = snapshotManager,
            fileStorage = fileStorage,
            auditLogger = auditLogger
        )

    // ---------------------------------------------------------
    // :github 계층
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
    // :build 계층
    // ---------------------------------------------------------

    val workflowTemplateGenerator =
        WorkflowTemplateGenerator()

    val actionsClient =
        FakeGitHubActionsBuildClient()

    val remoteBuildOrchestrator =
        RemoteBuildOrchestrator(
            actionsClient = actionsClient,
            logParser = buildLogParser,
            auditLogger = auditLogger
        )
}
