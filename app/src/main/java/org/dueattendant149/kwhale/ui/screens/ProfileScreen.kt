package org.dueattendant149.kwhale.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import org.dueattendant149.kwhale.design.KwhaleLoadingIndicator
import org.dueattendant149.kwhale.download.Downloads
import org.dueattendant149.kwhale.download.TrackDownloadStatus
import org.dueattendant149.kwhale.ui.components.KwhaleLinearProgress
import kotlin.math.roundToInt
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.dueattendant149.kwhale.BuildConfig
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.ContentCache
import org.dueattendant149.kwhale.data.ProfileSnapshot
import org.dueattendant149.kwhale.data.uploadAudioTrackFromUri
import org.dueattendant149.kwhale.design.KwhalePlural
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.network.model.EnrichmentProposal
import org.dueattendant149.kwhale.ui.components.AccountEditDialog
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.ExpressiveConfirmDialog
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.itemsUnique
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.ShimmerBox
import org.dueattendant149.kwhale.ui.components.readableNetworkError
import java.io.File

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfileScreen(
    app: KwhaleApp,
    onSettings: () -> Unit,
    onAppearance: () -> Unit,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHost = LocalSnackbarHost.current
    val cached = remember { app.cache.read(ContentCache.PROFILE, ProfileSnapshot.serializer()) }
    var name by remember {
        mutableStateOf(cached?.name ?: app.api.session()?.user?.displayName ?: "Профиль")
    }
    var email by remember { mutableStateOf(cached?.email ?: app.api.session()?.user?.email ?: "") }
    var avatar by remember { mutableStateOf(cached?.avatar) }
    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current
    val downloadedTracks by app.downloadObserver.downloadedTracks.collectAsStateWithLifecycle()
    val activeDownloads by app.downloadObserver.activeDownloads.collectAsStateWithLifecycle()
    val libState by app.library.state.collectAsStateWithLifecycle()
    val downloadCount = downloadedTracks.count { it.file().exists() }
    var trackCount by remember { mutableStateOf(cached?.trackCount ?: 0) }
    var playlistCount by remember { mutableStateOf(cached?.playlistCount ?: 0) }
    var enrichments by remember { mutableStateOf(cached?.enrichments.orEmpty()) }
    var loading by remember { mutableStateOf(cached == null) }
    var uploading by remember { mutableStateOf(false) }
    var queueingLikes by remember { mutableStateOf(false) }
    var showDownloadLikesDialog by remember { mutableStateOf(false) }
    var confirmDeleteAllLocal by remember { mutableStateOf(false) }
    var selectedDownloadQuality by remember { mutableStateOf(app.settings.downloadQuality) }
    var smartShuffleLevel by remember { mutableStateOf(app.settings.smartShuffleLevel) }
    var showEditProfile by remember { mutableStateOf(false) }
    val totalLiked = maxOf(trackCount, libState.tracks.size)
    val activeQueueCount = remember(activeDownloads) {
        activeDownloads.count {
            it.status is TrackDownloadStatus.Queued || it.status is TrackDownloadStatus.Downloading
        }
    }
    val missingLikedCount = (totalLiked - downloadCount).coerceAtLeast(0)
    val avgDurationSec = remember(libState.tracks) {
        val durs = libState.tracks.map { (it.durationMs / 1000L).toInt() }.filter { it > 30 }
        if (durs.isNotEmpty()) durs.average().roundToInt() else 210
    }
    var showAbout by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableStateOf(0) }

    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null || uploading) return@rememberLauncherForActivityResult
        uploading = true
        scope.launch {
            org.dueattendant149.kwhale.util.suspendRunCatching {
                uploadAudioTrackFromUri(context, app, uri)
            }.onSuccess {
                trackCount += 1
                reloadKey += 1
                snackbarHost?.showSnackbar("Трек загружен в библиотеку")
            }.onFailure { err ->
                snackbarHost?.showSnackbar("Ошибка загрузки: ${readableNetworkError(err, "неизвестная ошибка")}")
            }
            uploading = false
        }
    }

    LaunchedEffect(reloadKey) {
        if (reloadKey == 0 && cached != null && app.cache.isFresh(ContentCache.PROFILE, 60_000)) {
            loading = false
            return@LaunchedEffect
        }
        val meRes = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.me() }.onSuccess { me ->
            name = me.displayName
            email = me.email.orEmpty()
            avatar = me.avatar
                ?.takeIf { it.id.isNotBlank() && it.id != "placeholder" }
                ?.let { app.api.imageUrl(it.id) }
        }
        val tracksRes = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.libraryTracks(limit = 1).total }
            .onSuccess { total -> if (total != null) trackCount = total }
        val playlistsRes = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.libraryPlaylists(limit = 1).total }
            .onSuccess { total -> if (total != null) playlistCount = total }
        val enrichRes = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.enrichments().items }
            .onSuccess { enrichments = it }
        if (meRes.isSuccess && (tracksRes.isSuccess || playlistsRes.isSuccess || enrichRes.isSuccess)) {
            app.cache.write(
                ContentCache.PROFILE,
                ProfileSnapshot.serializer(),
                ProfileSnapshot(
                    name = name,
                    email = email,
                    avatar = avatar,
                    trackCount = trackCount,
                    playlistCount = playlistCount,
                    downloadCount = downloadCount,
                    enrichments = enrichments,
                ),
            )
        }
        loading = false
    }

    if (loading) {
        ProfileSkeleton()
        return
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 960.dp)
                .fillMaxWidth()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 20.dp,
                bottom = 36.dp + miniPlayerBottom,
            ),
        ) {
        item(contentType = "block") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(84.dp)) {
                    CoverArt(
                        imageUrl = avatar,
                        modifier = Modifier.fillMaxSize(),
                        shape = CircleShape,
                        iconSize = 34,
                        decodeSizeDp = 128.dp,
                        seed = name,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = name,
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    textAlign = TextAlign.Center,
                )
                if (email.isNotBlank()) {
                    Text(
                        text = email,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        item(contentType = "block") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Stat(KwhalePlural.formatted(trackCount), "в библиотеке", Modifier.weight(1f))
                Stat(
                    KwhalePlural.formatted(playlistCount),
                    KwhalePlural.playlists(playlistCount).substringAfter(' '),
                    Modifier.weight(1f),
                )
                Stat(KwhalePlural.formatted(downloadCount), "скачано", Modifier.weight(1f))
            }
        }
        // Top quick controls: Smart Shuffle & Download All Liked
        item(contentType = "block") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Умное перемешивание",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "$smartShuffleLevel / 10",
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = smartShuffleLevel.toFloat(),
                            onValueChange = { raw ->
                                val next = kotlin.math.round(raw).toInt().coerceIn(0, 10)
                                if (next != smartShuffleLevel) {
                                    smartShuffleLevel = next
                                    app.settings.smartShuffleLevel = next
                                }
                            },
                            valueRange = 0f..10f,
                            steps = 9,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = when (smartShuffleLevel) {
                                0 -> "Абсолютный рандом"
                                in 1..3 -> "Больше случайности"
                                in 4..6 -> "Баланс случайности и вкуса"
                                in 7..9 -> "Ближе к вкусу и текущему треку"
                                else -> "Максимум подбора"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    enabled = !queueingLikes,
                    onClick = {
                        selectedDownloadQuality = app.settings.downloadQuality
                        showDownloadLikesDialog = true
                    },
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDownload,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = if (queueingLikes) "Собираем любимые треки…" else "Скачать все любимые треки",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            if (queueingLikes) {
                                KwhaleLoadingIndicator(size = 20.dp)
                            } else {
                                Icon(
                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        if (activeQueueCount > 0 || downloadCount > 0 || queueingLikes) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = when {
                                        queueingLikes -> "Собираем список любимых треков…"
                                        activeQueueCount > 0 ->
                                            "Офлайн-загрузка: ${KwhalePlural.formatted(downloadCount)} из ${KwhalePlural.formatted(totalLiked)} · в очереди $activeQueueCount"
                                        else ->
                                            "Доступно офлайн: ${KwhalePlural.formatted(downloadCount)} из ${KwhalePlural.formatted(totalLiked)}"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (queueingLikes) {
                                    KwhaleLinearProgress()
                                } else if (activeQueueCount > 0) {
                                    val progress = downloadCount.toFloat() / totalLiked.coerceAtLeast(1)
                                    KwhaleLinearProgress(progress = { progress.coerceIn(0f, 1f) })
                                }
                            }
                        }
                        if (activeQueueCount > 0 || downloadCount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            ) {
                                if (activeQueueCount > 0) {
                                    TextButton(
                                        onClick = {
                                            Downloads.cancelAllPending(context)
                                            scope.launch { snackbarHost?.showSnackbar("Загрузка отменена") }
                                        },
                                    ) {
                                        Text("Отменить загрузку")
                                    }
                                }
                                if (downloadCount > 0) {
                                    TextButton(
                                        onClick = { confirmDeleteAllLocal = true },
                                    ) {
                                        Text(
                                            text = "Удалить локальные",
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item(contentType = "spacer") { Spacer(Modifier.height(14.dp)) }
        if (enrichments.isNotEmpty()) {
            item(contentType = "text") {
                Text(
                    "Предложения по метаданным",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            itemsUnique(enrichments, key = { it.id }) { prop ->
                EnrichmentCard(
                    proposal = prop,
                    onConfirm = {
                        scope.launch {
                            org.dueattendant149.kwhale.util.suspendRunCatching { app.api.confirmEnrichment(prop.id) }
                                .onSuccess {
                                    enrichments = enrichments.filterNot { it.id == prop.id }
                                    app.cache.invalidateProfile()
                                    app.cache.invalidateLibrary()
                                    snackbarHost?.showSnackbar("Метаданные подтверждены")
                                }
                                .onFailure {
                                    snackbarHost?.showSnackbar("Не удалось подтвердить изменения")
                                }
                        }
                    },
                    onReject = {
                        scope.launch {
                            org.dueattendant149.kwhale.util.suspendRunCatching { app.api.rejectEnrichment(prop.id) }
                                .onSuccess {
                                    enrichments = enrichments.filterNot { it.id == prop.id }
                                    app.cache.invalidateProfile()
                                }
                                .onFailure {
                                    snackbarHost?.showSnackbar("Не удалось отклонить предложение")
                                }
                        }
                    },
                )
            }
        }
        // Group 1: Account & Media
        item(contentType = "row") {
            ProfileRow(
                title = "Изменить профиль и пароль",
                icon = Icons.Rounded.Edit,
                shape = groupedItemShape(0, 4),
                onClick = { showEditProfile = true },
            )
        }
        item(contentType = "row") {
            ProfileRow(
                title = "История",
                icon = Icons.Rounded.History,
                shape = groupedItemShape(1, 4),
                onClick = onHistory,
            )
        }
        item(contentType = "row") {
            ProfileRow(
                title = "Скачано",
                icon = Icons.Rounded.CloudDownload,
                shape = groupedItemShape(2, 4),
                onClick = onDownloads,
            )
        }
        item(contentType = "row") {
            Column {
                ProfileRow(
                    title = if (uploading) "Загружаем трек…" else "Загрузить трек",
                    icon = Icons.Rounded.Upload,
                    shape = groupedItemShape(3, 4),
                    onClick = {
                        if (!uploading) uploadLauncher.launch(arrayOf("audio/*"))
                    },
                    enabled = !uploading,
                    loading = uploading,
                )
                if (uploading) {
                    KwhaleLinearProgress(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        item(contentType = "spacer") { Spacer(Modifier.height(14.dp)) }
        // Group 2: App Settings
        item(contentType = "row") {
            ProfileRow(
                title = "Оформление",
                icon = Icons.Rounded.Palette,
                shape = groupedItemShape(0, 4),
                onClick = onAppearance,
            )
        }
        item(contentType = "row") {
            ProfileRow(
                title = "Настройки",
                icon = Icons.Rounded.Settings,
                shape = groupedItemShape(1, 4),
                onClick = onSettings,
            )
        }
        item(contentType = "row") {
            ProfileRow(
                title = "Проверить обновления",
                icon = Icons.Rounded.SystemUpdate,
                shape = groupedItemShape(2, 4),
                onClick = { app.updater.checkManual() },
            )
        }
        item(contentType = "row") {
            ProfileRow(
                title = "О приложении",
                icon = Icons.Rounded.Info,
                shape = groupedItemShape(3, 4),
                onClick = { showAbout = true },
            )
        }
        item(contentType = "spacer") { Spacer(Modifier.height(14.dp)) }
        // Group 3: Sign out
        item(contentType = "row") {
            ProfileRow(
                title = "Выйти",
                icon = Icons.AutoMirrored.Rounded.Logout,
                shape = groupedItemShape(0, 1),
                onClick = { confirmLogout = true },
                destructive = true,
            )
        }
        }
    }

    if (confirmDeleteAllLocal) {
        ExpressiveConfirmDialog(
            icon = Icons.Rounded.CloudDownload,
            title = "Удалить все скачанные треки?",
            message = "С устройства будет удалено ${KwhalePlural.tracks(downloadCount)} (текущая очередь загрузки также будет остановлена).",
            confirmLabel = "Удалить",
            destructive = true,
            onConfirm = {
                confirmDeleteAllLocal = false
                scope.launch {
                    val deleted = withContext(Dispatchers.IO) {
                        Downloads.deleteAllDownloaded(context)
                    }
                    snackbarHost?.showSnackbar("Удалено $deleted треков")
                }
            },
            onDismiss = { confirmDeleteAllLocal = false },
        )
    }

    if (showDownloadLikesDialog) {
        val estimateCount = missingLikedCount.coerceAtLeast(1)
        val qualityOptions = listOf(
            "HIGH" to "Opus 160 kbps",
            "NORMAL" to "Opus 96 kbps",
            "LOW" to "Opus 64 kbps",
            "ORIGINAL" to "Оригинал (FLAC / исходник)",
        )
        AlertDialog(
            onDismissRequest = { showDownloadLikesDialog = false },
            title = { Text("Скачать любимые треки") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (missingLikedCount > 0) {
                            "Осталось скачать: ${KwhalePlural.formatted(missingLikedCount)} (всего ${KwhalePlural.formatted(totalLiked)})"
                        } else {
                            "Проверить и докачать все любимые треки"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        qualityOptions.forEach { (key, label) ->
                            val sizeHint = estimateDownloadSizeLabel(estimateCount, avgDurationSec, key)
                            val selected = selectedDownloadQuality == key
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedDownloadQuality = key }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { selectedDownloadQuality = key },
                                )
                                Spacer(Modifier.width(4.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(text = label, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        text = sizeHint,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    if (app.settings.downloadWifiOnly) {
                        Text(
                            text = "Загрузка пойдёт только по Wi-Fi",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val chosen = selectedDownloadQuality
                        app.settings.downloadQuality = chosen
                        showDownloadLikesDialog = false
                        queueingLikes = true
                        scope.launch {
                            Downloads.enqueueAllLiked(app, quality = chosen.lowercase())
                                .onSuccess { queued ->
                                    snackbarHost?.showSnackbar(
                                        if (queued > 0) "В очередь добавлено $queued любимых треков"
                                        else "Все любимые треки уже на устройстве",
                                    )
                                }
                                .onFailure { err ->
                                    snackbarHost?.showSnackbar(
                                        "Не удалось получить список лайков: ${readableNetworkError(err)}",
                                    )
                                }
                            queueingLikes = false
                        }
                    },
                ) {
                    Text("Скачать")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDownloadLikesDialog = false }) {
                    Text("Отмена")
                }
            },
        )
    }

    if (showEditProfile) {
        AccountEditDialog(
            app = app,
            initialName = name,
            initialEmail = email,
            onDismiss = { showEditProfile = false },
            onProfileSaved = { updated ->
                name = updated.displayName
                email = updated.email.orEmpty()
                showEditProfile = false
                reloadKey += 1
                scope.launch { snackbarHost?.showSnackbar("Профиль обновлён") }
            },
            onPasswordSaved = {
                showEditProfile = false
                scope.launch { snackbarHost?.showSnackbar("Пароль обновлён") }
            },
        )
    }

    if (showAbout) {
        ExpressiveConfirmDialog(
            icon = Icons.Rounded.Info,
            title = "KWhale",
            message = "Версия ${BuildConfig.VERSION_NAME} (сборка ${BuildConfig.VERSION_CODE})\n" +
                "Сервер: ${app.settings.apiBaseUrl}",
            confirmLabel = "Закрыть",
            dismissLabel = null,
            onConfirm = { showAbout = false },
            onDismiss = { showAbout = false },
        )
    }

    if (confirmLogout) {
        ExpressiveConfirmDialog(
            icon = Icons.AutoMirrored.Rounded.Logout,
            title = "Выйти из аккаунта?",
            message = "Вы сможете снова войти по email или выбрать другой сервер.",
            confirmLabel = "Выйти",
            destructive = true,
            onConfirm = {
                confirmLogout = false
                onLogout()
            },
            onDismiss = { confirmLogout = false },
        )
    }
}

private fun estimateDownloadSizeLabel(count: Int, avgDurationSec: Int, qualityKey: String): String {
    val avgSec = avgDurationSec.takeIf { it > 30 } ?: 210
    val mbPerMin = when (qualityKey.uppercase()) {
        "LOW" -> 0.48
        "NORMAL" -> 0.72
        "HIGH" -> 1.20
        else -> 7.50
    }
    val totalMb = count * (avgSec / 60.0) * mbPerMin
    val formatted = if (totalMb < 1024.0) {
        "~${totalMb.roundToInt().coerceAtLeast(1)} МБ"
    } else {
        "~${"%.1f".format(totalMb / 1024.0)} ГБ"
    }
    return if (qualityKey.uppercase() == "ORIGINAL") "$formatted (примерно)" else formatted
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ProfileRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    subtitle: String? = null,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    destructive: Boolean = false,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        onClick = onClick,
        enabled = enabled,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = if (destructive) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = when {
                            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                            destructive -> MaterialTheme.colorScheme.onErrorContainer
                            else -> MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = when {
                        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                        destructive -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (loading) {
                KwhaleLoadingIndicator(size = 20.dp)
            } else {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun EnrichmentCard(
    proposal: EnrichmentProposal,
    onConfirm: () -> Unit,
    onReject: () -> Unit,
) {
    val p = proposal.proposed
    val changes = buildList {
        p.isrc?.let { add("ISRC: $it") }
        p.album?.let { add("Альбом: $it") }
        p.year?.let { add("Год: $it") }
        p.genre?.let { add("Жанр: $it") }
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "${proposal.title ?: "Трек"} · ${proposal.artists.joinToString()}",
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(4.dp))
            changes.forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(shape = CircleShape, onClick = onConfirm) { Text("Подтвердить") }
                FilledTonalButton(shape = CircleShape, onClick = onReject) { Text("Отклонить") }
            }
        }
    }
}

@Composable
private fun ProfileSkeleton() {
    org.dueattendant149.kwhale.design.KwhaleCenteredLoading()
}
