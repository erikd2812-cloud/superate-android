package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "catalog_levels",
    indices = [Index(value = ["sortOrder"], unique = true)]
)
data class CatalogLevelEntity(
    @PrimaryKey val code: String,
    val sortOrder: Int,
    val catalogVersion: Long
)
