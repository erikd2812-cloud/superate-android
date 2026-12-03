package com.superate.app.domain.security

/**
 * Client-side authorization model. It is a fail-closed UX/domain guard only:
 * privileged operations must be re-authorized transactionally by the server.
 */
enum class PermissionArea {
    USERS,
    REGISTRATIONS,
    SPECIALTIES,
    ACCREDITATIONS,
    CHAT,
    COMMUNICATIONS,
    NOTIFICATIONS,
    SESSIONS,
    REPORTS,
    RESOURCES,
    AUDIT,
    FEEDBACK
}

enum class PermissionLevel(val rank: Int) {
    NONE(0),
    VIEW(1),
    MANAGE(2),
    ADMINISTER(3);

    fun includes(required: PermissionLevel): Boolean = rank >= required.rank
}

enum class AdministrativeRole {
    USER,
    VIEWER,
    MODERATOR,
    COMMUNICATIONS,
    SPECIALTY_MANAGER,
    OPERATIONS_ADMIN,
    PRIMARY_ADMIN
}

enum class OverrideMode {
    DENY,
    LIMIT
}

data class PermissionOverride(
    val area: PermissionArea,
    val mode: OverrideMode,
    val maximumLevel: PermissionLevel = PermissionLevel.NONE
)

data class AuthorizationRequest(
    val actorUserId: String,
    val role: AdministrativeRole,
    val area: PermissionArea,
    val requiredLevel: PermissionLevel,
    val overrides: List<PermissionOverride> = emptyList()
)

enum class AuthorizationDenial {
    EMPTY_ACTOR,
    INVALID_PRIMARY_ADMIN,
    PRIMARY_ADMIN_IMPERSONATION,
    NO_PERMISSION,
    EXPLICITLY_DENIED,
    LIMITED_BY_OVERRIDE
}

sealed interface AuthorizationDecision {
    data object Granted : AuthorizationDecision
    data class Denied(val reason: AuthorizationDenial) : AuthorizationDecision
}

object AuthorizationPolicy {
    private val rolePermissions: Map<AdministrativeRole, Map<PermissionArea, PermissionLevel>> = mapOf(
        AdministrativeRole.USER to emptyMap(),
        AdministrativeRole.VIEWER to mapOf(
            PermissionArea.USERS to PermissionLevel.VIEW,
            PermissionArea.SPECIALTIES to PermissionLevel.VIEW,
            PermissionArea.ACCREDITATIONS to PermissionLevel.VIEW,
            PermissionArea.CHAT to PermissionLevel.VIEW,
            PermissionArea.COMMUNICATIONS to PermissionLevel.VIEW,
            PermissionArea.NOTIFICATIONS to PermissionLevel.VIEW,
            PermissionArea.REPORTS to PermissionLevel.VIEW,
            PermissionArea.RESOURCES to PermissionLevel.VIEW
        ),
        AdministrativeRole.MODERATOR to mapOf(
            PermissionArea.USERS to PermissionLevel.VIEW,
            PermissionArea.REGISTRATIONS to PermissionLevel.MANAGE,
            PermissionArea.CHAT to PermissionLevel.MANAGE,
            PermissionArea.COMMUNICATIONS to PermissionLevel.VIEW,
            PermissionArea.NOTIFICATIONS to PermissionLevel.VIEW,
            PermissionArea.REPORTS to PermissionLevel.VIEW,
            PermissionArea.AUDIT to PermissionLevel.VIEW
        ),
        AdministrativeRole.COMMUNICATIONS to mapOf(
            PermissionArea.USERS to PermissionLevel.VIEW,
            PermissionArea.CHAT to PermissionLevel.MANAGE,
            PermissionArea.COMMUNICATIONS to PermissionLevel.ADMINISTER,
            PermissionArea.NOTIFICATIONS to PermissionLevel.MANAGE,
            PermissionArea.RESOURCES to PermissionLevel.MANAGE,
            PermissionArea.REPORTS to PermissionLevel.VIEW
        ),
        AdministrativeRole.SPECIALTY_MANAGER to mapOf(
            PermissionArea.USERS to PermissionLevel.VIEW,
            PermissionArea.SPECIALTIES to PermissionLevel.ADMINISTER,
            PermissionArea.ACCREDITATIONS to PermissionLevel.MANAGE,
            PermissionArea.RESOURCES to PermissionLevel.MANAGE,
            PermissionArea.REPORTS to PermissionLevel.VIEW
        ),
        AdministrativeRole.OPERATIONS_ADMIN to PermissionArea.entries
            .filterNot { it == PermissionArea.AUDIT }
            .associateWith { PermissionLevel.ADMINISTER } + (PermissionArea.AUDIT to PermissionLevel.VIEW),
        AdministrativeRole.PRIMARY_ADMIN to PermissionArea.entries.associateWith { PermissionLevel.ADMINISTER }
    )

