package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "specialty_requests_cache",
    indices = [
        Index(value = ["userId", "submittedAtEpochMillis"]),
        Index(value = ["userId", "status"]),
        Index(value = ["specialtyId"])
    ]
)
data class SpecialtyRequestEntity(
    @PrimaryKey val requestId: Long,
    val userId: String,
    val specialtyId: Long,
    val status: String,
    val submittedAtEpochMillis: Long,
    val reviewedAtEpochMillis: Long?,
    val reviewedBy: String?,
    val reviewNote: String?
)
