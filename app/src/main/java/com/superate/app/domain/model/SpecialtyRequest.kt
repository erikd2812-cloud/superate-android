package com.superate.app.domain.model

enum class SpecialtyRequestStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CANCELLED
}

data class SpecialtyRequest(
    val requestId: String,
    val userId: String,
    val specialtyCode: String,
    val requestedAtEpochMillis: Long,
    val status: SpecialtyRequestStatus = SpecialtyRequestStatus.PENDING,
    val reviewedAtEpochMillis: Long? = null,
    val reviewedByUserId: String? = null,
    val rejectionReason: String? = null,
    val revokedAtEpochMillis: Long? = null,
    val revocationReason: String? = null
)

enum class AccreditationOrigin {
    APPROVED_REQUEST,
    ADMIN_DIRECT
}

data class SpecialtyAccreditation(
    val accreditationId: String,
    val userId: String,
    val specialtyCode: String,
    val accreditedAtEpochMillis: Long,
    val origin: AccreditationOrigin,
    val approvedByUserId: String?
)
