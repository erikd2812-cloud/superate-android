package com.superate.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun AdminDashboardScreen(
    canManageUsers: Boolean,
    canReviewRegistrations: Boolean,
    canManageAccountStates: Boolean,
    canManagePermissions: Boolean,
    canAccessOperations: Boolean,
    onUsers: () -> Unit,
    onRegistrations: () -> Unit,
    onAccountStates: () -> Unit,
    onPermissions: () -> Unit,
    onOperations: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Panel administrativo", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Herramientas disponibles según los permisos de tu cuenta.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (canManageUsers) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Gestión de usuarios", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Consulta usuarios, fichas y fotografías de perfil. Las imágenes no se muestran en el chat grupal.",
                        style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onUsers, modifier = Modifier.fillMaxWidth()) { Text("Abrir usuarios") }
                }
            }
        }
        if (canReviewRegistrations) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Registros", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Revisa las solicitudes de nuevas cuentas y aprueba o rechaza cada registro.",
                        style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onRegistrations, modifier = Modifier.fillMaxWidth()) { Text("Revisar registros") }
                }
            }
        }
        if (canManageAccountStates) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Estados de cuenta", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Suspensión, bloqueo y reactivación con revocación de sesiones activas.",
                        style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onAccountStates, modifier = Modifier.fillMaxWidth()) { Text("Administrar estados") }
                }
            }
        }
        if (canManagePermissions) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Roles y permisos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Asigna roles y administra restricciones individuales por área. Los límites solo reducen permisos.",
                        style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onPermissions, modifier = Modifier.fillMaxWidth()) { Text("Administrar permisos") }
                }
            }
        }
        if (canAccessOperations) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Operaciones administrativas", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Solicitudes, acreditaciones, chat, comunicaciones, sesiones, auditoría, informes, recursos y sugerencias.", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onOperations, modifier = Modifier.fillMaxWidth()) { Text("Abrir operaciones") }
                }
            }
        }
        if (!canManageUsers && !canReviewRegistrations && !canAccessOperations) {
            Text("Tu cuenta no tiene permisos para los módulos administrativos disponibles.",
                color = MaterialTheme.colorScheme.error)
        }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Volver") }
    }
}
