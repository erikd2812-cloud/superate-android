package com.superate.app.domain.security

data class AdminPanelEntry(
    val id: String,
    val title: String,
    val area: PermissionArea,
    val requiredLevel: PermissionLevel
)

/**
 * The 14 approved administrative modules. Entries can share a permission area,
 * while individual actions inside each module must still request their own level.
 */
object AdminPanelNavigation {
    val entries: List<AdminPanelEntry> = listOf(
        AdminPanelEntry("users", "Gestión de usuarios", PermissionArea.USERS, PermissionLevel.VIEW),
        AdminPanelEntry("registrations", "Registros", PermissionArea.REGISTRATIONS, PermissionLevel.VIEW),
        AdminPanelEntry("account-status", "Estados de cuenta", PermissionArea.USERS, PermissionLevel.MANAGE),
        AdminPanelEntry("permissions", "Permisos", PermissionArea.USERS, PermissionLevel.ADMINISTER),
        AdminPanelEntry("requests", "Solicitudes", PermissionArea.ACCREDITATIONS, PermissionLevel.VIEW),
        AdminPanelEntry("accreditations", "Acreditaciones", PermissionArea.ACCREDITATIONS, PermissionLevel.MANAGE),
        AdminPanelEntry("history", "Historial", PermissionArea.AUDIT, PermissionLevel.VIEW),
        AdminPanelEntry("chat", "Chat", PermissionArea.CHAT, PermissionLevel.VIEW),
        AdminPanelEntry("communications", "Comunicaciones", PermissionArea.COMMUNICATIONS, PermissionLevel.VIEW),
        AdminPanelEntry("sessions", "Sesiones", PermissionArea.SESSIONS, PermissionLevel.VIEW),
        AdminPanelEntry("audit", "Auditoría", PermissionArea.AUDIT, PermissionLevel.VIEW),
        AdminPanelEntry("reports", "Estadísticas e informes", PermissionArea.REPORTS, PermissionLevel.VIEW),
        AdminPanelEntry("resources", "Insignias y recursos", PermissionArea.RESOURCES, PermissionLevel.VIEW),
        AdminPanelEntry("feedback", "Errores y sugerencias", PermissionArea.FEEDBACK, PermissionLevel.VIEW)
    )

    fun visibleEntries(
        actorUserId: String,
        role: AdministrativeRole,
        primaryAdminUserId: String,
        overrides: List<PermissionOverride> = emptyList()
    ): List<AdminPanelEntry> = entries.filter { entry ->
        AuthorizationPolicy.evaluate(
            AuthorizationRequest(
                actorUserId = actorUserId,
                role = role,
                area = entry.area,
                requiredLevel = entry.requiredLevel,
                overrides = overrides
            ),
            primaryAdminUserId
        ) == AuthorizationDecision.Granted
    }
}
