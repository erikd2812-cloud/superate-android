package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.CachedMessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CachedMessageDao {
    @Query("SELECT * FROM cached_messages ORDER BY createdAtEpochMillis")
    fun observeAll(): Flow<List<CachedMessageEntity>>

    @Upsert
    suspend fun upsertAll(messages: List<CachedMessageEntity>)

    @Query("DELETE FROM cached_messages WHERE messageId = :messageId")
    suspend fun delete(messageId: String)
}
