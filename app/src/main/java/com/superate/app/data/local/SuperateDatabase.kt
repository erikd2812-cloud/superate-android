package com.superate.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.superate.app.core.security.DatabaseKeyProvider
import com.superate.app.data.local.dao.AccountDao
import com.superate.app.data.local.dao.CachedMessageDao
import com.superate.app.data.local.dao.ChatMessageCacheDao
import com.superate.app.data.local.dao.CatalogLevelDao
import com.superate.app.data.local.dao.DeviceSessionDao
import com.superate.app.data.local.dao.OutboxDao
import com.superate.app.data.local.dao.SpecialtyDao
import com.superate.app.data.local.dao.SpecialtyAccreditationDao
import com.superate.app.data.local.entity.AccountEntity
import com.superate.app.data.local.entity.CachedMessageEntity
import com.superate.app.data.local.entity.ChatMessageCacheEntity
import com.superate.app.data.local.entity.CatalogLevelEntity
import com.superate.app.data.local.entity.DeviceSessionEntity
import com.superate.app.data.local.entity.PendingOperationEntity
import com.superate.app.data.local.entity.SpecialtyEntity
import com.superate.app.data.local.entity.SpecialtyAccreditationEntity
import net.sqlcipher.database.SupportFactory

@Database(
    entities = [
        SpecialtyEntity::class,
        CatalogLevelEntity::class,
        PendingOperationEntity::class,
        CachedMessageEntity::class,
        AccountEntity::class,
        DeviceSessionEntity::class,
        SpecialtyAccreditationEntity::class,
        ChatMessageCacheEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class SuperateDatabase : RoomDatabase() {
    abstract fun specialtyDao(): SpecialtyDao
    abstract fun specialtyAccreditationDao(): SpecialtyAccreditationDao
    abstract fun catalogLevelDao(): CatalogLevelDao
    abstract fun outboxDao(): OutboxDao
    abstract fun cachedMessageDao(): CachedMessageDao
    abstract fun chatMessageCacheDao(): ChatMessageCacheDao
    abstract fun accountDao(): AccountDao
    abstract fun deviceSessionDao(): DeviceSessionDao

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
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS catalog_levels (" +
                        "code TEXT NOT NULL PRIMARY KEY, " +
                        "sortOrder INTEGER NOT NULL, " +
                        "catalogVersion INTEGER NOT NULL)"
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_catalog_levels_sortOrder " +
                        "ON catalog_levels(sortOrder)"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS specialty_accreditations (" +
                        "accreditationId TEXT NOT NULL PRIMARY KEY, " +
                        "userId TEXT NOT NULL, " +
                        "specialtyCode TEXT NOT NULL, " +
                        "accreditedAtEpochMillis INTEGER NOT NULL, " +
                        "origin TEXT NOT NULL, " +
                        "approvedByUserId TEXT)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_specialty_accreditations_userId " +
                        "ON specialty_accreditations(userId)"
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_specialty_accreditations_userId_specialtyCode " +
                        "ON specialty_accreditations(userId, specialtyCode)"
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS cached_chat_messages (" +
                        "ownerUserId TEXT NOT NULL, messageId INTEGER NOT NULL, authorUserId TEXT NOT NULL, " +
                        "authorUsername TEXT NOT NULL, authorIsAdmin INTEGER NOT NULL, body TEXT, replyToId INTEGER, " +
                        "isAnnouncement INTEGER NOT NULL, pinnedAt TEXT, createdAt TEXT NOT NULL, " +
                        "createdAtEpochMillis INTEGER NOT NULL, editedAt TEXT, deletedAt TEXT, deletedBy TEXT, " +
                        "reactionsJson TEXT NOT NULL, badgesJson TEXT NOT NULL, PRIMARY KEY(ownerUserId, messageId))"
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_cached_chat_messages_ownerUserId_messageId ON cached_chat_messages(ownerUserId, messageId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_cached_chat_messages_ownerUserId_createdAtEpochMillis ON cached_chat_messages(ownerUserId, createdAtEpochMillis)")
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
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
        }
    }
}
