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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.superate.app.ui.theme.SuperateTheme

private enum class AuthScreen {
    WELCOME, LOGIN, REGISTER, RECOVERY, CATALOG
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

    BackHandler(enabled = screen != AuthScreen.WELCOME) {
        screen = when (screen) {
            AuthScreen.LOGIN, AuthScreen.REGISTER -> AuthScreen.WELCOME
            AuthScreen.RECOVERY -> AuthScreen.LOGIN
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
            onRecovery = { screen = AuthScreen.RECOVERY }
        )
        AuthScreen.REGISTER -> RegisterScreen(
            onBack = { screen = AuthScreen.WELCOME }
        )
        AuthScreen.RECOVERY -> RecoveryScreen(
            onBack = { screen = AuthScreen.LOGIN }
        )
        AuthScreen.CATALOG -> CatalogScreen(
            application = application,
            onBack = { screen = AuthScreen.WELCOME }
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
    onRecovery: () -> Unit
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(true) }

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
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; message = null },
            label = { Text("Contraseña") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        TextButton(
            onClick = onRecovery,
            modifier = Modifier.align(Alignment.End)
        ) {
            Text("¿Olvidaste tu contraseña?")
        }
        Button(
            onClick = {
                val validationError = AuthValidation.validateLogin(username, password)
                messageIsError = validationError != null
                message = validationError
                    ?: "Los datos están completos, pero el servicio de autenticación aún no está conectado. No se ha iniciado ninguna sesión."
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Iniciar sesión")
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
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = username,
            onValueChange = { username = it; message = null },
            label = { Text("Nombre de usuario") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = email,
            onValueChange = { email = it; message = null },
            label = { Text("Correo electrónico") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; message = null },
            label = { Text("Contraseña (mínimo 8 caracteres)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = confirmation,
            onValueChange = { confirmation = it; message = null },
            label = { Text("Confirmar contraseña") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = {
                val validationError = AuthValidation.validateRegistration(
                    fullName, username, email, password, confirmation
                )
                messageIsError = validationError != null
                message = validationError
                    ?: "Los datos son válidos. El registro y su envío para aprobación estarán disponibles al conectar el backend. No se ha creado ninguna cuenta."
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Enviar solicitud de registro")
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
