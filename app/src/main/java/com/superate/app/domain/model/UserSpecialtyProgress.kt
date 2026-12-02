package com.superate.app.domain.model

data class UserSpecialtyRequest(
    val id: Long,
    val specialtyId: Long,
    val status: String,
    val submittedAt: String,
    val reviewedAt: String?,
    val reviewedBy: String?,
    val reviewNote: String?
)

data class UserSpecialtyAccreditation(
    val id: String,
    val specialtyId: Long,
    val accreditedAt: String,
    val origin: String,
    val approvedBy: String?,
    val sourceRequestId: Long?,
    val revokedAt: String?,
    val revokedBy: String?,
    val revocationReason: String?
)

data class UserSpecialtyProgress(
    val requests: List<UserSpecialtyRequest>,
    val accreditations: List<UserSpecialtyAccreditation>
)
