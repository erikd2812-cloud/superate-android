package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.ChatMessageCacheEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatMessageCacheDao {
    @Query("SELECT * FROM cached_chat_messages WHERE ownerUserId = :ownerUserId ORDER BY messageId DESC LIMIT :limit")
    fun observeLatest(ownerUserId: String, limit: Int = 100): Flow<List<ChatMessageCacheEntity>>

    @Query("SELECT * FROM cached_chat_messages WHERE ownerUserId = :ownerUserId AND messageId < :beforeId ORDER BY messageId DESC LIMIT :limit")
    suspend fun loadOlder(ownerUserId: String, beforeId: Long, limit: Int = 40): List<ChatMessageCacheEntity>

    @Upsert
    suspend fun upsertAll(messages: List<ChatMessageCacheEntity>)

    @Query("DELETE FROM cached_chat_messages WHERE ownerUserId = :ownerUserId")
    suspend fun clearForUser(ownerUserId: String)
}
