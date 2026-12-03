package com.superate.app.domain.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminPanelNavigationTest {
    private val primaryId = "primary-admin"

    @Test fun ordinaryUserSeesNoAdministrativeEntries() {
        assertTrue(
            AdminPanelNavigation.visibleEntries("member", AdministrativeRole.USER, primaryId).isEmpty()
        )
    }

    @Test fun moderatorOnlySeesAssignedAreas() {
        val ids = AdminPanelNavigation.visibleEntries(
            "moderator",
            AdministrativeRole.MODERATOR,
            primaryId
        ).map { it.id }.toSet()

        assertTrue(ids.contains("registrations"))
        assertTrue(ids.contains("chat"))
        assertTrue(ids.contains("audit"))
        assertFalse(ids.contains("specialties"))
        assertFalse(ids.contains("sessions"))
    }

    @Test fun explicitDenialHidesOtherwiseVisibleEntry() {
        val entries = AdminPanelNavigation.visibleEntries(
            "ops",
            AdministrativeRole.OPERATIONS_ADMIN,
            primaryId,
            listOf(PermissionOverride(PermissionArea.USERS, OverrideMode.DENY))
        )
        assertFalse(entries.any { it.id == "users" })
        assertTrue(entries.any { it.id == "specialties" })
    }

    @Test fun primaryAdminSeesEveryEntryOnlyWithStableIdentity() {
        val entries = AdminPanelNavigation.visibleEntries(
            primaryId,
            AdministrativeRole.PRIMARY_ADMIN,
            primaryId
        )
        assertEquals(AdminPanelNavigation.entries.map { it.id }.toSet(), entries.map { it.id }.toSet())

        assertTrue(
            AdminPanelNavigation.visibleEntries(
                "spoofed",
                AdministrativeRole.PRIMARY_ADMIN,
                primaryId
            ).isEmpty()
        )
    }
}
