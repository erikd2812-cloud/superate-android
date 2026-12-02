package com.superate.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.auth.UserProfileRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun AdminUserProfilesScreen(
    authService: SupabaseAuthService,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf<List<UserProfileRecord>>(emptyList()) }
    var permission by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<UserProfileRecord?>(null) }
    var detailPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var targetUserId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("Todos") }
    var filterExpanded by remember { mutableStateOf(false) }

    val filteredUsers = users.filter { user ->
        val term = searchQuery.trim().lowercase()
        val matchesText = term.isBlank() ||
            user.displayName.lowercase().contains(term) ||
            user.username.lowercase().contains(term) ||
            user.email.lowercase().contains(term)
        val matchesStatus = statusFilter == "Todos" || user.status.equals(statusFilter, ignoreCase = true)
        matchesText && matchesStatus
    }

    suspend fun refresh() {
        busy = true
        error = null
        try {
            permission = authService.fetchUserManagementPermissionLevel()
            if (permission == 0) throw IllegalStateException("No tienes permiso para gestionar usuarios.")
            users = authService.fetchManagedUsers()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "No se pudo cargar la gestión de usuarios."
        } finally {
            busy = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = targetUserId
        if (uri != null && target != null) {
            scope.launch {
                busy = true
                error = null
                notice = null
                try {
                    val photoBytes = readProfilePhotoBytes(context.contentResolver, uri)
                    val result = authService.uploadProfilePhoto(target, photoBytes, "image/jpeg")
                    if (selected?.userId == target) {
                        val bytes = authService.downloadProfilePhoto(target)
                        detailPhoto = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    }
                    notice = if (result == "UNCHANGED") "La imagen ya era la foto actual; no se modificó el plazo." else "Foto del usuario actualizada."
                } catch (failure: Exception) {
                    error = failure.message ?: "No se pudo actualizar la fotografía."
                } finally {
                    targetUserId = null
                    busy = false
                }
            }
        } else {
            targetUserId = null
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Gestión de usuarios", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            TextButton(onClick = onBack, enabled = !busy) { Text("Volver") }
        }
        Text("Fotografías y fichas individuales. El chat grupal no muestra imágenes.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Buscar nombre, usuario o correo") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Box {
                OutlinedButton(onClick = { filterExpanded = true }) { Text(statusFilter) }
                DropdownMenu(expanded = filterExpanded, onDismissRequest = { filterExpanded = false }) {
                    listOf("Todos", "pending", "approved", "suspended", "blocked", "rejected").forEach { status ->
                        DropdownMenuItem(
                            text = { Text(if (status == "Todos") status else status.replaceFirstChar { it.uppercase() }) },
                            onClick = { statusFilter = status; filterExpanded = false }
                        )
                    }
                }
            }
        }
        if (busy && users.isEmpty()) {
            Text("Cargando usuarios…")
        } else {
            if (filteredUsers.isEmpty()) Text("No hay usuarios que coincidan con la búsqueda y el estado.")
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filteredUsers, key = { it.userId }) { user ->
                    AdminUserProfileCard(
                        user = user,
                        authService = authService,
                        canManage = permission >= 2 && !busy,
                        onOpen = {
                            selected = user
                            detail = null
                            detailError = null
                            detailLoading = true
                            scope.launch {
                                detailPhoto = runCatching {
                                    authService.downloadProfilePhoto(user.userId)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                                }.getOrNull()
                                try {
                                    detail = authService.fetchAdminUserProfileDetail(user.userId)
                                } catch (failure: Exception) {
                                    detailError = failure.message ?: "No se pudo cargar el detalle."
                                } finally {
                                    detailLoading = false
                                }
                            }
                        },
                        onChangePhoto = {
                            targetUserId = user.userId
                            picker.launch("image/*")
                        }
                    )
                }
            }
        }
    }

    selected?.let { user ->
        AlertDialog(
            onDismissRequest = { if (!busy) { selected = null; detailPhoto = null; detail = null } },
            title = { Text("Ficha de usuario") },
            text = {
                Column(
                    Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (detailPhoto != null) {
                        Image(detailPhoto!!.asImageBitmap(), "Foto de ${user.displayName}",
                            Modifier.size(96.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    } else {
                        Text("Sin fotografía", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(user.displayName, fontWeight = FontWeight.SemiBold)
                    Text("@${user.username}")
                    if (user.email.isNotBlank()) Text(user.email)
                    Text("Estado: ${user.status}")
                    Text("Rol: ${user.adminRole}")
                    if (detailLoading) Text("Cargando actividad, especialidades y dispositivos…")
                    detailError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    detail?.let { data ->
                        val profile = data.optJSONObject("user")
                        profile?.optString("birth_date")?.takeIf { it.isNotBlank() }?.let { Text("Nacimiento: $it") }
                        val phone = listOf(profile?.optString("country_code").orEmpty(), profile?.optString("phone_number").orEmpty())
                            .filter { it.isNotBlank() }.joinToString(" ")
                        if (phone.isNotBlank()) Text("Teléfono: $phone")
                        profile?.optString("created_at")?.takeIf { it.isNotBlank() }?.let { Text("Registro: ${it.take(10)}") }
                        data.optString("last_activity").takeIf { it.isNotBlank() && it != "null" }?.let { Text("Última actividad: ${it.replace("T", " ").take(16)}") }
                        profile?.optString("status_reason")?.takeIf { it.isNotBlank() }?.let { Text("Motivo del estado: $it") }
                        Text("Especialidades acreditadas", fontWeight = FontWeight.SemiBold)
                        val accreditations = data.optJSONArray("accreditations")
                        if (accreditations == null || accreditations.length() == 0) Text("Sin acreditaciones registradas.")
                        else for (i in 0 until accreditations.length()) {
                            val item = accreditations.optJSONObject(i) ?: continue
                            val revoked = item.optString("revoked_at").let { it.isNotBlank() && it != "null" }
                            Text("• ${item.optString("specialty_name")} · ${item.optString("category_name")} · ${if (revoked) "Revocada" else "Acreditada"}")
                        }
                        Text("Historial de solicitudes", fontWeight = FontWeight.SemiBold)
                        val requests = data.optJSONArray("requests")
                        if (requests == null || requests.length() == 0) Text("Sin solicitudes registradas.")
                        else for (i in 0 until requests.length()) {
                            val item = requests.optJSONObject(i) ?: continue
                            Text("• ${item.optString("specialty_name")} · ${item.optString("status")} · ${item.optString("submitted_at").take(10)}")
                            item.optString("review_note").takeIf { it.isNotBlank() && it != "null" }?.let { Text("   Observación: $it", style = MaterialTheme.typography.bodySmall) }
                        }
                        Text("Dispositivos y sesiones", fontWeight = FontWeight.SemiBold)
                        val sessions = data.optJSONArray("sessions")
                        if (sessions == null || sessions.length() == 0) Text("Sin sesiones registradas.")
                        else for (i in 0 until sessions.length()) {
                            val item = sessions.optJSONObject(i) ?: continue
                            val revoked = item.optString("revoked_at").let { it.isNotBlank() && it != "null" }
                            Text("• ${item.optString("device_label")} · ${if (revoked) "Revocada" else "Activa"} · última actividad ${item.optString("last_seen_at").replace("T", " ").take(16)}")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selected = null; detailPhoto = null; detail = null }) { Text("Cerrar") } }
        )
    }
}

@Composable
private fun AdminUserProfileCard(
    user: UserProfileRecord,
    authService: SupabaseAuthService,
    canManage: Boolean,
    onOpen: () -> Unit,
    onChangePhoto: () -> Unit
) {
    var bitmap by remember(user.userId) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(user.userId) {
        runCatching {
            val bytes = authService.downloadProfilePhoto(user.userId) ?: return@runCatching
            bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (bitmap != null) {
                Image(bitmap!!.asImageBitmap(), "Foto de ${user.displayName}",
                    Modifier.size(56.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            } else {
                Surface(Modifier.size(56.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Text(user.displayName.firstOrNull()?.uppercase() ?: "?")
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(user.displayName, fontWeight = FontWeight.SemiBold)
                Text("@${user.username} · ${user.status}", style = MaterialTheme.typography.bodySmall)
                if (user.email.isNotBlank()) Text(user.email, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onOpen) { Text("Ver ficha") }
                    if (canManage) TextButton(onClick = onChangePhoto) { Text("Cambiar foto") }
                }
            }
        }
    }
}
