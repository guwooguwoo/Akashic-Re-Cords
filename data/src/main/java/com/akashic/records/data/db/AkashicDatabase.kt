package com.akashic.records.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.akashic.records.core.contract.AuditLogger
import com.akashic.records.core.model.AuditRecord

@Database(
    entities = [
        ProjectEntity::class,
        FileEntryEntity::class,
        SnapshotEntity::class,
        AuditRecordEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AkashicDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun fileEntryDao(): FileEntryDao
    abstract fun snapshotDao(): SnapshotDao
    abstract fun auditRecordDao(): AuditRecordDao

    companion object {
        private const val DATABASE_NAME = "akashic_records.db"

        fun create(context: Context): AkashicDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AkashicDatabase::class.java,
                DATABASE_NAME
            ).build()
        }
    }
}

class RoomAuditLogger(
    private val auditRecordDao: AuditRecordDao
) : AuditLogger {
    override suspend fun append(record: AuditRecord) {
        auditRecordDao.appendImmutable(AuditRecordEntity.fromDomain(record))
    }
}
