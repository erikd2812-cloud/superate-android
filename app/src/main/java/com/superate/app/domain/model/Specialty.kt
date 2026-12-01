package com.superate.app.domain.model

data class Specialty(
    val id: String,
    val code: String,
    val name: String,
    val category: String,
    val level: String?,
    val prerequisiteCodes: List<String>,
    val badgeAssetName: String?,
    val catalogVersion: Long = 0L
)
