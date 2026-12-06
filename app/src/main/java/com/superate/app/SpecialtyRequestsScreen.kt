package com.superate.app

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.domain.model.SpecialtyRequestStatus
import kotlinx.coroutines.launch

@Composable
fun SpecialtyRequestsScreen(
    application: SuperateApplication,
    userId: String,
    isOffline: Boolean,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val catalog by application.specialtyRepository.observeCatalog().collectAsState(initial = emptyList())
    val accredited by application.specialtyAccreditationCache.observeForUser(userId).collectAsState(initial = emptyList())
    val accreditedCodes = remember(accredited) { accredited.map { it.code }.toSet() }
    var selectedCodes by remember { mutableStateOf(setOf<String>()) }
    var pendingCodes by remember { mutableStateOf(setOf<String>()) }
    var history by remember { mutableStateOf(emptyList<com.superate.app.domain.model.SpecialtyRequest>()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    val remote = application.specialtyProgressRemote

    suspend fun refresh() {
        loading = true
        try {
            val source = remote ?: throw IllegalStateException("El servicio de solicitudes no está configurado.")
            history = source.fetchRequests(userId)
            pendingCodes = history.filter { it.status == SpecialtyRequestStatus.PENDING }.map { it.specialtyCode }.toSet()
            selectedCodes = selectedCodes - pendingCodes - accreditedCodes
            message = null
        } catch (error: Exception) {
            message = error.message ?: "No se pudo actualizar el historial."
            isError = true
        } finally {
            loading = false
        }
    }

    LaunchedEffect(userId, remote, isOffline) {
        if (!isOffline) refresh()
    }

    val selectedSpecialties = catalog.filter { it.code in selectedCodes }
    val blockedCodes = selectedSpecialties.filter { specialty ->
        specialty.prerequisiteCodes.any { it !in accreditedCodes }
    }.map { it.code }.toSet()

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        TextButton(onClick = onBack) { Text("← Volver a mi cuenta") }
        Text("Solicitudes de especialidades", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Selecciona hasta 20 especialidades. Los requisitos previos deben estar acreditados.")
        if (isOffline) {
            Text("Sin conexión: puedes consultar la copia de acreditaciones, pero enviar solicitudes requiere Internet.", color = MaterialTheme.colorScheme.error)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Seleccionadas: ${selectedCodes.size}/20")
            TextButton(onClick = { scope.launch { refresh() } }, enabled = !loading && !isOffline) { Text("Actualizar historial") }
        }
        message?.let { Text(it, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(catalog, key = { it.code }) { specialty ->
                val isAccredited = specialty.code in accreditedCodes
                val isPending = specialty.code in pendingCodes
                val missing = specialty.prerequisiteCodes.filter { it !in accreditedCodes }
                val checked = specialty.code in selectedCodes
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { value ->
                                if (value) {
                                    if (selectedCodes.size < 20 && !isAccredited && !isPending && missing.isEmpty()) {
                                        selectedCodes = selectedCodes + specialty.code
                                    }
                                } else selectedCodes = selectedCodes - specialty.code
                            },
                            enabled = !isOffline && !loading && !isAccredited && !isPending && missing.isEmpty() &&
                                (checked || selectedCodes.size < 20)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(specialty.name, fontWeight = FontWeight.SemiBold)
                            Text("${specialty.code} · ${specialty.category}", style = MaterialTheme.typography.bodySmall)
                            when {
                                isAccredited -> Text("Acreditada", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                                isPending -> Text("Solicitud pendiente", style = MaterialTheme.typography.bodySmall)
                                missing.isNotEmpty() -> Text("Requisitos pendientes: ${missing.joinToString()}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
        Button(
            onClick = {
                scope.launch {
                    loading = true
                    isError = false
                    try {
                        val source = remote ?: throw IllegalStateException("El servicio de solicitudes no está configurado.")
                        if (selectedCodes.isEmpty()) throw IllegalArgumentException("Selecciona al menos una especialidad.")
                        if (selectedCodes.size > 20) throw IllegalArgumentException("El máximo es de 20 especialidades.")
                        if (blockedCodes.isNotEmpty()) throw IllegalArgumentException("Hay especialidades seleccionadas con requisitos previos pendientes.")
                        source.submitRequestsAtomically(selectedCodes.toList())
                        selectedCodes = emptySet()
                        refresh()
                        message = "Solicitud enviada. Los cambios ya están guardados en Supabase y se compartirán con la Web."
                        isError = false
                    } catch (error: Exception) {
                        message = error.message ?: "No se pudo enviar la solicitud."
                        isError = true
                    } finally {
                        loading = false
                    }
                }
            },
            enabled = !isOffline && !loading && selectedCodes.isNotEmpty() && blockedCodes.isEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (loading) "Procesando…" else "Enviar solicitudes") }
        Spacer(modifier = Modifier.height(8.dp))
        Text("Historial", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        history.take(8).forEach { request ->
            val specialty = catalog.firstOrNull { it.code == request.specialtyCode }
            val badgeBytes: ByteArray? = application.badgeAssetStore.readBadge(request.specialtyCode)
            val badge: androidx.compose.ui.graphics.ImageBitmap? = badgeBytes?.let { bytes: ByteArray ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (badge != null) Image(
                    bitmap = badge,
                    contentDescription = "Insignia ${specialty?.name ?: request.specialtyCode}",
                    modifier = Modifier.size(40.dp),
                    contentScale = ContentScale.Fit
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(specialty?.name ?: request.specialtyCode, fontWeight = FontWeight.Medium)
                    Text(
                        if (request.revokedAtEpochMillis != null) "Acreditación retirada" else when (request.status) {
                            SpecialtyRequestStatus.PENDING -> "Pendiente"
                            SpecialtyRequestStatus.APPROVED -> "Aprobada"
                            SpecialtyRequestStatus.REJECTED -> "Rechazada"
                            SpecialtyRequestStatus.CANCELLED -> "Cancelada"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    request.reviewedAtEpochMillis?.let {
                        Text("Revisada: ${java.time.Instant.ofEpochMilli(it)}", style = MaterialTheme.typography.bodySmall)
                    }
                    request.rejectionReason?.let {
                        Text("Observación: $it", style = MaterialTheme.typography.bodySmall)
                    }
                    request.revocationReason?.let {
                        Text("Motivo de retirada: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
