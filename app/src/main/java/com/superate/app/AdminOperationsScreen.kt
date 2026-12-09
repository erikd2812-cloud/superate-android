package com.superate.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SupabaseAuthService
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private data class AdminModule(
    val title: String,
    val description: String,
    val area: String,
    val rpc: String? = null,
    val report: Boolean = false,
    val announcement: Boolean = false,
    val review: Boolean = false,
    val chat: Boolean = false
)

@Composable
internal fun AdminOperationsScreen(
    authService: SupabaseAuthService,
    permissionLevels: Map<String, Int>,
    initialModule: String? = null,
    onBack: () -> Unit,
    onOpenSpecialtyReview: () -> Unit,
    onOpenGroupChat: () -> Unit
) {
    val modules = remember {
        listOf(
            AdminModule("Solicitudes de especialidades", "Revisión individual y por lotes de solicitudes.", "ACCREDITATIONS", review = true),
            AdminModule("Acreditaciones", "Consulta y revocación justificada de acreditaciones.", "ACCREDITATIONS", "admin_list_accreditations"),
            AdminModule("Historial", "Decisiones históricas de registros de usuarios.", "REGISTRATIONS", "admin_list_registration_history"),
            AdminModule("Chat", "Abrir el chat grupal con las herramientas de moderación autorizadas.", "CHAT", chat = true),
            AdminModule("Comunicaciones", "Publicación de comunicados oficiales.", "COMMUNICATIONS", announcement = true),
            AdminModule("Sesiones y dispositivos", "Consulta y revocación de sesiones activas.", "SESSIONS", "admin_list_device_sessions"),
            AdminModule("Auditoría", "Trazabilidad de acciones administrativas.", "AUDIT", "admin_list_audit_events"),
            AdminModule("Estadísticas e informes", "Indicadores agregados del sistema.", "REPORTS", report = true),
            AdminModule("Insignias y recursos", "Manifiesto, versiones e integridad de insignias.", "RESOURCES", "admin_list_badge_resources"),
            AdminModule("Errores y sugerencias", "Seguimiento y resolución de reportes.", "FEEDBACK", "admin_list_feedback")
        )
    }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<AdminModule?>(null) }
    var rows by remember { mutableStateOf<JSONArray?>(null) }
    var summary by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var announcementText by remember { mutableStateOf("") }
    var actionRow by remember { mutableStateOf<JSONObject?>(null) }
    var actionReason by remember { mutableStateOf("") }
    var feedbackStatus by remember { mutableStateOf("in_progress") }
    var feedbackNote by remember { mutableStateOf("") }

    fun load(module: AdminModule) {
        selected = module
        rows = null
        summary = null
        error = null
        notice = null
        if (module.review) { onOpenSpecialtyReview(); selected = null; return }
        if (module.chat) { onOpenGroupChat(); selected = null; return }
        if (module.announcement) return
        busy = true
        scope.launch {
            try {
                if (module.report) summary = authService.fetchAdminReportSummary()
                else rows = authService.fetchAdminOperationList(module.rpc ?: "")
            } catch (t: Throwable) {
                error = t.message ?: "No se pudo cargar el módulo."
            } finally { busy = false }
        }
    }

    LaunchedEffect(initialModule) {
        if (!initialModule.isNullOrBlank()) {
            modules.firstOrNull { it.title == initialModule }?.let { load(it) }
        }
    }

    Column(
        Modifier.fillMaxSize()
            .then(if (selected?.announcement == true) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(selected?.title ?: "Operaciones administrativas", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            TextButton(onClick = {
                if (selected == null) onBack() else { selected = null; rows = null; summary = null; error = null; notice = null }
            }) { Text(if (selected == null) "Volver" else "Módulos") }
        }
        if (selected == null) {
            Text("Los módulos aparecen según los permisos efectivos de tu cuenta.", style = MaterialTheme.typography.bodySmall)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(modules.filter { (permissionLevels[it.area] ?: 0) > 0 }, key = { it.title }) { module ->
                    Card(Modifier.fillMaxWidth().clickable { load(module) }) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(module.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(module.description, style = MaterialTheme.typography.bodySmall)
                            Text(if ((permissionLevels[module.area] ?: 0) >= 2) "Consulta y gestión según permisos" else "Solo consulta",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        } else {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (selected!!.announcement) {
                OutlinedTextField(
                    value = announcementText, onValueChange = { announcementText = it },
                    label = { Text("Contenido del comunicado") }, modifier = Modifier.fillMaxWidth().height(180.dp),
                    minLines = 4, maxLines = 6, enabled = !busy
                )
                Button(
                    enabled = !busy && announcementText.isNotBlank() &&
                        (permissionLevels["COMMUNICATIONS"] ?: 0) >= 2 && (permissionLevels["CHAT"] ?: 0) >= 2,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                authService.publishAdminAnnouncement(announcementText)
                                announcementText = ""
                                notice = "Comunicado publicado."
                            } catch (t: Throwable) { error = t.message ?: "No se pudo publicar." }
                            finally { busy = false }
                        }
                    }
                ) { Text(if (busy) "Publicando…" else "Publicar comunicado") }
            } else if (busy) {
                CircularProgressIndicator()
            } else if (summary != null) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(summary!!.keys().asSequence().toList()) { key ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(key.replace('_', ' '), modifier = Modifier.weight(1f))
                                Text(summary!!.optString(key), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else if (rows != null) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(rows!!.length()) { index ->
                        val item = rows!!.optJSONObject(index) ?: JSONObject()
                        val isAccreditation = selected!!.title == "Acreditaciones"
                        val isSession = selected!!.title == "Sesiones y dispositivos"
                        val isFeedback = selected!!.title == "Errores y sugerencias"
                        val title = item.optString("specialty_name")
                            .ifBlank { item.optString("subject") }
                            .ifBlank { item.optString("action") }
                            .ifBlank { item.optString("device_label") }
                            .ifBlank { item.optString("username") }
                            .ifBlank { item.optString("display_name") }
                            .ifBlank { "Registro" }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(title, fontWeight = FontWeight.SemiBold)
                                if (isFeedback) {
                                    Text("Categoría: ${item.optString("category")} · Estado: ${item.optString("status")}")
                                    Text(item.optString("body"), style = MaterialTheme.typography.bodySmall)
                                    item.optString("admin_note").takeIf { it.isNotBlank() }?.let { Text("Nota interna: $it", style = MaterialTheme.typography.bodySmall) }
                                } else if (isAccreditation) {
                                    Text("Usuario: ${item.optString("username")} · Estado: ${if (item.isNull("revoked_at")) "Activa" else "Revocada"}")
                                    Text("Categoría: ${item.optString("category_name")} · Fecha: ${item.optString("accredited_at")}", style = MaterialTheme.typography.bodySmall)
                                } else if (isSession) {
                                    Text("Usuario: ${item.optString("username")} · Dispositivo: ${item.optString("device_label")}")
                                    Text("Última actividad: ${item.optString("last_seen_at")} · Revocada: ${!item.isNull("revoked_at")}", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    Text(item.toString(), style = MaterialTheme.typography.bodySmall)
                                }
                                if (isAccreditation && item.isNull("revoked_at") && (permissionLevels["ACCREDITATIONS"] ?: 0) >= 2) {
                                    OutlinedButton(onClick = { actionRow = item; actionReason = "" }, enabled = !busy) { Text("Revocar acreditación") }
                                }
                                if (isSession && item.isNull("revoked_at") && (permissionLevels["SESSIONS"] ?: 0) >= 2) {
                                    OutlinedButton(onClick = { actionRow = item; actionReason = "" }, enabled = !busy) { Text("Revocar sesión") }
                                }
                                if (isFeedback && (permissionLevels["FEEDBACK"] ?: 0) >= 2) {
                                    OutlinedButton(onClick = {
                                        actionRow = item
                                        feedbackStatus = item.optString("status", "open")
                                        feedbackNote = item.optString("admin_note")
                                    }, enabled = !busy) { Text("Actualizar seguimiento") }
                                }
                            }
                        }
                    }
                    if (rows!!.length() == 0) item { Text("No hay registros.") }
                }
            }
            if (!busy && !selected!!.announcement) {
                OutlinedButton(onClick = { load(selected!!) }, modifier = Modifier.fillMaxWidth()) { Text("Actualizar") }
            }
        }
    }

    actionRow?.let { row ->
        val feedbackAction = selected?.title == "Errores y sugerencias"
        AlertDialog(
            onDismissRequest = { if (!busy) actionRow = null },
            title = { Text(if (feedbackAction) "Seguimiento del reporte" else "Confirmar operación administrativa") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (feedbackAction) {
                        Text("Estado")
                        listOf("open", "in_progress", "resolved", "closed").forEach { status ->
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                RadioButton(selected = feedbackStatus == status, onClick = { feedbackStatus = status }, enabled = !busy)
                                Text(status.replace('_', ' '))
                            }
                        }
                        OutlinedTextField(value = feedbackNote, onValueChange = { feedbackNote = it },
                            label = { Text("Nota administrativa privada") }, minLines = 2, enabled = !busy)
                    } else {
                        Text("Esta acción tendrá efecto sobre los datos de desarrollo. Indica el motivo.")
                        OutlinedTextField(value = actionReason, onValueChange = { actionReason = it },
                            label = { Text("Motivo obligatorio") }, minLines = 2, enabled = !busy)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && (feedbackAction || actionReason.trim().length >= 3), onClick = {
                    busy = true
                    scope.launch {
                        try {
                            when {
                                feedbackAction -> authService.updateAdminFeedback(row.optString("id"), feedbackStatus, feedbackNote)
                                selected?.title == "Acreditaciones" -> authService.revokeAdminAccreditation(row.optString("id"), actionReason)
                                else -> authService.revokeAdminDeviceSession(row.optString("session_id"), actionReason)
                            }
                            notice = if (feedbackAction) "Seguimiento actualizado." else "Operación completada."
                            actionRow = null
                            load(selected!!)
                        } catch (t: Throwable) { error = t.message ?: "No se pudo completar la operación." }
                        finally { busy = false }
                    }
                }) { Text(if (busy) "Procesando…" else "Confirmar") }
            },
            dismissButton = { TextButton(onClick = { actionRow = null }, enabled = !busy) { Text("Cancelar") } }
        )
    }
}
