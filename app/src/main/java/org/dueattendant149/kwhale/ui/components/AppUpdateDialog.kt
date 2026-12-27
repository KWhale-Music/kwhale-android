package org.dueattendant149.kwhale.ui.components

import android.app.Activity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.dueattendant149.kwhale.design.KwhaleLoadingIndicator
import org.dueattendant149.kwhale.update.AppUpdater

/**
 * Unified Material 3 Expressive dialog for the entire update flow:
 * available → downloading → install / checking / failed / up-to-date.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppUpdateDialog(updater: AppUpdater, currentVersionName: String) {
    val state by updater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity

    when (val s = state) {
        is AppUpdater.State.Available -> AlertDialog(
            onDismissRequest = { updater.dismiss() },
            shape = ExpressiveDialogShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = { UpdateDialogIconBadge(Icons.Rounded.SystemUpdate) },
            title = {
                Text(
                    "Доступно обновление ${s.release.versionName}",
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                )
            },
            text = {
                Column {
                    Text(
                        "Сейчас установлена версия $currentVersionName",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    s.release.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    shape = CircleShape,
                    onClick = {
                        activity?.let { updater.download(s.release, it) }
                    },
                ) { Text("Обновить") }
            },
            dismissButton = {
                FilledTonalButton(shape = CircleShape, onClick = { updater.dismiss() }) {
                    Text("Позже")
                }
            },
        )

        is AppUpdater.State.Downloading -> AlertDialog(
            onDismissRequest = {},
            shape = ExpressiveDialogShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = { UpdateDialogIconBadge(Icons.Rounded.CloudDownload) },
            title = {
                Text(
                    "Скачиваем обновление…",
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                )
            },
            text = {
                Column {
                    val progress = if (s.total > 0) s.bytesRead.toFloat() / s.total else 0f
                    KwhaleLinearProgress(progress = { progress.coerceIn(0f, 1f) })
                    Spacer(Modifier.height(8.dp))
                    if (s.total > 0) {
                        Text(
                            "${s.bytesRead / 1024} / ${s.total / 1024} КБ",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {},
        )

        is AppUpdater.State.ReadyToInstall -> {
            val file = s.file
            val lifecycleOwner = LocalLifecycleOwner.current
            var awaitingPermission by remember(file) {
                mutableStateOf(activity != null && !AppUpdater.canInstallPackages(activity))
            }
            LaunchedEffect(file) {
                if (activity == null) {
                    updater.dismiss()
                } else if (AppUpdater.canInstallPackages(activity)) {
                    AppUpdater.install(activity, file)
                    updater.dismiss()
                } else {
                    awaitingPermission = true
                    AppUpdater.openInstallPermissionSettings(activity)
                }
            }
            DisposableEffect(lifecycleOwner, file, activity) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME && activity != null) {
                        if (AppUpdater.canInstallPackages(activity)) {
                            awaitingPermission = false
                            AppUpdater.install(activity, file)
                            updater.dismiss()
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            if (awaitingPermission) {
                AlertDialog(
                    onDismissRequest = { updater.dismiss() },
                    shape = ExpressiveDialogShape,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    icon = { UpdateDialogIconBadge(Icons.Rounded.SystemUpdate) },
                    title = {
                        Text(
                            "Разрешите установку",
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                        )
                    },
                    text = {
                        Text(
                            "Чтобы установить скачанное обновление, разрешите установку из этого источника в настройках.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    confirmButton = {
                        Button(
                            shape = CircleShape,
                            onClick = {
                                if (activity != null) {
                                    if (AppUpdater.canInstallPackages(activity)) {
                                        AppUpdater.install(activity, file)
                                        updater.dismiss()
                                    } else {
                                        AppUpdater.openInstallPermissionSettings(activity)
                                    }
                                }
                            },
                        ) { Text(if (activity != null && AppUpdater.canInstallPackages(activity)) "Установить" else "Настройки") }
                    },
                    dismissButton = {
                        FilledTonalButton(shape = CircleShape, onClick = { updater.dismiss() }) {
                            Text("Отмена")
                        }
                    },
                )
            }
        }

        is AppUpdater.State.Checking -> AlertDialog(
            onDismissRequest = {},
            shape = ExpressiveDialogShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = { UpdateDialogIconBadge(Icons.Rounded.SystemUpdate) },
            title = {
                Text(
                    "Проверяем обновления…",
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                )
            },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KwhaleLoadingIndicator(size = 24.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Секунду",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {},
        )

        is AppUpdater.State.Failed -> AlertDialog(
            onDismissRequest = { updater.dismiss() },
            shape = ExpressiveDialogShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = {
                UpdateDialogIconBadge(
                    icon = Icons.Rounded.ErrorOutline,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            },
            title = {
                Text(
                    "Обновление недоступно",
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                )
            },
            text = {
                Text(
                    s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(shape = CircleShape, onClick = { updater.dismiss() }) { Text("Закрыть") }
            },
        )

        is AppUpdater.State.UpToDate -> AlertDialog(
            onDismissRequest = { updater.dismiss() },
            shape = ExpressiveDialogShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = { UpdateDialogIconBadge(Icons.Rounded.CheckCircle) },
            title = {
                Text(
                    "У вас последняя версия",
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                )
            },
            text = {
                Text(
                    "Версия $currentVersionName — новее нет.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(shape = CircleShape, onClick = { updater.dismiss() }) { Text("Отлично") }
            },
        )

        else -> Unit
    }
}

@Composable
private fun UpdateDialogIconBadge(
    icon: ImageVector,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
