package com.superate.app.domain.usecase

import com.superate.app.domain.model.Specialty
import org.junit.Assert.assertEquals
import org.junit.Test

class CheckSpecialtyPrerequisitesTest {
    private val validator = CheckSpecialtyPrerequisites()
    private val advancedSpecialty = Specialty(
        id = "advanced-01",
        code = "ADV-01",
        name = "Especialidad avanzada",
        category = "Naturaleza",
        level = "II",
        prerequisiteCodes = listOf("BASIC-01"),
        badgeAssetName = "ADV-01"
    )

    @Test
    fun blocksRequestWhenPrerequisiteIsNotAccredited() {
        val result = validator(advancedSpecialty, emptySet())

        assertEquals(
            PrerequisiteCheck.Blocked(listOf("BASIC-01")),
            result
        )
    }

    @Test
    fun allowsRequestWhenAllPrerequisitesAreAccredited() {
        val result = validator(advancedSpecialty, setOf("BASIC-01"))

        assertEquals(PrerequisiteCheck.Allowed, result)
    }

    @Test
    fun allowsSpecialtyWithoutPrerequisites() {
        val basic = advancedSpecialty.copy(prerequisiteCodes = emptyList())

        assertEquals(
            PrerequisiteCheck.Allowed,
            validator(basic, emptySet())
        )
    }
}
