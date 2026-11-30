package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Local account metadata only. Passwords and reusable authentication secrets are never stored here. */
@Entity(tableName = "accounts", indices = [Index(value = ["username"], unique = true), Index(value = ["email"], unique = true)])
data class AccountEntity(
    @PrimaryKey val userId: String,
    val username: String,
    val email: String,
    val displayName: String,
    val role: String,
    val accountStatus: String,
    val profilePhotoLocalPath: String?,
    val profilePhotoRemoteKey: String?,
    val updatedAtEpochMillis: Long
)
