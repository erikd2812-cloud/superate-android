package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "user_specialty_accreditations",
    indices = [
        Index(value = ["userId", "specialtyId"]),
        Index(value = ["userId", "accreditedAt"])
    ]
)
data class UserSpecialtyAccreditationEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val specialtyId: Long,
    val accreditedAt: String,
    val origin: String,
    val approvedBy: String?,
    val sourceRequestId: Long?,
    val revokedAt: String?,
    val revokedBy: String?,
    val revocationReason: String?
)
