package com.superate.app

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.superate.app.auth.SupabaseAuthService
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun AdminCommunityDistinctionsScreen(
    authService: SupabaseAuthService,
    onBack: () -> Unit
) {
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var targetUserId by remember { mutableStateOf("") }
    var selectedBadgeId by remember { mutableStateOf("") }
    var badgeMenuExpanded by remember { mutableStateOf(false) }
    var revokeTarget by remember { mutableStateOf<Pair<String, Long>?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        loading = true
        error = null
        try {
            data = authService.fetchAdminCommunityBadges()
        } catch (failure: Exception) {
            error = failure.message ?: "No se pudieron cargar las distinciones."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val badges = data?.optJSONArray("badges") ?: JSONArray()
    val assignments = data?.optJSONArray("assignments") ?: JSONArray()
    val selectedBadge = (0 until badges.length())
        .mapNotNull { badges.optJSONObject(it) }
        .firstOrNull { it.optString("id") == selectedBadgeId }
    val selectedBadgeName = selectedBadge?.optString("name").orEmpty()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Distinciones", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Asigna o retira distintivos de reconocimiento comunitario. No son las insignias oficiales de especialidades.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack, enabled = !busy) { Text("Volver") }
            OutlinedButton(onClick = { scope.launch { refresh() } }, enabled = !loading && !busy) { Text("Actualizar") }
        }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Text("Asignar distinción", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = targetUserId,
            onValueChange = { targetUserId = it.trim() },
            label = { Text("ID del usuario") },
            placeholder = { Text("UUID del usuario") },
            singleLine = true,
            enabled = !busy && !loading,
            modifier = Modifier.fillMaxWidth()
        )
        androidx.compose.foundation.layout.Box {
            OutlinedButton(
                onClick = { badgeMenuExpanded = true },
                enabled = !busy && !loading && badges.length() > 0,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(selectedBadgeName.ifBlank { "Seleccionar distinción" })
            }
            DropdownMenu(
                expanded = badgeMenuExpanded,
                onDismissRequest = { badgeMenuExpanded = false }
            ) {
                for (index in 0 until badges.length()) {
                    val badge = badges.optJSONObject(index) ?: continue
                    DropdownMenuItem(
                        text = { Text(badge.optString("name")) },
                        onClick = {
                            selectedBadgeId = badge.optString("id")
                            badgeMenuExpanded = false
                        }
                    )
                }
            }
        }
        Button(
            onClick = {
                val badgeId = selectedBadgeId.toLongOrNull()
                if (badgeId != null && targetUserId.isNotBlank()) {
                    busy = true
                    error = null
                    notice = null
                    scope.launch {
                        try {
                            authService.assignAdminCommunityBadge(targetUserId, badgeId)
                            notice = "Distinción asignada."
                            targetUserId = ""
                            selectedBadgeId = ""
                            refresh()
                        } catch (failure: Exception) {
                            error = failure.message ?: "No se pudo asignar la distinción."
                        } finally {
                            busy = false
                        }
                    }
                }
            },
            enabled = !busy && !loading && targetUserId.isNotBlank() && selectedBadgeId.toLongOrNull() != null,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Procesando…" else "Asignar distinción") }

        Spacer(Modifier.height(8.dp))
        Text("Asignaciones actuales", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        when {
            loading -> Text("Cargando distinciones…")
            assignments.length() == 0 -> Text("No hay distinciones asignadas.")
            else -> {
                for (index in 0 until assignments.length()) {
                    val assignment = assignments.optJSONObject(index) ?: continue
                    val userId = assignment.optString("user_id")
                    val badgeId = assignment.optLong("badge_id")
                    val badgeName = (0 until badges.length())
                        .mapNotNull { badges.optJSONObject(it) }
                        .firstOrNull { it.optLong("id") == badgeId }
                        ?.optString("name")
                        .orEmpty()
                        .ifBlank { "Distinción #$badgeId" }
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(badgeName, fontWeight = FontWeight.SemiBold)
                            Text(userId, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "Asignada: ${assignment.optString("assigned_at").take(19).replace('T', ' ')}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = { revokeTarget = userId to badgeId },
                                enabled = !busy
                            ) { Text("Retirar distinción") }
                        }
                    }
                }
            }
        }
    }

    revokeTarget?.let { (userId, badgeId) ->
        AlertDialog(
            onDismissRequest = { if (!busy) revokeTarget = null },
            title = { Text("Retirar distinción") },
            text = { Text("¿Confirmas retirar esta distinción de la cuenta seleccionada?") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            authService.revokeAdminCommunityBadge(userId, badgeId)
                            revokeTarget = null
                            notice = "Distinción retirada."
                            refresh()
                        } catch (failure: Exception) {
                            error = failure.message ?: "No se pudo retirar la distinción."
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (busy) "Procesando…" else "Retirar") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { revokeTarget = null }) { Text("Cancelar") }
            }
        )
    }
}
