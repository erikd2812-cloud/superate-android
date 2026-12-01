package com.superate.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.superate.app.ui.theme.SuperateTheme
import com.superate.app.data.remote.PasswordUpdatedButGlobalRevocationFailedException
import com.superate.app.data.repository.DeviceSessionLimitException
import com.superate.app.data.repository.RoomSupabaseSessionRepository
import com.superate.app.domain.model.AccountState
import com.superate.app.domain.repository.SessionSnapshot
import io.github.jan.supabase.auth.handleDeeplinks
import kotlinx.coroutines.launch

private enum class AuthScreen {
    WELCOME, LOGIN, REGISTER, RECOVERY, PASSWORD_RECOVERY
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
                        sessionRepository = (application as? SuperateApplication)?.sessionRepository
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
    sessionRepository: RoomSupabaseSessionRepository?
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
            AuthScreen.WELCOME -> AuthScreen.WELCOME
        }
    }

    when (screen) {
        AuthScreen.WELCOME -> WelcomeScreen(
            onLogin = { screen = AuthScreen.LOGIN },
            onRegister = { screen = AuthScreen.REGISTER }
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
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Supérate", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Sesión autenticada y perfil sincronizado", modifier = Modifier.padding(top = 6.dp, bottom = 20.dp))
        Text("Estado de cuenta: ${snapshot.accountState.name}")
        Text("Tipo de cuenta: ${snapshot.role}")
        Text("ID de usuario: ${snapshot.userId}", style = MaterialTheme.typography.bodySmall)
        Spacer(modifier = Modifier.height(18.dp))
        OutlinedTextField(
            value = username,
            onValueChange = { username = it; message = null },
            label = { Text("Nombre de usuario") },
            singleLine = true,
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = publicName,
            onValueChange = { publicName = it; message = null },
            label = { Text("Nombre público") },
            singleLine = true,
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !loading && sessionRepository != null &&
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
                        message = "Perfil actualizado y sincronizado."
                    } catch (error: Exception) {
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
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp))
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
            onClick = {
                scope.launch {
                    try {
                        sessionRepository?.signOut()
                        onSignedOut()
                    } catch (error: Exception) {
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
    onRegister: () -> Unit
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
