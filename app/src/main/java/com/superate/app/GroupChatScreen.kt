package com.superate.app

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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.data.chat.ChatRealtimeClient
import com.superate.app.data.chat.ChatRemoteDataSource
import com.superate.app.data.chat.ChatRepository
import com.superate.app.domain.chat.ChatMessage
import com.superate.app.domain.chat.ChatMessageRules
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import androidx.compose.runtime.snapshotFlow
import java.time.Duration
import java.time.Instant
import java.util.UUID

@Composable
fun GroupChatScreen(
    application: SuperateApplication,
    authService: SupabaseAuthService,
    isOfflineSession: Boolean,
    onBack: () -> Unit
) {
    val currentUserId = remember { authService.currentUserId().orEmpty() }
    val repository = remember(currentUserId) {
        ChatRepository(
            ownerUserId = currentUserId,
            remote = ChatRemoteDataSource(authService),
            cache = application.chatMessageCacheDao
        )
    }
    val messages by repository.observeLatest(200).collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var draft by rememberSaveable { mutableStateOf("") }
    var announcementDraft by rememberSaveable { mutableStateOf(false) }
    var pendingSendRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingSendFingerprint by rememberSaveable { mutableStateOf<String?>(null) }
    var replyingTo by remember { mutableStateOf<ChatMessage?>(null) }
    var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var unreadCount by remember { mutableStateOf(0L) }
    var canModerate by remember { mutableStateOf(false) }
    var realtimeConnected by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(false) }
    var olderCursor by remember { mutableStateOf<Long?>(null) }
    var loadingOlder by remember { mutableStateOf(false) }
    var initialPositioned by remember { mutableStateOf(false) }
    var scrollToBottomAfterUpdate by remember { mutableStateOf(false) }

    LaunchedEffect(repository, isOfflineSession) {
        if (!isOfflineSession) {
            runCatching {
                val page = repository.refreshLatest()
                olderCursor = page.nextOlderCursor
                hasMore = page.hasMore
                repository.markRead()
                unreadCount = repository.unreadCount()
            }.onFailure { error = it.message ?: "No se pudo cargar el chat." }
            canModerate = runCatching { authService.fetchChatPermissionLevel() >= 2 }.getOrDefault(false)
        } else {
            canModerate = false
            error = "Modo sin conexión: solo puedes consultar mensajes que ya estén guardados en este dispositivo."
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty() && (!initialPositioned || scrollToBottomAfterUpdate)) {
            listState.scrollToItem(messages.lastIndex)
            initialPositioned = true
            scrollToBottomAfterUpdate = false
        }
    }

    LaunchedEffect(repository, isOfflineSession) {
        if (!isOfflineSession) {
            snapshotFlow {
                val total = listState.layoutInfo.totalItemsCount
                total > 0 && listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index == total - 1
            }.distinctUntilChanged().collect { atBottom ->
                if (atBottom) {
                    runCatching { repository.markRead(); unreadCount = 0L }
                }
            }
        }
    }

    DisposableEffect(repository, isOfflineSession) {
        val realtime = if (isOfflineSession) null else ChatRealtimeClient().start(
            tokenProvider = { authService.chatSessionCredentials().accessToken },
            onChange = {
                scope.launch {
                    runCatching {
                        val wasAtBottom = listState.layoutInfo.totalItemsCount == 0 ||
                            listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index == listState.layoutInfo.totalItemsCount - 1
                        repository.refreshLatest()
                        if (wasAtBottom) {
                            kotlinx.coroutines.yield()
                            if (listState.layoutInfo.totalItemsCount > 0) listState.animateScrollToItem(listState.layoutInfo.totalItemsCount - 1)
                            repository.markRead()
                        }
                        unreadCount = repository.unreadCount()
                    }.onFailure { error = it.message ?: "Se perdió la sincronización del chat." }
                }
            },
            onConnectionState = { realtimeConnected = it }
        )
        onDispose { realtime?.close() }
    }

    fun runAction(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (failure: Exception) {
                error = failure.message ?: "No se pudo completar la operación."
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onBack) { Text("← Volver") }
            Column(horizontalAlignment = Alignment.End) {
                Text("Chat grupal", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (isOfflineSession) "Historial local" else if (realtimeConnected) "En tiempo real" else "Reconectando…",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (realtimeConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (unreadCount > 0) {
            Text("$unreadCount mensajes sin leer", style = MaterialTheme.typography.labelMedium)
        }
        if (hasMore && olderCursor != null) {
            OutlinedButton(
                onClick = {
                    val beforeIndex = listState.firstVisibleItemIndex
                    val beforeOffset = listState.firstVisibleItemScrollOffset
                    runAction {
                        loadingOlder = true
                        try {
                            val page = repository.loadOlder(olderCursor!!)
                            olderCursor = page.nextOlderCursor
                            hasMore = page.hasMore
                            kotlinx.coroutines.yield()
                            listState.scrollToItem(
                                (beforeIndex + page.messages.size).coerceAtMost((messages.size + page.messages.size - 1).coerceAtLeast(0)),
                                beforeOffset
                            )
                        } finally {
                            loadingOlder = false
                        }
                    }
                },
                enabled = !busy && !loadingOlder && !isOfflineSession
            ) { Text(if (loadingOlder) "Cargando…" else "Cargar mensajes anteriores") }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { it.id }) { message ->
                ChatMessageCard(
                    message = message,
                    ownMessage = message.authorUserId == currentUserId,
                    canModerate = canModerate,
                    busy = busy || isOfflineSession,
                    onReply = { replyingTo = message; editingMessage = null },
                    onEdit = {
                        editingMessage = message
                        replyingTo = null
                        draft = message.body.orEmpty()
                        announcementDraft = false
                    },
                    onDelete = { runAction { repository.delete(message.id) } },
                    onReact = { emoji -> runAction { repository.react(message.id, emoji) } },
                    onPin = {
                        runAction {
                            ChatRemoteDataSource(authService).setMessageFlags(
                                message.id, !message.isPinned, message.isAnnouncement
                            )
                            repository.refreshLatest()
                        }
                    },
                    onAnnouncement = {
                        runAction {
                            ChatRemoteDataSource(authService).setMessageFlags(
                                message.id, message.isPinned, !message.isAnnouncement
                            )
                            repository.refreshLatest()
                        }
                    },
                    onMute = {
                        runAction {
                            ChatRemoteDataSource(authService).setRestriction(
                                message.authorUserId,
                                Instant.now().plus(Duration.ofHours(24)).toString(),
                                false,
                                "Silenciado desde el chat"
                            )
                        }
                    },
                    onBlock = {
                        runAction {
                            ChatRemoteDataSource(authService).setRestriction(
                                message.authorUserId, null, true, "Bloqueado desde el chat"
                            )
                        }
                    },
                    onUnrestrict = {
                        runAction {
                            ChatRemoteDataSource(authService).setRestriction(
                                message.authorUserId, null, false, null
                            )
                        }
                    }
                )
            }
        }
        replyingTo?.let {
            Text("Respondiendo a @${it.authorUsername}", style = MaterialTheme.typography.labelMedium)
        }
        editingMessage?.let {
            Text("Editando mensaje #${it.id}", style = MaterialTheme.typography.labelMedium)
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it; error = null },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy && !isOfflineSession,
            label = { Text(if (editingMessage == null) "Escribe un mensaje" else "Editar mensaje") },
            maxLines = 4
        )
        if (canModerate && editingMessage == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = announcementDraft,
                    onCheckedChange = { announcementDraft = it },
                    enabled = !busy && !isOfflineSession
                )
                Text("Publicar como comunicado")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    val normalized = runCatching { ChatMessageRules.normalizeBody(draft) }
                    if (normalized.isFailure) {
                        error = normalized.exceptionOrNull()?.message
                    } else {
                        val normalizedBody = normalized.getOrThrow()
                        val editTarget = editingMessage
                        val replyId = replyingTo?.id
                        val fingerprint = "${replyId ?: ""}|$announcementDraft|$normalizedBody"
                        val requestId = if (editTarget == null) {
                            if (pendingSendFingerprint == fingerprint) pendingSendRequestId
                                ?: UUID.randomUUID().toString().also {
                                    pendingSendRequestId = it
                                    pendingSendFingerprint = fingerprint
                                }
                            else UUID.randomUUID().toString().also {
                                pendingSendRequestId = it
                                pendingSendFingerprint = fingerprint
                            }
                        } else null
                        runAction {
                            if (editTarget != null) {
                                repository.edit(editTarget.id, normalizedBody)
                            } else {
                                repository.send(normalizedBody, replyId, requestId!!, announcementDraft)
                                pendingSendRequestId = null
                                pendingSendFingerprint = null
                            }
                            draft = ""
                            announcementDraft = false
                            editingMessage = null
                            replyingTo = null
                            scrollToBottomAfterUpdate = true
                            repository.markRead()
                            unreadCount = repository.unreadCount()
                        }
                    }
                },
                enabled = !busy && !isOfflineSession && draft.isNotBlank()
            ) { Text(if (busy) "Enviando…" else if (editingMessage == null) "Enviar" else "Guardar") }
            if (editingMessage != null || replyingTo != null) {
                TextButton(onClick = { editingMessage = null; replyingTo = null; draft = "" }, enabled = !busy) {
                    Text("Cancelar")
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Spacer(modifier = Modifier.height(2.dp))
    }
}

