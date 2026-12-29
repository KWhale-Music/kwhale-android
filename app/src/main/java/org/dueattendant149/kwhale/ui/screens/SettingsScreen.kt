package org.dueattendant149.kwhale.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.BuildConfig
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.download.Downloads
import org.dueattendant149.kwhale.player.PlaybackCache
import org.dueattendant149.kwhale.ui.components.AccountEditDialog
import org.dueattendant149.kwhale.ui.components.ExpressiveChoiceOption
import org.dueattendant149.kwhale.ui.components.ExpressiveChoiceSheet
import org.dueattendant149.kwhale.ui.components.ExpressiveConfirmDialog
import org.dueattendant149.kwhale.ui.components.ExpressiveSectionTitle
import org.dueattendant149.kwhale.ui.components.KwhaleMediumTopAppBar
import org.dueattendant149.kwhale.ui.components.ExpressiveSettingsRow
import org.dueattendant149.kwhale.ui.components.ExpressiveToggleRow
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.groupedItemShape

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    var showStreamQualitySheet by remember { mutableStateOf(false) }
    var showDownloadQualitySheet by remember { mutableStateOf(false) }
    var showCacheLimitSheet by remember { mutableStateOf(false) }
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

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Column(
        Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
    ) {
        KwhaleMediumTopAppBar(
            title = "Настройки",
            onBack = onBack,
            scrollBehavior = scrollBehavior,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .align(Alignment.CenterHorizontally)
                .widthIn(max = 960.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = KwhaleSpacing.gutter)
                .padding(bottom = 24.dp + miniPlayerBottom),
        ) {
            // Group 1: Main
            ExpressiveSectionTitle("Основное", modifier = Modifier.padding(top = 4.dp))
            ExpressiveSettingsRow(
                title = "Аккаунт",
                subtitle = displayNameInput.ifBlank { accountEmail.ifBlank { null } },
                icon = Icons.Rounded.AccountCircle,
                shape = groupedItemShape(0, 3),
                onClick = { showAccount.value = true },
            )
            ExpressiveSettingsRow(
                title = "Оформление",
                subtitle = "Тема, акценты и динамический цвет",
                icon = Icons.Rounded.Palette,
                shape = groupedItemShape(1, 3),
                onClick = onAppearance,
            )
            ExpressiveSettingsRow(
                title = "Уведомления",
                icon = Icons.Rounded.Notifications,
                shape = groupedItemShape(2, 3),
                onClick = {
                    val granted = Build.VERSION.SDK_INT < 33 ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        scope.launch { snackbar?.showSnackbar("Уведомления включены") }
                    } else if (Build.VERSION.SDK_INT >= 33) {
                        notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
            )

            // Group 2: Playback & Queue
            ExpressiveSectionTitle("Воспроизведение и очередь")
            ExpressiveToggleRow(
                title = "Умное перемешивание",
                subtitle = "Учитывать вкусы и разносить одного артиста и альбом в очереди",
                checked = smartShuffleEnabled,
                shape = groupedItemShape(0, 7),
                onCheckedChange = {
                    smartShuffleEnabled = it
                    settings.smartShuffleEnabled = it
                },
            )
            ExpressiveToggleRow(
                title = "Сохранять перемешивание и повтор",
                subtitle = "Восстанавливать выбранные режимы после перезапуска",
                checked = persistShuffleRepeat,
                shape = groupedItemShape(1, 7),
                onCheckedChange = {
                    persistShuffleRepeat = it
                    settings.persistShuffleRepeat = it
                },
            )
            ExpressiveToggleRow(
                title = "Сохранять «Играть следующим»",
                subtitle = "Не очищать добавленные треки при запуске другого плейлиста",
                checked = preserveUpNext,
                shape = groupedItemShape(2, 7),
                onCheckedChange = {
                    preserveUpNext = it
                    settings.preserveUpNextOnQueueReplace = it
                },
            )
            ExpressiveToggleRow(
                title = "«Назад» перезапускает трек",
                subtitle = "Нажатие после 3 секунд воспроизведения возвращает в начало трека",
                checked = previousRestarts,
                shape = groupedItemShape(3, 7),
                onCheckedChange = {
                    previousRestarts = it
                    settings.previousRestartsTrack = it
                },
            )
            ExpressiveToggleRow(
                title = "Свайп по обложке",
                subtitle = "Переключать треки смахиванием обложки влево/вправо",
                checked = artworkSwipe,
                shape = groupedItemShape(4, 7),
                onCheckedChange = {
                    artworkSwipe = it
                    settings.artworkSwipeEnabled = it
                },
            )
            ExpressiveToggleRow(
                title = "Пропускать при дизлайке",
                subtitle = "Автоматически переходить к следующему треку",
                checked = skipOnDislike,
                shape = groupedItemShape(5, 7),
                onCheckedChange = {
                    skipOnDislike = it
                    settings.skipOnDislike = it
                },
            )
            ExpressiveToggleRow(
                title = "Открывать плеер при запуске",
                subtitle = "Разворачивать экран плеера при включении трека или плейлиста",
                checked = autoOpenPlayer,
                shape = groupedItemShape(6, 7),
                onCheckedChange = {
                    autoOpenPlayer = it
                    settings.autoOpenPlayerOnPlay = it
                },
            )

            // Group 3: Offline & Cache
            ExpressiveSectionTitle("Офлайн и кэш")
            ExpressiveSettingsRow(
                title = "Качество стриминга",
                subtitle = when (streamQuality) {
                    "AUTO" -> "Авто (Opus 160k, ниже при слабой сети)"
                    "HIGH" -> "Opus 160 kbps"
                    "NORMAL" -> "Opus 96 kbps"
                    "LOW" -> "Opus 64 kbps"
                    else -> "Оригинал"
                },
                icon = Icons.Rounded.GraphicEq,
                shape = groupedItemShape(0, 8),
                onClick = { showStreamQualitySheet = true },
            )
            ExpressiveSettingsRow(
                title = "Качество загрузок",
                subtitle = when (downloadQuality) {
                    "HIGH" -> "Opus 160 kbps"
                    "NORMAL" -> "Opus 96 kbps"
                    "LOW" -> "Opus 64 kbps"
                    else -> "Оригинал"
                },
                icon = Icons.Rounded.CloudDownload,
                shape = groupedItemShape(1, 8),
                onClick = { showDownloadQualitySheet = true },
            )
            ExpressiveSettingsRow(
                title = "Лимит кэша стриминга",
                subtitle = if (cacheLimitMb <= 0) {
                    "Отключён · скачанные треки без лимита"
                } else {
                    "$cacheLimitMb МБ · только кэш стримов, загрузки без лимита"
                },
                icon = Icons.Rounded.Storage,
                shape = groupedItemShape(2, 8),
                onClick = { showCacheLimitSheet = true },
            )
            ExpressiveSettingsRow(
                title = "Загрузки",
                subtitle = "Скачанные треки (без лимита по объёму)",
                icon = Icons.Rounded.CloudDownload,
                shape = groupedItemShape(3, 8),
                onClick = onDownloads,
            )
            ExpressiveToggleRow(
                title = "Автоскачивание лайков",
                subtitle = "Сохранять новые любимые треки в память устройства",
                checked = autoDownloadLikes,
                shape = groupedItemShape(4, 8),
                onCheckedChange = { enabled ->
                    autoDownloadLikes = enabled
                    settings.autoDownloadLikes = enabled
                    if (enabled) {
                        scope.launch {
                            app.library.preloadFromDisk()
                            if (app.library.state.value.tracks.isEmpty()) {
                                app.library.ensureSynced(force = false)
                            }
                            val libState = app.library.state.value
                            val likedTracks = libState.tracks
                                .filterNot { it.id in libState.pendingRemovedTrackIds }
                                .map { it.toUi(app.api) }
                            if (likedTracks.isEmpty()) return@launch
                            val queued = Downloads.enqueueAll(context, likedTracks)
                            snackbar?.showSnackbar(
                                if (queued > 0) "В очередь добавлено $queued любимых треков"
                                else "Все любимые треки уже скачаны",
                            )
                        }
                    }
                },
            )
            ExpressiveToggleRow(
                title = "Скачивать только по Wi-Fi",
                subtitle = "Приостанавливать фоновые загрузки в мобильной сети",
                checked = downloadWifiOnly,
                shape = groupedItemShape(5, 8),
                onCheckedChange = {
                    downloadWifiOnly = it
                    settings.downloadWifiOnly = it
                    Downloads.rescheduleIfPending(context)
                },
            )
            ExpressiveToggleRow(
                title = "Предзагрузка очереди",
                subtitle = "2–3 следующих трека: первые 10–15 секунд в целевом качестве",
                checked = prefetchEnabled,
                shape = groupedItemShape(6, 8),
                onCheckedChange = {
                    prefetchEnabled = it
                    (context.applicationContext as? org.dueattendant149.kwhale.KwhaleApp)?.applyPrefetchEnabled(it)
                        ?: run { settings.prefetchEnabled = it }
                },
            )
            ExpressiveSettingsRow(
                title = "Кэш воспроизведения",
                icon = Icons.Rounded.PlayCircle,
                shape = groupedItemShape(7, 8),
                onClick = { showCache.value = true },
            )

            // Group 4: About
            ExpressiveSectionTitle("О приложении")
            ExpressiveSettingsRow(
                title = "История",
                icon = Icons.Rounded.History,
                shape = groupedItemShape(0, 3),
                onClick = onHistory,
            )
            ExpressiveSettingsRow(
                title = "О приложении",
                subtitle = "KWhale ${BuildConfig.VERSION_NAME}",
                icon = Icons.Rounded.Info,
                shape = groupedItemShape(1, 3),
                onClick = { showAbout.value = true },
            )
            ExpressiveSettingsRow(
                title = "Сервер API",
                subtitle = settings.apiBaseUrl,
                icon = Icons.Rounded.Code,
                shape = groupedItemShape(2, 3),
                showChevron = false,
                onClick = {
                    scope.launch { snackbar?.showSnackbar("API: ${settings.apiBaseUrl}") }
                },
            )
            Spacer(Modifier.height(8.dp))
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
        ExpressiveConfirmDialog(
            icon = Icons.Rounded.Info,
            title = "О приложении",
            message = "KWhale ${BuildConfig.VERSION_NAME} (сборка ${BuildConfig.VERSION_CODE})\n" +
                "Музыкальный клиент KWhale",
            confirmLabel = "OK",
            dismissLabel = null,
            onConfirm = { showAbout.value = false },
            onDismiss = { showAbout.value = false },
        )
    }

    if (showCache.value) {
        val playbackCache = remember(cacheLimitMb) {
            PlaybackCache.getOrNull() ?: if (settings.cacheLimitMb > 0) {
                PlaybackCache.get(context, settings.cacheLimitMb)
            } else {
                null
            }
        }
        val usageLine = when {
            settings.cacheLimitMb <= 0 && playbackCache != null ->
                "Кэш отключён (на диске осталось ${playbackCache.usedMb} МБ)."
            settings.cacheLimitMb <= 0 ->
                "Кэш отключён."
            playbackCache != null ->
                "${playbackCache.usedMb} МБ из ${playbackCache.maxMb} МБ."
            else ->
                "Кэш пуст."
        }
        ExpressiveConfirmDialog(
            icon = Icons.Rounded.Storage,
            title = "Кэш воспроизведения",
            message = "$usageLine\n\n" +
                "Сюда попадают первые 10–15 секунд следующих треков и уже прослушанное. " +
                "Ручные загрузки здесь не дублируются и не удаляются.",
            confirmLabel = "Очистить",
            dismissLabel = "Закрыть",
            onConfirm = {
                showCache.value = false
                if (playbackCache != null) {
                    scope.launch(Dispatchers.IO) {
                        playbackCache.clear()
                        launch(Dispatchers.Main) {
                            snackbar?.showSnackbar("Кэш воспроизведения очищен")
                        }
                    }
                }
            },
            onDismiss = { showCache.value = false },
        )
    }

    if (showStreamQualitySheet) {
        ExpressiveChoiceSheet(
            title = "Качество стриминга",
            selectedKey = streamQuality,
            options = listOf(
                ExpressiveChoiceOption("AUTO", "Авто", "Opus 160k → ниже при медленной сети", Icons.Rounded.GraphicEq),
                ExpressiveChoiceOption("HIGH", "Opus 160 kbps", "Высокое качество", Icons.Rounded.GraphicEq),
                ExpressiveChoiceOption("NORMAL", "Opus 96 kbps", "Сбалансированно", Icons.Rounded.GraphicEq),
                ExpressiveChoiceOption("LOW", "Opus 64 kbps", "Экономия трафика", Icons.Rounded.GraphicEq),
                ExpressiveChoiceOption("ORIGINAL", "Оригинал", "FLAC / исходный файл", Icons.Rounded.GraphicEq),
            ),
            onSelect = { key ->
                streamQuality = key
                settings.streamQuality = key
                showStreamQualitySheet = false
            },
            onDismiss = { showStreamQualitySheet = false },
        )
    }

    if (showDownloadQualitySheet) {
        ExpressiveChoiceSheet(
            title = "Качество загрузок",
            selectedKey = downloadQuality,
            options = listOf(
                ExpressiveChoiceOption("HIGH", "Opus 160 kbps", "Рекомендуется", Icons.Rounded.CloudDownload),
                ExpressiveChoiceOption("NORMAL", "Opus 96 kbps", "Компактно", Icons.Rounded.CloudDownload),
                ExpressiveChoiceOption("LOW", "Opus 64 kbps", "Минимум места", Icons.Rounded.CloudDownload),
                ExpressiveChoiceOption("ORIGINAL", "Оригинал", "FLAC / исходный файл", Icons.Rounded.CloudDownload),
            ),
            onSelect = { key ->
                downloadQuality = key
                settings.downloadQuality = key
                showDownloadQualitySheet = false
            },
            onDismiss = { showDownloadQualitySheet = false },
        )
    }

    if (showCacheLimitSheet) {
        ExpressiveChoiceSheet(
            title = "Лимит кэша стриминга",
            subtitle = "Ограничивает только временный буфер прослушивания. Скачанные треки в «Загрузках» не ограничиваются.",
            selectedKey = cacheLimitMb,
            options = listOf(512, 1024, 2048, 4096, 8192, 0).map { mb ->
                ExpressiveChoiceOption(
                    key = mb,
                    title = if (mb <= 0) "Отключить кэш" else "$mb МБ",
                    subtitle = if (mb <= 0) "Потоки не сохраняются локально" else null,
                    icon = Icons.Rounded.Storage,
                )
            },
            onSelect = { mb ->
                cacheLimitMb = mb
                (context.applicationContext as? org.dueattendant149.kwhale.KwhaleApp)?.applyCacheLimit(mb)
                    ?: run { settings.cacheLimitMb = mb }
                showCacheLimitSheet = false
            },
            onDismiss = { showCacheLimitSheet = false },
        )
    }
}
