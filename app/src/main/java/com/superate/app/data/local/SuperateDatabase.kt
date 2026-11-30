package com.superate.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.superate.app.core.security.DatabaseKeyProvider
import com.superate.app.data.local.dao.CachedMessageDao
import com.superate.app.data.local.dao.OutboxDao
import com.superate.app.data.local.dao.SpecialtyDao
import com.superate.app.data.local.entity.CachedMessageEntity
import com.superate.app.data.local.entity.PendingOperationEntity
import com.superate.app.data.local.entity.SpecialtyEntity
import net.sqlcipher.database.SupportFactory

@Database(
    entities = [
        SpecialtyEntity::class,
        PendingOperationEntity::class,
        CachedMessageEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class SuperateDatabase : RoomDatabase() {
    abstract fun specialtyDao(): SpecialtyDao
    abstract fun outboxDao(): OutboxDao
    abstract fun cachedMessageDao(): CachedMessageDao

    companion object {
        private const val DATABASE_NAME = "superate_local.db"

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
                .build()
        }
    }
}
