package com.superate.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.data.notifications.AppNotification
import com.superate.app.data.notifications.NotificationRemoteDataSource
import kotlinx.coroutines.launch

@Composable
fun NotificationsScreen(
    authService: SupabaseAuthService,
    isOfflineSession: Boolean,
    isReadOnly: Boolean,
    onBack: () -> Unit,
    onOpenTarget: (String, String) -> Unit
) {
    val source = remember { NotificationRemoteDataSource(authService) }
    val readOnly = isOfflineSession || isReadOnly
    val scope = rememberCoroutineScope()
    var notifications by remember { mutableStateOf<List<AppNotification>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var unreadCount by remember { mutableStateOf(0) }

    fun refresh() {
        if (busy || isOfflineSession) return
        busy = true
        error = null
        scope.launch {
            try {
                notifications = source.loadLatest()
                unreadCount = source.unreadCount()
            } catch (failure: Exception) {
                error = failure.message ?: "No se pudieron cargar las notificaciones."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(isOfflineSession) {
        if (isOfflineSession) {
            notifications = emptyList()
            unreadCount = 0
            error = "Las notificaciones requieren conexión. Vuelve a conectarte para consultar la bandeja."
        } else {
            refresh()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Notificaciones", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            TextButtonCompat(onClick = onBack, label = "Volver")
        }
        if (isReadOnly && !isOfflineSession) Text("Cuenta en modo de solo lectura: puedes consultar, pero no marcar notificaciones como leídas.", color = MaterialTheme.colorScheme.error)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$unreadCount sin leer", style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(
                onClick = {
                    if (!busy && unreadCount > 0) {
                        busy = true
                        scope.launch {
                            try {
                                source.markAllRead()
                                notifications = notifications.map { it.copy(readAt = it.readAt ?: "read") }
                                unreadCount = 0
                            } catch (failure: Exception) {
                                error = failure.message ?: "No se pudieron marcar como leídas."
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
                enabled = !busy && unreadCount > 0 && !readOnly
            ) { Text("Marcar todo leído") }
        }
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (busy && notifications.isEmpty()) {
            Text("Cargando notificaciones…", style = MaterialTheme.typography.bodyMedium)
        } else if (notifications.isEmpty()) {
            Text("Todavía no tienes notificaciones.", style = MaterialTheme.typography.bodyMedium)
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(notifications, key = { it.id }) { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable(enabled = !busy && !isOfflineSession) {
                            scope.launch {
                                try {
                                    if (!isReadOnly && item.readAt == null) source.markRead(item.id)
                                    if (!isReadOnly) {
                                        notifications = notifications.map {
                                            if (it.id == item.id) it.copy(readAt = it.readAt ?: "read") else it
                                        }
                                        if (item.readAt == null) unreadCount = (unreadCount - 1).coerceAtLeast(0)
                                    }
                                    onOpenTarget(item.targetType, item.targetId)
                                } catch (failure: Exception) {
                                    error = failure.message ?: "No se pudo abrir la notificación."
                                }
                            }
                        }
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    item.title,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = if (item.readAt == null) FontWeight.Bold else FontWeight.Normal
                                )
                                if (item.readAt == null) {
                                    Text("●", color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(item.body, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(item.createdAt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                if (item.targetType == "chat_message") "Abrir chat" else "Abrir solicitudes",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
        if (!busy) {
            OutlinedButton(onClick = { refresh() }, enabled = !isOfflineSession, modifier = Modifier.fillMaxWidth()) {
                Text("Actualizar")
            }
        }
    }
}

@Composable
private fun TextButtonCompat(onClick: () -> Unit, label: String) {
    androidx.compose.material3.TextButton(onClick = onClick) { Text(label) }
}
