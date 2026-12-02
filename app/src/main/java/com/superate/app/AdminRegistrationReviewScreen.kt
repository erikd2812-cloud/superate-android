package com.superate.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.AdminRegistrationRecord
import com.superate.app.auth.SupabaseAuthService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AdminRegistrationReviewScreen(
    authService: SupabaseAuthService,
    onBack: () -> Unit
) {
    var permission by remember { mutableIntStateOf(0) }
    var registrations by remember { mutableStateOf<List<AdminRegistrationRecord>>(emptyList()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Pair<AdminRegistrationRecord, String>?>(null) }
    var reviewNote by remember { mutableStateOf("") }
    var privateNote by remember { mutableStateOf("") }
    var batchStatus by remember { mutableStateOf<String?>(null) }
    var historyMode by remember { mutableStateOf(false) }
    var registrationHistory by remember { mutableStateOf<org.json.JSONArray?>(null) }
    var historyLoading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        error = null
        try {
            permission = authService.fetchPermissionLevel("REGISTRATIONS")
            registrations = if (permission > 0) authService.fetchPendingRegistrations() else emptyList()
            selectedIds = selectedIds.intersect(registrations.map { it.userId }.toSet())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "No se pudieron cargar los registros."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    fun submitSingle(item: AdminRegistrationRecord, status: String, note: String) {
        busy = true
        scope.launch {
            try {
                authService.reviewRegistration(item.userId, status, note.takeIf { status == "rejected" }, privateNote)
                selected = null
                reviewNote = ""
                privateNote = ""
                notice = if (status == "approved") "Registro aprobado." else "Registro rechazado y motivo guardado."
                refresh()
            } catch (failure: Exception) {
                error = failure.message ?: "No se pudo procesar el registro."
            } finally {
                busy = false
            }
        }
    }

    fun submitBatch(status: String, note: String) {
        val ids = selectedIds.toList()
        busy = true
        scope.launch {
            try {
                authService.reviewRegistrationsBatch(ids, status, note.takeIf { status == "rejected" }, privateNote)
                selectedIds = emptySet()
                batchStatus = null
                reviewNote = ""
                privateNote = ""
                notice = "Se procesaron ${ids.size} registros en una sola operación."
                refresh()
            } catch (failure: Exception) {
                error = failure.message ?: "No se pudo procesar el lote."
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Solicitudes de registro", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Revisa las cuentas nuevas antes de autorizar su acceso a Supérate.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack, enabled = !busy) { Text("Volver") }
            OutlinedButton(onClick = { scope.launch { refresh() } }, enabled = !loading && !busy) { Text("Actualizar") }
            if (permission > 0) OutlinedButton(onClick = {
                if (historyMode) {
                    historyMode = false
                } else {
                    historyMode = true
                    historyLoading = true
                    scope.launch {
                        try { registrationHistory = authService.fetchAdminRegistrationHistory() }
                        catch (failure: Exception) { error = failure.message ?: "No se pudo cargar el historial." }
                        finally { historyLoading = false }
                    }
                }
            }, enabled = !busy) { Text(if (historyMode) "Pendientes" else "Historial") }
        }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when {
            loading -> Text("Cargando registros…")
            permission == 0 -> Text("Tu cuenta no tiene permiso para revisar registros.", color = MaterialTheme.colorScheme.error)
            historyMode && historyLoading -> Text("Cargando historial…")
            historyMode && registrationHistory == null -> Text("No se pudo cargar el historial. Pulsa Historial para reintentar.")
            historyMode -> {
                val history = registrationHistory ?: org.json.JSONArray()
                Text("Registros revisados: ${history.length()}", fontWeight = FontWeight.SemiBold)
                if (history.length() == 0) Text("Todavía no hay registros revisados.")
                else for (i in 0 until history.length()) {
                    val item = history.optJSONObject(i) ?: continue
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.optString("display_name"), fontWeight = FontWeight.SemiBold)
                            Text("@${item.optString("username")} · decisión: ${item.optString("review_decision").removePrefix("REGISTRATION_").lowercase()} · cuenta: ${item.optString("current_status")}")
                            Text(item.optString("email"), style = MaterialTheme.typography.bodySmall)
                            Text("Enviado: ${item.optString("submitted_at").take(10)} · Revisado: ${item.optString("reviewed_at").take(10)}",
                                style = MaterialTheme.typography.bodySmall)
                            Text("Revisó: ${item.optString("reviewer_name")}", style = MaterialTheme.typography.bodySmall)
                            item.optString("review_note").takeIf { it.isNotBlank() && it != "null" }?.let { Text("Motivo: $it") }
                            item.optString("private_note").takeIf { it.isNotBlank() && it != "null" }?.let { Text("Observación privada: $it", style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
            registrations.isEmpty() -> Text("No hay registros pendientes.")
            else -> {
                Text("Pendientes: ${registrations.size}", fontWeight = FontWeight.SemiBold)
                if (permission >= 2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { selectedIds = registrations.take(100).map { it.userId }.toSet() }, enabled = !busy) {
                            Text("Seleccionar hasta 100")
                        }
                        TextButton(onClick = { selectedIds = emptySet() }, enabled = !busy) { Text("Limpiar") }
                    }
                    if (selectedIds.isNotEmpty()) {
                        Text("Seleccionados: ${selectedIds.size}/100", fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { batchStatus = "approved"; reviewNote = ""; privateNote = "" }, enabled = !busy) {
                                Text("Aprobar seleccionados")
                            }
                            OutlinedButton(onClick = { batchStatus = "rejected"; reviewNote = ""; privateNote = "" }, enabled = !busy) {
                                Text("Rechazar seleccionados")
                            }
                        }
                    }
                }
                registrations.forEach { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    if (item.username.isNotBlank()) Text("@${item.username}", style = MaterialTheme.typography.bodySmall)
                                }
                                if (permission >= 2) {
                                    Checkbox(
                                        checked = item.userId in selectedIds,
                                        onCheckedChange = { checked ->
                                            selectedIds = if (checked && selectedIds.size < 100) selectedIds + item.userId
                                                else if (checked) selectedIds
                                                else selectedIds - item.userId
                                            if (checked && selectedIds.size >= 100) error = "El máximo por lote es de 100 registros."
                                        },
                                        enabled = !busy
                                    )
                                }
                            }
                            if (item.email.isNotBlank()) Text(item.email)
                            if (item.birthDate.isNotBlank()) Text("Nacimiento: ${item.birthDate}")
                            if (item.phone.isNotBlank()) Text("Teléfono: ${item.phone}")
                            Text("Enviado: ${item.submittedAt.take(10)}", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (permission >= 2) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { reviewNote = ""; privateNote = ""; selected = item to "approved" }, enabled = !busy) { Text("Aprobar") }
                                    OutlinedButton(onClick = { reviewNote = ""; privateNote = ""; selected = item to "rejected" }, enabled = !busy) { Text("Rechazar") }
                                }
                            } else {
                                Text("Permiso de solo lectura", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    selected?.let { (item, status) ->
        val approve = status == "approved"
        AlertDialog(
            onDismissRequest = { if (!busy) selected = null },
            title = { Text(if (approve) "Aprobar registro" else "Rechazar registro") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (approve) "¿Confirmas que esta cuenta puede acceder a Supérate?"
                    else "El motivo quedará registrado y se enviará al usuario.")
                    if (!approve) OutlinedTextField(
                        value = reviewNote, onValueChange = { if (it.length <= 500) reviewNote = it },
                        label = { Text("Motivo de rechazo (obligatorio)") },
                        supportingText = { Text("${reviewNote.length}/500") }, minLines = 3
                    )
                    OutlinedTextField(
                        value = privateNote, onValueChange = { if (it.length <= 1000) privateNote = it },
                        label = { Text("Observación privada (solo administradores)") },
                        supportingText = { Text("${privateNote.length}/1000") }, minLines = 2
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && (approve || reviewNote.trim().length >= 3), onClick = {
                    submitSingle(item, status, reviewNote)
                }) { Text(if (busy) "Procesando…" else "Confirmar") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { selected = null }) { Text("Cancelar") } }
        )
    }

    batchStatus?.let { status ->
        val approve = status == "approved"
        AlertDialog(
            onDismissRequest = { if (!busy) batchStatus = null },
            title = { Text(if (approve) "Aprobar registros seleccionados" else "Rechazar registros seleccionados") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Se procesarán ${selectedIds.size} cuentas en una sola transacción. Si una falla, no se aplicará ninguna.")
                    if (!approve) OutlinedTextField(
                        value = reviewNote, onValueChange = { if (it.length <= 500) reviewNote = it },
                        label = { Text("Motivo común (obligatorio)") },
                        supportingText = { Text("${reviewNote.length}/500") }, minLines = 3
                    )
                    OutlinedTextField(
                        value = privateNote, onValueChange = { if (it.length <= 1000) privateNote = it },
                        label = { Text("Observación privada del lote (solo administradores)") },
                        supportingText = { Text("${privateNote.length}/1000") }, minLines = 2
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && selectedIds.isNotEmpty() && (approve || reviewNote.trim().length >= 3),
                    onClick = { submitBatch(status, reviewNote) }) {
                    Text(if (busy) "Procesando…" else "Confirmar lote")
                }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { batchStatus = null }) { Text("Cancelar") } }
        )
    }
}
