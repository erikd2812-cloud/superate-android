package com.superate.app.domain.usecase

import com.superate.app.domain.model.Specialty
import com.superate.app.domain.model.SpecialtyRequest
import com.superate.app.domain.model.SpecialtyRequestStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CreateSpecialtyRequestsTest {
    private val useCase = CreateSpecialtyRequests()
    private fun specialty(code: String, prerequisites: List<String> = emptyList()) = Specialty(
        id = code, code = code, name = code, category = "General", level = "I",
        prerequisiteCodes = prerequisites, badgeAssetName = null
    )

    private fun create(
        selected: List<Specialty>,
        accredited: Set<String> = emptySet(),
        existing: List<SpecialtyRequest> = emptyList()
    ) = useCase("user-1", selected, accredited, existing, 100L) { "request-$it" }

    @Test fun createsOnePendingRequestPerSpecialty() {
        val result = create(listOf(specialty("A"), specialty("B")))
        assertTrue(result is CreateRequestsResult.Created)
        val requests = (result as CreateRequestsResult.Created).requests
        assertEquals(listOf("A", "B"), requests.map { it.specialtyCode })
        assertTrue(requests.all { it.status == SpecialtyRequestStatus.PENDING && it.userId == "user-1" })
    }

    @Test fun rejectsEmptyAndMoreThanTwenty() {
        assertEquals(CreateRequestsResult.EmptySelection, create(emptyList()))
        assertEquals(
            CreateRequestsResult.SelectionLimitExceeded,
            create((1..21).map { specialty("S$it") })
        )
    }

    @Test fun rejectsDuplicatesAndAlreadyAccredited() {
        assertEquals(
            CreateRequestsResult.DuplicateSelection,
            create(listOf(specialty("A"), specialty("A")))
        )
        assertEquals(
            CreateRequestsResult.AlreadyAccredited(listOf("A")),
            create(listOf(specialty("A")), setOf("A"))
        )
    }

    @Test fun rejectsMissingPrerequisitesAndExistingPendingRequests() {
        assertTrue(
            create(listOf(specialty("ADV", listOf("BASIC")))) is CreateRequestsResult.BlockedByPrerequisites
        )
        val pending = SpecialtyRequest("r1", "user-1", "A", 1L)
        assertEquals(
            CreateRequestsResult.AlreadyPending(listOf("A")),
            create(listOf(specialty("A")), existing = listOf(pending))
        )
    }

    @Test fun rejectedRequestCanBeSubmittedAgain() {
        val rejected = SpecialtyRequest(
            "r1", "user-1", "A", 1L, status = SpecialtyRequestStatus.REJECTED,
            reviewedAtEpochMillis = 2L, reviewedByUserId = "admin", rejectionReason = "Revisar evidencia"
        )
        assertTrue(create(listOf(specialty("A")), existing = listOf(rejected)) is CreateRequestsResult.Created)
    }

    @Test fun enforcesUniqueGeneratedRequestIds() {
        val result = useCase("user-1", listOf(specialty("A"), specialty("B")), emptySet(), emptyList(), 100L) { "same-id" }
        assertTrue(result is CreateRequestsResult.InvalidRequest)
    }
}
