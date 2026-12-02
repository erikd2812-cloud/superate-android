package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "specialty_accreditations_cache",
    indices = [
        Index(value = ["userId", "revokedAtEpochMillis"]),
        Index(value = ["specialtyId"]),
        Index(value = ["sourceRequestId"], unique = true)
    ]
)
data class SpecialtyAccreditationEntity(
    @PrimaryKey val accreditationId: String,
    val userId: String,
    val specialtyId: Long,
    val sourceRequestId: Long?,
    val accreditedAtEpochMillis: Long,
    val origin: String,
    val approvedBy: String?,
    val revokedAtEpochMillis: Long?,
    val revokedBy: String?,
    val revocationReason: String?
)
