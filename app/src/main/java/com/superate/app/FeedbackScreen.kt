package com.superate.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SupabaseAuthService
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun FeedbackScreen(authService: SupabaseAuthService, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var category by remember { mutableStateOf("suggestion") }
    var subject by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(JSONArray()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    suspend fun refresh() {
        loading = true
        try {
            history = authService.fetchMyFeedback()
        } catch (error: Exception) {
            message = error.message ?: "No se pudo cargar el historial."
            isError = true
        } finally {
            loading = false
        }
    }

    LaunchedEffect(authService) { refresh() }
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onBack) { Text("← Volver a mi cuenta") }
        Text("Comentarios y sugerencias", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Envía errores, sugerencias o preguntas. Los reportes quedan guardados en el mismo historial de Supérate Web.")
        OutlinedTextField(value = category, onValueChange = { category = it.trim().lowercase() }, label = { Text("Categoría: bug, suggestion, question u other") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = subject, onValueChange = { subject = it.take(120) }, label = { Text("Asunto (4–120 caracteres)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = body, onValueChange = { body = it.take(5000) }, label = { Text("Descripción (10–5000 caracteres)") }, minLines = 4, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = {
                scope.launch {
                    loading = true
                    try {
                        authService.submitAppFeedback(category, subject, body)
                        subject = ""
                        body = ""
                        message = "Comentario enviado y guardado."
                        isError = false
                        refresh()
                    } catch (error: Exception) {
                        message = error.message ?: "No se pudo enviar el comentario."
                        isError = true
                    } finally {
                        loading = false
                    }
                }
            },
            enabled = !loading && category in setOf("bug", "suggestion", "question", "other") &&
                subject.trim().length in 4..120 && body.trim().length in 10..5000,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (loading) "Enviando…" else "Enviar comentario") }
        message?.let { Text(it, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.height(8.dp))
        Text("Tus reportes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (history.length() == 0) Text("Todavía no has enviado comentarios.")
        repeat(history.length()) { index ->
            val row = history.optJSONObject(index) ?: JSONObject()
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text(row.optString("subject"), fontWeight = FontWeight.SemiBold)
                Text("${row.optString("category")} · ${row.optString("status")}")
                Text(row.optString("body"))
                if (!row.isNull("admin_note")) Text("Respuesta administrativa: ${row.optString("admin_note")}")
                Text(row.optString("created_at"), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
