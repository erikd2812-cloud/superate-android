package com.superate.app

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.data.remote.ApprovedCommunityUser
import com.superate.app.data.remote.CommunityBadge
import com.superate.app.data.remote.CommunityBadgeAssignment
import com.superate.app.data.remote.SupabaseCommunityBadgeRemoteDataSource
import kotlinx.coroutines.launch

@Composable
internal fun CommunityBadgesSection(
    application: SuperateApplication,
    userId: String,
    isPrimaryAdmin: Boolean,
    canManage: Boolean,
    isOnline: Boolean
) {
    val remote = application.communityBadgeRemote
    val scope = rememberCoroutineScope()
    var myAssignments by remember(userId) { mutableStateOf<List<CommunityBadgeAssignment>>(emptyList()) }
    var allBadges by remember { mutableStateOf<List<CommunityBadge>>(emptyList()) }
    var approvedUsers by remember { mutableStateOf<List<ApprovedCommunityUser>>(emptyList()) }
    var selectedUser by remember { mutableStateOf<ApprovedCommunityUser?>(null) }
    var selectedAssignments by remember { mutableStateOf<List<CommunityBadgeAssignment>>(emptyList()) }
    var targetUsername by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var newColor by remember { mutableStateOf("#3978D4") }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }

    fun showResult(text: String, error: Boolean = false) {
        message = text
        messageIsError = error
    }

    suspend fun refreshOwn() {
        myAssignments = remote?.fetchMyBadges(userId).orEmpty()
    }

    suspend fun refreshAdmin() {
        if (!isPrimaryAdmin || remote == null) return
        allBadges = remote.fetchAllBadges()
        approvedUsers = remote.fetchApprovedUsers()
        selectedUser?.let { selectedAssignments = remote.fetchAssignments(it.userId) }
    }

    LaunchedEffect(userId, remote, isOnline) {
        if (isOnline && remote != null) runCatching { refreshOwn() }
            .onFailure { showResult("No se pudieron cargar tus distintivos.", true) }
    }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Insignias y distintivos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

        if (isPrimaryAdmin) {
            CommunityBadgeChip(
                text = "👑 Administrador principal",
                color = "#D6A52B"
            )
            Text(
                "La corona identifica exclusivamente al administrador principal. No se asigna, edita ni elimina.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (myAssignments.isEmpty()) {
            Text(
                if (isPrimaryAdmin) "No tienes distintivos comunitarios asignados."
                else "Todavía no tienes distintivos asignados.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            myAssignments.forEach { assignment ->
                assignment.badge?.let { badge ->
                    CommunityBadgeChip(text = badge.name, color = badge.color)
                }
            }
        }

        if (isPrimaryAdmin) {
            Spacer(Modifier.height(8.dp))
            Text("Administrar distintivos comunitarios", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "Crea, modifica, elimina y asigna uno o varios distintivos a usuarios aprobados. No conceden permisos ni privilegios.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("Nombre del distintivo") },
                singleLine = true,
                enabled = canManage && !loading,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = newColor,
                onValueChange = { newColor = it },
                label = { Text("Color hexadecimal (#RRGGBB)") },
                singleLine = true,
                enabled = canManage && !loading,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = canManage && !loading && newName.trim().length in 2..30 &&
                    Regex("^#[0-9A-Fa-f]{6}$").matches(newColor),
                onClick = {
                    val service = remote ?: return@Button
                    loading = true
                    scope.launch {
                        try {
                            service.createBadge(newName, newColor)
                            newName = ""
                            refreshAdmin()
                            showResult("Distintivo creado.")
                        } catch (error: Exception) {
                            showResult(error.message ?: "No se pudo crear el distintivo.", true)
                        } finally { loading = false }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Crear distintivo") }

            Spacer(Modifier.height(6.dp))
            Text("Asignación a usuarios", fontWeight = FontWeight.Medium)
            OutlinedTextField(
                value = targetUsername,
                onValueChange = { targetUsername = it; selectedUser = null; selectedAssignments = emptyList() },
                label = { Text("Nombre de usuario aprobado") },
                singleLine = true,
                enabled = canManage && !loading,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                enabled = canManage && !loading && targetUsername.isNotBlank(),
                onClick = {
                    val match = approvedUsers.firstOrNull {
                        it.username.equals(targetUsername.trim(), ignoreCase = true)
                    }
                    selectedUser = match
                    if (match == null) showResult("No se encontró un usuario aprobado con ese nombre.", true)
                    else {
                        loading = true
                        scope.launch {
                            try {
                                selectedAssignments = remote?.fetchAssignments(match.userId).orEmpty()
                                showResult("Usuario seleccionado: @${match.username}.")
                            } catch (error: Exception) {
                                showResult(error.message ?: "No se pudieron consultar sus distintivos.", true)
                            } finally { loading = false }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Buscar usuario") }

            selectedUser?.let { target ->
                Text("Usuario: @${target.username} · ${target.label}", fontWeight = FontWeight.Medium)
                if (selectedAssignments.isEmpty()) {
                    Text("Este usuario no tiene distintivos asignados.", style = MaterialTheme.typography.bodySmall)
                } else {
                    selectedAssignments.forEach { assignment ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            assignment.badge?.let { CommunityBadgeChip(it.name, it.color) }
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                enabled = canManage && !loading,
                                onClick = {
                                    loading = true
                                    scope.launch {
                                        try {
                                            remote?.unassignBadge(target.userId, assignment.badgeId)
                                            selectedAssignments = remote?.fetchAssignments(target.userId).orEmpty()
                                            refreshOwn()
                                            showResult("Distintivo retirado.")
                                        } catch (error: Exception) {
                                            showResult(error.message ?: "No se pudo retirar el distintivo.", true)
                                        } finally { loading = false }
                                    }
                                }
                            ) { Text("Retirar") }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Distintivos disponibles", fontWeight = FontWeight.Medium)
            if (allBadges.isEmpty()) {
                Text("No hay distintivos creados.", style = MaterialTheme.typography.bodySmall)
            }
            allBadges.forEach { badge ->
                AdminCommunityBadgeRow(
                    badge = badge,
                    enabled = canManage && !loading,
                    canAssign = selectedUser != null,
                    onSave = { name, color ->
                        loading = true
                        scope.launch {
                            try {
                                remote?.updateBadge(badge.id, name, color)
                                refreshAdmin()
                                showResult("Distintivo actualizado.")
                            } catch (error: Exception) {
                                showResult(error.message ?: "No se pudo actualizar el distintivo.", true)
                            } finally { loading = false }
                        }
                    },
                    onDelete = {
                        loading = true
                        scope.launch {
                            try {
                                remote?.deleteBadge(badge.id)
                                refreshAdmin()
                                refreshOwn()
                                showResult("Distintivo eliminado y retirado de todas las asignaciones.")
                            } catch (error: Exception) {
                                showResult(error.message ?: "No se pudo eliminar el distintivo.", true)
                            } finally { loading = false }
                        }
                    },
                    onAssign = {
                        val target = selectedUser
                        if (target != null) {
                            loading = true
                            scope.launch {
                                try {
                                    remote?.assignBadge(target.userId, badge.id)
                                    selectedAssignments = remote?.fetchAssignments(target.userId).orEmpty()
                                    refreshOwn()
                                    showResult("Distintivo asignado a @${target.username}.")
                                } catch (error: Exception) {
                                    showResult(error.message ?: "No se pudo asignar el distintivo.", true)
                                } finally { loading = false }
                            }
                        }
                    }
                )
            }
            LaunchedEffect(isPrimaryAdmin, canManage, isOnline) {
                if (isPrimaryAdmin && isOnline && remote != null) {
                    runCatching { refreshAdmin() }
                        .onFailure { showResult(it.message ?: "No se pudo cargar la administración de distintivos.", true) }
                }
            }
        }

        message?.let {
            Text(
                it,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun AdminCommunityBadgeRow(
    badge: CommunityBadge,
    enabled: Boolean,
    canAssign: Boolean,
    onSave: (String, String) -> Unit,
    onDelete: () -> Unit,
    onAssign: () -> Unit
) {
    var name by remember(badge.id, badge.name) { mutableStateOf(badge.name) }
    var color by remember(badge.id, badge.color) { mutableStateOf(badge.color) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CommunityBadgeChip(badge.name, badge.color)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nombre") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = color,
                onValueChange = { color = it },
                label = { Text("Color #RRGGBB") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    enabled = enabled && name.trim().length in 2..30 &&
                        Regex("^#[0-9A-Fa-f]{6}$").matches(color) &&
                        (name != badge.name || color != badge.color),
                    onClick = { onSave(name, color) },
                    modifier = Modifier.weight(1f)
                ) { Text("Guardar") }
                OutlinedButton(enabled = enabled, onClick = onDelete, modifier = Modifier.weight(1f)) {
                    Text("Eliminar")
                }
            }
            Button(enabled = enabled && canAssign, onClick = onAssign, modifier = Modifier.fillMaxWidth()) {
                Text("Asignar al usuario seleccionado")
            }
        }
    }
}

@Composable
private fun CommunityBadgeChip(text: String, color: String) {
    val fallback = MaterialTheme.colorScheme.secondaryContainer
    val parsed = remember(color, fallback) {
        runCatching { Color(AndroidColor.parseColor(color)) }
            .getOrDefault(fallback)
    }
    Surface(
        color = parsed.copy(alpha = 0.16f),
        contentColor = parsed,
        shape = RoundedCornerShape(50),
        modifier = Modifier.padding(vertical = 3.dp)
    ) {
        Text(
            text = text,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}
