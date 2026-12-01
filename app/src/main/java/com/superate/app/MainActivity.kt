package com.superate.app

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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.superate.app.auth.SecureAuthStore
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.ui.theme.SuperateTheme
import kotlinx.coroutines.launch

private enum class AuthScreen {
    WELCOME, LOGIN, REGISTER, RECOVERY, CATALOG, AUTHENTICATED
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SuperateTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AuthenticationFlow(application as SuperateApplication)
                }
            }
        }
    }
}

@Composable
private fun AuthenticationFlow(application: SuperateApplication) {
    var screen by rememberSaveable { mutableStateOf(AuthScreen.WELCOME) }
    val authService = remember { SupabaseAuthService(SecureAuthStore(application)) }

    BackHandler(enabled = screen != AuthScreen.WELCOME) {
        screen = when (screen) {
            AuthScreen.LOGIN, AuthScreen.REGISTER, AuthScreen.CATALOG, AuthScreen.AUTHENTICATED ->
                AuthScreen.WELCOME
            AuthScreen.RECOVERY -> AuthScreen.LOGIN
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
            authService = authService,
            onBack = { screen = AuthScreen.WELCOME },
            onRecovery = { screen = AuthScreen.RECOVERY },
            onLoginSuccess = { screen = AuthScreen.AUTHENTICATED }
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
            authService = authService,
            onBack = { screen = AuthScreen.WELCOME },
            onLogout = { screen = AuthScreen.WELCOME }
        )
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
                    busy = true
                    message = null
                    scope.launch {
                        try {
                            authService.login(username, password)
                            messageIsError = false
                            message = "Sesión iniciada y dispositivo autorizado."
                            onLoginSuccess()
                        } catch (error: Exception) {
                            messageIsError = true
                            message = error.message ?: "No se pudo iniciar sesión."
                        } finally {
                            busy = false
                        }
                    }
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
    var username by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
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
            label = { Text("Nombre completo") },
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
                val validationError = AuthValidation.validateRegistration(
                    fullName, username, email, password, confirmation
                )
                if (validationError != null) {
                    messageIsError = true
                    message = validationError
                } else {
                    busy = true
                    message = null
                    scope.launch {
                        try {
                            message = authService.register(fullName, username, email, password)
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
        subtitle = "Introduce tu nombre de usuario o correo electrónico.",
        onBack = onBack
    ) {
        OutlinedTextField(
            value = account,
            onValueChange = { account = it; message = null },
            label = { Text("Usuario o correo electrónico") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = {
                val validationError = AuthValidation.validateRecovery(account)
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
    authService: SupabaseAuthService,
    onBack: () -> Unit,
    onLogout: () -> Unit
) {
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AuthPage(
        title = "Sesión iniciada",
        subtitle = "Tu cuenta y este dispositivo han sido autorizados por Supabase.",
        onBack = onBack
    ) {
        Text(
            "La sesión está activa. Las funciones de usuario se habilitarán en las siguientes entregas de la Fase 2 y Fase 3.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = {
                busy = true
                scope.launch {
                    try {
                        authService.logout()
                        onLogout()
                    } catch (error: Exception) {
                        message = error.message ?: "No se pudo cerrar la sesión."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (busy) "Cerrando…" else "Cerrar sesión")
        }
        message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
        }
    }
}
