package com.superate.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "cached_accredited_specialties",
    primaryKeys = ["userId", "specialtyId"],
    indices = [Index(value = ["userId"])]
)
data class AccreditedSpecialtyCacheEntity(
    val userId: String,
    val specialtyId: String
)
