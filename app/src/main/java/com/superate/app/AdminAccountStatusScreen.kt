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
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.auth.UserProfileRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AdminAccountStatusScreen(
    authService: SupabaseAuthService,
    onBack: () -> Unit
) {
    var permission by remember { mutableIntStateOf(0) }
    var actorUserId by remember { mutableStateOf("") }
    var actorRole by remember { mutableStateOf("USER") }
    var users by remember { mutableStateOf<List<UserProfileRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Pair<UserProfileRecord, String>?>(null) }
    var reason by remember { mutableStateOf("") }
    var suspendedUntil by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        error = null
        try {
            permission = authService.fetchPermissionLevel("USERS")
            val actor = authService.fetchMyProfile()
            actorUserId = actor.userId
            actorRole = actor.adminRole
            users = if (permission > 0) authService.fetchManagedUsers() else emptyList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "No se pudieron cargar las cuentas."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }
    val manageable = users.filter {
        it.userId != actorUserId && it.status in setOf("approved", "suspended", "blocked") &&
            (it.adminRole != "OPERATIONS_ADMIN" || actorRole == "PRIMARY_ADMIN")
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Estados de cuenta", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Suspender o bloquear una cuenta revoca sus sesiones activas. Reactivarla no restaura sesiones anteriores.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack, enabled = !busy) { Text("Volver") }
            OutlinedButton(onClick = { scope.launch { refresh() } }, enabled = !loading && !busy) { Text("Actualizar") }
        }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when {
            loading -> Text("Cargando cuentas…")
            permission < 2 -> Text("Necesitas permiso de gestión de usuarios para cambiar estados.",
                color = MaterialTheme.colorScheme.error)
            manageable.isEmpty() -> Text("No hay cuentas aprobadas, suspendidas o bloqueadas.")
            else -> manageable.forEach { user ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(user.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("@${user.username} · ${user.status} · ${user.adminRole}",
                            style = MaterialTheme.typography.bodySmall)
                        if (user.adminRole != "PRIMARY_ADMIN") {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (user.status == "approved") {
                                    OutlinedButton(onClick = { reason = ""; suspendedUntil = ""; selected = user to "suspended" }, enabled = !busy) {
                                        Text("Suspender")
                                    }
                                    OutlinedButton(onClick = { reason = ""; suspendedUntil = ""; selected = user to "blocked" }, enabled = !busy) {
                                        Text("Bloquear")
                                    }
                                } else {
                                    Button(onClick = { reason = ""; suspendedUntil = ""; selected = user to "approved" }, enabled = !busy) {
                                        Text("Reactivar")
                                    }
                                }
                            }
                        } else {
                            Text("Cuenta principal protegida.", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    selected?.let { (user, targetStatus) ->
        val reactivating = targetStatus == "approved"
        AlertDialog(
            onDismissRequest = { if (!busy) selected = null },
            title = { Text(when (targetStatus) {
                "suspended" -> "Suspender cuenta"
                "blocked" -> "Bloquear cuenta"
                else -> "Reactivar cuenta"
            }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Cuenta: ${user.displayName} (@${user.username})")
                    if (!reactivating) {
                        Text("El usuario perderá sus sesiones activas y necesitará iniciar sesión nuevamente cuando se reactive.")
                        if (targetStatus == "suspended") {
                            OutlinedTextField(
                                value = suspendedUntil,
                                onValueChange = { if (it.length <= 20) suspendedUntil = it },
                                label = { Text("Finalización UTC (opcional)") },
                                supportingText = { Text("Formato: AAAA-MM-DDTHH:MM:SSZ. Vacío = suspensión indefinida.") },
                                singleLine = true
                            )
                        }
                        OutlinedTextField(
                            value = reason,
                            onValueChange = { if (it.length <= 500) reason = it },
                            label = { Text("Motivo obligatorio") },
                            supportingText = { Text("${reason.length}/500") },
                            minLines = 3,
                            maxLines = 5
                        )
                    } else {
                        Text("La cuenta volverá al estado aprobado. Las sesiones anteriores permanecerán revocadas.")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && (reactivating || reason.trim().length >= 3),
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                authService.setManagedUserStatus(
                                    user.userId, targetStatus, reason,
                                    suspendedUntil.trim().takeIf { targetStatus == "suspended" && it.isNotBlank() }
                                )
                                selected = null
                                notice = "Estado de cuenta actualizado."
                                refresh()
                            } catch (failure: Exception) {
                                error = failure.message ?: "No se pudo cambiar el estado."
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text(if (busy) "Procesando…" else "Confirmar") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { selected = null }) { Text("Cancelar") } }
        )
    }
}
