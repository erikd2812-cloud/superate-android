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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.AdminSpecialtyRequestRecord
import com.superate.app.auth.SupabaseAuthService
import kotlinx.coroutines.launch

@Composable
fun SpecialtyReviewScreen(authService: SupabaseAuthService, onBack: () -> Unit) {
    var permissionLevel by remember { mutableStateOf(0) }
    var requests by remember { mutableStateOf<List<AdminSpecialtyRequestRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var rejectTarget by remember { mutableStateOf<AdminSpecialtyRequestRecord?>(null) }
    var rejectNote by remember { mutableStateOf("") }
    var approveTarget by remember { mutableStateOf<AdminSpecialtyRequestRecord?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        message = null
        try {
            permissionLevel = authService.fetchAccreditationPermissionLevel()
            requests = if (permissionLevel > 0) authService.fetchPendingSpecialtyRequests() else emptyList()
        } catch (error: Exception) {
            message = error.message ?: "No se pudieron cargar las solicitudes."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Revisión de solicitudes", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Solicitudes de acreditación pendientes de revisión administrativa.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack, enabled = !busy) { Text("Volver") }
            OutlinedButton(onClick = { scope.launch { refresh() } }, enabled = !loading && !busy) {
                Text("Actualizar")
            }
        }
        when {
            loading -> Text("Cargando solicitudes…")
            permissionLevel == 0 -> Text(
                "Tu cuenta no tiene permiso para consultar esta sección.",
                color = MaterialTheme.colorScheme.error
            )
            requests.isEmpty() -> Text("No hay solicitudes pendientes.")
            else -> {
                Text("Pendientes: ${requests.size}", fontWeight = FontWeight.SemiBold)
                requests.forEach { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(item.specialtyName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(item.categoryName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(item.displayName.ifBlank { item.username.ifBlank { "Usuario" } })
                            if (item.username.isNotBlank()) Text("@${item.username}", style = MaterialTheme.typography.bodySmall)
                            Text("Solicitud #${item.requestId} · ${item.submittedAt.take(10)}", style = MaterialTheme.typography.bodySmall)
                            if (permissionLevel >= 2) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { approveTarget = item }, enabled = !busy) { Text("Aprobar") }
                                    OutlinedButton(onClick = { rejectTarget = item; rejectNote = "" }, enabled = !busy) { Text("Rechazar") }
                                }
                            } else {
                                Text("Permiso de solo lectura", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }

    approveTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { if (!busy) approveTarget = null },
            title = { Text("Aprobar especialidad") },
            text = { Text("¿Confirmas aprobar «${item.specialtyName}» para ${item.displayName.ifBlank { item.username }}? La acreditación se registrará en el servidor.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            authService.reviewSpecialtyRequest(item.requestId, "approved")
                            approveTarget = null
                            refresh()
                        } catch (error: Exception) {
                            message = error.message ?: "No se pudo aprobar la solicitud."
                        } finally { busy = false }
                    }
                }) { Text(if (busy) "Procesando…" else "Confirmar aprobación") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { approveTarget = null }) { Text("Cancelar") }
            }
        )
    }

    rejectTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { if (!busy) rejectTarget = null },
            title = { Text("Rechazar solicitud") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Especialidad: ${item.specialtyName}")
                    OutlinedTextField(
                        value = rejectNote,
                        onValueChange = { if (it.length <= 1000) rejectNote = it },
                        label = { Text("Motivo del rechazo (opcional)") },
                        supportingText = { Text("${rejectNote.length}/1000") },
                        minLines = 3,
                        maxLines = 5
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            authService.reviewSpecialtyRequest(item.requestId, "rejected", rejectNote.trim().takeIf { it.isNotBlank() })
                            rejectTarget = null
                            rejectNote = ""
                            refresh()
                        } catch (error: Exception) {
                            message = error.message ?: "No se pudo rechazar la solicitud."
                        } finally { busy = false }
                    }
                }) { Text(if (busy) "Procesando…" else "Confirmar rechazo") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { rejectTarget = null }) { Text("Cancelar") } }
        )
    }
}
