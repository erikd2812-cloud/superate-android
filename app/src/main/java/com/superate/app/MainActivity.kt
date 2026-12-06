package com.superate.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import com.superate.app.ui.theme.SuperateTheme
import com.superate.app.data.remote.PasswordUpdatedButGlobalRevocationFailedException
import com.superate.app.data.remote.DeviceSessionRecord
import com.superate.app.data.repository.RoomSupabaseSessionRepository
import com.superate.app.domain.model.AccountState
import com.superate.app.domain.repository.SessionSnapshot
import io.github.jan.supabase.auth.handleDeeplinks
import kotlinx.coroutines.launch

private enum class AuthScreen {
    WELCOME, LOGIN, REGISTER, RECOVERY, PASSWORD_RECOVERY, CATALOG
}

class MainActivity : ComponentActivity() {
    private val recoverySessionReady = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SuperateTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AuthenticationFlow(
                        recoverySessionReady = recoverySessionReady.value,
                        sessionRepository = (application as? SuperateApplication)?.sessionRepository,
                        application = application as SuperateApplication
                    )
                }
            }
        }
        handleSupabaseDeepLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSupabaseDeepLink(intent)
    }

    private fun handleSupabaseDeepLink(intent: Intent?) {
        if (intent == null) return
        val client = (application as? SuperateApplication)?.supabaseClient ?: return
        val isRecovery = intent.data?.getQueryParameter("flow") == "recovery"
        if (isRecovery) {
            client.handleDeeplinks(intent = intent, onSessionSuccess = {
                recoverySessionReady.value = true
            })
        } else {
            client.handleDeeplinks(intent = intent)
        }
    }
}

@Composable
private fun AuthenticationFlow(
    recoverySessionReady: Boolean,
    sessionRepository: RoomSupabaseSessionRepository?,
    application: SuperateApplication
) {
    var screen by rememberSaveable { mutableStateOf(AuthScreen.WELCOME) }
    var session by remember { mutableStateOf<SessionSnapshot?>(null) }
    var restoringSession by remember { mutableStateOf(true) }

    // Restore the encrypted Supabase session and revalidate the account against the server.
    LaunchedEffect(sessionRepository) {
        if (sessionRepository != null) {
            sessionRepository.refreshSession().onSuccess { session = it }
        }
        restoringSession = false
    }

    // Only show the password form after Supabase successfully exchanges the PKCE callback.
    LaunchedEffect(recoverySessionReady) {
        if (recoverySessionReady) screen = AuthScreen.PASSWORD_RECOVERY
    }

    if (session != null) {
        AccountSessionScreen(
            snapshot = session!!,
            sessionRepository = sessionRepository,
            onUpdated = { session = it },
            onSignedOut = {
                session = null
                screen = AuthScreen.WELCOME
            }
        )
        return
    }

    if (restoringSession) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Comprobando sesión segura…")
        }
        return
    }

    BackHandler(enabled = screen != AuthScreen.WELCOME) {
        screen = when (screen) {
            AuthScreen.LOGIN, AuthScreen.REGISTER -> AuthScreen.WELCOME
            AuthScreen.RECOVERY, AuthScreen.PASSWORD_RECOVERY -> AuthScreen.LOGIN
            AuthScreen.CATALOG -> AuthScreen.WELCOME
            AuthScreen.WELCOME -> AuthScreen.WELCOME
        }
    }

    when (screen) {
        AuthScreen.WELCOME -> WelcomeScreen(
            onLogin = { screen = AuthScreen.LOGIN },
            onRegister = { screen = AuthScreen.REGISTER },
            onCatalog = { screen = AuthScreen.CATALOG }
        )
        AuthScreen.LOGIN -> LoginScreen(
            onBack = { screen = AuthScreen.WELCOME },
            onRecovery = { screen = AuthScreen.RECOVERY },
            sessionRepository = sessionRepository,
            onAuthenticated = { session = it }
        )
        AuthScreen.REGISTER -> RegisterScreen(
            onBack = { screen = AuthScreen.WELCOME }
        )
        AuthScreen.RECOVERY -> RecoveryScreen(
            onBack = { screen = AuthScreen.LOGIN }
        )
        AuthScreen.PASSWORD_RECOVERY -> PasswordRecoveryScreen(
            onBack = { screen = AuthScreen.LOGIN }
        )
        AuthScreen.CATALOG -> CatalogScreen(
            application = application,
            onBack = { screen = AuthScreen.WELCOME }
        )
    }
}


