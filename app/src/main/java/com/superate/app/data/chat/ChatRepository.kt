package com.superate.app.data.chat

import com.superate.app.data.local.dao.ChatMessageCacheDao
import com.superate.app.domain.chat.ChatMessage
import com.superate.app.domain.chat.ChatMessagePage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ChatRepository(
    private val ownerUserId: String,
    private val remote: ChatRemoteDataSource,
    private val cache: ChatMessageCacheDao
) {
    fun observeLatest(limit: Int = 100): Flow<List<ChatMessage>> =
        cache.observeLatest(ownerUserId, limit).map { rows -> rows.map(ChatRemoteDataSource::fromCache).reversed() }

    suspend fun refreshLatest(limit: Int = 40): ChatMessagePage {
        val page = remote.loadMessages(limit = limit)
        cache.upsertAll(page.messages.map { ChatRemoteDataSource.toCache(ownerUserId, it) })
        return page
    }

    suspend fun loadOlder(beforeId: Long, limit: Int = 40): ChatMessagePage {
        val page = remote.loadMessages(beforeId, limit)
        cache.upsertAll(page.messages.map { ChatRemoteDataSource.toCache(ownerUserId, it) })
        return page
    }

    suspend fun send(body: String, replyToId: Long? = null, clientRequestId: String, isAnnouncement: Boolean = false): Long {
        val id = remote.sendMessage(body, replyToId, clientRequestId, isAnnouncement)
        refreshLatest()
        return id
    }

    suspend fun edit(messageId: Long, body: String): Boolean {
        val updated = remote.editMessage(messageId, body)
        if (updated) refreshLatest()
        return updated
    }

    suspend fun delete(messageId: Long): Boolean {
        val deleted = remote.deleteMessage(messageId)
        if (deleted) refreshLatest()
        return deleted
    }

    suspend fun react(messageId: Long, emoji: String): Boolean {
        val added = remote.toggleReaction(messageId, emoji)
        refreshLatest()
        return added
    }

    suspend fun markRead() = remote.markRead()

    suspend fun unreadCount(): Long = remote.unreadCount()
}
