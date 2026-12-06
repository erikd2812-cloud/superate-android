package com.superate.app

import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SupabaseAuthService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AccreditationProgressScreen(
    application: SuperateApplication,
    authService: SupabaseAuthService,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var userId by remember { mutableStateOf(authService.currentUserId().orEmpty()) }
    var offlineSession by remember { mutableStateOf(authService.isOfflineSession()) }
    var networkAvailable by remember { mutableStateOf(false) }
    val catalog by application.specialtyRepository.observeCatalog().collectAsState(initial = emptyList())
    val accreditedIds by application.accreditationCache.observeAccreditedIds(userId)
        .collectAsState(initial = emptySet())
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()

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
                networkAvailable = connectivity.activeNetwork == network &&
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

    suspend fun refreshFromServer() {
        if (userId.isBlank()) {
            error = "No se pudo identificar la cuenta para consultar sus acreditaciones."
            return
        }
        if (!networkAvailable) {
            error = null
            return
        }
        loading = true
        error = null
        try {
            // This also changes a valid offline lease back to an online session when the
            // connection returns; it rechecks the account and registered device first.
            val restored = authService.restoreSession()
            userId = authService.currentUserId().orEmpty()
            offlineSession = authService.isOfflineSession()
            if (!restored || userId.isBlank()) {
                error = "No se pudo revalidar la sesión. Se conserva la última copia local."
                return
            }
            if (offlineSession) {
                error = "La sesión sigue en modo sin conexión. Se conserva la última copia local."
                return
            }
            val confirmedIds = authService.fetchAccreditedSpecialtyIds()
            application.accreditationCache.replaceFromServer(userId, confirmedIds)
            error = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Never clear the local snapshot because a request failed or the server is unreachable.
            error = failure.message ?: "No se pudieron actualizar tus acreditaciones. Se conserva la copia local."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(userId, networkAvailable) {
        if (networkAvailable) refreshFromServer()
    }

    val accredited = catalog.filter { it.id in accreditedIds }
        .filter { query.isBlank() || it.name.contains(query, true) || it.code.contains(query, true) }
        .sortedWith(compareBy({ it.category }, { it.name }))
    val total = catalog.size
    val completed = catalog.count { it.id in accreditedIds }
    val percentage = if (total == 0) 0f else (completed.toFloat() / total).coerceIn(0f, 1f)
    val categoryProgress = catalog.groupBy { it.category }.map { (category, items) ->
        Triple(category, items.count { it.id in accreditedIds }, items.size)
    }.sortedBy { it.first }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack, enabled = !loading) { Text("Volver") }
            Column(Modifier.weight(1f)) {
                Text("Mi progreso", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Resumen de tus especialidades acreditadas",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = { scope.launch { refreshFromServer() } },
                enabled = !loading && networkAvailable
            ) {
                Text(if (loading) "…" else "Actualizar")
            }
        }
        if (!networkAvailable || offlineSession) {
            Text(
                "Sin conexión: se muestran las acreditaciones confirmadas guardadas en este dispositivo. Se actualizarán al recuperar la conexión.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Text(
                "Acreditaciones sincronizadas con Supérate Web.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Progreso general", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("$completed de $total especialidades acreditadas", style = MaterialTheme.typography.headlineSmall)
                LinearProgressIndicator(progress = { percentage }, modifier = Modifier.fillMaxWidth())
                Text("${(percentage * 100).toInt()}% completado", style = MaterialTheme.typography.bodySmall)
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Text("Progreso por categoría", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(categoryProgress, key = { it.first }) { (category, done, count) ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(category, fontWeight = FontWeight.SemiBold)
                            Text("$done/$count", style = MaterialTheme.typography.bodySmall)
                        }
                        LinearProgressIndicator(
                            progress = { if (count == 0) 0f else done.toFloat() / count },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            item {
                Text("Especialidades acreditadas", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Buscar especialidad o código") },
                    singleLine = true
                )
            }
            if (loading && accreditedIds.isEmpty()) {
                item { Text("Cargando tus acreditaciones…", style = MaterialTheme.typography.bodySmall) }
            } else if (accredited.isEmpty()) {
                item {
                    Text(
                        if (query.isNotBlank()) "No hay acreditaciones que coincidan con la búsqueda."
                        else if (accreditedIds.isEmpty()) "Todavía no hay acreditaciones guardadas para esta cuenta."
                        else "No hay acreditaciones que coincidan con la búsqueda.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(accredited, key = { it.code }) { specialty ->
                    val badge = remember(specialty.code, specialty.catalogVersion) {
                        application.badgeAssetStore.readBadge(specialty.code, specialty.catalogVersion)?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            if (badge != null) {
                                Image(
                                    bitmap = badge,
                                    contentDescription = "Insignia de ${specialty.name}",
                                    modifier = Modifier.size(76.dp),
                                    contentScale = ContentScale.Fit
                                )
                            } else {
                                Text(
                                    "Insignia no disponible",
                                    modifier = Modifier.size(76.dp),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(specialty.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${specialty.code} · ${specialty.category}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
