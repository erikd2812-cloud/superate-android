package com.superate.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max

private data class ProfilePhotoFilter(val name: String, val matrix: FloatArray?)

private val profilePhotoFilters = listOf(
    ProfilePhotoFilter("Original", null),
    ProfilePhotoFilter("Cálido", floatArrayOf(
        1.12f, 0f, 0f, 0f, 12f, 0f, 1.04f, 0f, 0f, 5f,
        0f, 0f, 0.88f, 0f, 0f, 0f, 0f, 0f, 1f, 0f
    )),
    ProfilePhotoFilter("Blanco y negro", ColorMatrix().apply { setSaturation(0f) }.array),
    ProfilePhotoFilter("Sepia", floatArrayOf(
        .393f, .769f, .189f, 0f, 0f, .349f, .686f, .168f, 0f, 0f,
        .272f, .534f, .131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f
    )),
    ProfilePhotoFilter("Vívido", floatArrayOf(
        1.25f, -.10f, -.10f, 0f, 0f, -.10f, 1.25f, -.10f, 0f, 0f,
        -.10f, -.10f, 1.25f, 0f, 0f, 0f, 0f, 0f, 1f, 0f
    ))
)

@Composable
internal fun ProfilePhotoEditorDialog(
    uri: Uri,
    onDismiss: () -> Unit,
    onSave: (ByteArray) -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var loadError by remember(uri) { mutableStateOf<String?>(null) }
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    var pan by remember(uri) { mutableStateOf(Offset.Zero) }
    var selectedFilter by remember(uri) { mutableIntStateOf(0) }
    var previewSize by remember(uri) { mutableStateOf(IntSize.Zero) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(uri) {
        try {
            bitmap = withContext(Dispatchers.IO) {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("No se pudo abrir la imagen seleccionada.")
                if (bytes.isEmpty()) throw IllegalStateException("El archivo seleccionado está vacío.")
                if (bytes.size > 30 * 1024 * 1024) throw IllegalStateException("La imagen original supera 30 MB.")
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalStateException("El archivo no es una imagen compatible.")
                var sample = 1
                while (max(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
                BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
                )
            }
            if (bitmap == null) loadError = "El archivo no es una imagen compatible."
        } catch (failure: Exception) {
            loadError = failure.message ?: "No se pudo cargar la imagen."
        }
    }

    Dialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 680.dp).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Editar foto de perfil", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Arrastra la imagen para encuadrarla. Usa dos dedos para acercar o alejar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (loadError != null) {
                    Text(loadError!!, color = MaterialTheme.colorScheme.error)
                } else if (bitmap == null) {
                    Box(Modifier.fillMaxWidth().height(280.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    val source = bitmap!!
                    Canvas(
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                            .onSizeChanged { previewSize = it }
                            .pointerInput(source) {
                                detectTransformGestures { _, panChange, zoomChange, _ ->
                                    zoom = (zoom * zoomChange).coerceIn(1f, 4f)
                                    pan += panChange
                                }
                            }
                    ) {
                        val fit = max(size.width / source.width, size.height / source.height)
                        val scale = fit * zoom
                        val matrix = Matrix().apply {
                            setScale(scale, scale)
                            postTranslate(
                                (size.width - source.width * scale) / 2f + pan.x,
                                (size.height - source.height * scale) / 2f + pan.y
                            )
                        }
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            profilePhotoFilters[selectedFilter].matrix?.let { colorFilter = ColorMatrixColorFilter(it) }
                        }
                        drawContext.canvas.nativeCanvas.drawBitmap(source, matrix, paint)
                    }
                    Text("Zoom", style = MaterialTheme.typography.labelLarge)
                    Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 1f..4f)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        profilePhotoFilters.forEachIndexed { index, filter ->
                            FilterChip(
                                selected = selectedFilter == index,
                                onClick = { selectedFilter = index },
                                label = { Text(filter.name) }
                            )
                        }
                    }
                    TextButton(onClick = { zoom = 1f; pan = Offset.Zero }) { Text("Restablecer encuadre") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancelar") }
                    Button(
                        onClick = {
                            val source = bitmap ?: return@Button
                            saving = true
                            val filter = profilePhotoFilters[selectedFilter]
                            val output = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
                            val fit = max(512f / source.width, 512f / source.height)
                            val scale = fit * zoom
                            val matrix = Matrix().apply {
                                setScale(scale, scale)
                                postTranslate(
                                    (512f - source.width * scale) / 2f + pan.x * (512f / previewSize.width.coerceAtLeast(1)),
                                    (512f - source.height * scale) / 2f + pan.y * (512f / previewSize.height.coerceAtLeast(1))
                                )
                            }
                            val canvas = android.graphics.Canvas(output)
                            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                filter.matrix?.let { colorFilter = ColorMatrixColorFilter(it) }
                            }
                            canvas.drawBitmap(source, matrix, paint)
                            val bytes = ByteArrayOutputStream().use { stream ->
                                output.compress(Bitmap.CompressFormat.JPEG, 88, stream)
                                stream.toByteArray()
                            }
                            output.recycle()
                            saving = false
                            onSave(bytes)
                        },
                        enabled = bitmap != null && loadError == null && !saving
                    ) { Text(if (saving) "Guardando…" else "Usar esta foto") }
                }
            }
        }
    }
}