    fun evaluate(
        request: AuthorizationRequest,
        primaryAdminUserId: String
    ): AuthorizationDecision {
        if (request.actorUserId.isBlank() || primaryAdminUserId.isBlank()) {
            return AuthorizationDecision.Denied(AuthorizationDenial.EMPTY_ACTOR)
        }
        if (request.role == AdministrativeRole.PRIMARY_ADMIN && request.actorUserId != primaryAdminUserId) {
            return AuthorizationDecision.Denied(AuthorizationDenial.INVALID_PRIMARY_ADMIN)
        }
        if (request.actorUserId == primaryAdminUserId && request.role != AdministrativeRole.PRIMARY_ADMIN) {
            return AuthorizationDecision.Denied(AuthorizationDenial.PRIMARY_ADMIN_IMPERSONATION)
        }
        if (request.requiredLevel == PermissionLevel.NONE) {
            return AuthorizationDecision.Denied(AuthorizationDenial.NO_PERMISSION)
        }

        val base = rolePermissions[request.role]?.get(request.area) ?: PermissionLevel.NONE
        val matchingOverrides = request.overrides.filter { it.area == request.area }
        if (matchingOverrides.any { it.mode == OverrideMode.DENY }) {
            return AuthorizationDecision.Denied(AuthorizationDenial.EXPLICITLY_DENIED)
        }

        val limit = matchingOverrides
            .filter { it.mode == OverrideMode.LIMIT }
            .minByOrNull { it.maximumLevel.rank }
            ?.maximumLevel
        val effective = if (limit == null) base else {
            if (limit.rank > base.rank) base else limit
        }

        if (effective == PermissionLevel.NONE) {
            return AuthorizationDecision.Denied(
                if (limit != null) AuthorizationDenial.LIMITED_BY_OVERRIDE else AuthorizationDenial.NO_PERMISSION
            )
        }
        if (!effective.includes(request.requiredLevel)) {
            return AuthorizationDecision.Denied(
                if (limit != null && limit.rank < base.rank) AuthorizationDenial.LIMITED_BY_OVERRIDE
                else AuthorizationDenial.NO_PERMISSION
            )
        }
        return AuthorizationDecision.Granted
    }

    /** Only the primary administrator can assign elevated administrative roles. */
    fun canAssignRole(
        actorUserId: String,
        actorRole: AdministrativeRole,
        targetUserId: String,
        targetCurrentRole: AdministrativeRole?,
        newRole: AdministrativeRole,
        primaryAdminUserId: String
    ): Boolean {
        if (actorUserId.isBlank() || targetUserId.isBlank() || primaryAdminUserId.isBlank()) return false
        if (actorUserId == targetUserId) return false
        if (targetUserId == primaryAdminUserId) return false
        if (targetCurrentRole == AdministrativeRole.PRIMARY_ADMIN) return false
        if (newRole == AdministrativeRole.PRIMARY_ADMIN) return false
        if (actorUserId == primaryAdminUserId) return actorRole == AdministrativeRole.PRIMARY_ADMIN
        if (actorRole != AdministrativeRole.OPERATIONS_ADMIN) return false
        return newRole in setOf(
            AdministrativeRole.USER,
            AdministrativeRole.VIEWER,
            AdministrativeRole.MODERATOR,
            AdministrativeRole.COMMUNICATIONS,
            AdministrativeRole.SPECIALTY_MANAGER
        )
    }

    fun defaultLevel(role: AdministrativeRole, area: PermissionArea): PermissionLevel =
        rolePermissions[role]?.get(area) ?: PermissionLevel.NONE
}
