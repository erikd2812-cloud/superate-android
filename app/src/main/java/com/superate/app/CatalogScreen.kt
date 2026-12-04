package com.superate.app

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.data.local.CatalogSeedLoader
import com.superate.app.domain.catalog.CatalogSyncResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun CatalogScreen(
    application: SuperateApplication,
    onBack: () -> Unit
) {
    var seeded by remember { mutableStateOf(false) }
    var seedError by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var syncMessage by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedLevel by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val categories by application.specialtyRepository.observeCategories()
        .collectAsState(initial = emptyList())
    val levels by application.specialtyRepository.observeLevels()
        .collectAsState(initial = listOf("I", "II", "III", "IV", "V"))
    val specialties by application.specialtyRepository.observeCatalog(
        query = query,
        category = selectedCategory,
        level = selectedLevel
    ).collectAsState(initial = emptyList())

    LaunchedEffect(application) {
        try {
            CatalogSeedLoader(application, application.specialtyRepository, application.badgeAssetStore)
                .seedIfEmpty()
            seeded = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            seedError = error.message ?: "No se pudo preparar el catálogo sin conexión."
            seeded = false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("Volver") }
            Spacer(Modifier.width(12.dp))
            Text(
                "Catálogo de especialidades",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Buscar por nombre o código") },
            singleLine = true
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
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedLevel == null,
                onClick = { selectedLevel = null },
                label = { Text("Todos los niveles") }
            )
            levels.forEach { level ->
                FilterChip(
                    selected = selectedLevel == level,
                    onClick = { selectedLevel = if (selectedLevel == level) null else level },
                    label = { Text("Nivel $level") }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${specialties.size} especialidades", style = MaterialTheme.typography.labelLarge)
            Button(
                enabled = seeded && !syncing,
                onClick = {
                    scope.launch {
                        syncing = true
                        syncMessage = null
                        syncMessage = when (val result = application.synchronizeCatalog()) {
                            is CatalogSyncResult.Updated ->
                                "Catálogo sincronizado. ${result.downloadedBadges} insignias actualizadas."
                            is CatalogSyncResult.Failed -> result.reason
                        }
                        syncing = false
                    }
                }
            ) {
                if (syncing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("Sincronizar")
            }
        }
        syncMessage?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        if (!seeded) {
            Spacer(Modifier.height(20.dp))
            if (seedError == null) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                Text("Preparando catálogo e insignias para uso sin conexión.")
            } else {
                Text(seedError!!, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = {
                    seedError = null
                    scope.launch {
                        try {
                            CatalogSeedLoader(application, application.specialtyRepository, application.badgeAssetStore)
                                .seedIfEmpty()
                            seeded = true
                        } catch (error: Exception) {
                            seedError = error.message ?: "No se pudo preparar el catálogo."
                        }
                    }
                }) { Text("Reintentar") }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(specialties, key = { it.code }) { specialty ->
                    val bitmap = remember(specialty.code, specialty.catalogVersion, seeded) {
                        application.badgeAssetStore.readBadge(specialty.code, specialty.catalogVersion)?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = "Insignia de ${specialty.name}",
                                    modifier = Modifier.size(76.dp),
                                    contentScale = ContentScale.Fit
                                )
                            } else {
                                Text("Sin imagen", modifier = Modifier.size(76.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(specialty.name, fontWeight = FontWeight.SemiBold)
                                Text(specialty.code, style = MaterialTheme.typography.labelSmall)
                                Text(specialty.category, style = MaterialTheme.typography.bodySmall)
                                specialty.level?.let { Text("Nivel $it", style = MaterialTheme.typography.bodySmall) }
                                if (specialty.prerequisiteCodes.isNotEmpty()) {
                                    Text(
                                        "Requiere: ${specialty.prerequisiteCodes.joinToString()}",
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
}
