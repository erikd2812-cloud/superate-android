package com.superate.app

import android.graphics.BitmapFactory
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
    val offline = authService.isOfflineSession()
    val catalog by application.specialtyRepository.observeCatalog().collectAsState(initial = emptyList())
    var accreditedIds by rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    var loading by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        if (authService.isOfflineSession()) {
            error = "El progreso acreditado requiere conexión y se actualizará al volver a estar en línea."
            return
        }
        loading = true
        error = null
        try {
            accreditedIds = authService.fetchAccreditedSpecialtyIds()
            loaded = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "No se pudo actualizar tu progreso."
        } finally {
            loaded = true
            loading = false
        }
    }

    LaunchedEffect(offline) {
        if (!offline) refresh()
        else error = "El progreso acreditado requiere conexión. Tu catálogo permanece disponible sin conexión."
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
                Text("Resumen de tus especialidades acreditadas", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = { scope.launch { refresh() } }, enabled = !loading && !offline) {
                Text(if (loading) "…" else "Actualizar")
            }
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
                        LinearProgressIndicator(progress = { if (count == 0) 0f else done.toFloat() / count },
                            modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            item { Text("Especialidades acreditadas", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            item {
                OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Buscar especialidad o código") }, singleLine = true)
            }
            if (!loaded && !offline) {
                item { Text("Cargando tus acreditaciones…", style = MaterialTheme.typography.bodySmall) }
            } else if (accredited.isEmpty()) {
                item {
                    Text(if (offline) "Conéctate para consultar tus acreditaciones."
                        else if (query.isNotBlank()) "No hay acreditaciones que coincidan con la búsqueda."
                        else "Todavía no tienes especialidades acreditadas.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                Text("Insignia no disponible", modifier = Modifier.size(76.dp),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(specialty.name, fontWeight = FontWeight.SemiBold)
                                Text("${specialty.code} · ${specialty.category}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
