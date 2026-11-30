package com.superate.app.domain.usecase

import com.superate.app.domain.model.AccreditationOrigin
import com.superate.app.domain.model.AdministrativeActor
import com.superate.app.domain.model.ActorRole
import com.superate.app.domain.model.Specialty
import com.superate.app.domain.model.SpecialtyAccreditation

sealed interface DirectAccreditationResult {
    data object Unauthorized : DirectAccreditationResult
    data object OfflineNotAllowed : DirectAccreditationResult
    data object AlreadyAccredited : DirectAccreditationResult
    data class BlockedByPrerequisites(val missingCodes: List<String>) : DirectAccreditationResult
    data class InvalidInput(val reason: String) : DirectAccreditationResult
    data class Created(val accreditation: SpecialtyAccreditation) : DirectAccreditationResult
}

/** Direct administrative accreditation is online-only and always enforces prerequisites. */
class DirectlyAccreditSpecialty(
    private val prerequisiteCheck: CheckSpecialtyPrerequisites = CheckSpecialtyPrerequisites()
) {
    operator fun invoke(
        actor: AdministrativeActor,
        isOnline: Boolean,
        targetUserId: String,
        specialty: Specialty,
        accreditedCodes: Set<String>,
        nowEpochMillis: Long,
        newAccreditationId: () -> String
    ): DirectAccreditationResult {
        if (actor.userId.isBlank() || actor.role != ActorRole.ADMIN) return DirectAccreditationResult.Unauthorized
        if (!isOnline) return DirectAccreditationResult.OfflineNotAllowed
        if (targetUserId.isBlank() || nowEpochMillis <= 0L) {
            return DirectAccreditationResult.InvalidInput("El usuario o la fecha no son válidos.")
        }
        if (specialty.code in accreditedCodes) return DirectAccreditationResult.AlreadyAccredited
        when (val check = prerequisiteCheck(specialty, accreditedCodes)) {
            PrerequisiteCheck.Allowed -> Unit
            is PrerequisiteCheck.Blocked -> return DirectAccreditationResult.BlockedByPrerequisites(check.missingCodes)
        }
        val id = newAccreditationId()
        if (id.isBlank()) return DirectAccreditationResult.InvalidInput("No se pudo generar el identificador de acreditación.")
        return DirectAccreditationResult.Created(
            SpecialtyAccreditation(
                accreditationId = id,
                userId = targetUserId,
                specialtyCode = specialty.code,
                accreditedAtEpochMillis = nowEpochMillis,
                origin = AccreditationOrigin.ADMIN_DIRECT,
                approvedByUserId = actor.userId
            )
        )
    }
}
