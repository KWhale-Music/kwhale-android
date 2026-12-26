package org.dueattendant149.kwhale.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.BuildConfig
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.download.Downloads
import org.dueattendant149.kwhale.player.PlaybackCache
import org.dueattendant149.kwhale.ui.components.AccountEditDialog
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    app: KwhaleApp,
    onBack: () -> Unit,
    onAppearance: () -> Unit,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
) {
    val context = LocalContext.current
    val snackbar = LocalSnackbarHost.current
    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current
    val showAbout = remember { mutableStateOf(false) }
    val showCache = remember { mutableStateOf(false) }
    val showAccount = remember { mutableStateOf(false) }
    val settings = app.settings
    var prefetchEnabled by remember { mutableStateOf(settings.prefetchEnabled) }
    var smartShuffleEnabled by remember { mutableStateOf(settings.smartShuffleEnabled) }
    var streamQuality by remember { mutableStateOf(settings.streamQuality) }
    var downloadQuality by remember { mutableStateOf(settings.downloadQuality) }
    var cacheLimitMb by remember { mutableStateOf(settings.cacheLimitMb) }
    var showStreamQualityDialog by remember { mutableStateOf(false) }
    var showDownloadQualityDialog by remember { mutableStateOf(false) }
    var showCacheLimitDialog by remember { mutableStateOf(false) }
    var persistShuffleRepeat by remember { mutableStateOf(settings.persistShuffleRepeat) }
    var preserveUpNext by remember { mutableStateOf(settings.preserveUpNextOnQueueReplace) }
    var previousRestarts by remember { mutableStateOf(settings.previousRestartsTrack) }
    var artworkSwipe by remember { mutableStateOf(settings.artworkSwipeEnabled) }
    var skipOnDislike by remember { mutableStateOf(settings.skipOnDislike) }
    var autoOpenPlayer by remember { mutableStateOf(settings.autoOpenPlayerOnPlay) }
    var autoDownloadLikes by remember { mutableStateOf(settings.autoDownloadLikes) }
    var downloadWifiOnly by remember { mutableStateOf(settings.downloadWifiOnly) }
    val scope = rememberCoroutineScope()

    var accountEmail by remember { mutableStateOf("") }
    var displayNameInput by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        runCatching { app.api.me() }.onSuccess { user ->
            accountEmail = user.email.orEmpty()
            displayNameInput = user.displayName
        }
    }

    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        scope.launch {
            snackbar?.showSnackbar(if (granted) "Уведомления включены" else "Уведомления отклонены")
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Настройки") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                }
            },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .align(Alignment.CenterHorizontally)
                .widthIn(max = 960.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp + miniPlayerBottom),
        ) {
            SettingsRow(
                title = "Аккаунт",
                subtitle = displayNameInput.ifBlank { accountEmail.ifBlank { null } },
                icon = Icons.Rounded.AccountCircle,
            ) {
                showAccount.value = true
            }
            SettingsRow("Оформление", icon = Icons.Rounded.Palette, onClick = onAppearance)
            SettingsRow("Уведомления", icon = Icons.Rounded.Notifications) {
                val granted = Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                if (granted) {
                    scope.launch { snackbar?.showSnackbar("Уведомления включены") }
                } else if (Build.VERSION.SDK_INT >= 33) {
                    notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SettingsSectionLabel("Воспроизведение и очередь")
            SettingsToggleRow(
                title = "Умное перемешивание",
                subtitle = "Учитывать вкусы и разносить одного артиста и альбом в очереди",
                checked = smartShuffleEnabled,
                onCheckedChange = {
                    smartShuffleEnabled = it
                    settings.smartShuffleEnabled = it
                },
            )
            SettingsToggleRow(
                title = "Сохранять перемешивание и повтор",
                subtitle = "Восстанавливать выбранные режимы после перезапуска",
                checked = persistShuffleRepeat,
                onCheckedChange = {
                    persistShuffleRepeat = it
                    settings.persistShuffleRepeat = it
                },
            )
            SettingsToggleRow(
                title = "Сохранять «Играть следующим»",
                subtitle = "Не очищать добавленные треки при запуске другого плейлиста",
                checked = preserveUpNext,
                onCheckedChange = {
                    preserveUpNext = it
                    settings.preserveUpNextOnQueueReplace = it
                },
            )
            SettingsToggleRow(
                title = "«Назад» перезапускает трек",
                subtitle = "Нажатие после 3 секунд воспроизведения возвращает в начало трека",
                checked = previousRestarts,
                onCheckedChange = {
                    previousRestarts = it
                    settings.previousRestartsTrack = it
                },
            )
            SettingsToggleRow(
                title = "Свайп по обложке",
                subtitle = "Переключать треки смахиванием обложки влево/вправо",
                checked = artworkSwipe,
                onCheckedChange = {
                    artworkSwipe = it
                    settings.artworkSwipeEnabled = it
                },
            )
            SettingsToggleRow(
                title = "Пропускать при дизлайке",
                subtitle = "Автоматически переходить к следующему треку",
                checked = skipOnDislike,
                onCheckedChange = {
                    skipOnDislike = it
                    settings.skipOnDislike = it
                },
            )
            SettingsToggleRow(
                title = "Открывать плеер при запуске",
                subtitle = "Разворачивать экран плеера при включении трека или плейлиста",
                checked = autoOpenPlayer,
                onCheckedChange = {
                    autoOpenPlayer = it
                    settings.autoOpenPlayerOnPlay = it
                },
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SettingsSectionLabel("Офлайн и кэш")
            SettingsRow(
                title = "Качество стриминга",
                subtitle = when (streamQuality) {
                    "AUTO" -> "Авто (Opus 160k, ниже при слабой сети)"
                    "HIGH" -> "Opus 160 kbps"
                    "NORMAL" -> "Opus 96 kbps"
                    "LOW" -> "Opus 64 kbps"
                    else -> "Оригинал"
                },
                icon = Icons.Rounded.PlayCircle,
            ) { showStreamQualityDialog = true }
            SettingsRow(
                title = "Качество загрузок",
                subtitle = when (downloadQuality) {
                    "HIGH" -> "Opus 160 kbps"
                    "NORMAL" -> "Opus 96 kbps"
                    "LOW" -> "Opus 64 kbps"
                    else -> "Оригинал"
                },
                icon = Icons.Rounded.CloudDownload,
            ) { showDownloadQualityDialog = true }
            SettingsRow(
                title = "Лимит кэша",
                subtitle = if (cacheLimitMb <= 0) "Отключён" else "$cacheLimitMb МБ (автоограничение ≤15% свободного места)",
                icon = Icons.Rounded.PlayCircle,
            ) { showCacheLimitDialog = true }
            SettingsRow("Загрузки", icon = Icons.Rounded.CloudDownload, onClick = onDownloads)
            SettingsToggleRow(
                title = "Автоскачивание лайков",
                subtitle = "Сохранять новые любимые треки в память устройства",
                checked = autoDownloadLikes,
                onCheckedChange = {
                    autoDownloadLikes = it
                    settings.autoDownloadLikes = it
                },
            )
            SettingsToggleRow(
                title = "Скачивать только по Wi-Fi",
                subtitle = "Приостанавливать фоновые загрузки в мобильной сети",
                checked = downloadWifiOnly,
                onCheckedChange = {
                    downloadWifiOnly = it
                    settings.downloadWifiOnly = it
                    Downloads.rescheduleIfPending(context)
                },
            )
            SettingsToggleRow(
                title = "Предзагрузка очереди",
                subtitle = "2–3 следующих трека: первые 10–15 секунд в целевом качестве",
                checked = prefetchEnabled,
                onCheckedChange = {
                    prefetchEnabled = it
                    settings.prefetchEnabled = it
                },
            )
            SettingsRow("Кэш воспроизведения", icon = Icons.Rounded.PlayCircle) {
                showCache.value = true
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SettingsRow("История", icon = Icons.Rounded.History, onClick = onHistory)
            SettingsRow("О приложении", icon = Icons.Rounded.Info) {
                showAbout.value = true
            }
            SettingsRow(
                title = "Сервер API",
                subtitle = settings.apiBaseUrl,
                icon = Icons.Rounded.Code,
            ) {
                scope.launch { snackbar?.showSnackbar("API: ${settings.apiBaseUrl}") }
            }
        }
    }

    if (showAccount.value) {
        AccountEditDialog(
            app = app,
            initialName = displayNameInput,
            initialEmail = accountEmail,
            onDismiss = { showAccount.value = false },
            onProfileSaved = { updated ->
                displayNameInput = updated.displayName
                accountEmail = updated.email.orEmpty()
                showAccount.value = false
                scope.launch { snackbar?.showSnackbar("Профиль обновлён") }
            },
            onPasswordSaved = {
                showAccount.value = false
                scope.launch { snackbar?.showSnackbar("Пароль обновлён") }
            },
        )
    }

    if (showAbout.value) {
        AlertDialog(
            onDismissRequest = { showAbout.value = false },
            title = { Text("О приложении") },
            text = {
                Text(
                    "KWhale ${BuildConfig.VERSION_NAME} (сборка ${BuildConfig.VERSION_CODE})\n" +
                        "Музыкальный клиент KWhale",
                )
            },
            confirmButton = {
                TextButton(onClick = { showAbout.value = false }) { Text("OK") }
            },
        )
    }

    if (showCache.value) {
        val playbackCache = remember { PlaybackCache.get(context, settings.cacheLimitMb) }
        AlertDialog(
            onDismissRequest = { showCache.value = false },
            title = { Text("Кэш воспроизведения") },
            text = {
                Text(
                    "${playbackCache.usedMb} МБ из ${playbackCache.maxMb} МБ.\n\n" +
                        "Сюда попадают первые 10–15 секунд следующих треков и уже прослушанное. " +
                        "Ручные загрузки здесь не дублируются и не удаляются.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showCache.value = false
                    scope.launch(Dispatchers.IO) {
                        playbackCache.clear()
                        launch(Dispatchers.Main) {
                            snackbar?.showSnackbar("Кэш воспроизведения очищен")
                        }
                    }
                }) { Text("Очистить") }
            },
            dismissButton = {
                TextButton(onClick = { showCache.value = false }) { Text("Закрыть") }
            },
        )
    }

    if (showStreamQualityDialog) {
        val options = listOf(
            "AUTO" to "Авто (Opus 160k → ниже при медленной сети)",
            "HIGH" to "Opus 160 kbps",
            "NORMAL" to "Opus 96 kbps",
            "LOW" to "Opus 64 kbps",
            "ORIGINAL" to "Оригинал (FLAC / исходник)",
        )
        AlertDialog(
            onDismissRequest = { showStreamQualityDialog = false },
            title = { Text("Качество стриминга") },
            text = {
                Column {
                    options.forEach { (key, label) ->
                        ListItem(
                            headlineContent = { Text(label) },
                            colors = ListItemDefaults.colors(
                                containerColor = if (streamQuality == key) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent,
                            ),
                            modifier = Modifier.clickable {
                                streamQuality = key
                                settings.streamQuality = key
                                showStreamQualityDialog = false
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStreamQualityDialog = false }) { Text("Закрыть") }
            },
        )
    }

    if (showDownloadQualityDialog) {
        val options = listOf(
            "HIGH" to "Opus 160 kbps (рекомендуется)",
            "NORMAL" to "Opus 96 kbps",
            "LOW" to "Opus 64 kbps",
            "ORIGINAL" to "Оригинал",
        )
        AlertDialog(
            onDismissRequest = { showDownloadQualityDialog = false },
            title = { Text("Качество загрузок") },
            text = {
                Column {
                    options.forEach { (key, label) ->
                        ListItem(
                            headlineContent = { Text(label) },
                            colors = ListItemDefaults.colors(
                                containerColor = if (downloadQuality == key) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent,
                            ),
                            modifier = Modifier.clickable {
                                downloadQuality = key
                                settings.downloadQuality = key
                                showDownloadQualityDialog = false
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloadQualityDialog = false }) { Text("Закрыть") }
            },
        )
    }

    if (showCacheLimitDialog) {
        val options = listOf(512, 1024, 2048, 4096, 8192, 0)
        AlertDialog(
            onDismissRequest = { showCacheLimitDialog = false },
            title = { Text("Лимит кэша") },
            text = {
                Column {
                    options.forEach { mb ->
                        val label = if (mb <= 0) "Отключить кэш" else "$mb МБ"
                        ListItem(
                            headlineContent = { Text(label) },
                            colors = ListItemDefaults.colors(
                                containerColor = if (cacheLimitMb == mb) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent,
                            ),
                            modifier = Modifier.clickable {
                                cacheLimitMb = mb
                                settings.cacheLimitMb = mb
                                showCacheLimitDialog = false
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCacheLimitDialog = false }) { Text("Закрыть") }
            },
        )
    }
}

@Composable
private fun SettingsSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
    )
}
