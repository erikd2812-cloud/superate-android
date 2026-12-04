package com.superate.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SupabaseAuthService
import kotlinx.coroutines.launch

@Composable
internal fun PublicProfileScreen(
    username: String,
    authService: SupabaseAuthService,
    onBack: () -> Unit,
) {
    var currentUsername by remember(username) { mutableStateOf(username) }
    var displayName by remember(username) { mutableStateOf<String?>(null) }
    var loading by remember(username) { mutableStateOf(true) }
    var searched by remember(username) { mutableStateOf(false) }

    LaunchedEffect(username) {
        loading = true
        displayName = authService.fetchPublicProfileName(username)
        searched = true
        loading = false
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("SUPÉRATE", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(24.dp))
            Text("Perfil público", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = currentUsername,
                onValueChange = { currentUsername = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '_' }.take(20) },
                label = { Text("Nombre de usuario") },
                prefix = { Text("@") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    loading = true
                    searched = false
                    displayName = null
                },
                enabled = !loading && currentUsername.matches(Regex("[a-z0-9_]{3,20}")),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Buscar perfil") }
            LaunchedEffect(loading, searched, currentUsername) {
                if (loading && !searched && currentUsername.matches(Regex("[a-z0-9_]{3,20}"))) {
                    displayName = authService.fetchPublicProfileName(currentUsername)
                    searched = true
                    loading = false
                }
            }
            Spacer(Modifier.height(24.dp))
            when {
                loading -> CircularProgressIndicator()
                displayName != null -> {
                    Text(displayName!!, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text("@$currentUsername", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                searched -> Text("No se encontró un perfil público con ese nombre de usuario.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(32.dp))
            Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Volver") }
        }
    }
}
