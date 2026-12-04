package com.superate.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
    var showEdit by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf("") }
    var editBirthDate by remember { mutableStateOf("") }
    var editCountryCode by remember { mutableStateOf("") }
    var editPhone by remember { mutableStateOf("") }
    var auditHistory by remember { mutableStateOf<org.json.JSONArray?>(null) }
    var auditLoading by remember { mutableStateOf(false) }
    var auditError by remember { mutableStateOf<String?>(null) }
    var targetUserId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingPhotoUri by remember { mutableStateOf<Uri?>(null) }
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

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && targetUserId != null) pendingPhotoUri = uri
        else targetUserId = null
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
                            auditHistory = null
                            auditError = null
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
                            picker.launch(arrayOf("image/*"))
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
                    if (permission >= 2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = {
                                val profile = detail?.optJSONObject("user")
                                editName = profile?.optString("display_name").orEmpty().ifBlank { user.displayName }
                                editBirthDate = profile?.optString("birth_date").orEmpty().takeUnless { it == "null" }.orEmpty()
                                editCountryCode = profile?.optString("country_code").orEmpty().takeUnless { it == "null" }.orEmpty()
                                editPhone = profile?.optString("phone_number").orEmpty().takeUnless { it == "null" }.orEmpty()
                                showEdit = true
                            }) { Text("Editar datos") }
                            Text("El historial administrativo detallado no está disponible en Supérate Web.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (user.email.isNotBlank()) Text(user.email)
                    Text("Estado: ${user.status}")
                    Text("Rol: ${if (user.adminRole == "PRIMARY_ADMIN") "Administrador" else "Usuario"}")
                    if (detailLoading) Text("Cargando datos de cuenta e historial de especialidades…")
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
                        profile?.optString("suspended_until")?.takeIf { it.isNotBlank() && it != "null" }?.let { Text("Suspensión temporal hasta (UTC): ${it.replace("T", " ").take(19)}") }
                        Text("Especialidades acreditadas", fontWeight = FontWeight.SemiBold)
                        val accreditations = data.optJSONArray("accreditations")
                        if (accreditations == null || accreditations.length() == 0) Text("Sin acreditaciones registradas.")
                        else for (i in 0 until accreditations.length()) {
                            val item = accreditations.optJSONObject(i) ?: continue
                            val revoked = item.optString("revoked_at").let { it.isNotBlank() && it != "null" }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("• ${item.optString("specialty_name")} · ${item.optString("category_name")}")
                                    Text(if (revoked) "Revocada" else "Acreditada", style = MaterialTheme.typography.bodySmall,
                                        color = if (revoked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        Text("Historial de solicitudes", fontWeight = FontWeight.SemiBold)
                        val requests = data.optJSONArray("requests")
                        if (requests == null || requests.length() == 0) Text("Sin solicitudes registradas.")
                        else for (i in 0 until requests.length()) {
                            val item = requests.optJSONObject(i) ?: continue
                            Text("• ${item.optString("specialty_name")} · ${item.optString("status")} · ${item.optString("submitted_at").take(10)}")
                            item.optString("review_note").takeIf { it.isNotBlank() && it != "null" }?.let { Text("   Observación: $it", style = MaterialTheme.typography.bodySmall) }
                        }
                        Text("Sesiones y dispositivos", fontWeight = FontWeight.SemiBold)
                        Text("Supérate Web no ofrece actualmente gestión de dispositivos ni historial de sesiones.")
                        auditError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (auditLoading) Text("Cargando historial administrativo…")
                        auditHistory?.let { history ->
                            Text("Historial administrativo", fontWeight = FontWeight.SemiBold)
                            if (history.length() == 0) Text("Sin acciones administrativas registradas.")
                            else for (i in 0 until history.length()) {
                                val event = history.optJSONObject(i) ?: continue
                                Text("• ${event.optString("action")} · ${event.optString("created_at").replace("T", " ").take(16)}")
                                event.optString("note").takeIf { it.isNotBlank() && it != "null" }?.let {
                                    Text("   $it", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selected = null; detailPhoto = null; detail = null }) { Text("Cerrar") } }
        )
    }

    if (showEdit && selected != null) {
        val user = selected!!
        AlertDialog(
            onDismissRequest = { if (!busy) showEdit = false },
            title = { Text("Editar datos del usuario") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Solo se modifican nombre público, nacimiento y teléfono. El correo y el nombre de usuario no son editables aquí.")
                    OutlinedTextField(value = editName, onValueChange = { if (it.length <= 80) editName = it },
                        label = { Text("Nombre público") }, singleLine = true)
                    OutlinedTextField(value = editBirthDate, onValueChange = { if (it.length <= 10) editBirthDate = it },
                        label = { Text("Fecha de nacimiento (AAAA-MM-DD)") }, singleLine = true)
                    OutlinedTextField(value = editCountryCode, onValueChange = { if (it.length <= 5) editCountryCode = it },
                        label = { Text("Código de país (+1)") }, singleLine = true)
                    OutlinedTextField(value = editPhone, onValueChange = { if (it.length <= 25) editPhone = it },
                        label = { Text("Teléfono") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && editName.trim().length >= 2 &&
                    (editBirthDate.isBlank() || editBirthDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))), onClick = {
                    busy = true
                    scope.launch {
                        try {
                            authService.updateManagedUserProfile(user.userId, editName, editBirthDate, editCountryCode, editPhone)
                            showEdit = false
                            notice = "Datos actualizados."
                            users = authService.fetchManagedUsers()
                            detail = authService.fetchAdminUserProfileDetail(user.userId)
                            selected = users.firstOrNull { it.userId == user.userId } ?: user.copy(displayName = editName.trim())
                        } catch (failure: Exception) {
                            error = failure.message ?: "No se pudieron guardar los datos."
                        } finally { busy = false }
                    }
                }) { Text(if (busy) "Guardando…" else "Guardar cambios") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { showEdit = false }) { Text("Cancelar") } }
        )
    }
    pendingPhotoUri?.let { selectedUri ->
        ProfilePhotoEditorDialog(
            uri = selectedUri,
            onDismiss = { pendingPhotoUri = null; targetUserId = null },
            onSave = { photoBytes ->
                val target = targetUserId
                pendingPhotoUri = null
                if (target != null) {
                    scope.launch {
                        busy = true
                        error = null
                        notice = null
                        try {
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
