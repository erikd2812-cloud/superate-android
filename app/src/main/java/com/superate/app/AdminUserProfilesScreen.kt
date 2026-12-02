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
import java.io.ByteArrayOutputStream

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
    var targetUserId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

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
                    val source = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                        ?: throw IllegalStateException("No se pudo leer la imagen seleccionada.")
                    val ratio = minOf(1f, 1200f / maxOf(source.width, source.height))
                    val resized = if (ratio < 1f) Bitmap.createScaledBitmap(
                        source, (source.width * ratio).toInt().coerceAtLeast(1),
                        (source.height * ratio).toInt().coerceAtLeast(1), true
                    ) else source
                    val output = ByteArrayOutputStream()
                    if (!resized.compress(Bitmap.CompressFormat.JPEG, 86, output)) {
                        throw IllegalStateException("No se pudo procesar la imagen.")
                    }
                    val result = authService.uploadProfilePhoto(target, output.toByteArray(), "image/jpeg")
                    if (selected?.userId == target) {
                        val bytes = authService.downloadProfilePhoto(target)
                        detailPhoto = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    }
                    notice = if (result == "UNCHANGED") "La imagen ya era la foto actual; no se modificó el plazo." else "Foto del usuario actualizada."
                    if (resized !== source) resized.recycle()
                    if (source !== resized) source.recycle()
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
        if (busy && users.isEmpty()) {
            Text("Cargando usuarios…")
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(users, key = { it.userId }) { user ->
                    AdminUserProfileCard(
                        user = user,
                        authService = authService,
                        canManage = permission >= 2 && !busy,
                        onOpen = {
                            selected = user
                            scope.launch {
                                detailPhoto = runCatching {
                                    authService.downloadProfilePhoto(user.userId)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                                }.getOrNull()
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
            onDismissRequest = { if (!busy) { selected = null; detailPhoto = null } },
            title = { Text("Ficha de usuario") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (detailPhoto != null) {
                        Image(detailPhoto!!.asImageBitmap(), "Foto de ${user.displayName}",
                            Modifier.size(96.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    } else {
                        Text("Sin fotografía", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(user.displayName, fontWeight = FontWeight.SemiBold)
                    Text("@${user.username}")
                    Text("Estado: ${user.status}")
                    Text("Rol: ${user.adminRole}")
                }
            },
            confirmButton = { TextButton(onClick = { selected = null; detailPhoto = null }) { Text("Cerrar") } }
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onOpen) { Text("Ver ficha") }
                    if (canManage) TextButton(onClick = onChangePhoto) { Text("Cambiar foto") }
                }
            }
        }
    }
}
