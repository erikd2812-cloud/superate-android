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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Pair<AdminRegistrationRecord, String>?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        error = null
        try {
            permission = authService.fetchPermissionLevel("REGISTRATIONS")
            registrations = if (permission > 0) authService.fetchPendingRegistrations() else emptyList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "No se pudieron cargar los registros."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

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
        }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when {
            loading -> Text("Cargando registros…")
            permission == 0 -> Text("Tu cuenta no tiene permiso para revisar registros.", color = MaterialTheme.colorScheme.error)
            registrations.isEmpty() -> Text("No hay registros pendientes.")
            else -> {
                Text("Pendientes: ${registrations.size}", fontWeight = FontWeight.SemiBold)
                registrations.forEach { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(item.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (item.username.isNotBlank()) Text("@${item.username}", style = MaterialTheme.typography.bodySmall)
                            if (item.email.isNotBlank()) Text(item.email, style = MaterialTheme.typography.bodyMedium)
                            if (item.birthDate.isNotBlank()) Text("Nacimiento: ${item.birthDate}")
                            if (item.phone.isNotBlank()) Text("Teléfono: ${item.phone}")
                            Text("Enviado: ${item.submittedAt.take(10)}", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (permission >= 2) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { selected = item to "approved" }, enabled = !busy) { Text("Aprobar") }
                                    OutlinedButton(onClick = { selected = item to "rejected" }, enabled = !busy) { Text("Rechazar") }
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
            text = { Text(if (approve)
                "¿Confirmas que esta cuenta puede acceder a Supérate?"
                else "¿Confirmas rechazar este registro? La cuenta no obtendrá acceso aprobado.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            authService.reviewRegistration(item.userId, status)
                            selected = null
                            notice = if (approve) "Registro aprobado." else "Registro rechazado."
                            refresh()
                        } catch (failure: Exception) {
                            error = failure.message ?: "No se pudo procesar el registro."
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (busy) "Procesando…" else "Confirmar") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { selected = null }) { Text("Cancelar") } }
        )
    }
}
