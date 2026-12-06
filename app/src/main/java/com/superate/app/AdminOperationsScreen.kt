package com.superate.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.AdminRegistrationRecord
import com.superate.app.auth.AdminSpecialtyRequestRecord
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.auth.UserProfileRecord
import com.superate.app.domain.model.AccreditationOrigin
import com.superate.app.domain.model.SpecialtyAccreditation
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private data class AdminModule(val id: String, val title: String, val area: String)

private val adminModules = listOf(
    AdminModule("registrations", "Registros", "REGISTRATIONS"),
    AdminModule("requests", "Solicitudes", "ACCREDITATIONS"),
    AdminModule("accreditations", "Acreditaciones", "ACCREDITATIONS"),
    AdminModule("users", "Usuarios", "USERS"),
    AdminModule("sessions", "Sesiones", "SESSIONS"),
    AdminModule("feedback", "Reportes y sugerencias", "FEEDBACK"),
    AdminModule("communications", "Comunicaciones", "COMMUNICATIONS"),
    AdminModule("chat", "Moderación del chat", "CHAT"),
    AdminModule("audit", "Auditoría", "AUDIT"),
    AdminModule("reports", "Estadísticas", "REPORTS"),
    AdminModule("registration-history", "Historial de registros", "REGISTRATIONS"),
    AdminModule("resources", "Recursos e insignias", "RESOURCES")
)