@Composable
private fun ChatMessageCard(
    message: ChatMessage,
    ownMessage: Boolean,
    canModerate: Boolean,
    busy: Boolean,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReact: (String) -> Unit,
    onPin: () -> Unit,
    onAnnouncement: () -> Unit,
    onMute: () -> Unit,
    onBlock: () -> Unit,
    onUnrestrict: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    message.authorUsername + if (message.authorIsAdmin) " 👑" else "",
                    style = MaterialTheme.typography.titleSmall
                )
                message.badges.forEach { badge ->
                    val tint = runCatching { Color(android.graphics.Color.parseColor(badge.colorHex)) }
                        .getOrDefault(MaterialTheme.colorScheme.primary)
                    Text(badge.name, color = tint, style = MaterialTheme.typography.labelSmall)
                }
                if (message.isPinned) Text("📌", style = MaterialTheme.typography.labelSmall)
                if (message.isAnnouncement) Text("Comunicado", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
            }
            if (message.replyToId != null) {
                Text("Respuesta al mensaje #${message.replyToId}", style = MaterialTheme.typography.labelSmall)
            }
            Text(
                message.body ?: "Este mensaje fue eliminado.",
                style = MaterialTheme.typography.bodyMedium,
                color = if (message.isDeleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
            if (message.isEdited) Text("Editado", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                message.reactions.forEach { reaction ->
                    TextButton(onClick = { onReact(reaction.emoji) }, enabled = !busy) {
                        Text("${reaction.emoji} ${reaction.count}")
                    }
                }
                listOf("👍", "❤️", "😂", "👏", "🔥", "🎉", "🤔", "🙏", "😮").forEach { emoji ->
                    if (message.reactions.none { it.emoji == emoji }) {
                        TextButton(onClick = { onReact(emoji) }, enabled = !busy) { Text(emoji) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!message.isDeleted) TextButton(onClick = onReply, enabled = !busy) { Text("Responder") }
                if (ownMessage && ChatMessageRules.canEdit(message, message.authorUserId)) {
                    TextButton(onClick = onEdit, enabled = !busy) { Text("Editar") }
                }
                if (ownMessage || canModerate) {
                    TextButton(onClick = onDelete, enabled = !busy && !message.isDeleted) { Text("Eliminar") }
                }
                if (canModerate && !message.isDeleted) {
                    TextButton(onClick = onPin, enabled = !busy) { Text(if (message.isPinned) "Desfijar" else "Fijar") }
                    TextButton(onClick = onAnnouncement, enabled = false) {
                        Text("Comunicado solo al enviar")
                    }
                    if (!ownMessage && !message.authorIsAdmin) {
                        TextButton(onClick = onMute, enabled = !busy) { Text("Silenciar 24 h") }
                        TextButton(onClick = onBlock, enabled = !busy) { Text("Bloquear") }
                        TextButton(onClick = onUnrestrict, enabled = !busy) { Text("Quitar restricción") }
                    }
                }
            }
        }
    }
}
