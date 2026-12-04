package com.superate.app

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.data.local.CatalogSeedLoader
import com.superate.app.domain.model.Specialty
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AuthenticatedHomeScreen(
    application: SuperateApplication, accountLabel: String, unreadChat: Long, unreadNotifications: Int,
    isOfflineSession: Boolean, canOpenAdmin: Boolean,
    onOpenDrawer: () -> Unit, onOpenCompleted: () -> Unit, onOpenChat: () -> Unit, onOpenAccount: () -> Unit,
    onOpenRequests: () -> Unit, onOpenNotifications: () -> Unit,
    onOpenAdmin: () -> Unit, onOpenFeedback: () -> Unit, onOpenSettings: () -> Unit, onLogout: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var seeded by remember { mutableStateOf(false) }
    var seedError by remember { mutableStateOf<String?>(null) }
    var brandLogo by remember { mutableStateOf<ImageBitmap?>(null) }
    val listState = rememberLazyListState()
    val categories by application.specialtyRepository.observeCategories().collectAsState(initial = emptyList())
    val specialties by application.specialtyRepository.observeCatalog(query, selectedCategory).collectAsState(initial = emptyList())

    LaunchedEffect(application) {
        try {
            application.brandingAssetStore.installBundledAssets()
            brandLogo = application.brandingAssetStore.localAsset("superate_logo_master.png")?.let { file -> BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }
            CatalogSeedLoader(application, application.specialtyRepository, application.badgeAssetStore).seedIfEmpty()
            seeded = true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { seedError = error.message ?: "No se pudo preparar el catálogo." }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Box(Modifier.fillMaxWidth()) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(true, { scope.launch { listState.animateScrollToItem(0) } }, icon = { Text("⌂", style = MaterialTheme.typography.titleLarge) }, label = { Text("Inicio") }, alwaysShowLabel = false)
                    NavigationBarItem(false, onOpenCompleted, icon = { Text("✦", style = MaterialTheme.typography.titleLarge) }, label = { Text("Completadas") }, alwaysShowLabel = false)
                    NavigationBarItem(menuExpanded, { menuExpanded = true }, icon = { Text("▦", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) }, label = { Text("Más") }, alwaysShowLabel = false)
                    NavigationBarItem(false, onOpenChat, icon = { Text("▤", style = MaterialTheme.typography.titleLarge) }, label = { Text(if (unreadChat > 0) "Chat · " + unreadChat.coerceAtMost(99) else "Chat") }, alwaysShowLabel = false)
                    NavigationBarItem(false, onOpenAccount, icon = { Text("◉", style = MaterialTheme.typography.titleLarge) }, label = { Text("Mi cuenta") }, alwaysShowLabel = false)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("Especialidades") }, onClick = { menuExpanded = false; scope.launch { listState.animateScrollToItem(2) } })
                    DropdownMenuItem(text = { Text("Solicitudes") }, onClick = { menuExpanded = false; onOpenRequests() })
                    DropdownMenuItem(text = { Text(if (unreadNotifications > 0) "Notificaciones · " + unreadNotifications.coerceAtMost(99) else "Notificaciones") }, onClick = { menuExpanded = false; onOpenNotifications() })
                    if (canOpenAdmin) DropdownMenuItem(text = { Text("Panel administrativo") }, onClick = { menuExpanded = false; onOpenAdmin() })
                    DropdownMenuItem(text = { Text("Enviar comentario") }, onClick = { menuExpanded = false; onOpenFeedback() })
                    DropdownMenuItem(text = { Text("Configuración") }, onClick = { menuExpanded = false; onOpenSettings() })
                }
            }
        }
    ) { padding ->
        LazyColumn(
            state = listState, modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = onOpenDrawer) { Text("☰", style = MaterialTheme.typography.titleLarge) }
                    IconButton(onClick = onLogout) {
                        Text("⇥", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.error)
                    }
                    FilledTonalIconButton(onClick = onOpenChat) { Text("▤", style = MaterialTheme.typography.titleLarge) }
                    Spacer(Modifier.weight(1f))
                    if (isOfflineSession) AssistChip(onClick = {}, label = { Text("Sin conexión") })
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    brandLogo?.let { Image(it, contentDescription = "Logotipo oficial de Supérate", modifier = Modifier.size(104.dp), contentScale = ContentScale.Fit) }
                    Text("●  SESIÓN ACTIVA", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif)
                    Text("Tu espacio\nSupérate.", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.SansSerif)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(58.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                            Text(accountLabel.take(1).uppercase(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        }
                        Column {
                            Text(accountLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Tu perfil personal", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text("Cada especialidad que completas suma experiencia, fortalece tus habilidades y te acerca a nuevos desafíos.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.SansSerif)
                    Text("Aprende algo nuevo. Descubre hasta dónde puedes llegar.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.SansSerif)
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    Column {
                        Text("CATÁLOGO", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Text("Especialidades", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif)
                    }
                    Text("${specialties.size} resultados", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Buscar especialidad") }, placeholder = { Text("Escribe un nombre o código…") }, singleLine = true)
                        Text("Categoría", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selectedCategory == null, { selectedCategory = null }, label = { Text("Todas") })
                            categories.forEach { category ->
                                FilterChip(selectedCategory == category, { selectedCategory = if (selectedCategory == category) null else category }, label = { Text(category) })
                            }
                        }
                    }
                }
            }
            if (!seeded) item {
                if (seedError == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else Text(seedError!!, color = MaterialTheme.colorScheme.error)
            } else items(specialties, key = { it.code }) { specialty -> SpecialtyHomeCard(application, specialty) }
        }
    }
}

@Composable
private fun SpecialtyHomeCard(application: SuperateApplication, specialty: Specialty) {
    val bitmap = remember(specialty.code, specialty.catalogVersion) {
        application.badgeAssetStore.readBadge(specialty.code, specialty.catalogVersion)?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
    }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (bitmap != null) Image(bitmap, "Insignia de ${specialty.name}", Modifier.size(82.dp), contentScale = ContentScale.Fit)
            else Box(Modifier.size(82.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) { Text("Insignia") }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(specialty.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif)
                Text(specialty.category, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Text("Código: ${specialty.code}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (specialty.prerequisiteCodes.isNotEmpty()) Text("Prerrequisito: ${specialty.prerequisiteCodes.joinToString()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
