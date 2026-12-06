package com.superate.app

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SecureAuthStore
import com.superate.app.data.notifications.NotificationRemoteDataSource
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import androidx.core.content.ContextCompat
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.auth.DeviceSessionInfo
import com.superate.app.ui.theme.SuperateTheme
import com.superate.app.ui.theme.SuperateColorTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class AuthScreen {
    WELCOME, LOGIN, REGISTER, RECOVERY, CATALOG, AUTHENTICATED, PASSWORD_RESET, EMAIL_CONFIRMATION, PUBLIC_PROFILE
}

class MainActivity : ComponentActivity() {
    private val recoveryLink = mutableStateOf<String?>(null)
    private val openNotifications = mutableStateOf(false)
    private val selectedTheme = mutableStateOf(SuperateColorTheme.LIGHT)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        recoveryLink.value = intent?.dataString
        selectedTheme.value = getSharedPreferences("superate_visual", MODE_PRIVATE)
            .getString("theme", SuperateColorTheme.LIGHT.name)
            ?.let { runCatching { SuperateColorTheme.valueOf(it) }.getOrDefault(SuperateColorTheme.LIGHT) }
            ?: SuperateColorTheme.LIGHT
        openNotifications.value = intent?.getBooleanExtra("open_notifications", false) == true
        setContent {
            SuperateTheme(colorTheme = selectedTheme.value) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AuthenticationFlow(
                        application as SuperateApplication,
                        recoveryLink.value,
                        openNotifications.value,
                        selectedTheme = selectedTheme.value,
                        onThemeChange = { theme ->
                            selectedTheme.value = theme
                            getSharedPreferences("superate_visual", MODE_PRIVATE).edit()
                                .putString("theme", theme.name).apply()
                        },
                        onConsumeNotificationIntent = { openNotifications.value = false }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recoveryLink.value = intent.dataString
        openNotifications.value = intent.getBooleanExtra("open_notifications", false)
    }
}

@Composable
private fun AuthenticationFlow(
    application: SuperateApplication,
    recoveryLink: String?,
    openNotifications: Boolean,
    selectedTheme: SuperateColorTheme,
    onThemeChange: (SuperateColorTheme) -> Unit,
    onConsumeNotificationIntent: () -> Unit
) {
    val incomingUri = remember(recoveryLink) { recoveryLink?.let(Uri::parse) }
    val incomingFlow = incomingUri?.takeIf { it.scheme == "superate" && it.host == "auth" }?.getQueryParameter("flow")
    val incomingProfileUsername = incomingUri?.takeIf { it.scheme == "superate" && it.host == "profile" }?.pathSegments?.firstOrNull()?.takeIf { it.matches(Regex("[a-zA-Z0-9_]{3,20}")) }
    val incomingFragment = incomingUri?.fragment
    val fragmentUri = remember(incomingFragment) {
        if (incomingFragment.isNullOrBlank()) null else Uri.parse("https://auth-callback.invalid/?$incomingFragment")
    }
    val incomingAccessToken = incomingUri?.getQueryParameter("access_token")
        ?: fragmentUri?.getQueryParameter("access_token")
    val recoveryAccessToken = incomingAccessToken.takeIf { incomingFlow == "recovery" }
    val confirmationAccessToken = incomingAccessToken.takeIf { incomingFlow == "confirmation" }
    var screen by rememberSaveable(recoveryLink) {
        mutableStateOf(
            when (incomingFlow) {
                "recovery" -> AuthScreen.PASSWORD_RESET
                "confirmation" -> AuthScreen.EMAIL_CONFIRMATION
                else -> if (incomingProfileUsername != null) AuthScreen.PUBLIC_PROFILE else AuthScreen.WELCOME
            }
        )
    }
    val authService = remember { SupabaseAuthService(SecureAuthStore(application)) }
    var welcomeNotice by remember { mutableStateOf<String?>(null) }
    var restoringSession by remember(recoveryLink) { mutableStateOf(incomingFlow == null && incomingProfileUsername == null) }

    LaunchedEffect(authService, recoveryLink) {
        if (incomingFlow == null) {
            val restored = runCatching { authService.restoreSession() }.getOrDefault(false)
            if (restored && incomingProfileUsername == null) screen = AuthScreen.AUTHENTICATED
            restoringSession = false
        } else {
            restoringSession = false
        }
    }

    // Warm the encrypted per-user accreditation snapshot after every successful online login
    // or restored session, so offline views work even if the user has not opened Progress yet.
    LaunchedEffect(authService, screen) {
        if (screen != AuthScreen.AUTHENTICATED || authService.isOfflineSession()) return@LaunchedEffect
        val userId = authService.currentUserId().orEmpty()
        if (userId.isBlank()) return@LaunchedEffect
        try {
            val confirmedIds = authService.fetchAccreditedSpecialtyIds()
            application.accreditationCache.replaceFromServer(userId, confirmedIds)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the last confirmed local snapshot when the server is temporarily unavailable.
        }
    }

    BackHandler(enabled = screen != AuthScreen.WELCOME) {
        if (screen == AuthScreen.AUTHENTICATED) return@BackHandler
        screen = when (screen) {
            AuthScreen.LOGIN, AuthScreen.REGISTER, AuthScreen.CATALOG, AuthScreen.AUTHENTICATED ->
                AuthScreen.WELCOME
            AuthScreen.RECOVERY, AuthScreen.PASSWORD_RESET, AuthScreen.EMAIL_CONFIRMATION -> AuthScreen.LOGIN
            AuthScreen.PUBLIC_PROFILE -> AuthScreen.WELCOME
            AuthScreen.WELCOME -> AuthScreen.WELCOME
        }
    }

    if (restoringSession) {
        AuthPage(
            title = "Comprobando sesión",
            subtitle = "Verificando tu autorización y este dispositivo.",
            onBack = {},
            showBack = false
        ) {
            Text("Un momento…", style = MaterialTheme.typography.bodyMedium)
        }
    } else when (screen) {
        AuthScreen.PUBLIC_PROFILE -> PublicProfileScreen(
            username = incomingProfileUsername.orEmpty(),
            authService = authService,
            onBack = { screen = AuthScreen.WELCOME }
        )
        AuthScreen.WELCOME -> WelcomeScreen(
            notice = welcomeNotice,
            onLogin = { welcomeNotice = null; screen = AuthScreen.LOGIN },
            onRegister = { screen = AuthScreen.REGISTER },
            onCatalog = { screen = AuthScreen.CATALOG }
        )
        AuthScreen.LOGIN -> LoginScreen(
            authService = authService,
            onBack = { screen = AuthScreen.WELCOME },
            onRecovery = { screen = AuthScreen.RECOVERY },
            onLoginSuccess = { welcomeNotice = null; screen = AuthScreen.AUTHENTICATED }
        )
        AuthScreen.REGISTER -> RegisterScreen(
            authService = authService,
            onBack = { screen = AuthScreen.WELCOME }
        )
        AuthScreen.RECOVERY -> RecoveryScreen(
            authService = authService,
            onBack = { screen = AuthScreen.LOGIN }
        )
        AuthScreen.CATALOG -> CatalogScreen(
            application = application,
            onBack = { screen = AuthScreen.WELCOME }
        )
        AuthScreen.AUTHENTICATED -> AuthenticatedScreen(
            application = application,
            authService = authService,
            isOfflineSession = authService.isOfflineSession(),
            onBack = { screen = AuthScreen.WELCOME },
            onLogout = { message -> welcomeNotice = message; screen = AuthScreen.WELCOME },
            openNotifications = openNotifications,
            selectedTheme = selectedTheme,
            onThemeChange = onThemeChange,
            onConsumeNotificationIntent = onConsumeNotificationIntent
        )
        AuthScreen.PASSWORD_RESET -> PasswordResetScreen(
            authService = authService,
            accessToken = recoveryAccessToken,
            onComplete = { screen = AuthScreen.LOGIN }
        )
        AuthScreen.EMAIL_CONFIRMATION -> EmailConfirmationScreen(
            authService = authService,
            accessToken = confirmationAccessToken,
            onComplete = { screen = AuthScreen.LOGIN }
        )
    }
}

@Composable
private fun AuthPage(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    showBack: Boolean = true,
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
        if (showBack) {
            TextButton(onClick = onBack, modifier = Modifier.align(Alignment.Start)) {
                Text("← Volver")
            }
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
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("Supérate", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(
            "El límite está en seguir creciendo",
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
        OutlinedButton(onClick = onRegister, modifier = Modifier.fillMaxWidth()) {
            Text("Crear una cuenta")
        }
        notice?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 20.dp)
            )
        }
        Text(
            "Tu crecimiento comienza aquí",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 36.dp)
        )
    }
}