private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun AccountSessionScreen(
    snapshot: SessionSnapshot,
    sessionRepository: RoomSupabaseSessionRepository?,
    onUpdated: (SessionSnapshot) -> Unit,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val launchIntent = context.findActivity()?.intent
    val openChatFromPush = launchIntent?.getBooleanExtra("superate_open_chat", false) == true
    val openNotificationsFromPush = launchIntent?.hasExtra("superate_notification_id") == true && !openChatFromPush
    var showGroupChat by rememberSaveable { mutableStateOf(openChatFromPush) }
    var showAdminOperations by rememberSaveable { mutableStateOf(false) }
    var showNotifications by rememberSaveable { mutableStateOf(openNotificationsFromPush) }
    var showSpecialtyRequests by rememberSaveable { mutableStateOf(false) }
    var showFeedback by rememberSaveable { mutableStateOf(false) }
    var username by remember(snapshot.username) { mutableStateOf(snapshot.username) }
    var publicName by remember(snapshot.displayName) { mutableStateOf(snapshot.displayName) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var photoBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var deviceSessions by remember { mutableStateOf<List<DeviceSessionRecord>>(emptyList()) }
    val currentDeviceId = sessionRepository?.currentDeviceId()
    val scope = rememberCoroutineScope()
    val application = context.applicationContext as? SuperateApplication
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && application != null) {
            runCatching {
                if (FirebaseApp.getApps(context).isNotEmpty()) {
                    FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                        scope.launch { runCatching { application.authService.registerMyPushToken(token) } }
                    }
                }
            }
        }
    }
    val accreditationCache = application?.specialtyAccreditationCache
    val accreditedSpecialtiesState = accreditationCache
        ?.observeForUser(snapshot.userId)
        ?.collectAsState(initial = emptyList())
    val accreditedSpecialties = accreditedSpecialtiesState?.value.orEmpty()
    var accreditationSyncing by remember { mutableStateOf(false) }
    var accreditationSyncMessage by remember { mutableStateOf<String?>(null) }
    val photoRepository = (context.applicationContext as? SuperateApplication)?.profilePhotoRepository
    val readOnly = snapshot.isOffline || snapshot.accountState != AccountState.APPROVED

    if (showAdminOperations && application != null) {
        AdminOperationsScreen(
            application = application,
            authService = application.authService,
            onBack = { showAdminOperations = false }
        )
        return
    }

    if (showNotifications && application != null) {
        NotificationsScreen(
            authService = application.authService,
            onBack = { showNotifications = false }
        )
        return
    }

    if (showSpecialtyRequests && application != null) {
        SpecialtyRequestsScreen(
            application = application,
            userId = snapshot.userId,
            isOffline = snapshot.isOffline,
            onBack = { showSpecialtyRequests = false }
        )
        return
    }

    if (showFeedback && application != null) {
        FeedbackScreen(
            authService = application.authService,
            onBack = { showFeedback = false }
        )
        return
    }

    if (showGroupChat) {
        val chatApplication = application
        if (chatApplication != null) {
            GroupChatScreen(
                application = chatApplication,
                authService = chatApplication.authService,
                isOfflineSession = snapshot.isOffline,
                onBack = { showGroupChat = false }
            )
            return
        }
    }

    LaunchedEffect(snapshot.userId, snapshot.profilePhotoRemoteKey, photoRepository, snapshot.isOffline) {
        if (snapshot.isOffline) return@LaunchedEffect
        val bytes = if (snapshot.profilePhotoRemoteKey == null) null
            else photoRepository?.loadPhoto(snapshot.userId, snapshot.profilePhotoRemoteKey)
        photoBitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }

    LaunchedEffect(snapshot.userId, snapshot.accountState, snapshot.isOffline, application) {
        if (!snapshot.isOffline && snapshot.accountState == AccountState.APPROVED && application != null &&
            application.authService.hasActiveOnlineSession() && FirebaseApp.getApps(context).isNotEmpty()
        ) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                    scope.launch { runCatching { application.authService.registerMyPushToken(token) } }
                }
            }
        }
    }

    LaunchedEffect(snapshot.userId, snapshot.isOffline, application) {
        if (!snapshot.isOffline && application != null) {
            accreditationSyncing = true
            accreditationSyncMessage = null
            try {
                application.synchronizeAccreditations(snapshot.userId)
                accreditationSyncMessage = "Acreditaciones actualizadas desde Supérate."
            } catch (_: Exception) {
                accreditationSyncMessage = "No se pudo actualizar. Se conserva la última copia guardada."
            } finally {
                accreditationSyncing = false
            }
        } else {
            accreditationSyncMessage = "Modo sin conexión: se muestran las acreditaciones guardadas en este dispositivo."
        }
    }

    LaunchedEffect(snapshot.userId, sessionRepository) {
        deviceSessions = runCatching {
            sessionRepository?.activeDeviceSessions(snapshot.userId).orEmpty()
        }.getOrDefault(emptyList())
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                loading = true
                message = null
                try {
                    val mimeType = context.contentResolver.getType(uri)
                        ?: throw IllegalArgumentException("No se pudo identificar el formato de la imagen.")
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("No se pudo leer la imagen seleccionada.")
                    if (bytes.size > 5 * 1024 * 1024) {
                        throw IllegalArgumentException("La fotografía debe pesar como máximo 5 MB.")
                    }
                    val repository = photoRepository
                        ?: throw IllegalStateException("El servicio de fotografías no está configurado.")
                    repository.updatePhoto(snapshot.userId, bytes, mimeType)
                    val updated = sessionRepository?.refreshSession()?.getOrThrow()
                    if (updated != null) onUpdated(updated)
                    messageIsError = false
                    message = "Fotografía actualizada y sincronizada."
                } catch (error: Exception) {
                    messageIsError = true
                    message = error.message ?: "No se pudo actualizar la fotografía."
                } finally {
                    loading = false
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Supérate", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Sesión autenticada y perfil sincronizado", modifier = Modifier.padding(top = 6.dp, bottom = 20.dp))
        Button(
            onClick = {
                scope.launch {
                    loading = true
                    message = null
                    try {
                        val updated = sessionRepository?.refreshSession()?.getOrThrow()
                            ?: throw IllegalStateException("No se pudo actualizar la sesión.")
                        onUpdated(updated)
                        val app = application ?: throw IllegalStateException("La aplicación no está disponible.")
                        app.synchronizeAccreditations(snapshot.userId)
                        when (val catalogResult = app.synchronizeCatalog()) {
                            is com.superate.app.domain.catalog.CatalogSyncResult.Updated -> Unit
                            is com.superate.app.domain.catalog.CatalogSyncResult.Failed ->
                                throw IllegalStateException(catalogResult.reason)
                        }
                        messageIsError = false
                        message = "Perfil, acreditaciones y catálogo actualizados desde Supabase."
                    } catch (error: Exception) {
                        messageIsError = true
                        message = error.message ?: "No se pudieron actualizar los datos."
                    } finally {
                        loading = false
                    }
                }
            },
            enabled = !loading && !snapshot.isOffline && sessionRepository != null && application != null,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
        ) { Text(if (loading) "Actualizando datos…" else "Actualizar datos desde Supérate Web") }
        Button(
            onClick = { showGroupChat = true },
            enabled = !snapshot.isOffline && snapshot.accountState == AccountState.APPROVED,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
        ) { Text("Chat comunitario") }

        Button(
            onClick = { showNotifications = true },
            enabled = !snapshot.isOffline && snapshot.accountState == AccountState.APPROVED && application != null,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
        ) { Text("Notificaciones") }
        Button(
            onClick = { showSpecialtyRequests = true },
            enabled = !snapshot.isOffline && snapshot.accountState == AccountState.APPROVED && application != null,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
        ) { Text("Solicitar especialidades") }
        Button(
            onClick = { showFeedback = true },
            enabled = !snapshot.isOffline && snapshot.accountState == AccountState.APPROVED && application != null,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
        ) { Text("Comentarios y sugerencias") }
        if (snapshot.role.isNotBlank() && snapshot.role != "USER") {
            Button(
                onClick = { showAdminOperations = true },
                enabled = !snapshot.isOffline && snapshot.accountState == AccountState.APPROVED && application != null,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            ) { Text("Centro de operaciones administrativas") }
        }
        if (snapshot.isOffline) {
            Text(
                "MODO SIN CONEXIÓN · Acceso local de solo lectura. La licencia dura como máximo 7 días y se invalida al reiniciar el dispositivo. No cierres sesión sin conexión.",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 16.dp)
            )
        } else if (snapshot.accountState != AccountState.APPROVED) {
            Text(
                "Tu cuenta está en modo de solo lectura hasta que administración restablezca la autorización.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 16.dp)
            )
        }
        Text("Fotografía de perfil")
        if (photoBitmap != null) {
            Image(
                bitmap = photoBitmap!!,
                contentDescription = "Fotografía de perfil",
                contentScale = ContentScale.Crop,
                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp).size(112.dp).clip(CircleShape)
            )
        } else {
            Text("Sin fotografía de perfil", modifier = Modifier.padding(vertical = 12.dp))
        }
        Button(
            enabled = !loading && !readOnly && photoRepository != null,
            onClick = { photoPicker.launch("image/*") },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Cambiar fotografía")
        }
        if (snapshot.profilePhotoRemoteKey != null) {
            TextButton(
                enabled = !loading && photoRepository != null,
                onClick = {
                    val repository = photoRepository ?: return@TextButton
                    loading = true
                    scope.launch {
                        try {
                            repository.removePhoto(snapshot.userId)
                            val updated = sessionRepository?.refreshSession()?.getOrThrow()
                            if (updated != null) onUpdated(updated)
                            photoBitmap = null
                            messageIsError = false
                            message = "Fotografía eliminada."
                        } catch (error: Exception) {
                            messageIsError = true
                            message = error.message ?: "No se pudo eliminar la fotografía."
                        } finally {
                            loading = false
                        }
                    }
                },
                modifier = Modifier.align(Alignment.End)
            ) {
                Text("Quitar fotografía")
            }
        }
        Text(
            "Solo tú y la administración pueden verla. No aparece en el chat grupal ni en perfiles públicos. " +
                "Los usuarios pueden cambiarla una vez cada 30 días; volver a seleccionar la misma imagen no consume el plazo. " +
                "La administración puede modificar fotografías sin ese límite.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 18.dp)
        )
        Text("Dispositivos conectados", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (deviceSessions.isEmpty()) {
            Text("No se pudieron cargar los dispositivos o no hay sesiones registradas.", style = MaterialTheme.typography.bodySmall)
        } else {
            deviceSessions.filter { it.revokedAtEpochMillis == null }.forEach { device ->
                val isCurrentDevice = device.deviceId == currentDeviceId
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(
                        if (isCurrentDevice) "${device.deviceLabel} · Este dispositivo"
                        else device.deviceLabel,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "Última actividad: ${java.time.Instant.ofEpochMilli(device.lastSeenAtEpochMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!isCurrentDevice) {
                        TextButton(
                            enabled = !loading && !readOnly && sessionRepository != null,
                            onClick = {
                                val repository = sessionRepository ?: return@TextButton
                                loading = true
                                scope.launch {
                                    try {
                                        repository.revokeDeviceSession(device.sessionId)
                                        deviceSessions = repository.activeDeviceSessions(snapshot.userId)
                                        messageIsError = false
                                        message = "Dispositivo desconectado."
                                    } catch (error: Exception) {
                                        messageIsError = true
                                        message = error.message ?: "No se pudo desconectar el dispositivo."
                                    } finally {
                                        loading = false
                                    }
                                }
                            }
                        ) {
                            Text("Desconectar dispositivo")
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text("Especialidades acreditadas", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            if (snapshot.isOffline) "Copia local disponible sin conexión."
            else "La información se actualiza desde el servidor y queda guardada en este dispositivo.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            enabled = !snapshot.isOffline && !accreditationSyncing && application != null,
            onClick = {
                val app = application ?: return@Button
                accreditationSyncing = true
                accreditationSyncMessage = null
                scope.launch {
                    try {
                        app.synchronizeAccreditations(snapshot.userId)
                        accreditationSyncMessage = "Acreditaciones actualizadas."
                    } catch (_: Exception) {
                        accreditationSyncMessage = "No se pudo actualizar. Se conserva la última copia guardada."
                    } finally {
                        accreditationSyncing = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (accreditationSyncing) "Actualizando…" else "Actualizar acreditaciones")
        }
        accreditationSyncMessage?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (accreditedSpecialties.isEmpty()) {
            Text(
                "No hay especialidades acreditadas guardadas para esta cuenta.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            accreditedSpecialties.forEach { specialty ->
                val badgeBitmap = remember(specialty.code, accreditedSpecialtiesState?.value) {
                    application?.badgeAssetStore?.readBadge(specialty.code)?.let { bytes ->
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (badgeBitmap != null) {
                        Image(
                            bitmap = badgeBitmap,
                            contentDescription = "Insignia ${specialty.name}",
                            modifier = Modifier.size(44.dp).padding(end = 8.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(specialty.name, fontWeight = FontWeight.Medium)
                        Text(specialty.code, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (application != null) {
            Spacer(modifier = Modifier.height(18.dp))
            CommunityBadgesSection(
                application = application,
                userId = snapshot.userId,
                isPrimaryAdmin = snapshot.role == "PRIMARY_ADMIN",
                canManage = !readOnly && snapshot.role == "PRIMARY_ADMIN",
                isOnline = !snapshot.isOffline
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text("Estado de cuenta: ${snapshot.accountState.name}")
        Text("Tipo de cuenta: ${snapshot.role}")
        Text("ID de usuario: ${snapshot.userId}", style = MaterialTheme.typography.bodySmall)
        Spacer(modifier = Modifier.height(18.dp))
        OutlinedTextField(
            value = username,
            onValueChange = { username = it; message = null },
            label = { Text("Nombre de usuario") },
            singleLine = true,
            enabled = !loading && !readOnly,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = publicName,
            onValueChange = { publicName = it; message = null },
            label = { Text("Nombre público") },
            singleLine = true,
            enabled = !loading && !readOnly,
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !loading && !readOnly && sessionRepository != null &&
                (username != snapshot.username || publicName != snapshot.displayName),
            onClick = {
                val repository = sessionRepository ?: return@Button
                loading = true
                message = null
                scope.launch {
                    try {
                        if (username != snapshot.username) {
                            onUpdated(repository.updateUsername(username).getOrThrow())
                        }
                        if (publicName != snapshot.displayName) {
                            onUpdated(repository.updatePublicName(publicName).getOrThrow())
                        }
                        messageIsError = false
                        message = "Perfil actualizado y sincronizado."
                    } catch (error: Exception) {
                        messageIsError = true
                        message = error.message ?: "No se pudo actualizar el perfil."
                    } finally {
                        loading = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (loading) "Guardando…" else "Guardar perfil")
        }
        message?.let {
            Text(
                it,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 10.dp)
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        when (snapshot.accountState) {
            AccountState.APPROVED -> Text("Tu cuenta está aprobada.")
            AccountState.PENDING -> Text("Tu registro está pendiente de aprobación administrativa.")
            AccountState.REJECTED -> Text("Tu solicitud de acceso fue rechazada. Contacta con administración.")
            AccountState.SUSPENDED -> Text("Tu cuenta está suspendida.")
            AccountState.BLOCKED -> Text("Tu cuenta está bloqueada.")
        }
        Spacer(modifier = Modifier.height(20.dp))
        TextButton(
            enabled = !loading && !snapshot.isOffline,
            onClick = {
                scope.launch {
                    try {
                        sessionRepository?.signOut()
                        onSignedOut()
                    } catch (error: Exception) {
                        messageIsError = true
                        message = error.message ?: "No se pudo revocar la sesión en el servidor. Mantuvimos la sesión abierta para reintentar."
                    }
                }
            },
            modifier = Modifier.align(Alignment.End)
        ) {
            Text("Cerrar sesión")
        }
    }
}

@Composable
private fun AuthPage(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        TextButton(onClick = onBack, modifier = Modifier.align(Alignment.Start)) {
            Text("← Volver")
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp)
        )
        content()
    }
}

@Composable
private fun WelcomeScreen(
    onLogin: () -> Unit,
    onRegister: () -> Unit,
    onCatalog: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Supérate",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "El límite está en seguir creciendo",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 8.dp, bottom = 40.dp)
        )
        OutlinedButton(onClick = onCatalog, modifier = Modifier.fillMaxWidth()) {
            Text("Explorar especialidades")
        }
        Spacer(modifier = Modifier.height(12.dp))
        Button(onClick = onLogin, modifier = Modifier.fillMaxWidth()) {
            Text("Iniciar sesión")
        }
        Spacer(modifier = Modifier.height(12.dp))
        androidx.compose.material3.OutlinedButton(
            onClick = onRegister,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Crear una cuenta")
        }
        Text(
            text = "Tu crecimiento comienza aquí",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 36.dp)
        )
    }
}

@Composable
private fun LoginScreen(
    onBack: () -> Unit,
    onRecovery: () -> Unit,
    sessionRepository: RoomSupabaseSessionRepository?,
    onAuthenticated: (SessionSnapshot) -> Unit
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val authRemote = (context.applicationContext as? SuperateApplication)?.usernameAuthRemote

    AuthPage(
        title = "Bienvenido",
        subtitle = "Inicia sesión con tu nombre de usuario.",
        onBack = onBack
    ) {
        OutlinedTextField(
            value = username,
            onValueChange = { username = it; message = null },
            label = { Text("Nombre de usuario") },
            singleLine = true,
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; message = null },
            label = { Text("Contraseña") },
            singleLine = true,
            enabled = !loading,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        TextButton(
            onClick = onRecovery,
            enabled = !loading,
            modifier = Modifier.align(Alignment.End)
        ) {
            Text("¿Olvidaste tu contraseña?")
        }
        Button(
            enabled = !loading,
            onClick = {
                val validationError = AuthValidation.validateLogin(username, password)
                if (validationError != null) {
                    messageIsError = true
                    message = validationError
                } else if (authRemote == null || sessionRepository == null) {
                    messageIsError = true
                    message = "El servicio de autenticación y perfiles no está configurado."
                } else {
                    loading = true
                    message = null
                    scope.launch {
                        try {
                            authRemote.signIn(username, password)
                            val snapshot = sessionRepository.refreshSession().getOrThrow()
                            onAuthenticated(snapshot)
                            password = ""
                        } catch (error: Exception) {
                            runCatching { authRemote.signOut() }
                            messageIsError = true
                            message = error.message ?: "No se pudo iniciar sesión."
                        } finally {
                            loading = false
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (loading) "Conectando…" else "Iniciar sesión")
        }
        message?.let {
            Text(
                text = it,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}

@Composable
private fun RegisterScreen(onBack: () -> Unit) {
    var fullName by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val authRemote = (context.applicationContext as? SuperateApplication)?.usernameAuthRemote

    AuthPage(
        title = "Crear cuenta",
        subtitle = "Completa tus datos. El registro requiere aprobación administrativa.",
        onBack = onBack
    ) {
        OutlinedTextField(
            value = fullName,
            onValueChange = { fullName = it; message = null },
            label = { Text("Nombre completo") },
            singleLine = true,
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = username,
            onValueChange = { username = it; message = null },
            label = { Text("Nombre de usuario") },
            singleLine = true,
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = email,
            onValueChange = { email = it; message = null },
            label = { Text("Correo electrónico") },
            singleLine = true,
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; message = null },
            label = { Text("Contraseña (mínimo 8 caracteres)") },
            singleLine = true,
            enabled = !loading,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = confirmation,
            onValueChange = { confirmation = it; message = null },
            label = { Text("Confirmar contraseña") },
            singleLine = true,
            enabled = !loading,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            enabled = !loading,
            onClick = {
                val validationError = AuthValidation.validateRegistration(
                    fullName, username, email, password, confirmation
                )
                if (validationError != null) {
                    messageIsError = true
                    message = validationError
                } else if (authRemote == null) {
                    messageIsError = true
                    message = "El servicio de registro no está configurado."
                } else {
                    loading = true
                    message = null
                    scope.launch {
                        try {
                            authRemote.signUp(fullName, username, email, password)
                            messageIsError = false
                            message = "Solicitud de registro enviada. La cuenta queda pendiente de aprobación administrativa. Si se solicita confirmar el correo, revisa tu bandeja de entrada."
                            password = ""
                            confirmation = ""
                        } catch (error: Exception) {
                            messageIsError = true
                            message = "No se pudo completar el registro. Comprueba los datos e inténtalo de nuevo."
                        } finally {
                            loading = false
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (loading) "Enviando…" else "Enviar solicitud de registro")
        }
        message?.let {
            Text(
                text = it,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}

@Composable
private fun RecoveryScreen(onBack: () -> Unit) {
    var account by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val authRemote = (context.applicationContext as? SuperateApplication)?.usernameAuthRemote

    AuthPage(
        title = "Recuperar acceso",
        subtitle = "Introduce tu nombre de usuario o correo electrónico.",
        onBack = onBack
    ) {
        OutlinedTextField(
            value = account,
            onValueChange = { account = it; message = null },
            label = { Text("Usuario o correo electrónico") },
            singleLine = true,
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            enabled = !loading,
            onClick = {
                val validationError = AuthValidation.validateRecovery(account)
                if (validationError != null) {
                    messageIsError = true
                    message = validationError
                } else if (authRemote == null) {
                    messageIsError = true
                    message = "El servicio de recuperación no está configurado."
                } else {
                    loading = true
                    message = null
                    scope.launch {
                        try {
                            authRemote.requestPasswordRecovery(account)
                            messageIsError = false
                            message = "Si la cuenta existe y está habilitada, recibirás instrucciones para recuperar el acceso. Revisa tu correo."
                        } catch (error: Exception) {
                            messageIsError = true
                            message = error.message ?: "No se pudo enviar la solicitud."
                        } finally {
                            loading = false
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (loading) "Enviando…" else "Enviar instrucciones")
        }
        message?.let {
            Text(
                text = it,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}

@Composable
private fun PasswordRecoveryScreen(onBack: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val authRemote = (context.applicationContext as? SuperateApplication)?.usernameAuthRemote

    AuthPage(
        title = "Nueva contraseña",
        subtitle = "Elige una contraseña nueva para recuperar tu cuenta.",
        onBack = onBack
    ) {
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; message = null },
            label = { Text("Nueva contraseña") },
            singleLine = true,
            enabled = !loading,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = confirmation,
            onValueChange = { confirmation = it; message = null },
            label = { Text("Confirmar nueva contraseña") },
            singleLine = true,
            enabled = !loading,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            enabled = !loading,
            onClick = {
                if (password.length < 8) {
                    messageIsError = true
                    message = "La contraseña debe tener al menos 8 caracteres."
                } else if (password != confirmation) {
                    messageIsError = true
                    message = "Las contraseñas no coinciden."
                } else if (authRemote == null) {
                    messageIsError = true
                    message = "El servicio de autenticación no está configurado."
                } else {
                    loading = true
                    message = null
                    scope.launch {
                        try {
                            authRemote.updatePassword(password)
                            password = ""
                            confirmation = ""
                            messageIsError = false
                            message = "Contraseña actualizada. Ya puedes iniciar sesión con tu nueva contraseña."
                        } catch (error: Exception) {
                            messageIsError = true
                            message = if (error is PasswordUpdatedButGlobalRevocationFailedException) {
                                "La contraseña se actualizó, pero no se pudo confirmar el cierre de las demás sesiones. Inicia sesión de nuevo y revisa tus dispositivos."
                            } else {
                                error.message ?: "No se pudo actualizar la contraseña. Solicita un nuevo enlace."
                            }
                        } finally {
                            loading = false
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (loading) "Actualizando…" else "Guardar nueva contraseña")
        }
        message?.let {
            Text(
                text = it,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}