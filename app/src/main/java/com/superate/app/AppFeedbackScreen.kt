package com.superate.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SupabaseAuthService
import kotlinx.coroutines.launch

@Composable
internal fun AppFeedbackScreen(authService: SupabaseAuthService, isReadOnly: Boolean, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var category by remember { mutableStateOf("bug") }
    var subject by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, enabled = !busy) { Text("← Volver") }
        Text("Errores y sugerencias", style = MaterialTheme.typography.headlineSmall)
        if (isReadOnly) Text("Cuenta en modo de solo lectura.", color = MaterialTheme.colorScheme.error)
        Text("Describe el problema o la mejora que propones. El reporte quedará registrado para revisión administrativa.",
            style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("bug" to "Error", "suggestion" to "Sugerencia", "other" to "Otro").forEach { (value, label) ->
                if (category == value) Button(onClick = { category = value }, enabled = !busy && !isReadOnly) { Text(label) }
                else OutlinedButton(onClick = { category = value }, enabled = !busy && !isReadOnly) { Text(label) }
            }
        }
        OutlinedTextField(
            value = subject, onValueChange = { subject = it; error = null },
            label = { Text("Asunto") }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, enabled = !busy && !isReadOnly, supportingText = { Text("${subject.length}/120") }
        )
        OutlinedTextField(
            value = body, onValueChange = { body = it; error = null },
            label = { Text("Descripción") }, modifier = Modifier.fillMaxWidth(),
            minLines = 5, maxLines = 9, enabled = !busy && !isReadOnly, supportingText = { Text("${body.length}/3000") }
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (sent) Text("Reporte enviado. Gracias por ayudarnos a mejorar Supérate.", color = MaterialTheme.colorScheme.primary)
        Button(
            onClick = {
                if (subject.trim().length !in 3..120 || body.trim().length !in 10..3000) {
                    error = "El asunto debe tener 3–120 caracteres y la descripción 10–3000."
                } else {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            authService.submitAppFeedback(category, subject, body)
                            sent = true
                            subject = ""
                            body = ""
                        } catch (t: Throwable) {
                            error = t.message ?: "No se pudo enviar el reporte."
                        } finally { busy = false }
                    }
                }
            },
            enabled = !busy && !isReadOnly && !sent,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Enviando…" else "Enviar reporte") }
    }
}
