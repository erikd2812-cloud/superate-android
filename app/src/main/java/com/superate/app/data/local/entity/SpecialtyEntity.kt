package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "specialties",
    indices = [
        Index(value = ["code"], unique = true),
        Index(value = ["category"]),
        Index(value = ["name"])
    ]
)
data class SpecialtyEntity(
    @PrimaryKey val id: String,
    val code: String,
    val name: String,
    val category: String,
    val level: String?,
    val prerequisiteCodes: String,
    val badgeAssetName: String?,
    val catalogVersion: Long
)
