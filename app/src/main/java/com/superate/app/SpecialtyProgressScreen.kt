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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.domain.model.UserSpecialtyProgress
import com.superate.app.domain.usecase.SpecialtySelectionResult
import com.superate.app.domain.usecase.ValidateSpecialtyRequestSelection
import kotlinx.coroutines.launch

@Composable
internal fun SpecialtyProgressScreen(
    application: SuperateApplication,
    authService: SupabaseAuthService,
    isOfflineSession: Boolean,
    onBack: () -> Unit
) {
    val specialties by application.specialtyRepository.observeCatalog().collectAsState(initial = emptyList())
    val userId = authService.currentUserId()
    val cachedProgress by application.userSpecialtyProgressRepository
        .observeForUser(userId ?: "")
        .collectAsState(initial = UserSpecialtyProgress(emptyList(), emptyList()))
    var progress by remember(userId) { mutableStateOf<UserSpecialtyProgress?>(null) }
    var loading by remember { mutableStateOf(true) }
    var submitting by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCodes by rememberSaveable { mutableStateOf(setOf<String>()) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val visibleSpecialties = remember(specialties, query) {
        specialties.filter {
            query.isBlank() || it.name.contains(query, true) || it.code.contains(query, true)
        }
    }
    val accreditedIds = remember(progress) { progress?.accreditations?.filter { it.revokedAt == null }?.map { it.specialtyId }?.toSet().orEmpty() }
    val requestedIds = remember(progress) {
        progress?.requests?.filter { it.status in setOf("pending", "approved") }?.map { it.specialtyId }?.toSet().orEmpty()
    }
    val accreditedCodes = remember(specialties, accreditedIds) {
        specialties.filter { specialty -> specialty.id.toLongOrNull()?.let(accreditedIds::contains) == true }.map { it.code }.toSet()
    }

    fun refresh() {
        scope.launch {
            loading = true
            error = false
            try {
                val loaded = authService.loadMySpecialtyProgress()
                progress = loaded
                userId?.let { application.userSpecialtyProgressRepository.replaceForUser(it, loaded) }
                message = null
            } catch (e: Exception) {
                error = true
                message = e.message ?: "No se pudo cargar tu progreso."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(authService, isOfflineSession, cachedProgress) {
        if (isOfflineSession) {
            progress = cachedProgress
            loading = false
            message = if (cachedProgress.requests.isEmpty() && cachedProgress.accreditations.isEmpty()) {
                "Sin conexión. Todavía no hay progreso personal guardado en este dispositivo."
            } else {
                "Mostrando el último progreso guardado localmente. Las solicitudes nuevas requieren conexión."
            }
        } else if (progress == null) {
            refresh()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("Volver") }
            Text("  Mi progreso", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        if (loading) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        } else {
            if (!isOfflineSession) {
                OutlinedButton(onClick = { refresh() }, enabled = !submitting) { Text("Actualizar progreso") }
            }
            Text("Acreditadas: ${accreditedIds.size} · Revocadas: ${progress?.accreditations?.count { it.revokedAt != null } ?: 0} · Solicitudes: ${progress?.requests?.size ?: 0}")
            progress?.requests?.forEach { request ->
                val specialty = specialties.firstOrNull { it.id.toLongOrNull() == request.specialtyId }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(specialty?.name ?: "Especialidad #${request.specialtyId}", fontWeight = FontWeight.SemiBold)
                        Text("Estado: ${request.status}")
                        Text("Enviada: ${request.submittedAt}")
                        if (request.reviewNote != null) Text("Motivo / nota: ${request.reviewNote}")
                    }
                }
            }
            progress?.accreditations?.forEach { accreditation ->
                val specialty = specialties.firstOrNull { it.id.toLongOrNull() == accreditation.specialtyId }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(specialty?.name ?: "Especialidad #${accreditation.specialtyId}", fontWeight = FontWeight.SemiBold)
                        Text("Acreditada: ${accreditation.accreditedAt}")
                        Text("Origen: ${accreditation.origin}")
                        accreditation.approvedBy?.let { Text("Aprobada por: $it") }
                        if (accreditation.revokedAt != null) {
                            Text("Acreditación revocada: ${accreditation.revokedAt}", color = MaterialTheme.colorScheme.error)
                            accreditation.revocationReason?.let { Text("Motivo: $it") }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Solicitar especialidades", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Buscar por nombre o código") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text("Seleccionadas: ${selectedCodes.size}/20")
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(visibleSpecialties, key = { it.code }) { specialty ->
                    val id = specialty.id.toLongOrNull()
                    val alreadyHandled = id != null && (id in accreditedIds || id in requestedIds)
                    val checked = specialty.code in selectedCodes
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                enabled = !alreadyHandled && !isOfflineSession && (checked || selectedCodes.size < 20),
                                onCheckedChange = { value ->
                                    selectedCodes = if (value) selectedCodes + specialty.code else selectedCodes - specialty.code
                                    message = null
                                }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(specialty.name, fontWeight = FontWeight.SemiBold)
                                Text("${specialty.category} · ${specialty.code}", style = MaterialTheme.typography.bodySmall)
                                if (specialty.prerequisiteCodes.isNotEmpty()) {
                                    Text("Requiere: ${specialty.prerequisiteCodes.joinToString()}", style = MaterialTheme.typography.bodySmall)
                                }
                                if (alreadyHandled) Text("Ya acreditada o con solicitud activa", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Button(
                onClick = {
                    val selected = specialties.filter { it.code in selectedCodes }
                    when (val validation = ValidateSpecialtyRequestSelection()(selected, accreditedCodes)) {
                        SpecialtySelectionResult.EmptySelection -> { error = true; message = "Selecciona al menos una especialidad." }
                        SpecialtySelectionResult.SelectionLimitExceeded -> { error = true; message = "El máximo es 20 especialidades por envío." }
                        SpecialtySelectionResult.DuplicateSpecialties -> { error = true; message = "La selección contiene duplicados." }
                        is SpecialtySelectionResult.BlockedByPrerequisites -> {
                            error = true
                            message = "No puedes solicitar: faltan prerrequisitos para ${validation.blockedCodes.keys.joinToString()}."
                        }
                        is SpecialtySelectionResult.Valid -> scope.launch {
                            submitting = true
                            error = false
                            try {
                                val ids = validation.specialties.map { it.id.toLongOrNull() ?: throw IllegalStateException("Identificador de especialidad inválido.") }
                                authService.submitSpecialtyRequests(ids)
                                selectedCodes = emptySet()
                                val refreshed = authService.loadMySpecialtyProgress()
                                progress = refreshed
                                userId?.let { application.userSpecialtyProgressRepository.replaceForUser(it, refreshed) }
                                message = "Solicitudes enviadas correctamente. Cada especialidad quedó registrada por separado."
                            } catch (e: Exception) {
                                error = true
                                message = e.message ?: "No se pudieron enviar las solicitudes."
                            } finally {
                                submitting = false
                            }
                        }
                    }
                },
                enabled = !submitting && !loading && !isOfflineSession && selectedCodes.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (submitting) "Enviando…" else "Enviar solicitudes")
            }
            message?.let {
                Text(it, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        }
    }
}
