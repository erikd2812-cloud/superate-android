package com.superate.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.auth.UserProfileRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val ADMIN_AREAS = listOf(
    "USERS", "REGISTRATIONS", "SPECIALTIES", "ACCREDITATIONS", "CHAT", "COMMUNICATIONS",
    "NOTIFICATIONS", "SESSIONS", "REPORTS", "RESOURCES", "AUDIT", "FEEDBACK"
)

@Composable
internal fun AdminPermissionsScreen(
    authService: SupabaseAuthService,
    onBack: () -> Unit
) {
    var permission by remember { mutableIntStateOf(0) }
    var actor by remember { mutableStateOf<UserProfileRecord?>(null) }
    var users by remember { mutableStateOf<List<UserProfileRecord>>(emptyList()) }
    var selectedUserId by remember { mutableStateOf<String?>(null) }
    var selectedRole by remember { mutableStateOf("USER") }
    var selectedArea by remember { mutableStateOf("CHAT") }
    var overrideMode by remember { mutableStateOf("DENY") }
    var maximumLevel by remember { mutableStateOf("NONE") }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var confirmRole by remember { mutableStateOf(false) }
    var confirmOverride by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        error = null
        try {
            permission = authService.fetchPermissionLevel("USERS")
            actor = authService.fetchMyProfile()
            users = if (permission >= 3) authService.fetchManagedUsers().filter {
                it.status == "approved" && it.adminRole != "PRIMARY_ADMIN" && it.userId != actor?.userId && (actor?.adminRole == "PRIMARY_ADMIN" || it.adminRole != "OPERATIONS_ADMIN")
            } else emptyList()
            if (selectedUserId == null || users.none { it.userId == selectedUserId }) {
                selectedUserId = users.firstOrNull()?.userId
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "No se pudieron cargar los permisos."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }
    val selectedUser = users.firstOrNull { it.userId == selectedUserId }
    val isPrimaryAdmin = actor?.adminRole == "PRIMARY_ADMIN"
    val roleOptions = if (isPrimaryAdmin) {
        listOf("USER", "VIEWER", "MODERATOR", "COMMUNICATIONS", "SPECIALTY_MANAGER", "OPERATIONS_ADMIN")
    } else {
        listOf("USER", "VIEWER", "MODERATOR", "COMMUNICATIONS", "SPECIALTY_MANAGER")
    }
    LaunchedEffect(selectedUser?.userId) {
        selectedRole = selectedUser?.adminRole?.takeIf { it in roleOptions } ?: "USER"
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Roles y permisos", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Los cambios se validan en Supabase. El administrador principal está protegido y los overrides solo pueden reducir permisos.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack, enabled = !busy) { Text("Volver") }
            OutlinedButton(onClick = { scope.launch { refresh() } }, enabled = !loading && !busy) { Text("Actualizar") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        when {
            loading -> Text("Cargando permisos…")
            permission < 3 -> Text("Necesitas nivel ADMINISTER en usuarios para gestionar roles.",
                color = MaterialTheme.colorScheme.error)
            actor == null -> Text("No se pudo verificar la cuenta administrativa.", color = MaterialTheme.colorScheme.error)
            users.isEmpty() -> Text("No hay otras cuentas aprobadas disponibles para administrar.")
            else -> {
                Text("Selecciona una cuenta", fontWeight = FontWeight.SemiBold)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(users, key = { it.userId }) { user ->
                        Card(Modifier.fillMaxWidth().clickable { selectedUserId = user.userId }) {
                            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                Text(user.displayName, fontWeight = FontWeight.SemiBold)
                                Text("@${user.username} · ${user.adminRole}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (user.userId == selectedUserId) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                selectedUser?.let { user ->
                    Text("Cuenta seleccionada: ${user.displayName} (@${user.username})",
                        style = MaterialTheme.typography.labelLarge)
                    Text("Asignación de rol", fontWeight = FontWeight.SemiBold)
                    AdminChoiceDropdown("Rol", selectedRole, roleOptions) { selectedRole = it }
                    Button(onClick = { confirmRole = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Guardar rol")
                    }
                    if (isPrimaryAdmin) {
                        Text("Restricción individual por área", fontWeight = FontWeight.SemiBold)
                        AdminChoiceDropdown("Área", selectedArea, ADMIN_AREAS) { selectedArea = it }
                        AdminChoiceDropdown("Tipo", overrideMode, listOf("DENY", "LIMIT")) {
                            overrideMode = it
                            if (it == "DENY") maximumLevel = "NONE"
                        }
                        if (overrideMode == "LIMIT") {
                            AdminChoiceDropdown("Nivel máximo", maximumLevel, listOf("NONE", "VIEW", "MANAGE", "ADMINISTER")) {
                                maximumLevel = it
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { confirmOverride = true }, enabled = !busy, modifier = Modifier.weight(1f)) {
                                Text("Aplicar")
                            }
                            OutlinedButton(onClick = { confirmClear = true }, enabled = !busy, modifier = Modifier.weight(1f)) {
                                Text("Quitar")
                            }
                        }
                    } else {
                        Text("Los límites individuales por área solo pueden modificarse desde la cuenta administradora principal.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (confirmRole && selectedUser != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmRole = false },
            title = { Text("Cambiar rol") },
            text = { Text("¿Asignar el rol $selectedRole a @${selectedUser.username}? Sus permisos efectivos cambiarán inmediatamente.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            authService.assignManagedUserRole(selectedUser.userId, selectedRole)
                            confirmRole = false
                            notice = "Rol actualizado."
                            refresh()
                        } catch (failure: Exception) {
                            error = failure.message ?: "No se pudo asignar el rol."
                        } finally { busy = false }
                    }
                }) { Text(if (busy) "Guardando…" else "Confirmar") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { confirmRole = false }) { Text("Cancelar") } }
        )
    }

    if (confirmOverride && selectedUser != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmOverride = false },
            title = { Text("Aplicar restricción") },
            text = { Text("¿Aplicar $overrideMode en $selectedArea con nivel máximo $maximumLevel para @${selectedUser.username}?") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            authService.setManagedPermissionOverride(
                                selectedUser.userId, selectedArea, overrideMode,
                                if (overrideMode == "DENY") "NONE" else maximumLevel
                            )
                            confirmOverride = false
                            notice = "Restricción guardada."
                        } catch (failure: Exception) {
                            error = failure.message ?: "No se pudo guardar la restricción."
                        } finally { busy = false }
                    }
                }) { Text(if (busy) "Guardando…" else "Confirmar") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { confirmOverride = false }) { Text("Cancelar") } }
        )
    }

    if (confirmClear && selectedUser != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmClear = false },
            title = { Text("Quitar restricción") },
            text = { Text("¿Quitar el override de $selectedArea para @${selectedUser.username}? Recuperará el permiso base de su rol en esa área.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            authService.clearManagedPermissionOverride(selectedUser.userId, selectedArea)
                            confirmClear = false
                            notice = "Restricción eliminada."
                        } catch (failure: Exception) {
                            error = failure.message ?: "No se pudo quitar la restricción."
                        } finally { busy = false }
                    }
                }) { Text(if (busy) "Procesando…" else "Quitar restricción") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { confirmClear = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun AdminChoiceDropdown(
    label: String,
    selected: String,
    options: List<String>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: $selected")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = { onSelect(option); expanded = false }
                )
            }
        }
    }
}
