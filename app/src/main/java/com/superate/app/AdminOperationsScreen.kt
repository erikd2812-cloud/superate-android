package com.superate.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SupabaseAuthService
import kotlinx.coroutines.launch
import org.json.JSONArray

private data class AdminModule(
    val title: String,
    val description: String,
    val area: String,
    val rpc: String? = null,
    val review: Boolean = false,
    val chat: Boolean = false
)

@Composable
internal fun AdminOperationsScreen(
    authService: SupabaseAuthService,
    permissionLevels: Map<String, Int>,
    onBack: () -> Unit,
    onOpenSpecialtyReview: () -> Unit,
    onOpenGroupChat: () -> Unit
) {
    val modules = remember {
        listOf(
            AdminModule(
                "Solicitudes de especialidades",
                "Revisión de solicitudes mediante el flujo oficial de Supérate Web.",
                "ACCREDITATIONS",
                review = true
            ),
            AdminModule(
                "Historial de registros",
                "Consulta de cuentas aprobadas y rechazadas.",
                "REGISTRATIONS",
                rpc = "admin_list_registration_history"
            ),
            AdminModule(
                "Chat",
                "Chat grupal y moderación compatible con Supérate Web.",
                "CHAT",
                chat = true
            )
        )
    }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<AdminModule?>(null) }
    var rows by remember { mutableStateOf<JSONArray?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun load(module: AdminModule) {
        selected = module
        rows = null
        error = null
        notice = null
        when {
            module.review -> {
                selected = null
                onOpenSpecialtyReview()
            }
            module.chat -> {
                selected = null
                onOpenGroupChat()
            }
            else -> {
                busy = true
                scope.launch {
                    try {
                        rows = authService.fetchAdminOperationList(module.rpc ?: "")
                    } catch (failure: Exception) {
                        error = failure.message ?: "No se pudo cargar el historial de registros."
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                selected?.title ?: "Operaciones administrativas",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            TextButton(
                onClick = {
                    if (selected == null) onBack()
                    else {
                        selected = null
                        rows = null
                        error = null
                        notice = null
                    }
                },
                enabled = !busy
            ) {
                Text(if (selected == null) "Volver" else "Módulos")
            }
        }

        if (selected == null) {
            Text(
                "Solo se muestran las operaciones que tienen equivalencia en Supérate Web.",
                style = MaterialTheme.typography.bodySmall
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(
                    modules.filter { (permissionLevels[it.area] ?: 0) > 0 },
                    key = { it.title }
                ) { module ->
                    Card(
                        Modifier.fillMaxWidth().clickable(enabled = !busy) { load(module) }
                    ) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                module.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(module.description, style = MaterialTheme.typography.bodySmall)
                            Text(
                                if ((permissionLevels[module.area] ?: 0) >= 2)
                                    "Consulta y gestión según permisos" else "Solo consulta",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        } else {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (busy) {
                CircularProgressIndicator()
            } else {
                rows?.let { records ->
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        items(records.length()) { index ->
                            val item = records.optJSONObject(index)
                            if (item != null) {
                                Card(Modifier.fillMaxWidth()) {
                                    Column(
                                        Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text(
                                            item.optString("username").ifBlank {
                                                item.optString("display_name").ifBlank { "Cuenta" }
                                            },
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        item.optString("display_name")
                                            .takeIf { it.isNotBlank() && it != "null" }
                                            ?.let { Text("Nombre: $it") }
                                        Text("Estado: ${item.optString("status")}")
                                        item.optString("created_at")
                                            .takeIf { it.isNotBlank() && it != "null" }
                                            ?.let {
                                                Text(
                                                    "Registro: ${it.take(10)}",
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                        item.optString("reviewed_at")
                                            .takeIf { it.isNotBlank() && it != "null" }
                                            ?.let {
                                                Text(
                                                    "Revisado: ${it.take(10)}",
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                    }
                                }
                            }
                        }
                        if (records.length() == 0) {
                            item { Text("No hay registros.") }
                        }
                    }
                }
                OutlinedButton(
                    onClick = { selected?.let(::load) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Actualizar")
                }
            }
        }
    }
}
