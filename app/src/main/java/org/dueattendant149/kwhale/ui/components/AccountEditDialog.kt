package org.dueattendant149.kwhale.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.network.ApiException
import org.dueattendant149.kwhale.network.model.User

/**
 * Shared self-service dialog for editing displayName, email, and password
 * (no old password required per host-local trust policy).
 */
@Composable
fun AccountEditDialog(
    app: KwhaleApp,
    initialName: String,
    initialEmail: String,
    onDismiss: () -> Unit,
    onProfileSaved: (User) -> Unit,
    onPasswordSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var nameInput by remember(initialName) { mutableStateOf(initialName) }
    var emailInput by remember(initialEmail) { mutableStateOf(initialEmail) }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showPasswordSection by remember { mutableStateOf(false) }
    var savingProfile by remember { mutableStateOf(false) }
    var savingPassword by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val busy = savingProfile || savingPassword

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Профиль и пароль") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it; errorMsg = null },
                    label = { Text("Отображаемое имя") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = emailInput,
                    onValueChange = { emailInput = it; errorMsg = null },
                    label = { Text("Email") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))

                if (!showPasswordSection) {
                    OutlinedButton(
                        onClick = { showPasswordSection = true },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Сменить пароль")
                    }
                } else {
                    Text(
                        text = "Новый пароль",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it; errorMsg = null },
                        label = { Text("Новый пароль (от 8 символов)") },
                        singleLine = true,
                        enabled = !busy,
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showPassword) "Скрыть пароль" else "Показать пароль",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it; errorMsg = null },
                        label = { Text("Повторите пароль") },
                        singleLine = true,
                        enabled = !busy,
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            if (newPassword.length < 8) {
                                errorMsg = "Пароль должен быть не короче 8 символов"
                                return@OutlinedButton
                            }
                            if (newPassword != confirmPassword) {
                                errorMsg = "Пароли не совпадают"
                                return@OutlinedButton
                            }
                            savingPassword = true
                            errorMsg = null
                            scope.launch {
                                runCatching {
                                    app.api.changePassword(newPassword)
                                }.onSuccess {
                                    savingPassword = false
                                    onPasswordSaved()
                                }.onFailure { err ->
                                    errorMsg = accountErrorMessage(err)
                                    savingPassword = false
                                }
                            }
                        },
                        enabled = !busy && newPassword.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (savingPassword) {
                            CircularProgressIndicator(
                                modifier = Modifier.padding(end = 8.dp).size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                        Text("Обновить пароль")
                    }
                }

                errorMsg?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && nameInput.isNotBlank(),
                onClick = {
                    val trimmedName = nameInput.trim()
                    val trimmedEmail = emailInput.trim()
                    if (trimmedName.isBlank()) {
                        errorMsg = "Укажите имя"
                        return@TextButton
                    }
                    if (trimmedEmail.isNotBlank() && (!trimmedEmail.contains('@') || !trimmedEmail.contains('.'))) {
                        errorMsg = "Проверьте формат email"
                        return@TextButton
                    }
                    savingProfile = true
                    errorMsg = null
                    scope.launch {
                        runCatching {
                            app.api.updateMe(
                                displayName = trimmedName,
                                email = trimmedEmail.takeIf { it.isNotBlank() && it != initialEmail.trim() },
                            )
                        }.onSuccess { updated ->
                            app.api.session()?.let { app.api.saveSession(it.copy(user = updated)) }
                            app.cache.invalidateProfile()
                            savingProfile = false
                            onProfileSaved(updated)
                        }.onFailure { err ->
                            errorMsg = accountErrorMessage(err)
                            savingProfile = false
                        }
                    }
                },
            ) {
                if (savingProfile) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text("Сохранить")
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !busy,
                onClick = onDismiss,
            ) { Text("Закрыть") }
        },
    )
}

private fun accountErrorMessage(err: Throwable): String {
    if (err is ApiException) {
        val code = err.problem?.code
        return when {
            err.statusCode == 409 || code == "conflict" -> "Этот email уже используется"
            else -> err.problem?.detail ?: err.message ?: "Не удалось сохранить изменения"
        }
    }
    return err.message ?: "Ошибка сети"
}
