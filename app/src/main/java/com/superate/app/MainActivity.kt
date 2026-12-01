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
import io.github.jan.supabase.auth.handleDeeplinks
import kotlinx.coroutines.launch

private enum class AuthScreen {
    WELCOME, LOGIN, REGISTER, RECOVERY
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
                    AuthenticationFlow()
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
        (application as? SuperateApplication)
            ?.supabaseClient
            ?.handleDeeplinks(intent)
    }
}

@Composable
private fun AuthenticationFlow() {
    var screen by rememberSaveable { mutableStateOf(AuthScreen.WELCOME) }

    BackHandler(enabled = screen != AuthScreen.WELCOME) {
        screen = when (screen) {
            AuthScreen.LOGIN, AuthScreen.REGISTER -> AuthScreen.WELCOME
            AuthScreen.RECOVERY -> AuthScreen.LOGIN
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
            onRecovery = { screen = AuthScreen.RECOVERY }
        )
        AuthScreen.REGISTER -> RegisterScreen(
            onBack = { screen = AuthScreen.WELCOME }
        )
        AuthScreen.RECOVERY -> RecoveryScreen(
            onBack = { screen = AuthScreen.LOGIN }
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
    onRecovery: () -> Unit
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
                } else if (authRemote == null) {
                    messageIsError = true
                    message = "El servicio de autenticación no está configurado."
                } else {
                    loading = true
                    message = null
                    scope.launch {
                        try {
                            authRemote.signIn(username, password)
                            messageIsError = false
                            message = "Sesión iniciada correctamente. La conexión con la pantalla principal se completará en la siguiente fase."
                        } catch (error: Exception) {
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
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = {
                val validationError = AuthValidation.validateRecovery(account)
                messageIsError = validationError != null
                message = validationError
                    ?: "El servicio de recuperación aún no está conectado. No se ha enviado ninguna solicitud."
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Continuar")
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
