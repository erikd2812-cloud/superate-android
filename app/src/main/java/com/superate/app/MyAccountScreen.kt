package com.superate.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

@Composable
internal fun MyAccountScreen(
    authService: SupabaseAuthService,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<com.superate.app.auth.UserProfileRecord?>(null) }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var hasPhoto by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        busy = true
        error = null
        try {
            profile = authService.fetchMyProfile()
            val bytes = authService.downloadProfilePhoto(profile!!.userId)
            photo = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            hasPhoto = photo != null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "No se pudo cargar tu cuenta."
        } finally {
            busy = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                error = null
                notice = null
                try {
                    val source = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                        ?: throw IllegalStateException("No se pudo leer la imagen seleccionada.")
                    val maxSide = 1200
                    val ratio = minOf(1f, maxSide.toFloat() / maxOf(source.width, source.height))
                    val resized = if (ratio < 1f) Bitmap.createScaledBitmap(
                        source, (source.width * ratio).toInt().coerceAtLeast(1),
                        (source.height * ratio).toInt().coerceAtLeast(1), true
                    ) else source
                    val output = ByteArrayOutputStream()
                    if (!resized.compress(Bitmap.CompressFormat.JPEG, 86, output)) {
                        throw IllegalStateException("No se pudo procesar la imagen.")
                    }
                    val result = authService.uploadProfilePhoto(
                        profile?.userId ?: throw IllegalStateException("No se ha cargado tu cuenta."),
                        output.toByteArray(),
                        "image/jpeg"
                    )
                    refresh()
                    notice = if (result == "UNCHANGED") "La imagen ya era tu foto actual; no se consumió el cambio." else "Foto de perfil actualizada."
                    if (resized !== source) resized.recycle()
                    if (source !== resized) source.recycle()
                } catch (failure: Exception) {
                    error = failure.message ?: "No se pudo actualizar la foto."
                } finally {
                    busy = false
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Mi cuenta", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            TextButton(onClick = onBack, enabled = !busy) { Text("Volver") }
        }
        if (photo != null) {
            Image(
                bitmap = photo!!.asImageBitmap(),
                contentDescription = "Tu foto de perfil",
                modifier = Modifier.size(112.dp).clip(CircleShape),
                contentScale = ContentScale.Crop
            )
        } else {
            Surface(Modifier.size(112.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                    Text(profile?.displayName?.firstOrNull()?.uppercase() ?: "?", style = MaterialTheme.typography.headlineLarge)
                }
            }
        }
        profile?.let {
            Text(it.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("@${it.username}", style = MaterialTheme.typography.bodyMedium)
            Text("Estado: ${it.status}", style = MaterialTheme.typography.bodySmall)
        } ?: Text("Cargando los datos de tu cuenta…")
        Button(onClick = { picker.launch("image/*") }, enabled = !busy && profile != null) {
            Text(if (busy) "Procesando…" else if (hasPhoto) "Cambiar foto" else "Añadir foto")
        }
        if (hasPhoto) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        notice = null
                        try {
                            authService.removeProfilePhoto(profile!!.userId)
                            photo = null
                            hasPhoto = false
                            notice = "Foto eliminada."
                        } catch (failure: Exception) {
                            error = failure.message ?: "No se pudo eliminar la foto."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy
            ) { Text("Eliminar foto") }
        }
        Text(
            "Puedes cambiar tu foto una vez cada 30 días. Si seleccionas exactamente la misma imagen, no se consume el cambio. La foto anterior se elimina al sustituirla.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
internal fun HomeProfilePhoto(authService: SupabaseAuthService) {
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(authService) {
        runCatching {
            val id = authService.currentUserId() ?: return@runCatching
            val bytes = authService.downloadProfilePhoto(id) ?: return@runCatching
            bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = "Foto de perfil",
            modifier = Modifier.size(52.dp).clip(CircleShape),
            contentScale = ContentScale.Crop
        )
    }
}
