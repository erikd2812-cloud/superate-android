package com.superate.app

import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.superate.app.domain.model.PendingOperation
import com.superate.app.domain.usecase.SpecialtySelectionResult
import com.superate.app.domain.usecase.ValidateSpecialtyRequestSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

private const val SPECIALTY_REQUEST_OPERATION = "specialty_request"

@Composable
internal fun SpecialtyRequestsScreen(
    application: SuperateApplication,
    authService: SupabaseAuthService,
    onBack: () -> Unit
) {
    val userId = authService.currentUserId().orEmpty()
    val deviceId = authService.currentDeviceId()
    var offline by remember(userId) { mutableStateOf(authService.isOfflineSession()) }
    val context = LocalContext.current
    var networkAvailable by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCodes by remember { mutableStateOf(setOf<String>()) }
    var serverAccreditedIds by remember(userId) { mutableStateOf<Set<String>>(emptySet()) }
    var remoteLoaded by remember(userId) { mutableStateOf(false) }
    val cachedAccreditedIds by application.accreditationCache.observeAccreditedIds(userId)
        .collectAsState(initial = emptySet())
    val accreditedIds = if (remoteLoaded && !offline) serverAccreditedIds else cachedAccreditedIds
    var requests by remember(userId) { mutableStateOf(emptyList<com.superate.app.auth.SpecialtyRequestRecord>()) }
    var remoteError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val categories by application.specialtyRepository.observeCategories()
        .collectAsState(initial = emptyList())
    val specialties by application.specialtyRepository.observeCatalog(
        query = query,
        category = selectedCategory
    ).collectAsState(initial = emptyList())
    val allSpecialties by application.specialtyRepository.observeCatalog()
        .collectAsState(initial = emptyList())
    val queuedOperations by application.outboxRepository.observePending()
        .collectAsState(initial = emptyList())

    val queuedForThisDevice = queuedOperations.filter {
        it.userId == userId && it.deviceId == deviceId && it.operationType == SPECIALTY_REQUEST_OPERATION
    }
    val queuedCodes = queuedForThisDevice.flatMap { operation ->
        runCatching {
            val ids = JSONObject(operation.payloadJson).getJSONArray("specialty_ids")
            (0 until ids.length()).mapNotNull { index ->
                val id = ids.getLong(index).toString()
                allSpecialties.firstOrNull { it.id == id }?.code
            }
        }.getOrDefault(emptyList())
    }.toSet()

    suspend fun refreshRemote() {
        if (authService.isOfflineSession()) return
        try {
            val confirmedIds = authService.fetchAccreditedSpecialtyIds()
            val latestRequests = authService.fetchMySpecialtyRequests()
            // Update the encrypted per-user snapshot only after both authoritative reads succeed.
            // A failed request must never erase or partially replace the last confirmed cache.
            application.accreditationCache.replaceFromServer(userId, confirmedIds)
            serverAccreditedIds = confirmedIds
            requests = latestRequests
            remoteLoaded = true
            remoteError = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            remoteError = error.message ?: "No se pudo actualizar tu progreso."
        }
    }

    DisposableEffect(context) {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun hasValidatedInternet(): Boolean {
            val network = connectivity.activeNetwork ?: return false
            val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
            return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        networkAvailable = hasValidatedInternet()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkAvailable = hasValidatedInternet()
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                networkAvailable =
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }

            override fun onLost(network: Network) {
                networkAvailable = hasValidatedInternet()
            }

            override fun onUnavailable() {
                networkAvailable = false
            }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        onDispose { runCatching { connectivity.unregisterNetworkCallback(callback) } }
    }

    LaunchedEffect(userId, deviceId, networkAvailable) {
        if (!networkAvailable || userId.isBlank()) return@LaunchedEffect
        if (authService.isOfflineSession()) {
            val restored = runCatching { authService.restoreSession() }.getOrDefault(false)
            offline = authService.isOfflineSession()
            if (!restored || offline) return@LaunchedEffect
        } else {
            offline = false
        }
        refreshRemote()
    }

    val accreditedCodes = allSpecialties.filter { it.id in accreditedIds }.map { it.code }.toSet()
    val requestBySpecialtyId = requests.groupBy { it.specialtyId }.mapValues { (_, rows) -> rows.first() }
    val selection = ValidateSpecialtyRequestSelection()(
        selected = allSpecialties.filter { it.code in selectedCodes },
        accreditedSpecialtyCodes = accreditedCodes
    )
    val missingByCode = allSpecialties.associate { specialty ->
        specialty.code to specialty.prerequisiteCodes.filterNot(accreditedCodes::contains)
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack, enabled = !busy) { Text("Volver") }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Mis especialidades", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    if (offline) "Modo sin conexión · solicitudes en cola local"
                    else "Selecciona hasta 20 especialidades",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Historial: ${requests.size} · Acreditadas: ${accreditedIds.size} · En cola: ${queuedForThisDevice.size}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Buscar por nombre o código") },
            singleLine = true,
            enabled = !busy
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text("Todas") }
            )
            categories.forEach { category ->
                FilterChip(
                    selected = selectedCategory == category,
                    onClick = { selectedCategory = if (selectedCategory == category) null else category },
                    label = { Text(category) }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${selectedCodes.size}/20 seleccionadas", style = MaterialTheme.typography.labelLarge)
            if (!offline) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { scope.launch { refreshRemote() } }
                ) { Text("Actualizar") }
            }
        }
        remoteError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (offline) {
            Text(
                if (accreditedIds.isEmpty()) {
                    "Sin conexión: todavía no hay acreditaciones confirmadas guardadas para esta cuenta. Las especialidades con prerrequisitos permanecerán bloqueadas."
                } else {
                    "Sin conexión: se muestran las acreditaciones confirmadas guardadas en este dispositivo. Se actualizarán al recuperar conexión."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(specialties, key = { it.code }) { specialty ->
                val missing = missingByCode[specialty.code].orEmpty()
                val request = requestBySpecialtyId[specialty.id]
                val isAccredited = specialty.code in accreditedCodes
                val isQueued = specialty.code in queuedCodes
                val isServerPending = request?.status == "pending"
                val isServerApproved = request?.status == "approved" && request.revokedAt == null
                val unavailable = isAccredited || isQueued || isServerPending || isServerApproved
                val checked = specialty.code in selectedCodes
                val badgeBitmap = remember(specialty.code, specialty.catalogVersion) {
                    application.badgeAssetStore.readBadge(specialty.code, specialty.catalogVersion)
                        ?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            enabled = !busy && !unavailable && (missing.isEmpty() || offline.not()),
                            onCheckedChange = { selected ->
                                selectedCodes = if (selected) {
                                    if (selectedCodes.size >= 20) selectedCodes
                                    else selectedCodes + specialty.code
                                } else selectedCodes - specialty.code
                            }
                        )
                        if (badgeBitmap != null) {
                            Image(
                                bitmap = badgeBitmap,
                                contentDescription = "Insignia de ${specialty.name}",
                                modifier = Modifier.size(64.dp).padding(end = 8.dp),
                                contentScale = ContentScale.Fit
                            )
                        } else {
                            Spacer(Modifier.size(64.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(specialty.name, fontWeight = FontWeight.SemiBold)
                            Text("${specialty.code} · ${specialty.category}", style = MaterialTheme.typography.bodySmall)
                                    when {
                                isAccredited -> Text("Ya acreditada", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                                isQueued -> Text("En cola en este dispositivo", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelSmall)
                                isServerPending -> Text("Solicitud pendiente", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelSmall)
                                isServerApproved -> Text("Solicitud aprobada", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                                request?.revokedAt != null -> Text(
                                    "Acreditación retirada: ${request.revocationReason ?: "consulta con la administración"}",
                                    color = MaterialTheme.colorScheme.error
                                )
                                request?.status == "rejected" -> Text(
                                    "Rechazada: ${request.reviewNote ?: "puedes volver a solicitarla"}",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                specialty.prerequisiteCodes.isNotEmpty() -> Text(
                                    if (missing.isEmpty()) "Requiere: ${specialty.prerequisiteCodes.joinToString()}"
                                    else "Prerrequisito pendiente: ${missing.joinToString()}",
                                    color = if (missing.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
        if (selectedCodes.isNotEmpty()) {
            when (selection) {
                is SpecialtySelectionResult.BlockedByPrerequisites -> Text(
                    "No puedes enviar todavía: ${selection.blockedCodes.entries.joinToString { "${it.key} requiere ${it.value.joinToString()}" }}",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
                SpecialtySelectionResult.SelectionLimitExceeded -> Text("El máximo es 20 especialidades.", color = MaterialTheme.colorScheme.error)
                SpecialtySelectionResult.DuplicateSpecialties -> Text("La selección contiene duplicados.", color = MaterialTheme.colorScheme.error)
                SpecialtySelectionResult.EmptySelection -> Unit
                is SpecialtySelectionResult.Valid -> Unit
            }
        }
        Button(
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy && selection is SpecialtySelectionResult.Valid && selectedCodes.none { code ->
                val id = allSpecialties.firstOrNull { it.code == code }?.id
                id != null && ((requestBySpecialtyId[id]?.status == "pending") || (requestBySpecialtyId[id]?.status == "approved" && requestBySpecialtyId[id]?.revokedAt == null) || code in queuedCodes)
            },
            onClick = {
                busy = true
                message = null
                scope.launch {
                    try {
                        val selected = allSpecialties.filter { it.code in selectedCodes }
                        val ids = selected.map { it.id.toLongOrNull() ?: error("Identificador de especialidad inválido.") }
                        if (authService.isOfflineSession()) {
                            application.outboxRepository.enqueue(
                                PendingOperation(
                                    operationId = UUID.randomUUID().toString(),
                                    userId = userId,
                                    deviceId = deviceId,
                                    operationType = SPECIALTY_REQUEST_OPERATION,
                                    payloadJson = JSONObject().put("specialty_ids", JSONArray(ids)).toString(),
                                    createdAtEpochMillis = System.currentTimeMillis()
                                )
                            )
                            message = "Selección guardada en la cola local. Se enviará cuando recuperes conexión y la sesión vuelva a estar autorizada."
                        } else {
                            try {
                                val requestIds = authService.submitSpecialtyRequests(ids)
                                message = if (requestIds.isEmpty()) "No había solicitudes nuevas: las seleccionadas ya estaban registradas o acreditadas." else "${requestIds.size} solicitud(es) enviada(s) correctamente."
                                refreshRemote()
                            } catch (network: IOException) {
                                application.outboxRepository.enqueue(
                                    PendingOperation(
                                        operationId = UUID.randomUUID().toString(),
                                        userId = userId,
                                        deviceId = deviceId,
                                        operationType = SPECIALTY_REQUEST_OPERATION,
                                        payloadJson = JSONObject().put("specialty_ids", JSONArray(ids)).toString(),
                                        createdAtEpochMillis = System.currentTimeMillis()
                                    )
                                )
                                message = "No hubo conexión. La selección quedó guardada para sincronizarla después."
                            }
                        }
                        messageIsError = false
                        selectedCodes = emptySet()
                    } catch (error: Exception) {
                        message = error.message ?: "No se pudieron enviar las solicitudes."
                        messageIsError = true
                    } finally {
                        busy = false
                    }
                }
            }
        ) {
            Text(if (busy) "Procesando…" else if (offline) "Guardar para sincronizar" else "Enviar solicitudes")
        }
        if (queuedForThisDevice.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "${queuedForThisDevice.size} operación(es) esperando sincronización",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary
            )
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy && !authService.isOfflineSession(),
                onClick = {
                    busy = true
                    scope.launch {
                        var sent = 0
                        try {
                            val batch = application.outboxRepository.getNextBatch(100)
                                .filter { it.userId == userId && it.deviceId == deviceId && it.operationType == SPECIALTY_REQUEST_OPERATION }
                            // Reconcile with the server before retrying: a prior timeout may have
                            // happened after the RPC committed, so blind retries would duplicate requests.
                            val activeRequestIds = authService.fetchMySpecialtyRequests()
                                .filter { it.status == "pending" || it.status == "approved" }
                                .map { it.specialtyId }
                                .toMutableSet()
                            val accreditedSpecialtyIds = authService.fetchAccreditedSpecialtyIds().toMutableSet()
                            batch.forEach { operation ->
                                try {
                                    val array = JSONObject(operation.payloadJson).getJSONArray("specialty_ids")
                                    val ids = List(array.length()) { index -> array.getLong(index) }
                                    val notYetRecorded = ids.filterNot { id ->
                                        id.toString() in activeRequestIds || id.toString() in accreditedSpecialtyIds
                                    }
                                    if (notYetRecorded.isNotEmpty()) {
                                        authService.submitSpecialtyRequests(notYetRecorded)
                                        notYetRecorded.forEach { activeRequestIds += it.toString() }
                                    }
                                    application.outboxRepository.markCompleted(operation.operationId)
                                    sent++
                                } catch (error: Exception) {
                                    application.outboxRepository.markRetryableFailure(
                                        operation.operationId,
                                        operation.attemptCount + 1,
                                        error.javaClass.simpleName.take(80)
                                    )
                                    throw error
                                }
                            }
                            refreshRemote()
                            message = "Sincronización completada: $sent operación(es) enviada(s)."
                            messageIsError = false
                        } catch (error: Exception) {
                            message = if (sent > 0) {
                                "Se sincronizaron $sent operación(es). La siguiente quedó pendiente: ${error.message ?: "error del servidor"}"
                            } else error.message ?: "No se pudo sincronizar la cola."
                            messageIsError = true
                        } finally {
                            busy = false
                        }
                    }
                }
            ) { Text("Sincronizar solicitudes pendientes") }
        }
        message?.let {
            Text(
                it,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("Historial de solicitudes", fontWeight = FontWeight.SemiBold)
        if (requests.isEmpty()) {
            Text(
                if (offline) "El historial del servidor se actualizará al recuperar conexión."
                else if (remoteLoaded) "Todavía no tienes solicitudes."
                else "Cargando historial…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            requests.take(5).forEach { request ->
                val name = allSpecialties.firstOrNull { it.id == request.specialtyId }?.name ?: "Especialidad"
                Text(
                    "$name · ${if (request.revokedAt != null) "Acreditación retirada" else request.status.toSpanishRequestStatus()}" +
                        (request.revocationReason?.let { " · $it" } ?: request.reviewNote?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private fun String.toSpanishRequestStatus(): String = when (lowercase()) {
    "pending" -> "Pendiente"
    "approved" -> "Aprobada"
    "rejected" -> "Rechazada"
    else -> this
}
