package org.dueattendant149.kwhale.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.network.ApiException
import org.dueattendant149.kwhale.network.model.User

/**
 * Shared self-service M3 Expressive bottom sheet for editing displayName, email,
 * and password (no old password required per host-local trust policy).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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

    ExpressiveModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = KwhaleSpacing.gutter)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "Профиль и пароль",
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
            Spacer(Modifier.height(14.dp))
            ExpressiveTonalTextField(
                value = nameInput,
                onValueChange = { nameInput = it; errorMsg = null },
                label = "Отображаемое имя",
                singleLine = true,
                enabled = !busy,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            )
            Spacer(Modifier.height(10.dp))
            ExpressiveTonalTextField(
                value = emailInput,
                onValueChange = { emailInput = it; errorMsg = null },
                label = "Email",
                singleLine = true,
                enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            )

            Spacer(Modifier.height(16.dp))
            if (!showPasswordSection) {
                ExpressiveSettingsRow(
                    title = "Сменить пароль",
                    subtitle = "Минимум 8 символов",
                    icon = Icons.Rounded.Lock,
                    shape = groupedItemShape(0, 1),
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    enabled = !busy,
                    onClick = { showPasswordSection = true },
                )
            } else {
                ExpressiveSectionTitle("Новый пароль", modifier = Modifier.padding(top = 0.dp))
                ExpressiveTonalTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it; errorMsg = null },
                    label = "Новый пароль (от 8 символов)",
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
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                )
                Spacer(Modifier.height(10.dp))
                ExpressiveTonalTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it; errorMsg = null },
                    label = "Повторите пароль",
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = if (showPassword) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                )
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = {
                        if (newPassword.length < 8) {
                            errorMsg = "Пароль должен быть не короче 8 символов"
                            return@FilledTonalButton
                        }
                        if (newPassword != confirmPassword) {
                            errorMsg = "Пароли не совпадают"
                            return@FilledTonalButton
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
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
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

            Spacer(Modifier.height(18.dp))
            Button(
                enabled = !busy && nameInput.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                onClick = {
                    val trimmedName = nameInput.trim()
                    val trimmedEmail = emailInput.trim()
                    if (trimmedName.isBlank()) {
                        errorMsg = "Укажите имя"
                        return@Button
                    }
                    if (trimmedEmail.isNotBlank() && (!trimmedEmail.contains('@') || !trimmedEmail.contains('.'))) {
                        errorMsg = "Проверьте формат email"
                        return@Button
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
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text("Сохранить")
                }
            }
            Spacer(Modifier.height(4.dp))
            TextButton(
                enabled = !busy,
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Закрыть")
            }
        }
    }
}

private fun accountErrorMessage(err: Throwable): String {
    if (err is ApiException) {
        val code = err.problem?.code
        return when {
            err.statusCode == 409 || code == "conflict" -> "Этот email уже используется"
            else -> err.problem?.detail ?: err.message ?: "Не удалось сохранить изменения"
        }
    }
    return readableNetworkError(err)
}
