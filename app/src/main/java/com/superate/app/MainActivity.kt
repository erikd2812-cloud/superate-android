package com.superate.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.superate.app.auth.DeviceSessionInfo
import com.superate.app.auth.SecureAuthStore
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.data.notifications.NotificationRemoteDataSource
import com.superate.app.data.remote.DeviceSessionRecord
import com.superate.app.data.remote.PasswordUpdatedButGlobalRevocationFailedException
import com.superate.app.data.repository.DeviceSessionLimitException
import com.superate.app.data.repository.RoomSupabaseSessionRepository
import com.superate.app.domain.model.AccountState
import com.superate.app.domain.repository.SessionSnapshot
import com.superate.app.ui.theme.SuperateColorTheme
import com.superate.app.ui.theme.SuperateTheme
import io.github.jan.supabase.auth.handleDeeplinks
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

























































private enum class AuthScreen {
    WELCOME, LOGIN, REGISTER, RECOVERY, PASSWORD_RECOVERY, CATALOG
}

class MainActivity : ComponentActivity() {
    private val recoverySessionReady = mutableStateOf(false)
    private val selectedTheme = mutableStateOf(SuperateColorTheme.LIGHT)
    private val openNotifications = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences("superate_preferences", MODE_PRIVATE)
        selectedTheme.value = runCatching {
            SuperateColorTheme.valueOf(preferences.getString("color_theme", "LIGHT") ?: "LIGHT")
        }.getOrDefault(SuperateColorTheme.LIGHT)
        openNotifications.value = intent?.getBooleanExtra("open_notifications", false) == true
        setContent {
            SuperateTheme(colorTheme = selectedTheme.value) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AuthenticationFlow(
                        recoverySessionReady = recoverySessionReady.value,
                        sessionRepository = (application as? SuperateApplication)?.sessionRepository,
                        application = application as SuperateApplication,
                        selectedTheme = selectedTheme.value,
                        onThemeChange = { theme ->
                            selectedTheme.value = theme
                            preferences.edit().putString("color_theme", theme.name).apply()
                        },
                        openNotifications = openNotifications.value,
                        onConsumeNotificationIntent = { openNotifications.value = false }
                    )
                }
            }
        }
        handleSupabaseDeepLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("open_notifications", false)) openNotifications.value = true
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
    application: SuperateApplication,
    selectedTheme: SuperateColorTheme,
    onThemeChange: (SuperateColorTheme) -> Unit,
    openNotifications: Boolean,
    onConsumeNotificationIntent: () -> Unit
) {
    var screen by rememberSaveable { mutableStateOf(AuthScreen.WELCOME) }
    var session by remember { mutableStateOf<SessionSnapshot?>(null) }
    var restoringSession by remember { mutableStateOf(true) }
    var welcomeNotice by rememberSaveable { mutableStateOf<String?>(null) }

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
        AuthenticatedScreen(
            application = application,
            authService = application.authService,
            sessionRepository = sessionRepository,
            sessionSnapshot = session!!,
            onSessionUpdated = { session = it },
            isOfflineSession = session!!.isOffline,
            accountState = session!!.accountState,
            onBack = {},
            onLogout = { notice ->
                session = null
                screen = AuthScreen.WELCOME
                welcomeNotice = notice
            },
            openNotifications = openNotifications,
            selectedTheme = selectedTheme,
            onThemeChange = onThemeChange,
            onConsumeNotificationIntent = onConsumeNotificationIntent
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
            notice = welcomeNotice,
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

@Composable
private fun AuthenticatedScreen(
    application: SuperateApplication,
    authService: SupabaseAuthService,
    sessionRepository: RoomSupabaseSessionRepository?,
    sessionSnapshot: SessionSnapshot,
    onSessionUpdated: (SessionSnapshot) -> Unit,
    isOfflineSession: Boolean,
    accountState: AccountState,
    onBack: () -> Unit,
    onLogout: (String) -> Unit,
    openNotifications: Boolean,
    selectedTheme: SuperateColorTheme,
    onThemeChange: (SuperateColorTheme) -> Unit,
    onConsumeNotificationIntent: () -> Unit
) {
    val authOffline by authService.offlineMode.collectAsState()
    val offline = isOfflineSession || authOffline
    val accountReadOnly = accountState != AccountState.APPROVED
    val readOnly = offline || accountReadOnly
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(sessionRepository) {
        if (sessionRepository != null) {
            while (true) {
                delay(45L * 60L * 1000L)
                val refreshed = sessionRepository.refreshSession()
                refreshed.onSuccess(onSessionUpdated)
                if (refreshed.isFailure) {
                    onLogout("La sesión dejó de estar autorizada. Inicia sesión de nuevo.")
                    return@LaunchedEffect
                }
            }
        }
    }
    var showSpecialtyRequests by rememberSaveable { mutableStateOf(false) }
    var showSpecialtyReview by rememberSaveable { mutableStateOf(false) }
    var showAccreditationProgress by rememberSaveable { mutableStateOf(false) }
    var showMyAccount by rememberSaveable { mutableStateOf(false) }
    var showAdminUsers by rememberSaveable { mutableStateOf(false) }
    var showAdminDashboard by rememberSaveable { mutableStateOf(false) }
    var showAdminRegistrations by rememberSaveable { mutableStateOf(false) }
    var showAdminAccountStatus by rememberSaveable { mutableStateOf(false) }
    var showAdminPermissions by rememberSaveable { mutableStateOf(false) }
    var showAdminOperations by rememberSaveable { mutableStateOf(false) }
    var showGroupChat by rememberSaveable { mutableStateOf(false) }
    var showNotifications by rememberSaveable { mutableStateOf(false) }
    var showAppFeedback by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openNotifications) {
        if (openNotifications) {
            showNotifications = true
            onConsumeNotificationIntent()
        }
    }
    var canManageUsers by remember { mutableStateOf(false) }
    var canReviewRegistrations by remember { mutableStateOf(false) }
    var canManageAccountStates by remember { mutableStateOf(false) }
    var canManagePermissions by remember { mutableStateOf(false) }
    var canOpenSpecialtyReview by remember { mutableStateOf(false) }
    var adminOperationPermissions by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var chatUnreadCount by remember { mutableStateOf(0L) }
    var notificationUnreadCount by remember { mutableStateOf(0) }

    val pushConfigured = remember(application) { FirebaseApp.getApps(application).isNotEmpty() }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Permission is optional; the in-app inbox remains available. */ }

    LaunchedEffect(offline, pushConfigured) {
        if (!offline && pushConfigured) {
            runCatching {
                FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                    scope.launch {
                        runCatching {
                            NotificationRemoteDataSource(authService).registerPushToken(token)
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(showGroupChat, offline) {
        if (!showGroupChat && !offline) {
            chatUnreadCount = runCatching {
                com.superate.app.data.chat.ChatRemoteDataSource(authService).unreadCount()
            }.getOrDefault(0L)
        } else if (offline) {
            chatUnreadCount = 0L
        }
    }

    LaunchedEffect(showNotifications, offline) {
        if (!showNotifications && !offline) {
            notificationUnreadCount = runCatching {
                NotificationRemoteDataSource(authService).unreadCount()
            }.getOrDefault(0)
        } else if (offline) {
            notificationUnreadCount = 0
        }
    }

    LaunchedEffect(readOnly) {
        canOpenSpecialtyReview = if (readOnly) false else
            runCatching { authService.fetchAccreditationPermissionLevel() > 0 }.getOrDefault(false)
        canManageUsers = if (readOnly) false else
            runCatching { authService.fetchPermissionLevel("USERS") > 0 }.getOrDefault(false)
        canReviewRegistrations = if (readOnly) false else
            runCatching { authService.fetchPermissionLevel("REGISTRATIONS") > 0 }.getOrDefault(false)
        canManageAccountStates = if (readOnly) false else
            runCatching { authService.fetchPermissionLevel("USERS") >= 2 }.getOrDefault(false)
        canManagePermissions = if (readOnly) false else
            runCatching { authService.fetchPermissionLevel("USERS") >= 3 }.getOrDefault(false)
        val areas = listOf("SPECIALTIES","ACCREDITATIONS","REGISTRATIONS","CHAT","COMMUNICATIONS","SESSIONS","REPORTS","RESOURCES","AUDIT","FEEDBACK")
        adminOperationPermissions = if (readOnly) emptyMap() else areas.associateWith { area ->
            runCatching { authService.fetchPermissionLevel(area) }.getOrDefault(0)
        }
    }
    LaunchedEffect(readOnly) {
        if (readOnly) {
            showSpecialtyReview = false
            showAdminUsers = false
            showAdminPermissions = false
            showAdminAccountStatus = false
            showAdminRegistrations = false
            showAdminOperations = false
            showAdminDashboard = false
        }
    }

    if (showSpecialtyReview && !readOnly) {
        SpecialtyReviewScreen(authService = authService, onBack = { showSpecialtyReview = false })
        return
    }

    if (showSpecialtyRequests) {
        SpecialtyRequestsScreen(
            application = application,
            authService = authService,
            readOnly = accountReadOnly,
            onBack = { showSpecialtyRequests = false }
        )
        return
    }

    if (showAccreditationProgress) {
        AccreditationProgressScreen(
            application = application,
            authService = authService,
            onBack = { showAccreditationProgress = false }
        )
        return
    }

    if (showMyAccount) {
        MyAccountScreen(authService = authService, profilePhotoRepository = application.profilePhotoRepository, snapshot = sessionSnapshot, isReadOnly = readOnly, onBack = { showMyAccount = false })
        return
    }

    if (showAdminUsers && !readOnly) {
        AdminUserProfilesScreen(authService = authService, profilePhotoRepository = application.profilePhotoRepository, onBack = { showAdminUsers = false })
        return
    }

    if (showAdminPermissions && !readOnly) {
        AdminPermissionsScreen(authService = authService, onBack = { showAdminPermissions = false })
        return
    }

    if (showAdminAccountStatus && !readOnly) {
        AdminAccountStatusScreen(authService = authService, onBack = { showAdminAccountStatus = false })
        return
    }

    if (showAdminRegistrations && !readOnly) {
        AdminRegistrationReviewScreen(authService = authService, onBack = { showAdminRegistrations = false })
        return
    }

    if (showAdminOperations && !readOnly) {
        AdminOperationsScreen(
            authService = authService,
            permissionLevels = adminOperationPermissions,
            onBack = { showAdminOperations = false },
            onOpenSpecialtyReview = { showAdminOperations = false; showSpecialtyReview = true },
            onOpenGroupChat = { showAdminOperations = false; showGroupChat = true }
        )
        return
    }

    if (showAdminDashboard && !readOnly) {
        AdminDashboardScreen(
            canManageUsers = canManageUsers,
            canReviewRegistrations = canReviewRegistrations,
            canManageAccountStates = canManageAccountStates,
            canManagePermissions = canManagePermissions,
            canAccessOperations = adminOperationPermissions.values.any { it > 0 },
            onUsers = { showAdminDashboard = false; showAdminUsers = true },
            onRegistrations = { showAdminDashboard = false; showAdminRegistrations = true },
            onAccountStates = { showAdminDashboard = false; showAdminAccountStatus = true },
            onPermissions = { showAdminDashboard = false; showAdminPermissions = true },
            onOperations = { showAdminDashboard = false; showAdminOperations = true },
            onBack = { showAdminDashboard = false }
        )
        return
    }

    if (showAppFeedback) {
        AppFeedbackScreen(authService = authService, isReadOnly = readOnly, onBack = { showAppFeedback = false })
        return
    }

    if (showNotifications) {
        NotificationsScreen(
            authService = authService,
            isOfflineSession = offline,
            isReadOnly = accountReadOnly,
            onBack = { showNotifications = false },
            onOpenTarget = { targetType, _ ->
                showNotifications = false
                if (targetType == "chat_message") showGroupChat = true else showSpecialtyRequests = true
            }
        )
        return
    }

    if (showGroupChat) {
        GroupChatScreen(
            application = application,
            authService = authService,
            isOfflineSession = offline,
            isReadOnly = accountReadOnly,
            onBack = { showGroupChat = false }
        )
        return
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    var showThemeDialog by remember { mutableStateOf(false) }
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeProfilePhoto(authService, application.profilePhotoRepository)
                    Text("Supérate", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    NavigationDrawerItem(
                        label = { Text("Apariencia · ${themeDisplayName(selectedTheme)}") },
                        selected = false,
                        onClick = { showThemeDialog = true }
                    )
                    NavigationDrawerItem(
                        label = { Text("Mi cuenta") },
                        selected = false,
                        onClick = { scope.launch { drawerState.close(); showMyAccount = true } }
                    )
                    NavigationDrawerItem(
                        label = { Text(if (notificationUnreadCount > 0) "Notificaciones · ${notificationUnreadCount.coerceAtMost(99)}" else "Notificaciones") },
                        selected = false,
                        onClick = { scope.launch { drawerState.close(); showNotifications = true } }
                    )
                    NavigationDrawerItem(
                        label = { Text(if (chatUnreadCount > 0) "Chat grupal · ${chatUnreadCount.coerceAtMost(99)}" else "Chat grupal") },
                        selected = false,
                        onClick = { scope.launch { drawerState.close(); showGroupChat = true } }
                    )
                    NavigationDrawerItem(
                        label = { Text("Enviar error o sugerencia") },
                        selected = false,
                        onClick = { scope.launch { drawerState.close(); showAppFeedback = true } }
                    )
                    NavigationDrawerItem(
                        label = { Text("Mis especialidades y solicitudes") },
                        selected = false,
                        onClick = { scope.launch { drawerState.close(); showSpecialtyRequests = true } }
                    )
                    NavigationDrawerItem(
                        label = { Text("Mis acreditaciones y progreso") },
                        selected = false,
                        onClick = { scope.launch { drawerState.close(); showAccreditationProgress = true } }
                    )
                    if (canOpenSpecialtyReview) {
                        NavigationDrawerItem(
                            label = { Text("Revisar solicitudes") },
                            selected = false,
                            onClick = { scope.launch { drawerState.close(); showSpecialtyReview = true } }
                        )
                    }
                    if (canManageUsers || canReviewRegistrations) {
                        NavigationDrawerItem(
                            label = { Text("Panel administrativo") },
                            selected = false,
                            onClick = { scope.launch { drawerState.close(); showAdminDashboard = true } }
                        )
                    }
                }
            }
            if (showThemeDialog) {
                AlertDialog(
                    onDismissRequest = { showThemeDialog = false },
                    title = { Text("Tema visual") },
                    text = {
                        Column {
                            SuperateColorTheme.values().forEach { theme ->
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(
                                        selected = selectedTheme == theme,
                                        onClick = { onThemeChange(theme); showThemeDialog = false }
                                    )
                                    Text(themeDisplayName(theme), modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showThemeDialog = false }) { Text("Cerrar") } }
                )
            }
        }
    ) {
    AuthPage(
        title = "Sesión iniciada",
        subtitle = when { offline -> "Autorización offline verificada en este dispositivo."; accountReadOnly -> "Cuenta suspendida: acceso de solo lectura."; else -> "Tu cuenta y este dispositivo han sido autorizados por Supabase." },
        onBack = onBack,
        showBack = false
    ) {
        TextButton(onClick = { scope.launch { drawerState.open() } }, enabled = !busy) { Text("☰ Menú") }
        if (accountReadOnly && !offline) Text("Tu cuenta está suspendida. Puedes consultar la información, pero no realizar cambios.", color = MaterialTheme.colorScheme.error)
        if (offline) {
            Text("Sin conexión: las modificaciones están pausadas y solo se muestra la información local.", color = MaterialTheme.colorScheme.primary)
            OutlinedButton(
                onClick = {
                    scope.launch {
                        busy = true
                        message = null
                        val result = sessionRepository?.refreshSession()
                        result?.onSuccess(onSessionUpdated)
                        result?.onFailure { message = it.message ?: "No se pudo restablecer la conexión." }
                        busy = false
                    }
                },
                enabled = !busy && sessionRepository != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Comprobando…" else "Reintentar conexión") }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HomeProfilePhoto(authService, application.profilePhotoRepository)
            Column {
                Text("Tu cuenta", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Perfil y fotografía", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        OutlinedButton(
            onClick = { showMyAccount = true },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Mi cuenta") }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = { showNotifications = true },
            enabled = !busy && !offline,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (notificationUnreadCount > 0) "Notificaciones · ${notificationUnreadCount.coerceAtMost(99)}" else "Notificaciones") }

        if (pushConfigured && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(application, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Activar avisos del dispositivo") }
        }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = { showGroupChat = true },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (chatUnreadCount > 0) "Chat grupal · ${chatUnreadCount.coerceAtMost(99)}" else "Chat grupal") }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            if (offline) {
                "Estás trabajando sin conexión con un permiso firmado y limitado a siete días. Las acciones que requieren al servidor permanecerán bloqueadas hasta recuperar la conexión."
            } else {
                "Tu sesión está activa. Ya puedes consultar tus especialidades y gestionar tus solicitudes."
            },
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(modifier = Modifier.height(20.dp))
        OutlinedButton(
            onClick = { showSpecialtyRequests = true },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Mis especialidades y solicitudes")
        }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = { showAccreditationProgress = true },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Mis acreditaciones y progreso")
        }
        Spacer(modifier = Modifier.height(12.dp))
        if (canOpenSpecialtyReview) {
            OutlinedButton(onClick = { showSpecialtyReview = true }, enabled = !busy && !offline, modifier = Modifier.fillMaxWidth()) {
                Text("Revisar solicitudes (administración)")
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
        if (canManageUsers || canReviewRegistrations) {
            OutlinedButton(onClick = { showAdminDashboard = true }, enabled = !busy && !offline, modifier = Modifier.fillMaxWidth()) {
                Text("Panel administrativo")
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
        Button(
            onClick = {
                busy = true
                scope.launch {
                    try {
                        sessionRepository?.signOut()
                            ?: throw IllegalStateException("No está disponible el servicio de sesión.")
                        onLogout("Sesión cerrada correctamente.")
                    } catch (error: Exception) {
                        message = error.message ?: "No se pudo cerrar la sesión."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && !offline,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (busy) "Cerrando…" else if (offline) "Cierre de sesión requiere conexión" else "Cerrar sesión")
        }
        message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
        }
    }
    }
}
 
@Composable

private fun AccountSessionScreen(
    snapshot: SessionSnapshot,
    sessionRepository: RoomSupabaseSessionRepository?,
    onUpdated: (SessionSnapshot) -> Unit,
    onSignedOut: () -> Unit
) {
    var username by remember(snapshot.username) { mutableStateOf(snapshot.username) }
    var publicName by remember(snapshot.displayName) { mutableStateOf(snapshot.displayName) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var photoBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var deviceSessions by remember { mutableStateOf<List<DeviceSessionRecord>>(emptyList()) }
    val currentDeviceId = sessionRepository?.currentDeviceId()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val photoRepository = (context.applicationContext as? SuperateApplication)?.profilePhotoRepository
    val readOnly = snapshot.isOffline || snapshot.accountState != AccountState.APPROVED

    LaunchedEffect(snapshot.userId, snapshot.profilePhotoRemoteKey, photoRepository, snapshot.isOffline) {
        if (snapshot.isOffline) return@LaunchedEffect
        val bytes = if (snapshot.profilePhotoRemoteKey == null) null
            else photoRepository?.loadPhoto(snapshot.userId, snapshot.profilePhotoRemoteKey)
        photoBitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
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
    notice: String?,
    onLogin: () -> Unit,
    onRegister: () -> Unit,
    onCatalog: () -> Unit
) {
    val context = LocalContext.current
    val logoBitmap = remember(context) {
        val app = context.applicationContext as? SuperateApplication
        val localFile = app?.brandingAssetStore?.localAsset("superate_logo_master.png")
        val decoded = localFile?.let { BitmapFactory.decodeFile(it.absolutePath) }
            ?: runCatching { context.assets.open("branding/superate_logo_master.png").use { BitmapFactory.decodeStream(it) } }.getOrNull()
        decoded?.asImageBitmap()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (logoBitmap != null) {
            Image(
                bitmap = logoBitmap,
                contentDescription = "Logotipo oficial de Supérate",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(230.dp)
            )
        } else {
            Text("Supérate", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        }
        Text(
            text = "El límite está en seguir creciendo",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp)
        )
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 16.dp)) }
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
    var sessionLimit by remember { mutableStateOf<DeviceSessionLimitException?>(null) }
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
                            sessionLimit = null
                            password = ""
                        } catch (error: Exception) {
                            if (error is DeviceSessionLimitException) {
                                sessionLimit = error
                                messageIsError = true
                                message = error.message
                            } else {
                                runCatching { authRemote.signOut() }
                                messageIsError = true
                                message = error.message ?: "No se pudo iniciar sesión."
                            }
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
        sessionLimit?.let { limit ->
            Spacer(modifier = Modifier.height(12.dp))
            Text("Dispositivos activos: selecciona cuál desconectar para continuar.")
            limit.activeSessions.forEach { device ->
                TextButton(
                    enabled = !loading,
                    onClick = {
                        loading = true
                        scope.launch {
                            try {
                                val snapshot = sessionRepository!!.refreshSession(device.sessionId).getOrThrow()
                                onAuthenticated(snapshot)
                                sessionLimit = null
                                password = ""
                            } catch (error: Exception) {
                                message = error.message ?: "No se pudo reemplazar el dispositivo."
                            } finally {
                                loading = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("${device.deviceLabel} · último uso ${java.time.Instant.ofEpochMilli(device.lastSeenAtEpochMillis)}")
                }
            }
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


private fun themeDisplayName(theme: SuperateColorTheme): String = when (theme) {
    SuperateColorTheme.LIGHT -> "Claro"
    SuperateColorTheme.DARK -> "Oscuro"
    SuperateColorTheme.SYSTEM -> "Automático"
    SuperateColorTheme.PINK -> "Rosa"
    SuperateColorTheme.MAGENTA -> "Magenta"
    SuperateColorTheme.VIOLET -> "Violeta"
    SuperateColorTheme.GREEN -> "Verde"
    SuperateColorTheme.YELLOW -> "Amarillo"
    SuperateColorTheme.ORANGE -> "Naranja"
    SuperateColorTheme.BLUE -> "Azul"
    SuperateColorTheme.MIDNIGHT -> "Nocturno"
    SuperateColorTheme.ARCTIC -> "Ártico"
}