@Composable
fun AdminOperationsScreen(
    application: SuperateApplication,
    authService: SupabaseAuthService,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var permissions by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var selected by remember { mutableStateOf("overview") }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var reason by remember { mutableStateOf("") }
    var registrationPrivateNote by remember { mutableStateOf("") }
    var announcement by remember { mutableStateOf("") }
    var roleValue by remember { mutableStateOf("USER") }
    var userStatusReason by remember { mutableStateOf("") }
    var registrations by remember { mutableStateOf<List<AdminRegistrationRecord>>(emptyList()) }
    var requests by remember { mutableStateOf<List<AdminSpecialtyRequestRecord>>(emptyList()) }
    var users by remember { mutableStateOf<List<UserProfileRecord>>(emptyList()) }
    var records by remember { mutableStateOf(JSONArray()) }
    var summary by remember { mutableStateOf(JSONObject()) }
    var isPrimaryAdmin by remember { mutableStateOf(false) }
    var selectedUserId by remember { mutableStateOf<String?>(null) }
    var profileDetail by remember { mutableStateOf<JSONObject?>(null) }
    var editDisplayName by remember { mutableStateOf("") }
    var editPublicName by remember { mutableStateOf("") }
    var editUsername by remember { mutableStateOf("") }
    var editBirthDate by remember { mutableStateOf("") }
    var editCountryCode by remember { mutableStateOf("+53") }
    var editPhoneNumber by remember { mutableStateOf("") }
    var editPassword by remember { mutableStateOf("") }
    var directAccreditationCode by remember { mutableStateOf("") }
    var permissionGroups by remember { mutableStateOf(JSONArray()) }
    var selectedGroupId by remember { mutableStateOf("") }
    var overrideArea by remember { mutableStateOf("USERS") }
    var overrideMode by remember { mutableStateOf("LIMIT") }
    var overrideLevel by remember { mutableStateOf("VIEW") }
    val context = LocalContext.current
    val profilePhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val targetId = selectedUserId
        if (uri != null && targetId != null) {
            scope.launch {
                try {
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("No se pudo leer la imagen.")
                    authService.uploadProfilePhoto(targetId, bytes, mime)
                    message = "Fotografía administrativa actualizada y compartida con la Web."
                } catch (error: Exception) {
                    message = error.message ?: "No se pudo actualizar la fotografía."
                }
            }
        }
    }

    suspend fun loadModule(id: String) {
        loading = true
        message = null
        selected = id
        try {
            when (id) {
                "overview" -> summary = authService.fetchAdminReportSummary()
                "registrations" -> registrations = authService.fetchPendingRegistrations()
                "requests" -> requests = authService.fetchPendingSpecialtyRequests()
                "accreditations" -> records = authService.fetchAdminOperationList("admin_list_accreditations", 300)
                "users" -> {
                    users = authService.fetchManagedUsers()
                    permissionGroups = if ((permissions["USERS"] ?: 0) >= 3) authService.fetchAdminPermissionGroups() else JSONArray()
                }
                "sessions" -> records = authService.fetchAdminOperationList("admin_list_device_sessions", 300)
                "feedback" -> records = authService.fetchAdminOperationList("admin_list_feedback", 300)
                "chat" -> records = authService.fetchAdminOperationList("admin_list_chat_messages", 200)
                "audit" -> records = authService.fetchAdminOperationList("admin_list_audit_events", 200)
                "reports" -> summary = authService.fetchAdminReportSummary()
                "registration-history" -> records = authService.fetchAdminOperationList("admin_list_registration_history", 200)
                "resources" -> records = authService.fetchAdminOperationList("admin_list_badge_resources", 600)
            }
        } catch (error: Exception) {
            message = error.message ?: "No se pudo cargar este módulo."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(authService) {
        loading = true
        try {
            permissions = adminModules.map { it.area }.distinct().associateWith { area ->
                runCatching { authService.fetchPermissionLevel(area) }.getOrDefault(0)
            }
            isPrimaryAdmin = runCatching { authService.fetchMyProfile().adminRole == "PRIMARY_ADMIN" }.getOrDefault(false)
            summary = authService.fetchAdminReportSummary()
        } catch (error: Exception) {
            message = error.message ?: "No se pudo verificar el acceso administrativo."
        } finally {
            loading = false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text("← Volver a mi cuenta") }
        Text("Centro de operaciones", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Los cambios se guardan en Supabase y se reflejan en Supérate Web. Cada operación vuelve a validarse en el servidor.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch { loadModule("overview") } }, enabled = !loading) { Text("Resumen") }
            Button(onClick = { scope.launch { loadModule("registrations") } }, enabled = !loading && (permissions["REGISTRATIONS"] ?: 0) > 0) { Text("Registros") }
            Button(onClick = { scope.launch { loadModule("requests") } }, enabled = !loading && (permissions["ACCREDITATIONS"] ?: 0) > 0) { Text("Solicitudes") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch { loadModule("accreditations") } }, enabled = !loading && (permissions["ACCREDITATIONS"] ?: 0) > 0) { Text("Acreditaciones") }
            Button(onClick = { scope.launch { loadModule("users") } }, enabled = !loading && (permissions["USERS"] ?: 0) > 0) { Text("Usuarios") }
            Button(onClick = { scope.launch { loadModule("sessions") } }, enabled = !loading && (permissions["SESSIONS"] ?: 0) > 0) { Text("Sesiones") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch { loadModule("feedback") } }, enabled = !loading && (permissions["FEEDBACK"] ?: 0) > 0) { Text("Reportes") }
            Button(onClick = { scope.launch { loadModule("communications") } }, enabled = !loading && (permissions["COMMUNICATIONS"] ?: 0) > 0) { Text("Comunicados") }
            Button(onClick = { scope.launch { loadModule("chat") } }, enabled = !loading && (permissions["CHAT"] ?: 0) > 0) { Text("Chat") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch { loadModule("audit") } }, enabled = !loading && (permissions["AUDIT"] ?: 0) > 0) { Text("Auditoría") }
            Button(onClick = { scope.launch { loadModule("reports") } }, enabled = !loading && (permissions["REPORTS"] ?: 0) > 0) { Text("Estadísticas") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch { loadModule("registration-history") } }, enabled = !loading && (permissions["REGISTRATIONS"] ?: 0) > 0) { Text("Historial registros") }
            Button(onClick = { scope.launch { loadModule("resources") } }, enabled = !loading && (permissions["RESOURCES"] ?: 0) > 0) { Text("Recursos") }
        }
        if (loading) Text("Actualizando información…")
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        when (selected) {
            "overview", "reports" -> {
                Text("Estado compartido", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                listOf(
                    "Usuarios" to "users_total", "Aprobados" to "users_approved",
                    "Pendientes" to "users_pending", "Suspendidos" to "users_suspended",
                    "Bloqueados" to "users_blocked", "Especialidades" to "specialties_total",
                    "Solicitudes pendientes" to "requests_pending",
                    "Acreditaciones activas" to "accreditations_active",
                    "Acreditaciones retiradas" to "accreditations_revoked",
                    "Mensajes" to "chat_messages_total", "Sesiones activas" to "sessions_active"
                ).forEach { (label, key) ->
                    Text("$label: ${summary.opt(key)?.toString() ?: "—"}")
                }
            }
            "registrations" -> {
                Text("Solicitudes de registro pendientes", style = MaterialTheme.typography.titleMedium)
                if (registrations.isEmpty()) Text("No hay registros pendientes.")
                registrations.forEach { item ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text("@${item.username} · ${item.displayName}", fontWeight = FontWeight.SemiBold)
                        Text(item.email)
                        Text("Nacimiento: ${item.birthDate} · Teléfono: ${item.phone}")
                        Text("Enviado: ${item.submittedAt}")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { scope.launch { runCatching { authService.reviewRegistration(item.userId, "approved", null, registrationPrivateNote); loadModule("registrations") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["REGISTRATIONS"] ?: 0) >= 2) { Text("Aprobar") }
                            Button(onClick = { scope.launch { if (reason.trim().length < 3) message = "Indica un motivo de rechazo de al menos 3 caracteres." else runCatching { authService.reviewRegistration(item.userId, "rejected", reason, registrationPrivateNote); reason = ""; loadModule("registrations") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["REGISTRATIONS"] ?: 0) >= 2) { Text("Rechazar") }
                        }
                    }
                }
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Motivo de rechazo") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = registrationPrivateNote, onValueChange = { registrationPrivateNote = it.take(2000) }, label = { Text("Nota privada para administración") }, modifier = Modifier.fillMaxWidth())
            }
            "requests" -> {
                Text("Solicitudes de especialidades pendientes", style = MaterialTheme.typography.titleMedium)
                if (requests.isEmpty()) Text("No hay solicitudes pendientes.")
                requests.forEach { item ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(item.specialtyName, fontWeight = FontWeight.SemiBold)
                        Text("@${item.username} · ${item.displayName}")
                        Text("${item.categoryName} · Solicitud #${item.requestId}")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { scope.launch { runCatching { authService.reviewSpecialtyRequest(item.requestId, "approved"); loadModule("requests") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["ACCREDITATIONS"] ?: 0) >= 2) { Text("Aprobar") }
                            Button(onClick = { scope.launch { runCatching { authService.reviewSpecialtyRequest(item.requestId, "rejected", reason.takeIf { it.isNotBlank() }); reason = ""; loadModule("requests") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["ACCREDITATIONS"] ?: 0) >= 2) { Text("Rechazar") }
                        }
                    }
                }
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Observación / motivo") }, modifier = Modifier.fillMaxWidth())
            }
            "accreditations" -> {
                Text("Acreditaciones activas", style = MaterialTheme.typography.titleMedium)
                if (records.length() == 0) Text("No hay registros de acreditación.")
                repeat(records.length()) { index ->
                    val row = records.optJSONObject(index) ?: JSONObject()
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(row.optString("specialty_name"), fontWeight = FontWeight.SemiBold)
                        Text("@${row.optString("username")} · ${row.optString("display_name")}")
                        Text("Solicitud #${row.optString("id")} · ${row.optString("accredited_at")}")
                        if (row.isNull("revoked_at")) {
                            Button(onClick = { scope.launch { if (reason.trim().length < 3) message = "Indica un motivo de retirada." else runCatching { authService.revokeAdminAccreditation(row.optString("id"), reason); reason = ""; loadModule("accreditations") }.onFailure { message = it.message } } }, enabled = !loading && isPrimaryAdmin && (permissions["ACCREDITATIONS"] ?: 0) >= 2) { Text("Retirar acreditación") }
                        } else Text("Retirada: ${row.optString("revocation_reason")}")
                    }
                }
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Motivo de retirada") }, modifier = Modifier.fillMaxWidth())
            }
            "users" -> {
                Text("Gestión de cuentas", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(value = roleValue, onValueChange = { roleValue = it.trim().uppercase() }, label = { Text("Rol a asignar (USER, VIEWER, MODERATOR, COMMUNICATIONS, SPECIALTY_MANAGER, OPERATIONS_ADMIN)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = userStatusReason, onValueChange = { userStatusReason = it }, label = { Text("Motivo para suspender o bloquear") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = selectedGroupId, onValueChange = { selectedGroupId = it }, label = { Text("ID del grupo de permisos") }, modifier = Modifier.fillMaxWidth())
                if (permissionGroups.length() > 0) {
                    Text("Grupos disponibles: " + (0 until permissionGroups.length()).mapNotNull { permissionGroups.optJSONObject(it)?.let { group -> "${group.optString("display_name")} (${group.optString("id")})" } }.joinToString(" · "))
                }
                OutlinedTextField(value = overrideArea, onValueChange = { overrideArea = it.trim().uppercase() }, label = { Text("Área del permiso") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = overrideMode, onValueChange = { overrideMode = it.trim().uppercase() }, label = { Text("Modo: DENY o LIMIT") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = overrideLevel, onValueChange = { overrideLevel = it.trim().uppercase() }, label = { Text("Nivel máximo: NONE, VIEW, MANAGE o ADMINISTER") }, modifier = Modifier.fillMaxWidth())
                users.forEach { user ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text("@${user.username} · ${user.displayName}", fontWeight = FontWeight.SemiBold)
                        Text("${user.status} · ${user.adminRole.ifBlank { "USER" }} · ${user.email}")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = { scope.launch { runCatching { authService.assignManagedUserRole(user.userId, roleValue); loadModule("users") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["USERS"] ?: 0) >= 3) { Text("Guardar rol") }
                            TextButton(onClick = { scope.launch { runCatching { authService.setManagedUserStatus(user.userId, "approved", "Reactivación administrativa"); loadModule("users") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["USERS"] ?: 0) >= 2) { Text("Reactivar") }
                            TextButton(onClick = { scope.launch { if (userStatusReason.trim().length < 3) message = "Indica un motivo." else runCatching { authService.setManagedUserStatus(user.userId, "suspended", userStatusReason); loadModule("users") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["USERS"] ?: 0) >= 2) { Text("Suspender") }
                            TextButton(onClick = { scope.launch { if (userStatusReason.trim().length < 3) message = "Indica un motivo." else runCatching { authService.setManagedUserStatus(user.userId, "blocked", userStatusReason); loadModule("users") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["USERS"] ?: 0) >= 2) { Text("Bloquear") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = { scope.launch { if (!selectedGroupId.matches(Regex("^[0-9a-fA-F-]{36}$"))) message = "Selecciona un ID de grupo válido." else runCatching { authService.assignManagedPermissionGroup(user.userId, selectedGroupId); message = "Grupo asignado." }.onFailure { message = it.message } } }, enabled = !loading && (permissions["USERS"] ?: 0) >= 3) { Text("Asignar grupo") }
                            TextButton(onClick = { scope.launch { runCatching { authService.setManagedPermissionOverride(user.userId, overrideArea, overrideMode, overrideLevel); message = "Restricción guardada." }.onFailure { message = it.message } } }, enabled = !loading && (permissions["USERS"] ?: 0) >= 3) { Text("Guardar restricción") }
                            TextButton(onClick = { scope.launch { runCatching { authService.clearManagedPermissionOverride(user.userId, overrideArea); message = "Restricción eliminada." }.onFailure { message = it.message } } }, enabled = !loading && (permissions["USERS"] ?: 0) >= 3) { Text("Quitar restricción") }
                        }
                        TextButton(onClick = {
                            scope.launch {
                                try {
                                    val detail = authService.fetchAdminUserProfileDetail(user.userId)
                                    val target = detail.optJSONObject("user") ?: JSONObject()
                                    selectedUserId = user.userId
                                    profileDetail = detail
                                    editDisplayName = target.optString("display_name").takeUnless { it == "null" }.orEmpty()
                                    editPublicName = target.optString("public_name").takeUnless { it == "null" }.orEmpty()
                                    editUsername = target.optString("username").takeUnless { it == "null" }.orEmpty()
                                    editBirthDate = target.optString("birth_date").takeUnless { it == "null" }.orEmpty()
                                    editCountryCode = target.optString("country_code").takeUnless { it == "null" }.orEmpty().ifBlank { "+53" }
                                    editPhoneNumber = target.optString("phone_number").takeUnless { it == "null" }.orEmpty()
                                    editPassword = ""
                                } catch (error: Exception) {
                                    message = error.message ?: "No se pudo abrir la ficha."
                                }
                            }
                        }, enabled = !loading && (permissions["USERS"] ?: 0) >= 1) { Text("Ver ficha completa") }
                    }
                }
                if (selectedUserId != null && profileDetail != null) {
                    Text("Ficha completa", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(value = editDisplayName, onValueChange = { editDisplayName = it }, label = { Text("Nombre completo") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = editPublicName, onValueChange = { editPublicName = it }, label = { Text("Nombre público") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = editUsername, onValueChange = { editUsername = it.lowercase() }, label = { Text("Nombre de usuario") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = editBirthDate, onValueChange = { editBirthDate = it }, label = { Text("Fecha de nacimiento (AAAA-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = editCountryCode, onValueChange = { editCountryCode = it }, label = { Text("Código de país") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = editPhoneNumber, onValueChange = { editPhoneNumber = it }, label = { Text("Teléfono") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = editPassword, onValueChange = { editPassword = it }, label = { Text("Nueva contraseña (opcional)") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        scope.launch {
                            try {
                                authService.updateManagedUserProfileComplete(selectedUserId!!, editDisplayName, editPublicName,
                                    editBirthDate, editCountryCode, editPhoneNumber, editUsername, editPassword.takeIf { it.isNotBlank() })
                                editPassword = ""
                                profileDetail = authService.fetchAdminUserProfileDetail(selectedUserId!!)
                                message = "Perfil actualizado y sincronizado con la Web."
                            } catch (error: Exception) {
                                message = error.message ?: "No se pudo actualizar el perfil."
                            }
                        }
                    }, enabled = !loading && (permissions["USERS"] ?: 0) >= 2) { Text("Guardar ficha") }
                    Button(onClick = { selectedUserId?.let { profilePhotoPicker.launch("image/*") } }, enabled = !loading && (permissions["USERS"] ?: 0) >= 2) { Text("Cambiar fotografía") }
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                selectedUserId?.let { authService.removeProfilePhoto(it) }
                                message = "Fotografía eliminada."
                            } catch (error: Exception) {
                                message = error.message ?: "No se pudo eliminar la fotografía."
                            }
                        }
                    }, enabled = !loading && (permissions["USERS"] ?: 0) >= 2) { Text("Eliminar fotografía") }
                    OutlinedTextField(value = directAccreditationCode, onValueChange = { directAccreditationCode = it.trim().uppercase() }, label = { Text("Código de especialidad para acreditar directamente") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        scope.launch {
                            try {
                                val targetId = selectedUserId ?: throw IllegalStateException("Selecciona una cuenta.")
                                val remote = application.specialtyProgressRemote ?: throw IllegalStateException("Servicio de especialidades no disponible.")
                                remote.accreditDirectly(
                                    SpecialtyAccreditation(
                                        accreditationId = "0",
                                        userId = targetId,
                                        specialtyCode = directAccreditationCode,
                                        accreditedAtEpochMillis = System.currentTimeMillis(),
                                        origin = AccreditationOrigin.ADMIN_DIRECT,
                                        approvedByUserId = authService.currentUserId()
                                    )
                                )
                                directAccreditationCode = ""
                                profileDetail = authService.fetchAdminUserProfileDetail(targetId)
                                application.synchronizeAccreditations(targetId)
                                message = "Especialidad acreditada directamente y sincronizada con la Web."
                            } catch (error: Exception) {
                                message = error.message ?: "No se pudo acreditar la especialidad."
                            }
                        }
                    }, enabled = !loading && (permissions["ACCREDITATIONS"] ?: 0) >= 2 && directAccreditationCode.isNotBlank()) { Text("Acreditar directamente") }
                    Text("Solicitudes: ${profileDetail!!.optJSONArray("requests")?.length() ?: 0} · Acreditaciones: ${profileDetail!!.optJSONArray("accreditations")?.length() ?: 0}")
                    TextButton(onClick = { selectedUserId = null; profileDetail = null }) { Text("Cerrar ficha") }
                }
            }
            "sessions" -> {
                Text("Sesiones registradas", style = MaterialTheme.typography.titleMedium)
                repeat(records.length()) { index ->
                    val row = records.optJSONObject(index) ?: JSONObject()
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text("@${row.optString("username")} · ${row.optString("device_label")}", fontWeight = FontWeight.SemiBold)
                        Text("Última actividad: ${row.optString("last_seen_at")} · Sesión: ${row.optString("session_id")}")
                        if (row.isNull("revoked_at")) {
                            Button(onClick = { scope.launch { if (reason.trim().length < 3) message = "Indica el motivo." else runCatching { authService.revokeAdminDeviceSession(row.optString("session_id"), reason); reason = ""; loadModule("sessions") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["SESSIONS"] ?: 0) >= 2) { Text("Revocar sesión") }
                        }
                    }
                }
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Motivo de revocación") }, modifier = Modifier.fillMaxWidth())
            }
            "feedback" -> {
                Text("Errores y sugerencias", style = MaterialTheme.typography.titleMedium)
                repeat(records.length()) { index ->
                    val row = records.optJSONObject(index) ?: JSONObject()
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(row.optString("subject"), fontWeight = FontWeight.SemiBold)
                        Text("@${row.optString("username")} · ${row.optString("category")} · ${row.optString("status")}")
                        Text(row.optString("body"))
                        Button(onClick = { scope.launch { runCatching { authService.updateAdminFeedback(row.optString("id"), "in_progress", "En revisión desde Android"); loadModule("feedback") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["FEEDBACK"] ?: 0) >= 2) { Text("Marcar en revisión") }
                        Button(onClick = { scope.launch { runCatching { authService.updateAdminFeedback(row.optString("id"), "resolved", "Resuelto desde Android"); loadModule("feedback") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["FEEDBACK"] ?: 0) >= 2) { Text("Resolver") }
                        Button(onClick = { scope.launch { runCatching { authService.updateAdminFeedback(row.optString("id"), "open", "Reabierto desde Android"); loadModule("feedback") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["FEEDBACK"] ?: 0) >= 2) { Text("Reabrir") }
                        Button(onClick = { scope.launch { runCatching { authService.updateAdminFeedback(row.optString("id"), "closed", "Cerrado desde Android"); loadModule("feedback") }.onFailure { message = it.message } } }, enabled = !loading && (permissions["FEEDBACK"] ?: 0) >= 2) { Text("Cerrar") }
                    }
                }
            }
            "communications" -> {
                Text("Publicar comunicado", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(value = announcement, onValueChange = { announcement = it.take(4000) }, label = { Text("Mensaje para el chat comunitario") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                Button(onClick = { scope.launch { runCatching { authService.publishAdminAnnouncement(announcement); announcement = ""; message = "Comunicado publicado y compartido con la Web."; loadModule("communications") }.onFailure { message = it.message } } }, enabled = !loading && announcement.isNotBlank() && (permissions["COMMUNICATIONS"] ?: 0) >= 2 && (permissions["CHAT"] ?: 0) >= 2) { Text("Publicar comunicado") }
            }
            "chat", "audit", "registration-history", "resources" -> {
                val title = when (selected) {
                    "chat" -> "Mensajes recientes"
                    "audit" -> "Eventos administrativos"
                    "registration-history" -> "Historial de registros"
                    else -> "Recursos del catálogo"
                }
                Text(title, style = MaterialTheme.typography.titleMedium)
                repeat(records.length()) { index ->
                    val row = records.optJSONObject(index) ?: JSONObject()
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(
                            row.optString("author_username")
                                .ifBlank { row.optString("username") }
                                .ifBlank { row.optString("specialty_name") }
                                .ifBlank { row.optString("event_type") }
                                .ifBlank { row.optString("specialty_code") },
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(row.optString("body").ifBlank { row.optString("event_type").ifBlank { row.toString() } })
                        Text(row.optString("created_at").ifBlank { row.optString("updated_at") })
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
fun NotificationsScreen(
    authService: SupabaseAuthService,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var notifications by remember { mutableStateOf(JSONArray()) }
    var unreadCount by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        loading = true
        try {
            notifications = authService.fetchMyNotifications(100)
            unreadCount = authService.fetchMyUnreadNotificationCount()
            message = null
        } catch (error: Exception) {
            message = error.message ?: "No se pudieron cargar las notificaciones."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(authService) { refresh() }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TextButton(onClick = onBack) { Text("← Volver a mi cuenta") }
        Text("Notificaciones", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("$unreadCount sin leer", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { scope.launch { refresh() } }, enabled = !loading) { Text("Actualizar") }
        Button(onClick = { scope.launch { runCatching { authService.markAllMyNotificationsRead(); refresh() }.onFailure { message = it.message } } }, enabled = !loading && notifications.length() > 0) { Text("Marcar todas como leídas") }
        if (loading) Text("Cargando…")
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!loading && notifications.length() == 0) Text("No tienes notificaciones.")
        repeat(notifications.length()) { index ->
            val item = notifications.optJSONObject(index) ?: JSONObject()
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(item.optString("title"), fontWeight = FontWeight.SemiBold)
                Text(item.optString("body"))
                Text(item.optString("created_at"), style = MaterialTheme.typography.bodySmall)
                if (item.isNull("read_at")) {
                    TextButton(onClick = {
                        scope.launch {
                            runCatching { authService.markMyNotificationRead(item.optString("notification_id")); refresh() }
                                .onFailure { message = it.message }
                        }
                    }, enabled = !loading) { Text("Marcar como leída") }
                } else Text("Leída", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
