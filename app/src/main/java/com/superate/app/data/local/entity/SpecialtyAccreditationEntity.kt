package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "specialty_accreditations",
    indices = [
        Index(value = ["userId"]),
        Index(value = ["userId", "specialtyCode"], unique = true)
    ]
)
data class SpecialtyAccreditationEntity(
    @PrimaryKey val accreditationId: String,
    val userId: String,
    val specialtyCode: String,
    val accreditedAtEpochMillis: Long,
    val origin: String,
    val approvedByUserId: String?
)
