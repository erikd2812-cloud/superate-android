package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "cached_messages",
    indices = [Index(value = ["createdAtEpochMillis"])]
)
data class CachedMessageEntity(
    @PrimaryKey val messageId: String,
    val senderUserId: String,
    val body: String,
    val createdAtEpochMillis: Long,
    val deliveryState: String
)