@Composable
private fun LoginScreen(
    authService: SupabaseAuthService,
    onBack: () -> Unit,
    onRecovery: () -> Unit,
    onLoginSuccess: () -> Unit
) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun attemptLogin() {
        busy = true
        message = null
        try {
            authService.login(username, password)
            messageIsError = false
            message = "Sesión iniciada correctamente."
            onLoginSuccess()
        } catch (error: Exception) {
            messageIsError = true
            message = error.message ?: "No se pudo iniciar sesión."
        } finally {
            busy = false
        }
    }

    AuthPage("Bienvenido", "Inicia sesión con tu nombre de usuario.", onBack) {
        OutlinedTextField(
            value = username,
            onValueChange = { username = it; message = null },
            label = { Text("Nombre de usuario") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; message = null },
            label = { Text("Contraseña") },
            singleLine = true,
            enabled = !busy,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        TextButton(onClick = onRecovery, enabled = !busy, modifier = Modifier.align(Alignment.End)) {
            Text("¿Olvidaste tu contraseña?")
        }
        Button(
            onClick = {
                val validationError = AuthValidation.validateLogin(username, password)
                if (validationError != null) {
                    messageIsError = true
                    message = validationError
                } else {
                    scope.launch { attemptLogin() }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (busy) "Conectando…" else "Iniciar sesión")
        }
        message?.let {
            Text(
                it,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}

@Composable
private fun RegisterScreen(authService: SupabaseAuthService, onBack: () -> Unit) {
    var fullName by rememberSaveable { mutableStateOf("") }
    var publicName by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var birthDate by rememberSaveable { mutableStateOf("") }
    var countryCode by rememberSaveable { mutableStateOf("+1") }
    var phoneNumber by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmation by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AuthPage(
        title = "Crear cuenta",
        subtitle = "Completa tus datos. El registro requiere aprobación administrativa.",
        onBack = onBack
    ) {
        OutlinedTextField(
            value = fullName,
            onValueChange = { fullName = it; message = null },
            label = { Text("Nombre completo (privado)") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = publicName,
            onValueChange = { publicName = it; message = null },
            label = { Text("Nombre público") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = username,
            onValueChange = { username = it; message = null },
            label = { Text("Nombre de usuario") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = email,
            onValueChange = { email = it; message = null },
            label = { Text("Correo electrónico") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = birthDate,
            onValueChange = { birthDate = it; message = null },
            label = { Text("Fecha de nacimiento (AAAA-MM-DD)") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = countryCode,
            onValueChange = { countryCode = it; message = null },
            label = { Text("Código de país (ej. +1)") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = phoneNumber,
            onValueChange = { phoneNumber = it; message = null },
            label = { Text("Número móvil sin código de país") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; message = null },
            label = { Text("Contraseña (mínimo 8 caracteres)") },
            singleLine = true,
            enabled = !busy,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = confirmation,
            onValueChange = { confirmation = it; message = null },
            label = { Text("Confirmar contraseña") },
            singleLine = true,
            enabled = !busy,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = {
                val validationError = AuthValidation.validateWebRegistration(
                    fullName, publicName, username, email, birthDate, countryCode, phoneNumber, password, confirmation
                )
                if (validationError != null) {
                    messageIsError = true
                    message = validationError
                } else {
                    busy = true
                    message = null
                    scope.launch {
                        try {
                            message = authService.register(fullName, publicName, username, email, birthDate, countryCode, phoneNumber, password)
                            messageIsError = false
                        } catch (error: Exception) {
                            messageIsError = true
                            message = error.message ?: "No se pudo enviar el registro."
                        } finally {
                            busy = false
                        }
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (busy) "Enviando…" else "Enviar solicitud de registro")
        }
        message?.let {
            Text(
                it,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}

@Composable
private fun RecoveryScreen(authService: SupabaseAuthService, onBack: () -> Unit) {
    var account by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AuthPage(
        title = "Recuperar acceso",
        subtitle = "Introduce el correo electrónico asociado a tu cuenta.",
        onBack = onBack
    ) {
        OutlinedTextField(
            value = account,
            onValueChange = { account = it; message = null },
            label = { Text("Correo electrónico") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = {
                val validationError = AuthValidation.validateWebRecovery(account)
                if (validationError != null) {
                    messageIsError = true
                    message = validationError
                } else {
                    busy = true
                    message = null
                    scope.launch {
                        try {
                            message = authService.recover(account)
                            messageIsError = false
                        } catch (error: Exception) {
                            messageIsError = true
                            message = error.message ?: "No se pudo procesar la solicitud."
                        } finally {
                            busy = false
                        }
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (busy) "Enviando…" else "Continuar")
        }
        message?.let {
            Text(
                it,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}

@Composable
private fun AuthenticatedScreen(
    application: SuperateApplication,
    authService: SupabaseAuthService,
    isOfflineSession: Boolean,
    onBack: () -> Unit,
    onLogout: (String) -> Unit,
    openNotifications: Boolean,
    selectedTheme: SuperateColorTheme,
    onThemeChange: (SuperateColorTheme) -> Unit,
    onConsumeNotificationIntent: () -> Unit
) {
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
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
        if (openNotifications) onConsumeNotificationIntent()
    }
    var canManageUsers by remember { mutableStateOf(false) }
    var canReviewRegistrations by remember { mutableStateOf(false) }
    var canManageAccountStates by remember { mutableStateOf(false) }
    var canManagePermissions by remember { mutableStateOf(false) }
    var canOpenSpecialtyReview by remember { mutableStateOf(false) }
    var adminOperationPermissions by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var chatUnreadCount by remember { mutableStateOf(0L) }
    var notificationUnreadCount by remember { mutableStateOf(0) }
    var accountLabel by remember { mutableStateOf("Tu cuenta") }

    suspend fun performLogout() {
        if (busy) return
        busy = true
        try {
            val logoutMessage = authService.logout()
            onLogout(logoutMessage)
        } catch (error: Exception) {
            message = error.message ?: "No se pudo cerrar la sesión."
        } finally {
            busy = false
        }
    }

    val hasNestedScreen = showSpecialtyRequests || showSpecialtyReview ||
        showAccreditationProgress || showMyAccount || showAdminUsers ||
        showAdminDashboard || showAdminRegistrations || showAdminAccountStatus ||
        showAdminPermissions || showAdminOperations || showGroupChat ||
        showNotifications || showAppFeedback

    BackHandler(enabled = drawerState.isOpen || hasNestedScreen) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else when {
            showSpecialtyReview -> showSpecialtyReview = false
            showSpecialtyRequests -> showSpecialtyRequests = false
            showAccreditationProgress -> showAccreditationProgress = false
            showMyAccount -> showMyAccount = false
            showAdminUsers -> showAdminUsers = false
            showAdminDashboard -> showAdminDashboard = false
            showAdminRegistrations -> showAdminRegistrations = false
            showAdminAccountStatus -> showAdminAccountStatus = false
            showAdminPermissions -> showAdminPermissions = false
            showAdminOperations -> showAdminOperations = false
            showGroupChat -> showGroupChat = false
            showNotifications -> showNotifications = false
            showAppFeedback -> showAppFeedback = false
        }
    }

    message?.let { logoutError ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text("No se pudo cerrar la sesión") },
            text = { Text(logoutError) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("Entendido") } }
        )
    }

    LaunchedEffect(authService) {
        accountLabel = runCatching { authService.fetchMyProfile().username }.getOrDefault("Tu cuenta").ifBlank { "Tu cuenta" }
    }

    LaunchedEffect(authService) {
        if (FirebaseApp.getApps(application).isNotEmpty()) {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val token = task.result
                    scope.launch {
                        runCatching { NotificationRemoteDataSource(authService).registerPushToken(token) }
                    }
                }
            }
        }
    }

    LaunchedEffect(isOfflineSession, showNotifications) {
        notificationUnreadCount = if (isOfflineSession) 0 else runCatching {
            NotificationRemoteDataSource(authService).unreadCount()
        }.getOrDefault(0)
    }

    LaunchedEffect(showGroupChat, isOfflineSession) {
        if (!showGroupChat && !isOfflineSession) {
            chatUnreadCount = runCatching {
                com.superate.app.data.chat.ChatRemoteDataSource(authService).unreadCount()
            }.getOrDefault(0L)
        } else if (isOfflineSession) {
            chatUnreadCount = 0L
        }
    }

    LaunchedEffect(isOfflineSession) {
        canOpenSpecialtyReview = if (isOfflineSession) false else
            runCatching { authService.fetchAccreditationPermissionLevel() > 0 }.getOrDefault(false)
        canManageUsers = if (isOfflineSession) false else
            runCatching { authService.fetchPermissionLevel("USERS") > 0 }.getOrDefault(false)
        canReviewRegistrations = if (isOfflineSession) false else
            runCatching { authService.fetchPermissionLevel("REGISTRATIONS") > 0 }.getOrDefault(false)
        canManageAccountStates = if (isOfflineSession) false else
            runCatching { authService.fetchPermissionLevel("USERS") >= 2 }.getOrDefault(false)
        canManagePermissions = if (isOfflineSession) false else
            runCatching { authService.fetchPermissionLevel("USERS") >= 3 }.getOrDefault(false)
        val areas = listOf(
            "ACCREDITATIONS", "REGISTRATIONS", "CHAT", "COMMUNICATIONS",
            "SESSIONS", "AUDIT", "REPORTS", "RESOURCES", "FEEDBACK", "USERS"
        )
        adminOperationPermissions = if (isOfflineSession) emptyMap() else areas.associateWith { area ->
            runCatching { authService.fetchPermissionLevel(area) }.getOrDefault(0)
        }
    }

    if (showSpecialtyReview) {
        SpecialtyReviewScreen(authService = authService, onBack = { showSpecialtyReview = false })
        return
    }

    if (showSpecialtyRequests) {
        SpecialtyRequestsScreen(
            application = application,
            authService = authService,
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
        MyAccountScreen(authService = authService, onBack = { showMyAccount = false })
        return
    }

    if (showAdminUsers) {
        AdminUserProfilesScreen(authService = authService, onBack = { showAdminUsers = false })
        return
    }

    if (showAdminPermissions) {
        AdminPermissionsScreen(authService = authService, onBack = { showAdminPermissions = false })
        return
    }

    if (showAdminAccountStatus) {
        AdminAccountStatusScreen(authService = authService, onBack = { showAdminAccountStatus = false })
        return
    }

    if (showAdminRegistrations) {
        AdminRegistrationReviewScreen(authService = authService, onBack = { showAdminRegistrations = false })
        return
    }

    if (showAdminOperations) {
        AdminOperationsScreen(
            application = application,
            authService = authService,
            permissionLevels = adminOperationPermissions,
            onBack = { showAdminOperations = false },
            onOpenSpecialtyReview = { showAdminOperations = false; showSpecialtyReview = true },
            onOpenGroupChat = { showAdminOperations = false; showGroupChat = true }
        )
        return
    }

    if (showAdminDashboard) {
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
        AppFeedbackScreen(authService = authService, onBack = { showAppFeedback = false })
        return
    }

    if (showNotifications) {
        NotificationsScreen(
            authService = authService,
            isOfflineSession = isOfflineSession,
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
            isOfflineSession = isOfflineSession,
            onBack = { showGroupChat = false }
        )
        return
    }

    var showThemeDialog by remember { mutableStateOf(false) }
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                    HomeProfilePhoto(authService)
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
                        label = { Text(if (chatUnreadCount > 0) "Chat grupal · ${chatUnreadCount.coerceAtMost(99)}" else "Chat grupal") },
                        selected = false,
                        onClick = { scope.launch { drawerState.close(); showGroupChat = true } }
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
                    NavigationDrawerItem(
                        label = { Text("Cerrar sesión", color = MaterialTheme.colorScheme.error) },
                        selected = false,
                        onClick = { scope.launch { drawerState.close(); performLogout() } }
                    )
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
    AuthenticatedHomeScreen(
        application = application,
        accountLabel = accountLabel,
        unreadChat = chatUnreadCount,
        unreadNotifications = notificationUnreadCount,
        isOfflineSession = isOfflineSession,
        canOpenAdmin = (canManageUsers || canReviewRegistrations || canManageAccountStates || canManagePermissions || adminOperationPermissions.values.any { it > 0 }) && !isOfflineSession,
        onOpenDrawer = { scope.launch { drawerState.open() } },
        onOpenCompleted = { showAccreditationProgress = true },
        onOpenChat = { showGroupChat = true },
        onOpenAccount = { showMyAccount = true },
        onOpenRequests = { showSpecialtyRequests = true },
        onOpenNotifications = { showNotifications = true },
        onOpenFeedback = { showAppFeedback = true },
        onOpenAdmin = { showAdminDashboard = true },
        onOpenSettings = { showThemeDialog = true },
        onLogout = { scope.launch { performLogout() } }
    )
    }
}
 
@Composable
private fun PasswordResetScreen(
    authService: SupabaseAuthService,
    accessToken: String?,
    onComplete: () -> Unit
) {
    var password by rememberSaveable { mutableStateOf("") }
    var confirmation by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AuthPage(
        title = "Nueva contraseña",
        subtitle = "Establece una contraseña nueva para tu cuenta.",
        onBack = onComplete
    ) {
        if (accessToken == null) {
            Text(
                "El enlace no es válido o ha caducado. Solicita uno nuevo desde Recuperar acceso.",
                color = MaterialTheme.colorScheme.error
            )
        } else if (!completed) {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it; message = null },
                label = { Text("Nueva contraseña") },
                singleLine = true,
                enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = confirmation,
                onValueChange = { confirmation = it; message = null },
                label = { Text("Confirmar contraseña") },
                singleLine = true,
                enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = {
                    val validation = when {
                        password.length < 8 -> "La contraseña debe tener al menos 8 caracteres."
                        password.none { it.isLetter() } || password.none { it.isDigit() } ->
                            "La contraseña debe incluir al menos una letra y un número."
                        password != confirmation -> "Las contraseñas no coinciden."
                        else -> null
                    }
                    if (validation != null) {
                        message = validation
                    } else {
                        busy = true
                        scope.launch {
                            try {
                                message = authService.updatePassword(accessToken, password)
                                completed = true
                            } catch (error: Exception) {
                                message = error.message ?: "No se pudo actualizar la contraseña."
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (busy) "Actualizando…" else "Guardar nueva contraseña")
            }
        }
        message?.let {
            Text(
                it,
                color = if (completed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
        if (completed || accessToken == null) {
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(onClick = onComplete, modifier = Modifier.fillMaxWidth()) {
                Text("Volver al inicio de sesión")
            }
        }
    }
}


@Composable
private fun EmailConfirmationScreen(
    authService: SupabaseAuthService,
    accessToken: String?,
    onComplete: () -> Unit
) {
    var message by remember { mutableStateOf("Verificando el correo…") }
    var isError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(accessToken) {
        if (accessToken == null) {
            message = "El enlace de confirmación no es válido o ha caducado. Revisa el correo e inténtalo de nuevo."
            isError = true
            busy = false
        } else {
            try {
                message = authService.confirmEmail(accessToken)
                isError = false
            } catch (error: Exception) {
                message = error.message ?: "No se pudo verificar el correo."
                isError = true
            } finally {
                busy = false
            }
        }
    }

    AuthPage(
        title = "Confirmación de correo",
        subtitle = "Estamos verificando la dirección de correo asociada a tu cuenta.",
        onBack = onComplete
    ) {
        Text(
            message,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(modifier = Modifier.height(20.dp))
        OutlinedButton(onClick = onComplete, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Volver al inicio de sesión")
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
