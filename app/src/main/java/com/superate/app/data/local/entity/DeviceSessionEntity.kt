package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Stores session metadata and a server-signed offline lease, never a password or shared secret. */
@Entity(tableName = "device_sessions", indices = [Index(value = ["userId", "revokedAtEpochMillis"]), Index(value = ["deviceId"])])
data class DeviceSessionEntity(
    @PrimaryKey val sessionId: String,
    val userId: String,
    val deviceId: String,
    val role: String,
    val createdAtEpochMillis: Long,
    val lastSeenAtEpochMillis: Long,
    val revokedAtEpochMillis: Long?,
    val leaseIssuedAtEpochMillis: Long,
    val leaseExpiresAtEpochMillis: Long,
    val authorizationVersion: Long,
    val signedLeasePayload: String?,
    val leaseSignature: String?
)
