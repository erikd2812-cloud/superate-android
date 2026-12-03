package com.superate.app.domain.usecase

import com.superate.app.domain.model.Specialty
import com.superate.app.domain.model.SpecialtyRequest

sealed interface CreateRequestsResult {
    data object EmptySelection : CreateRequestsResult
    data object SelectionLimitExceeded : CreateRequestsResult
    data object DuplicateSelection : CreateRequestsResult
    data class BlockedByPrerequisites(val missingBySpecialty: Map<String, List<String>>) : CreateRequestsResult
    data class AlreadyAccredited(val specialtyCodes: List<String>) : CreateRequestsResult
    data class AlreadyPending(val specialtyCodes: List<String>) : CreateRequestsResult
    data class InvalidRequest(val reason: String) : CreateRequestsResult
    data class Created(val requests: List<SpecialtyRequest>) : CreateRequestsResult
}

/**
 * Creates one independent request per selected specialty. The repository must persist the
 * returned batch atomically and enforce the same duplicate rules inside its transaction.
 */
class CreateSpecialtyRequests(
    private val prerequisiteCheck: CheckSpecialtyPrerequisites = CheckSpecialtyPrerequisites()
) {
    operator fun invoke(
        userId: String,
        selected: List<Specialty>,
        accreditedCodes: Set<String>,
        existingRequests: List<SpecialtyRequest>,
        nowEpochMillis: Long,
        newRequestId: (String) -> String
    ): CreateRequestsResult {
        if (userId.isBlank()) return CreateRequestsResult.InvalidRequest("El usuario no es válido.")
        if (nowEpochMillis <= 0L) return CreateRequestsResult.InvalidRequest("La fecha de solicitud no es válida.")
        if (selected.isEmpty()) return CreateRequestsResult.EmptySelection
        if (selected.size > MAX_SELECTION) return CreateRequestsResult.SelectionLimitExceeded
        if (selected.map { it.code }.distinct().size != selected.size) return CreateRequestsResult.DuplicateSelection

        val accredited = selected.map { it.code }.filter(accreditedCodes::contains)
        if (accredited.isNotEmpty()) return CreateRequestsResult.AlreadyAccredited(accredited)

        val pendingCodes = existingRequests
            .filter { it.userId == userId && it.status == com.superate.app.domain.model.SpecialtyRequestStatus.PENDING }
            .map { it.specialtyCode }
            .toSet()
        val alreadyPending = selected.map { it.code }.filter(pendingCodes::contains)
        if (alreadyPending.isNotEmpty()) return CreateRequestsResult.AlreadyPending(alreadyPending)

        val blocked = selected.mapNotNull { specialty ->
            val result = prerequisiteCheck(specialty, accreditedCodes)
            (result as? PrerequisiteCheck.Blocked)?.let { specialty.code to it.missingCodes }
        }.toMap()
        if (blocked.isNotEmpty()) return CreateRequestsResult.BlockedByPrerequisites(blocked)

        val requests = selected.map { specialty ->
            val id = newRequestId(specialty.code)
            if (id.isBlank()) return CreateRequestsResult.InvalidRequest("No se pudo generar el identificador de una solicitud.")
            SpecialtyRequest(
                requestId = id,
                userId = userId,
                specialtyCode = specialty.code,
                requestedAtEpochMillis = nowEpochMillis
            )
        }
        if (requests.map { it.requestId }.distinct().size != requests.size) {
            return CreateRequestsResult.InvalidRequest("Los identificadores de solicitud deben ser únicos.")
        }
        return CreateRequestsResult.Created(requests)
    }

    private companion object {
        const val MAX_SELECTION = 20
    }
}
