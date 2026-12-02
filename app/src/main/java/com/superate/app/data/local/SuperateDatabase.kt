package com.superate.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.superate.app.core.security.DatabaseKeyProvider
import com.superate.app.data.local.dao.CachedMessageDao
import com.superate.app.data.local.dao.OutboxDao
import com.superate.app.data.local.dao.SpecialtyDao
import com.superate.app.data.local.dao.SpecialtyRequestDao
import com.superate.app.data.local.dao.SpecialtyAccreditationDao
import com.superate.app.data.local.entity.CachedMessageEntity
import com.superate.app.data.local.entity.AccountEntity
import com.superate.app.data.local.entity.DeviceSessionEntity
import com.superate.app.data.local.entity.PendingOperationEntity
import com.superate.app.data.local.entity.SpecialtyEntity
import com.superate.app.data.local.entity.SpecialtyRequestEntity
import com.superate.app.data.local.entity.SpecialtyAccreditationEntity
import net.sqlcipher.database.SupportFactory

@Database(
    entities = [
        SpecialtyEntity::class,
        PendingOperationEntity::class,
        CachedMessageEntity::class,
        AccountEntity::class,
        DeviceSessionEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class SuperateDatabase : RoomDatabase() {
    abstract fun specialtyDao(): SpecialtyDao
    abstract fun outboxDao(): OutboxDao
    abstract fun cachedMessageDao(): CachedMessageDao
    abstract fun specialtyRequestDao(): SpecialtyRequestDao
    abstract fun specialtyAccreditationDao(): SpecialtyAccreditationDao

    companion object {
        private const val DATABASE_NAME = "superate_local.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS accounts (userId TEXT NOT NULL PRIMARY KEY, username TEXT NOT NULL, email TEXT NOT NULL, displayName TEXT NOT NULL, role TEXT NOT NULL, accountStatus TEXT NOT NULL, profilePhotoLocalPath TEXT, profilePhotoRemoteKey TEXT, updatedAtEpochMillis INTEGER NOT NULL)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_accounts_username ON accounts(username)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_accounts_email ON accounts(email)")
                database.execSQL("CREATE TABLE IF NOT EXISTS device_sessions (sessionId TEXT NOT NULL PRIMARY KEY, userId TEXT NOT NULL, deviceId TEXT NOT NULL, role TEXT NOT NULL, createdAtEpochMillis INTEGER NOT NULL, lastSeenAtEpochMillis INTEGER NOT NULL, revokedAtEpochMillis INTEGER, leaseIssuedAtEpochMillis INTEGER NOT NULL, leaseExpiresAtEpochMillis INTEGER NOT NULL, authorizationVersion INTEGER NOT NULL, signedLeasePayload TEXT, leaseSignature TEXT)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_device_sessions_userId_revokedAtEpochMillis ON device_sessions(userId, revokedAtEpochMillis)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_device_sessions_deviceId ON device_sessions(deviceId)")
            }
        }


        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS specialty_requests_cache (requestId INTEGER NOT NULL PRIMARY KEY, userId TEXT NOT NULL, specialtyId INTEGER NOT NULL, status TEXT NOT NULL, submittedAtEpochMillis INTEGER NOT NULL, reviewedAtEpochMillis INTEGER, reviewedBy TEXT, reviewNote TEXT)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_specialty_requests_cache_userId_submittedAtEpochMillis ON specialty_requests_cache(userId, submittedAtEpochMillis)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_specialty_requests_cache_userId_status ON specialty_requests_cache(userId, status)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_specialty_requests_cache_specialtyId ON specialty_requests_cache(specialtyId)")
                database.execSQL("CREATE TABLE IF NOT EXISTS specialty_accreditations_cache (accreditationId TEXT NOT NULL PRIMARY KEY, userId TEXT NOT NULL, specialtyId INTEGER NOT NULL, sourceRequestId INTEGER, accreditedAtEpochMillis INTEGER NOT NULL, origin TEXT NOT NULL, approvedBy TEXT, revokedAtEpochMillis INTEGER, revokedBy TEXT, revocationReason TEXT)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_specialty_accreditations_cache_userId_revokedAtEpochMillis ON specialty_accreditations_cache(userId, revokedAtEpochMillis)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_specialty_accreditations_cache_specialtyId ON specialty_accreditations_cache(specialtyId)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_specialty_accreditations_cache_sourceRequestId ON specialty_accreditations_cache(sourceRequestId)")
            }
        }

        @Volatile
        private var instance: SuperateDatabase? = null

        fun getInstance(context: Context): SuperateDatabase =
            instance ?: synchronized(this) {
                instance ?: buildDatabase(context.applicationContext).also { instance = it }
            }

        private fun buildDatabase(context: Context): SuperateDatabase {
            val passphrase = DatabaseKeyProvider(context).getOrCreatePassphrase()
            val factory = SupportFactory(passphrase)
            return Room.databaseBuilder(
                context,
                SuperateDatabase::class.java,
                DATABASE_NAME
            )
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
        }
    }
}
