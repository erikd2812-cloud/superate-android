package com.superate.app.domain.usecase

import com.superate.app.domain.model.Specialty

sealed interface PrerequisiteCheck {
    data object Allowed : PrerequisiteCheck
    data class Blocked(val missingCodes: List<String>) : PrerequisiteCheck
}

class CheckSpecialtyPrerequisites {
    operator fun invoke(
        specialty: Specialty,
        accreditedSpecialtyCodes: Set<String>
    ): PrerequisiteCheck {
        val missing = specialty.prerequisiteCodes
            .distinct()
            .filterNot(accreditedSpecialtyCodes::contains)

        return if (missing.isEmpty()) {
            PrerequisiteCheck.Allowed
        } else {
            PrerequisiteCheck.Blocked(missing)
        }
    }
}
