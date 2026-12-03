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
import org.json.JSONObject

private data class AdminModule(val title:String,val description:String,val area:String,val rpc:String?=null,val report:Boolean=false,val announcement:Boolean=false,val review:Boolean=false)

@Composable
internal fun AdminOperationsScreen(authService:SupabaseAuthService,permissionLevels:Map<String,Int>,onBack:()->Unit,onOpenSpecialtyReview:()->Unit) {
    val modules=remember { listOf(
        AdminModule("Solicitudes de especialidades","Cola de solicitudes y decisiones.","ACCREDITATIONS",review=true),
        AdminModule("Acreditaciones","Consulta y revocación con motivo.","ACCREDITATIONS","admin_list_accreditations"),
        AdminModule("Historial","Historial de actividad administrativa.","AUDIT","admin_list_audit_events"),
        AdminModule("Chat","Consulta de mensajes del chat grupal.","CHAT","admin_list_chat_messages"),
        AdminModule("Comunicaciones","Publicación de comunicados oficiales.","COMMUNICATIONS",announcement=true),
        AdminModule("Sesiones y dispositivos","Consulta y revocación de sesiones.","SESSIONS","admin_list_device_sessions"),
        AdminModule("Auditoría","Trazabilidad central de operaciones.","AUDIT","admin_list_audit_events"),
        AdminModule("Estadísticas e informes","Indicadores agregados del sistema.","REPORTS",report=true),
        AdminModule("Insignias y recursos","Manifiesto e integridad de insignias.","RESOURCES","admin_list_badge_resources"),
        AdminModule("Errores y sugerencias","Incidencias y seguimiento de reportes.","FEEDBACK","admin_list_feedback")
    ) }
    val scope= rememberCoroutineScope()
    var selected by remember { mutableStateOf<AdminModule?>(null) }
    var rows by remember { mutableStateOf<JSONArray?>(null) }
    var summary by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var announcementText by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }

    fun load(module:AdminModule) {
        selected=module; rows=null; summary=null; error=null; notice=null
        if(module.review) { onOpenSpecialtyReview(); selected=null; return }
        if(module.announcement) return
        busy=true
        scope.launch {
            try {
                if(module.report) summary=authService.fetchAdminReportSummary()
                else rows=authService.fetchAdminOperationList(module.rpc ?: "")
            } catch(t:Throwable) { error=t.message ?: "No se pudo cargar el módulo." }
            finally { busy=false }
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(selected?.title ?: "Operaciones administrativas",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
            TextButton(onClick={ if(selected==null) onBack() else { selected=null; rows=null; summary=null } }) { Text(if(selected==null) "Volver" else "Módulos") }
        }
        if(selected==null) {
            Text("Los módulos se muestran según los permisos efectivos de tu cuenta.",style=MaterialTheme.typography.bodySmall)
            LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                items(modules.filter { (permissionLevels[it.area] ?: 0)>0 },key={it.title}) { m ->
                    Card(Modifier.fillMaxWidth().clickable { load(m) }) {
                        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Text(m.title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                            Text(m.description,style=MaterialTheme.typography.bodySmall)
                            Text(if((permissionLevels[m.area] ?: 0)>=2) "Consulta y gestión autorizada" else "Solo consulta",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        } else {
            error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
            notice?.let { Text(it,color=MaterialTheme.colorScheme.primary) }
            if(selected!!.announcement) {
                OutlinedTextField(value=announcementText,onValueChange={announcementText=it},label={Text("Contenido del comunicado")},modifier=Modifier.fillMaxWidth(),minLines=4)
                Button(enabled=!busy && announcementText.isNotBlank() && (permissionLevels["COMMUNICATIONS"] ?: 0)>=2 && (permissionLevels["CHAT"] ?: 0)>=2,onClick={
                    busy=true
                    scope.launch { try { authService.publishAdminAnnouncement(announcementText); announcementText=""; notice="Comunicado publicado." } catch(t:Throwable) { error=t.message ?: "No se pudo publicar." } finally { busy=false } }
                }) { Text(if(busy) "Publicando…" else "Publicar comunicado") }
            } else if(busy) Text("Cargando…")
            else if(summary!=null) {
                LazyColumn(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    items(summary!!.keys().asSequence().toList()) { key ->
                        Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text(key.replace('_',' '),modifier=Modifier.weight(1f)); Text(summary!!.optString(key),fontWeight=FontWeight.Bold)
                        } }
                    }
                }
            } else if(rows!=null) {
                LazyColumn(verticalArrangement=Arrangement.spacedBy(7.dp)) {
                    items(rows!!.length()) { index ->
                        val item=rows!!.optJSONObject(index) ?: JSONObject()
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Text(item.optString("specialty_name").ifBlank { item.optString("subject") }.ifBlank { item.optString("action") }.ifBlank { item.optString("device_label") }.ifBlank { item.optString("author_username") }.ifBlank { item.optString("username") }.ifBlank { "Registro" },fontWeight=FontWeight.SemiBold)
                                Text(item.toString(),style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if(rows!!.length()==0) Text("No hay registros.")
            }
            if(!busy && !selected!!.announcement) OutlinedButton(onClick={load(selected!!)},modifier=Modifier.fillMaxWidth()) { Text("Actualizar") }
        }
    }
}
