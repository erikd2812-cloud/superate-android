package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "cached_chat_messages",
    primaryKeys = ["ownerUserId", "messageId"],
    indices = [
        Index(value = ["ownerUserId", "messageId"]),
        Index(value = ["ownerUserId", "createdAtEpochMillis"])
    ]
)
data class ChatMessageCacheEntity(
    val ownerUserId: String,
    val messageId: Long,
    val authorUserId: String,
    val authorUsername: String,
    val authorIsAdmin: Boolean,
    val body: String?,
    val replyToId: Long?,
    val isAnnouncement: Boolean,
    val pinnedAt: String?,
    val createdAt: String,
    val createdAtEpochMillis: Long,
    val editedAt: String?,
    val deletedAt: String?,
    val deletedBy: String?,
    val reactionsJson: String,
    val badgesJson: String
)
