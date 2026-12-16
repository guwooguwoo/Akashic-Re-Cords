package com.akashic.records.di

import android.content.Context
import androidx.room.Room
import com.akashic.records.ai.privacy.AiContextPrivacyFilter
import com.akashic.records.ai.proposal.AiChangeProposalOrchestrator
import com.akashic.records.analysis.diagnostic.DiagnosticHub
import com.akashic.records.analysis.logparser.BuildAndRuntimeLogParser
import com.akashic.records.analysis.staticcheck.OfflineStaticAnalyzer
import com.akashic.records.backup.restore.SafeRestoreEngine
import com.akashic.records.backup.snapshot.DefaultSnapshotManager
import com.akashic.records.backup.zip.ZipBackupEngine
import com.akashic.records.build.actions.HttpGitHubActionsBuildClient
import com.akashic.records.core.contract.AuditLogger
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.data.db.AkashicDatabase
import com.akashic.records.data.db.AuditRecordEntity
import com.akashic.records.data.preferences.AppPreferencesRepository
import com.akashic.records.data.security.KeystoreSecretStorage
import com.akashic.records.data.storage.AndroidFileStorage
import com.akashic.records.data.storage.MutexFileLockManager
import com.akashic.records.editor.bridge.EditorBridgeSecurityValidator
import com.akashic.records.editor.session.EditorSessionManager
import com.akashic.records.github.auth.GitHubAuthManager
import com.akashic.records.github.branch.GitBranchGuardPolicy
import com.akashic.records.github.client.GitHubRemoteClient
import com.akashic.records.github.sync.GitSyncOrchestrator
import com.akashic.records.project.create.ProjectCreator
import com.akashic.records.project.importing.ProjectImporter
import com.akashic.records.project.manage.ProjectFileManager
import java.io.File

/**
 * 실제 구현된 멀티모듈(:core, :data, :backup, :project, :editor, :analysis, :ai, :github, :build)의
 * 서비스와 저장소를 단일 의존성 규칙으로 조립하는 애플리케이션 컨테이너입니다.
 */
class AkashicAppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    // 내부 전용 저장소 루트 디렉터리 분리 (명세서 4.2, 4.3항)
    val projectsRootDir: File = File(appContext.filesDir, "projects").apply { mkdirs() }
    val backupsRootDir: File = File(appContext.filesDir, "backups").apply { mkdirs() }
    val artifactsRootDir: File = File(appContext.filesDir, "build_artifacts").apply { mkdirs() }
    val tempImportDir: File = File(appContext.cacheDir, "imports").apply { mkdirs() }

    // :data 계층
    val database: AkashicDatabase = Room.databaseBuilder(
        appContext,
        AkashicDatabase::class.java,
        "akashic_records.db"
    ).fallbackToDestructiveMigration().build()

    val auditLogger: AuditLogger = object : AuditLogger {
        override suspend fun append(record: AuditRecord) {
            database.auditRecordDao().insert(AuditRecordEntity.fromDomain(record))
        }
    }

    val secretStorage = KeystoreSecretStorage(appContext)
    val preferencesRepository = AppPreferencesRepository(appContext)
    val fileLockManager = MutexFileLockManager()
    val fileStorage = AndroidFileStorage(appContext)

    // :backup 계층
    val snapshotManager = DefaultSnapshotManager(
        backupRootDir = backupsRootDir,
        fileStorage = fileStorage,
        snapshotDao = database.snapshotDao()
    )
    val zipBackupEngine = ZipBackupEngine(
        backupOutputDir = File(backupsRootDir, "exports").apply { mkdirs() }
    )
    val safeRestoreEngine = SafeRestoreEngine(
        snapshotManager = snapshotManager,
        fileStorage = fileStorage
    )

    // :project 계층
    val projectCreator = ProjectCreator(
        internalProjectsRootDir = projectsRootDir,
        fileStorage = fileStorage,
        projectDao = database.projectDao(),
        fileEntryDao = database.fileEntryDao(),
        auditLogger = auditLogger
    )
    val projectImporter = ProjectImporter(
        internalProjectsRootDir = projectsRootDir,
        projectDao = database.projectDao(),
        fileEntryDao = database.fileEntryDao(),
        auditLogger = auditLogger
    )
    val projectFileManager = ProjectFileManager(
        fileStorage = fileStorage,
        fileLockManager = fileLockManager,
        snapshotManager = snapshotManager,
        projectDao = database.projectDao(),
        fileEntryDao = database.fileEntryDao(),
        auditLogger = auditLogger
    )

    // :editor 계층
    val editorSessionManager = EditorSessionManager(
        fileStorage = fileStorage,
        fileLockManager = fileLockManager
    )
    val bridgeValidator = EditorBridgeSecurityValidator()

    // :analysis 계층
    val staticAnalyzer = OfflineStaticAnalyzer()
    val buildLogParser = BuildAndRuntimeLogParser()
    val diagnosticHub = DiagnosticHub()

    // :ai 계층
    val aiPrivacyFilter = AiContextPrivacyFilter()
    val aiProposalOrchestrator = AiChangeProposalOrchestrator(
        fileLockManager = fileLockManager,
        snapshotManager = snapshotManager,
        fileStorage = fileStorage,
        auditLogger = auditLogger
    )

    // :github 계층
    val gitHubAuthManager = GitHubAuthManager(secretStorage = secretStorage)
    val gitHubRemoteClient = GitHubRemoteClient()
    val branchGuardPolicy = GitBranchGuardPolicy()
    val gitSyncOrchestrator = GitSyncOrchestrator(
        remoteClient = gitHubRemoteClient,
        branchGuardPolicy = branchGuardPolicy,
        fileLockManager = fileLockManager,
        snapshotManager = snapshotManager,
        fileStorage = fileStorage,
        auditLogger = auditLogger
    )

    // :build 계층
    val actionsBuildClient = HttpGitHubActionsBuildClient()
}
