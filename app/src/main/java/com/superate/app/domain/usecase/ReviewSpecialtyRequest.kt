package com.superate.app.domain.usecase

import com.superate.app.domain.model.AdministrativeActor
import com.superate.app.domain.model.ActorRole
import com.superate.app.domain.model.Specialty
import com.superate.app.domain.model.SpecialtyAccreditation
import com.superate.app.domain.model.SpecialtyRequest
import com.superate.app.domain.model.SpecialtyRequestStatus

enum class ReviewDecision { APPROVE, REJECT }

sealed interface ReviewRequestResult {
    data object Unauthorized : ReviewRequestResult
    data object OfflineNotAllowed : ReviewRequestResult
    data object RequestNotFound : ReviewRequestResult
    data object RequestAlreadyReviewed : ReviewRequestResult
    data object RejectionReasonRequired : ReviewRequestResult
    data class BlockedByPrerequisites(val missingCodes: List<String>) : ReviewRequestResult
    data class AlreadyAccredited(val specialtyCode: String) : ReviewRequestResult
    data class InvalidInput(val reason: String) : ReviewRequestResult
    data class Reviewed(
        val request: SpecialtyRequest,
        val accreditation: SpecialtyAccreditation?
    ) : ReviewRequestResult
}

/**
 * Approval/rejection is an online-only administrative operation. A production repository must
 * re-check role, pending state, prerequisites and duplicate accreditation transactionally on server.
 */
class ReviewSpecialtyRequest(
    private val prerequisiteCheck: CheckSpecialtyPrerequisites = CheckSpecialtyPrerequisites()
) {
    operator fun invoke(
        actor: AdministrativeActor,
        isOnline: Boolean,
        request: SpecialtyRequest?,
        decision: ReviewDecision,
        rejectionReason: String?,
        specialty: Specialty?,
        accreditedCodes: Set<String>,
        nowEpochMillis: Long,
        newAccreditationId: () -> String
    ): ReviewRequestResult {
        if (actor.userId.isBlank() || actor.role != ActorRole.ADMIN) return ReviewRequestResult.Unauthorized
        if (!isOnline) return ReviewRequestResult.OfflineNotAllowed
        if (request == null) return ReviewRequestResult.RequestNotFound
        if (request.status != SpecialtyRequestStatus.PENDING) return ReviewRequestResult.RequestAlreadyReviewed
        if (nowEpochMillis <= 0L) return ReviewRequestResult.InvalidInput("La fecha de revisión no es válida.")

        if (decision == ReviewDecision.REJECT) {
            val reason = rejectionReason?.trim().orEmpty()
            if (reason.isBlank()) return ReviewRequestResult.RejectionReasonRequired
            return ReviewRequestResult.Reviewed(
                request.copy(
                    status = SpecialtyRequestStatus.REJECTED,
                    reviewedAtEpochMillis = nowEpochMillis,
                    reviewedByUserId = actor.userId,
                    rejectionReason = reason
                ),
                null
            )
        }

        val currentSpecialty = specialty ?: return ReviewRequestResult.InvalidInput("La especialidad no existe en el catálogo vigente.")
        if (currentSpecialty.code != request.specialtyCode) {
            return ReviewRequestResult.InvalidInput("La especialidad no coincide con la solicitud.")
        }
        if (request.specialtyCode in accreditedCodes) {
            return ReviewRequestResult.AlreadyAccredited(request.specialtyCode)
        }
        when (val check = prerequisiteCheck(currentSpecialty, accreditedCodes)) {
            PrerequisiteCheck.Allowed -> Unit
            is PrerequisiteCheck.Blocked -> return ReviewRequestResult.BlockedByPrerequisites(check.missingCodes)
        }

        val accreditationId = newAccreditationId()
        if (accreditationId.isBlank()) return ReviewRequestResult.InvalidInput("No se pudo generar el identificador de acreditación.")
        val reviewed = request.copy(
            status = SpecialtyRequestStatus.APPROVED,
            reviewedAtEpochMillis = nowEpochMillis,
            reviewedByUserId = actor.userId,
            rejectionReason = null
        )
        val accreditation = SpecialtyAccreditation(
            accreditationId = accreditationId,
            userId = request.userId,
            specialtyCode = request.specialtyCode,
            accreditedAtEpochMillis = nowEpochMillis,
            origin = com.superate.app.domain.model.AccreditationOrigin.APPROVED_REQUEST,
            approvedByUserId = actor.userId
        )
        return ReviewRequestResult.Reviewed(reviewed, accreditation)
    }
}
