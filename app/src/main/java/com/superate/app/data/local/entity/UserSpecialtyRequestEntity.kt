package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "user_specialty_requests",
    indices = [
        Index(value = ["userId", "specialtyId"]),
        Index(value = ["userId", "status"])
    ]
)
data class UserSpecialtyRequestEntity(
    @PrimaryKey val id: Long,
    val userId: String,
    val specialtyId: Long,
    val status: String,
    val submittedAt: String,
    val reviewedAt: String?,
    val reviewedBy: String?,
    val reviewNote: String?
)
