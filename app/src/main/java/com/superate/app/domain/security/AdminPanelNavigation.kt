package com.superate.app.domain.security

data class AdminPanelEntry(
    val id: String,
    val title: String,
    val area: PermissionArea,
    val requiredLevel: PermissionLevel
)

object AdminPanelNavigation {
    val entries: List<AdminPanelEntry> = listOf(
        AdminPanelEntry("users", "Usuarios", PermissionArea.USERS, PermissionLevel.VIEW),
        AdminPanelEntry("registrations", "Solicitudes de registro", PermissionArea.REGISTRATIONS, PermissionLevel.VIEW),
        AdminPanelEntry("specialties", "Especialidades", PermissionArea.SPECIALTIES, PermissionLevel.VIEW),
        AdminPanelEntry("accreditations", "Acreditaciones", PermissionArea.ACCREDITATIONS, PermissionLevel.VIEW),
        AdminPanelEntry("chat", "Moderación del chat", PermissionArea.CHAT, PermissionLevel.VIEW),
        AdminPanelEntry("communications", "Comunicaciones", PermissionArea.COMMUNICATIONS, PermissionLevel.VIEW),
        AdminPanelEntry("notifications", "Notificaciones", PermissionArea.NOTIFICATIONS, PermissionLevel.VIEW),
        AdminPanelEntry("sessions", "Sesiones y dispositivos", PermissionArea.SESSIONS, PermissionLevel.VIEW),
        AdminPanelEntry("reports", "Informes", PermissionArea.REPORTS, PermissionLevel.VIEW),
        AdminPanelEntry("resources", "Recursos", PermissionArea.RESOURCES, PermissionLevel.VIEW),
        AdminPanelEntry("audit", "Auditoría", PermissionArea.AUDIT, PermissionLevel.VIEW)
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
