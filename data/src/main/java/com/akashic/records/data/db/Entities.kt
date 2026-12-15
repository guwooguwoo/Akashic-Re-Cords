package com.akashic.records.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.core.model.FileEntry
import com.akashic.records.core.model.Project
import com.akashic.records.core.model.ProjectType
import com.akashic.records.core.model.Snapshot
import com.akashic.records.core.model.SnapshotTrigger
import com.akashic.records.core.model.StorageLocation

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val type: String,
    val storageKind: String, // "INTERNAL" or "SAF"
    val storageUriOrPath: String,
    val formatVersion: Int,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val lastOpenedAtEpochMillis: Long,
    val isStoragePermissionValid: Boolean
) {
    fun toDomain(): Project {
        val location = when (storageKind) {
            "SAF" -> StorageLocation.SafStorage(storageUriOrPath)
            else -> StorageLocation.InternalStorage(storageUriOrPath)
        }
        return Project(
            id = id,
            name = name,
            description = description,
            type = ProjectType.valueOf(type),
            storageLocation = location,
            formatVersion = formatVersion,
            createdAtEpochMillis = createdAtEpochMillis,
            updatedAtEpochMillis = updatedAtEpochMillis,
            lastOpenedAtEpochMillis = lastOpenedAtEpochMillis,
            isStoragePermissionValid = isStoragePermissionValid
        )
    }

    companion object {
        fun fromDomain(project: Project): ProjectEntity {
            val (kind, pathOrUri) = when (val loc = project.storageLocation) {
                is StorageLocation.InternalStorage -> "INTERNAL" to loc.rootAbsolutePath
                is StorageLocation.SafStorage -> "SAF" to loc.treeUriString
            }
            return ProjectEntity(
                id = project.id,
                name = project.name,
                description = project.description,
                type = project.type.name,
                storageKind = kind,
                storageUriOrPath = pathOrUri,
                formatVersion = project.formatVersion,
                createdAtEpochMillis = project.createdAtEpochMillis,
                updatedAtEpochMillis = project.updatedAtEpochMillis,
                lastOpenedAtEpochMillis = project.lastOpenedAtEpochMillis,
                isStoragePermissionValid = project.isStoragePermissionValid
            )
        }
    }
}

@Entity(
    tableName = "file_entries",
    indices = [Index(value = ["projectId", "relativePath"], unique = true)]
)
data class FileEntryEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val relativePath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val contentHash: String?,
    val version: Long,
    val isHidden: Boolean,
    val lastModifiedEpochMillis: Long
) {
    fun toDomain(): FileEntry = FileEntry(
        id = id,
        projectId = projectId,
        relativePath = relativePath,
        name = name,
        isDirectory = isDirectory,
        sizeBytes = sizeBytes,
        contentHash = contentHash,
        version = version,
        isHidden = isHidden,
        lastModifiedEpochMillis = lastModifiedEpochMillis
    )

    companion object {
        fun fromDomain(entry: FileEntry): FileEntryEntity = FileEntryEntity(
            id = entry.id,
            projectId = entry.projectId,
            relativePath = entry.relativePath,
            name = entry.name,
            isDirectory = entry.isDirectory,
            sizeBytes = entry.sizeBytes,
            contentHash = entry.contentHash,
            version = entry.version,
            isHidden = entry.isHidden,
            lastModifiedEpochMillis = entry.lastModifiedEpochMillis
        )
    }
}

@Entity(
    tableName = "snapshots",
    indices = [Index(value = ["projectId", "createdAtEpochMillis"])]
)
data class SnapshotEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val targetRelativePath: String?,
    val trigger: String,
    val snapshotStoragePath: String,
    val contentHash: String,
    val sizeBytes: Long,
    val isPinned: Boolean,
    val isIntegrityVerified: Boolean,
    val createdAtEpochMillis: Long
) {
    fun toDomain(): Snapshot = Snapshot(
        id = id,
        projectId = projectId,
        targetRelativePath = targetRelativePath,
        trigger = SnapshotTrigger.valueOf(trigger),
        snapshotStoragePath = snapshotStoragePath,
        contentHash = contentHash,
        sizeBytes = sizeBytes,
        isPinned = isPinned,
        isIntegrityVerified = isIntegrityVerified,
        createdAtEpochMillis = createdAtEpochMillis
    )

    companion object {
        fun fromDomain(snapshot: Snapshot): SnapshotEntity = SnapshotEntity(
            id = snapshot.id,
            projectId = snapshot.projectId,
            targetRelativePath = snapshot.targetRelativePath,
            trigger = snapshot.trigger.name,
            snapshotStoragePath = snapshot.snapshotStoragePath,
            contentHash = snapshot.contentHash,
            sizeBytes = snapshot.sizeBytes,
            isPinned = snapshot.isPinned,
            isIntegrityVerified = snapshot.isIntegrityVerified,
            createdAtEpochMillis = snapshot.createdAtEpochMillis
        )
    }
}

@Entity(
    tableName = "audit_records",
    indices = [Index(value = ["projectId", "timestampEpochMillis"])]
)
data class AuditRecordEntity(
    @PrimaryKey val id: String,
    val projectId: String?,
    val actor: String,
    val action: String,
    val targetSummary: String,
    val outcome: String,
    val timestampEpochMillis: Long
) {
    fun toDomain(): AuditRecord = AuditRecord(
        id = id,
        projectId = projectId,
        actor = actor,
        action = action,
        targetSummary = targetSummary,
        outcome = outcome,
        timestampEpochMillis = timestampEpochMillis
    )

    companion object {
        fun fromDomain(record: AuditRecord): AuditRecordEntity = AuditRecordEntity(
            id = record.id,
            projectId = record.projectId,
            actor = record.actor,
            action = record.action,
            targetSummary = record.targetSummary,
            outcome = record.outcome,
            timestampEpochMillis = record.timestampEpochMillis
        )
    }
}
