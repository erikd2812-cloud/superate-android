package com.superate.app.domain.usecase

import com.superate.app.domain.model.AdministrativeActor
import com.superate.app.domain.model.ActorRole
import com.superate.app.domain.model.Specialty
import com.superate.app.domain.model.SpecialtyRequest
import com.superate.app.domain.model.SpecialtyRequestStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewSpecialtyRequestTest {
    private val useCase = ReviewSpecialtyRequest()
    private val admin = AdministrativeActor("admin-1", ActorRole.ADMIN)
    private val pending = SpecialtyRequest("r1", "user-1", "A", 10L)
    private val a = Specialty("a", "A", "A", "General", "I", emptyList(), null)

    private fun review(
        decision: ReviewDecision,
        online: Boolean = true,
        actor: AdministrativeActor = admin,
        request: SpecialtyRequest? = pending,
        reason: String? = null,
        specialty: Specialty? = a,
        accredited: Set<String> = emptySet()
    ) = useCase(actor, online, request, decision, reason, specialty, accredited, 200L) { "accr-1" }

    @Test fun rejectsNonAdminAndOfflineActions() {
        assertEquals(ReviewRequestResult.Unauthorized, review(ReviewDecision.APPROVE, actor = AdministrativeActor("u", ActorRole.USER)))
        assertEquals(ReviewRequestResult.OfflineNotAllowed, review(ReviewDecision.APPROVE, online = false))
    }

    @Test fun rejectionRequiresReasonAndPreservesIt() {
        assertEquals(ReviewRequestResult.RejectionReasonRequired, review(ReviewDecision.REJECT))
        val result = review(ReviewDecision.REJECT, reason = "  Falta evidencia  ")
        assertTrue(result is ReviewRequestResult.Reviewed)
        val request = (result as ReviewRequestResult.Reviewed).request
        assertEquals(SpecialtyRequestStatus.REJECTED, request.status)
        assertEquals("Falta evidencia", request.rejectionReason)
        assertEquals(null, result.accreditation)
    }

    @Test fun approvalCreatesAccreditationAndMarksRequestApproved() {
        val result = review(ReviewDecision.APPROVE)
        assertTrue(result is ReviewRequestResult.Reviewed)
        val reviewed = result as ReviewRequestResult.Reviewed
        assertEquals(SpecialtyRequestStatus.APPROVED, reviewed.request.status)
        assertEquals("admin-1", reviewed.request.reviewedByUserId)
        assertEquals("A", reviewed.accreditation?.specialtyCode)
    }

    @Test fun approvalRechecksPrerequisitesAndDuplicateAccreditation() {
        val advanced = a.copy(code = "ADV", prerequisiteCodes = listOf("BASIC"))
        assertEquals(
            ReviewRequestResult.BlockedByPrerequisites(listOf("BASIC")),
            review(ReviewDecision.APPROVE, request = pending.copy(specialtyCode = "ADV"), specialty = advanced)
        )
        assertEquals(
            ReviewRequestResult.AlreadyAccredited("A"),
            review(ReviewDecision.APPROVE, accredited = setOf("A"))
        )
    }

    @Test fun cannotReviewTwice() {
        val reviewed = pending.copy(status = SpecialtyRequestStatus.REJECTED)
        assertEquals(
            ReviewRequestResult.RequestAlreadyReviewed,
            review(ReviewDecision.APPROVE, request = reviewed)
        )
    }
}
