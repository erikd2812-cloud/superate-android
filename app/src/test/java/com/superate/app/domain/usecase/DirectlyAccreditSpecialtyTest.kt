package com.superate.app.domain.usecase

import com.superate.app.domain.model.AdministrativeActor
import com.superate.app.domain.model.ActorRole
import com.superate.app.domain.model.AccreditationOrigin
import com.superate.app.domain.model.Specialty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectlyAccreditSpecialtyTest {
    private val useCase = DirectlyAccreditSpecialty()
    private val admin = AdministrativeActor("admin-1", ActorRole.ADMIN)
    private val specialty = Specialty("a", "A", "A", "General", "I", emptyList(), null)

    @Test fun requiresAdminAndConnection() {
        assertEquals(
            DirectAccreditationResult.Unauthorized,
            useCase(AdministrativeActor("u", ActorRole.USER), true, "user-1", specialty, emptySet(), 100L) { "id" }
        )
        assertEquals(
            DirectAccreditationResult.OfflineNotAllowed,
            useCase(admin, false, "user-1", specialty, emptySet(), 100L) { "id" }
        )
    }

    @Test fun blocksMissingPrerequisiteAndDuplicate() {
        val advanced = specialty.copy(code = "ADV", prerequisiteCodes = listOf("BASIC"))
        assertEquals(
            DirectAccreditationResult.BlockedByPrerequisites(listOf("BASIC")),
            useCase(admin, true, "user-1", advanced, emptySet(), 100L) { "id" }
        )
        assertEquals(
            DirectAccreditationResult.AlreadyAccredited,
            useCase(admin, true, "user-1", specialty, setOf("A"), 100L) { "id" }
        )
    }

    @Test fun createsDirectAccreditationWithAdminAudit() {
        val result = useCase(admin, true, "user-1", specialty, emptySet(), 100L) { "accr-1" }
        assertTrue(result is DirectAccreditationResult.Created)
        val accreditation = (result as DirectAccreditationResult.Created).accreditation
        assertEquals(AccreditationOrigin.ADMIN_DIRECT, accreditation.origin)
        assertEquals("admin-1", accreditation.approvedByUserId)
    }
}
