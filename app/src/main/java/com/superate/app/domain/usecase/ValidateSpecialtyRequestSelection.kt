package com.superate.app.domain.usecase

import com.superate.app.domain.model.Specialty

sealed interface SpecialtySelectionResult {
    data object EmptySelection : SpecialtySelectionResult
    data object SelectionLimitExceeded : SpecialtySelectionResult
    data object DuplicateSpecialties : SpecialtySelectionResult
    data class BlockedByPrerequisites(
        val blockedCodes: Map<String, List<String>>
    ) : SpecialtySelectionResult
    data class Valid(val specialties: List<Specialty>) : SpecialtySelectionResult
}

class ValidateSpecialtyRequestSelection(
    private val prerequisiteCheck: CheckSpecialtyPrerequisites = CheckSpecialtyPrerequisites()
) {
    operator fun invoke(
        selected: List<Specialty>,
        accreditedSpecialtyCodes: Set<String>
    ): SpecialtySelectionResult {
        if (selected.isEmpty()) return SpecialtySelectionResult.EmptySelection
        if (selected.size > MAX_SELECTION) return SpecialtySelectionResult.SelectionLimitExceeded
        if (selected.map { it.code }.distinct().size != selected.size) {
            return SpecialtySelectionResult.DuplicateSpecialties
        }

        val blocked = selected.mapNotNull { specialty ->
            val result = prerequisiteCheck(specialty, accreditedSpecialtyCodes)
            (result as? PrerequisiteCheck.Blocked)?.let { specialty.code to it.missingCodes }
        }.toMap()

        return if (blocked.isEmpty()) {
            SpecialtySelectionResult.Valid(selected)
        } else {
            SpecialtySelectionResult.BlockedByPrerequisites(blocked)
        }
    }

    private companion object {
        const val MAX_SELECTION = 20
    }
}
