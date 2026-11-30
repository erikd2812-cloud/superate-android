package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "pending_operations",
    indices = [
        Index(value = ["status", "createdAtEpochMillis"]),
        Index(value = ["userId", "deviceId"])
    ]
)
data class PendingOperationEntity(
    @PrimaryKey val operationId: String,
    val userId: String,
    val deviceId: String,
    val operationType: String,
    val payloadJson: String,
    val createdAtEpochMillis: Long,
    val status: String,
    val attemptCount: Int,
    val lastErrorCode: String?
)
