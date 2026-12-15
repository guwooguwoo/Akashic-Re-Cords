package com.akashic.records.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY lastOpenedAtEpochMillis DESC")
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    suspend fun getById(projectId: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :projectId")
    suspend fun deleteRegistrationById(projectId: String)
}

@Dao
interface FileEntryDao {
    @Query("SELECT * FROM file_entries WHERE projectId = :projectId ORDER BY isDirectory DESC, relativePath ASC")
    suspend fun getFilesForProject(projectId: String): List<FileEntryEntity>

    @Query("SELECT * FROM file_entries WHERE projectId = :projectId AND relativePath = :relativePath LIMIT 1")
    suspend fun getFile(projectId: String, relativePath: String): FileEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: FileEntryEntity)

    @Query("DELETE FROM file_entries WHERE projectId = :projectId AND relativePath = :relativePath")
    suspend fun deleteByPath(projectId: String, relativePath: String)
}

@Dao
interface SnapshotDao {
    @Query("SELECT * FROM snapshots WHERE projectId = :projectId AND targetRelativePath = :relativePath ORDER BY createdAtEpochMillis DESC")
    suspend fun getSnapshotsForFile(projectId: String, relativePath: String): List<SnapshotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(snapshot: SnapshotEntity)

    @Query("DELETE FROM snapshots WHERE id = :snapshotId AND isPinned = 0")
    suspend fun deleteUnpinnedById(snapshotId: String)
}

@Dao
interface AuditRecordDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun appendImmutable(record: AuditRecordEntity)

    @Query("SELECT * FROM audit_records WHERE projectId = :projectId ORDER BY timestampEpochMillis DESC LIMIT :limit")
    suspend fun getRecentForProject(projectId: String, limit: Int = 100): List<AuditRecordEntity>
}
