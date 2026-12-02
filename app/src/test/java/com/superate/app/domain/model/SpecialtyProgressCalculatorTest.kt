package com.superate.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SpecialtyProgressCalculatorTest {
    @Test
    fun activeUniqueAccreditationsOnlyCountTowardProgress() {
        val result = SpecialtyProgressCalculator.calculate(
            totalCatalogSpecialties = 100,
            requests = listOf(
                SpecialtyRequestProgress("10", "pending"),
                SpecialtyRequestProgress("11", "rejected")
            ),
            accreditations = listOf(
                SpecialtyAccreditationProgress("1", false),
                SpecialtyAccreditationProgress("1", false),
                SpecialtyAccreditationProgress("2", true)
            )
        )
        assertEquals(1, result.accreditedSpecialties)
        assertEquals(1, result.pendingRequests)
        assertEquals(1, result.rejectedRequests)
        assertEquals(1, result.revokedAccreditations)
        assertEquals(1, result.completionPercent)
    }

    @Test
    fun emptyCatalogHasZeroCompletionPercentage() {
        val result = SpecialtyProgressCalculator.calculate(0, emptyList(), emptyList())
        assertEquals(0, result.completionPercent)
    }
}
