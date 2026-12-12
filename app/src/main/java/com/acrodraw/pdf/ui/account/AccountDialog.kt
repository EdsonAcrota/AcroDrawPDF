package com.acrodraw.pdf.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date

/** Cuenta y nube: iniciar sesión para usar los mismos proyectos en el celular y en la web. */
@Composable
fun AccountDialog(onDismiss: () -> Unit, viewModel: AccountViewModel = hiltViewModel()) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val apiUrl by viewModel.apiUrl.collectAsStateWithLifecycle()
    val verifying by viewModel.verifying.collectAsStateWithLifecycle()
    val info by viewModel.info.collectAsStateWithLifecycle()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cuenta y nube") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val current = account
                val pendingEmail = verifying
                if (current == null && pendingEmail != null) {
                    VerifyForm(
                        email = pendingEmail, busy = busy, error = error, info = info,
                        onVerify = viewModel::verify, onResend = viewModel::resendCode,
                        onBack = viewModel::cancelVerification, onEdit = viewModel::clearError,
                    )
                } else if (current == null) {
                    SignInForm(busy = busy, error = error, onSignIn = viewModel::signIn, onSignUp = viewModel::signUp, onEdit = viewModel::clearError)
                } else {
                    Text("Conectado como ${current.email}", style = MaterialTheme.typography.bodyLarge)
                    if (status.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                    val last = status.lastSuccess.takeIf { it > 0 }?.let {
                        "Última sincronización: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
                    } ?: "Aún no se ha sincronizado."
                    Text(last, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (status.pending == 0) "Todo está subido." else "${status.pending} cambios por subir.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    status.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::syncNow, enabled = !status.running) { Text("Sincronizar ahora") }
                        OutlinedButton(onClick = viewModel::signOut) { Text("Cerrar sesión") }
                    }
                    Text(
                        "Se sincronizan proyectos, planos, observaciones, fotos, historial y mediciones. Los archivos de otro dispositivo se descargan la primera vez.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ApiUrlField(apiUrl, viewModel::setApiUrl)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

@Composable
private fun SignInForm(
    busy: Boolean,
    error: String?,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String, String) -> Unit,
    onEdit: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }

    Text(
        "Inicia sesión para ver tus proyectos en otros dispositivos y en la web. Sin cuenta, la app sigue funcionando igual en este teléfono.",
        style = MaterialTheme.typography.bodyMedium,
    )
    if (creating) {
        OutlinedTextField(name, { name = it; onEdit() }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }
    OutlinedTextField(
        email, { email = it; onEdit() },
        label = { Text("Correo") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
    )
    OutlinedTextField(
        password, { password = it; onEdit() },
        label = { Text("Contraseña") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        supportingText = if (creating) ({ Text("Mínimo 8 caracteres") }) else null,
    )
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    val valid = email.contains('@') && password.length >= (if (creating) 8 else 1)
    Button(
        onClick = { if (creating) onSignUp(name, email, password) else onSignIn(email, password) },
        enabled = valid && !busy,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (creating) "Crear cuenta" else "Iniciar sesión") }
    TextButton(onClick = { creating = !creating; onEdit() }, modifier = Modifier.fillMaxWidth()) {
        Text(if (creating) "Ya tengo cuenta" else "Crear una cuenta nueva")
    }
}

@Composable
private fun VerifyForm(
    email: String,
    busy: Boolean,
    error: String?,
    info: String?,
    onVerify: (String) -> Unit,
    onResend: () -> Unit,
    onBack: () -> Unit,
    onEdit: () -> Unit,
) {
    var code by rememberSaveable { mutableStateOf("") }
    Text("Confirma tu correo", style = MaterialTheme.typography.titleMedium)
    Text("Escribe el código que llegó a $email. Revisa también la carpeta de spam.", style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(
        code, { code = it.trim(); onEdit() },
        label = { Text("Código") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
    )
    info?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Button(onClick = { onVerify(code) }, enabled = code.length >= 4 && !busy, modifier = Modifier.fillMaxWidth()) {
        Text("Verificar y entrar")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onResend, enabled = !busy) { Text("Reenviar código") }
        TextButton(onClick = onBack) { Text("Volver") }
    }
}

@Composable
private fun ApiUrlField(current: String, onSave: (String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable(current) { mutableStateOf(current) }
    if (!editing) {
        TextButton(onClick = { editing = true }, modifier = Modifier.padding(top = 4.dp)) {
            Text(if (current.isBlank()) "Configurar dirección de la API" else "Dirección de la API")
        }
    } else {
        OutlinedTextField(
            text, { text = it },
            label = { Text("Dirección de la API") },
            placeholder = { Text("https://…compute…neon.tech") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onSave(text); editing = false }) { Text("Guardar") }
            TextButton(onClick = { text = current; editing = false }) { Text("Cancelar") }
        }
    }
}
