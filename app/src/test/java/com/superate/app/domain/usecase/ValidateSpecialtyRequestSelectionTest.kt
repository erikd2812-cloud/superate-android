package com.superate.app.domain.usecase

import com.superate.app.domain.model.Specialty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidateSpecialtyRequestSelectionTest {
    private val validator = ValidateSpecialtyRequestSelection()

    private fun specialty(code: String, prerequisites: List<String> = emptyList()) = Specialty(
        id = code,
        code = code,
        name = "Especialidad $code",
        category = "General",
        level = "I",
        prerequisiteCodes = prerequisites,
        badgeAssetName = code
    )

    @Test
    fun rejectsEmptySelection() {
        assertEquals(
            SpecialtySelectionResult.EmptySelection,
            validator(emptyList(), emptySet())
        )
    }

    @Test
    fun rejectsMoreThanTwentySpecialties() {
        val selected = (1..21).map { specialty("SP-$it") }

        assertEquals(
            SpecialtySelectionResult.SelectionLimitExceeded,
            validator(selected, emptySet())
        )
    }

    @Test
    fun validatesPrerequisitesForEverySelectedSpecialty() {
        val selected = listOf(
            specialty("BASIC"),
            specialty("ADVANCED", listOf("BASIC", "OTHER"))
        )

        val result = validator(selected, emptySet())

        assertTrue(result is SpecialtySelectionResult.BlockedByPrerequisites)
        assertEquals(
            listOf("BASIC", "OTHER"),
            (result as SpecialtySelectionResult.BlockedByPrerequisites).blockedCodes["ADVANCED"]
        )
    }

    @Test
    fun acceptsTwentyDistinctEligibleSpecialties() {
        val selected = (1..20).map { specialty("SP-$it") }

        val result = validator(selected, emptySet())

        assertTrue(result is SpecialtySelectionResult.Valid)
    }
}
