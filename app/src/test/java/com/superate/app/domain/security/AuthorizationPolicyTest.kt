package com.superate.app.domain.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorizationPolicyTest {
    private val primaryId = "primary-admin-uuid"

    private fun request(
        role: AdministrativeRole,
        area: PermissionArea,
        level: PermissionLevel,
        actor: String = "staff-user"
    ) = AuthorizationRequest(actor, role, area, level)

    @Test fun ordinaryUserHasNoAdministrativePermissions() {
        PermissionArea.entries.forEach { area ->
            assertEquals(
                AuthorizationDecision.Denied(AuthorizationDenial.NO_PERMISSION),
                AuthorizationPolicy.evaluate(
                    request(AdministrativeRole.USER, area, PermissionLevel.VIEW),
                    primaryId
                )
            )
        }
    }

    @Test fun viewerCanReadButCannotModify() {
        assertEquals(
            AuthorizationDecision.Granted,
            AuthorizationPolicy.evaluate(
                request(AdministrativeRole.VIEWER, PermissionArea.USERS, PermissionLevel.VIEW),
                primaryId
            )
        )
        assertEquals(
            AuthorizationDecision.Denied(AuthorizationDenial.NO_PERMISSION),
            AuthorizationPolicy.evaluate(
                request(AdministrativeRole.VIEWER, PermissionArea.USERS, PermissionLevel.MANAGE),
                primaryId
            )
        )
    }

    @Test fun rolesAreSeparatedByResponsibility() {
        assertEquals(
            PermissionLevel.ADMINISTER,
            AuthorizationPolicy.defaultLevel(AdministrativeRole.COMMUNICATIONS, PermissionArea.COMMUNICATIONS)
        )
        assertEquals(
            PermissionLevel.NONE,
            AuthorizationPolicy.defaultLevel(AdministrativeRole.COMMUNICATIONS, PermissionArea.ACCREDITATIONS)
        )
        assertEquals(
            PermissionLevel.ADMINISTER,
            AuthorizationPolicy.defaultLevel(AdministrativeRole.SPECIALTY_MANAGER, PermissionArea.SPECIALTIES)
        )
        assertEquals(
            PermissionLevel.NONE,
            AuthorizationPolicy.defaultLevel(AdministrativeRole.SPECIALTY_MANAGER, PermissionArea.SESSIONS)
        )
        assertEquals(
            PermissionLevel.VIEW,
            AuthorizationPolicy.defaultLevel(AdministrativeRole.OPERATIONS_ADMIN, PermissionArea.AUDIT)
        )
    }

    @Test fun explicitDenyOverridesRolePermission() {
        val req = request(AdministrativeRole.OPERATIONS_ADMIN, PermissionArea.USERS, PermissionLevel.VIEW)
            .copy(overrides = listOf(PermissionOverride(PermissionArea.USERS, OverrideMode.DENY)))
        assertEquals(
            AuthorizationDecision.Denied(AuthorizationDenial.EXPLICITLY_DENIED),
            AuthorizationPolicy.evaluate(req, primaryId)
        )
    }

    @Test fun limitOverrideCanOnlyReducePermission() {
        val limited = request(AdministrativeRole.OPERATIONS_ADMIN, PermissionArea.USERS, PermissionLevel.VIEW)
            .copy(overrides = listOf(PermissionOverride(PermissionArea.USERS, OverrideMode.LIMIT, PermissionLevel.VIEW)))
        assertEquals(AuthorizationDecision.Granted, AuthorizationPolicy.evaluate(limited, primaryId))
        assertEquals(
            AuthorizationDecision.Denied(AuthorizationDenial.LIMITED_BY_OVERRIDE),
            AuthorizationPolicy.evaluate(limited.copy(requiredLevel = PermissionLevel.MANAGE), primaryId)
        )
        assertEquals(
            AuthorizationDecision.Denied(AuthorizationDenial.LIMITED_BY_OVERRIDE),
            AuthorizationPolicy.evaluate(limited.copy(requiredLevel = PermissionLevel.ADMINISTER), primaryId)
        )

        val attemptedEscalation = request(
            AdministrativeRole.VIEWER,
            PermissionArea.USERS,
            PermissionLevel.ADMINISTER
        ).copy(overrides = listOf(PermissionOverride(PermissionArea.USERS, OverrideMode.LIMIT, PermissionLevel.ADMINISTER)))
        assertEquals(
            AuthorizationDecision.Denied(AuthorizationDenial.NO_PERMISSION),
            AuthorizationPolicy.evaluate(attemptedEscalation, primaryId)
        )
    }

    @Test fun primaryAdminIdentityCannotBeImpersonatedOrDowngraded() {
        assertEquals(
            AuthorizationDecision.Denied(AuthorizationDenial.INVALID_PRIMARY_ADMIN),
            AuthorizationPolicy.evaluate(
                request(AdministrativeRole.PRIMARY_ADMIN, PermissionArea.USERS, PermissionLevel.ADMINISTER),
                primaryId
            )
        )
        assertEquals(
            AuthorizationDecision.Denied(AuthorizationDenial.PRIMARY_ADMIN_IMPERSONATION),
            AuthorizationPolicy.evaluate(
                request(AdministrativeRole.OPERATIONS_ADMIN, PermissionArea.USERS, PermissionLevel.VIEW, primaryId),
                primaryId
            )
        )
        assertEquals(
            AuthorizationDecision.Granted,
            AuthorizationPolicy.evaluate(
                request(AdministrativeRole.PRIMARY_ADMIN, PermissionArea.AUDIT, PermissionLevel.ADMINISTER, primaryId),
                primaryId
            )
        )
    }

    @Test fun invalidAndEmptyIdentityFailsClosed() {
        assertEquals(
            AuthorizationDecision.Denied(AuthorizationDenial.EMPTY_ACTOR),
            AuthorizationPolicy.evaluate(
                request(AdministrativeRole.VIEWER, PermissionArea.USERS, PermissionLevel.VIEW, ""),
                primaryId
            )
        )
        assertEquals(
            AuthorizationDecision.Denied(AuthorizationDenial.NO_PERMISSION),
            AuthorizationPolicy.evaluate(
                request(AdministrativeRole.PRIMARY_ADMIN, PermissionArea.USERS, PermissionLevel.NONE, primaryId),
                primaryId
            )
        )
    }

    @Test fun onlyPrimaryAdminCanAssignPrivilegedRoles() {
        assertTrue(
            AuthorizationPolicy.canAssignRole(
                primaryId, AdministrativeRole.PRIMARY_ADMIN, "target",
                AdministrativeRole.USER, AdministrativeRole.OPERATIONS_ADMIN, primaryId
            )
        )
        assertFalse(
            AuthorizationPolicy.canAssignRole(
                "ops", AdministrativeRole.OPERATIONS_ADMIN, "target",
                AdministrativeRole.USER, AdministrativeRole.OPERATIONS_ADMIN, primaryId
            )
        )
        assertTrue(
            AuthorizationPolicy.canAssignRole(
                "ops", AdministrativeRole.OPERATIONS_ADMIN, "target",
                AdministrativeRole.USER, AdministrativeRole.MODERATOR, primaryId
            )
        )
        assertFalse(
            AuthorizationPolicy.canAssignRole(
                primaryId, AdministrativeRole.PRIMARY_ADMIN, primaryId,
                AdministrativeRole.PRIMARY_ADMIN, AdministrativeRole.USER, primaryId
            )
        )
        assertFalse(
            AuthorizationPolicy.canAssignRole(
                primaryId, AdministrativeRole.PRIMARY_ADMIN, "target",
                AdministrativeRole.USER, AdministrativeRole.PRIMARY_ADMIN, primaryId
            )
        )
    }

    @Test fun primaryAdminHasFullPermissionAcrossAllAreas() {
        PermissionArea.entries.forEach { area ->
            assertEquals(
                AuthorizationDecision.Granted,
                AuthorizationPolicy.evaluate(
                    request(AdministrativeRole.PRIMARY_ADMIN, area, PermissionLevel.ADMINISTER, primaryId),
                    primaryId
                )
            )
        }
    }
}
