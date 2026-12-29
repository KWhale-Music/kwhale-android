package org.dueattendant149.kwhale.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.dueattendant149.kwhale.ui.components.KwhaleLinearProgress
import org.dueattendant149.kwhale.ui.components.KwhaleMediumTopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.download.Downloads
import org.dueattendant149.kwhale.download.TrackDownloadStatus
import org.dueattendant149.kwhale.download.TrackDownloader
import org.dueattendant149.kwhale.model.Track
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.EmptyState
import org.dueattendant149.kwhale.ui.components.ExpressiveChoiceOption
import org.dueattendant149.kwhale.ui.components.ExpressiveChoiceSheet
import org.dueattendant149.kwhale.ui.components.ExpressiveConfirmDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.SectionHeader
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.itemsIndexedUnique
import org.dueattendant149.kwhale.ui.components.readableNetworkError
import org.dueattendant149.kwhale.ui.player.EqualizerIndicator

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DownloadsScreen(
    app: KwhaleApp,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbarHost.current
    val allDownloaded by app.downloadObserver.downloadedTracks.collectAsStateWithLifecycle()
    val activeDownloads by app.downloadObserver.activeDownloads.collectAsStateWithLifecycle()
    val playerState by app.player.state.collectAsStateWithLifecycle()
    val items = remember(allDownloaded) { allDownloaded.filter { it.file().exists() } }
    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current
    var showClearDialog by remember { mutableStateOf(false) }
    var showDownloadAllSheet by remember { mutableStateOf(false) }
    var queueingAll by remember { mutableStateOf(false) }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Column(
        Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
    ) {
        KwhaleMediumTopAppBar(
            title = "Скачано",
            onBack = onBack,
            scrollBehavior = scrollBehavior,
            actions = {
                IconButton(
                    enabled = !queueingAll,
                    onClick = { showDownloadAllSheet = true },
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = "Скачать всю библиотеку")
                }
                if (activeDownloads.isNotEmpty()) {
                    TextButton(onClick = {
                        Downloads.cancelAllPending(context)
                        scope.launch { snackbar?.showSnackbar("Очередь загрузки очищена") }
                    }) {
                        Text("Очистить очередь")
                    }
                }
                if (items.isNotEmpty()) {
                    IconButton(onClick = { showClearDialog = true }) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Очистить все загрузки")
                    }
                }
            },
        )
        if (items.isEmpty() && activeDownloads.isEmpty()) {
            EmptyState(
                title = "Пока пусто",
                message = "Скачанные треки появятся здесь и будут играть без интернета",
                icon = Icons.Rounded.Download,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            return@Column
        }
        val tracks = remember(items) {
            items.map { item ->
                Track(
                    id = item.remoteId.hashCode().toLong(),
                    title = item.title,
                    artist = item.artist,
                    durationSec = item.durationSec,
                    coverUrl = item.coverUrl,
                    streamUrl = item.streamUrl,
                    remoteId = item.remoteId,
                    isOfflineCached = true,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = KwhaleSpacing.gutter,
                end = KwhaleSpacing.gutter,
                bottom = 24.dp + miniPlayerBottom,
            ),
        ) {
            if (activeDownloads.isNotEmpty()) {
                item {
                    val currentDownloading = activeDownloads.firstOrNull {
                        it.status is TrackDownloadStatus.Downloading
                    }
                    val totalTracked = (items.size + activeDownloads.size).coerceAtLeast(1)
                    val overallProgress = items.size.toFloat() / totalTracked
                    val waitingForWifi = app.settings.downloadWifiOnly &&
                        !TrackDownloader.isNetworkConnected(context, requireUnmetered = true)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 6.dp),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = when (val st = currentDownloading?.status) {
                                    is TrackDownloadStatus.Downloading ->
                                        "Скачивается: ${currentDownloading.track?.title ?: "трек"} (${st.progressPercent}%)"
                                    else -> "В очереди: ${activeDownloads.size}"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = buildString {
                                    append("Скачано ${items.size} · в очереди ${activeDownloads.size}")
                                    if (waitingForWifi) append(" · ожидание Wi-Fi")
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(8.dp))
                            KwhaleLinearProgress(progress = { overallProgress.coerceIn(0f, 1f) })
                        }
                    }
                }
                item {
                    SectionHeader("Загружаются (${activeDownloads.size})")
                }
                itemsIndexedUnique(activeDownloads, key = { _, it -> "active-${it.remoteId}" }) { index, active ->
                    val meta = active.track
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = groupedItemShape(index, activeDownloads.size),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CoverArt(
                                imageUrl = meta?.coverUrl,
                                modifier = Modifier.size(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                decodeSizeDp = 72.dp,
                                seed = meta?.title ?: active.remoteId,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = meta?.title ?: "Трек ${active.remoteId}",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = when (val st = active.status) {
                                        TrackDownloadStatus.Queued -> "В очереди..."
                                        is TrackDownloadStatus.Downloading -> "Загрузка ${st.progressPercent}%"
                                        TrackDownloadStatus.Failed -> "Ошибка загрузки"
                                        else -> meta?.artist.orEmpty()
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (active.status is TrackDownloadStatus.Failed) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                when (val st = active.status) {
                                    TrackDownloadStatus.Queued -> {
                                        Spacer(Modifier.height(6.dp))
                                        KwhaleLinearProgress()
                                    }
                                    is TrackDownloadStatus.Downloading -> {
                                        Spacer(Modifier.height(6.dp))
                                        KwhaleLinearProgress(
                                            progress = { st.progressPercent / 100f },
                                        )
                                    }
                                    else -> Unit
                                }
                            }
                            if (active.status is TrackDownloadStatus.Failed && meta != null) {
                                IconButton(onClick = {
                                    Downloads.enqueue(context, meta, replaceExisting = true)
                                }) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Повторить загрузку")
                                }
                            }
                            IconButton(onClick = { Downloads.cancel(context, active.remoteId) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Отменить загрузку")
                            }
                        }
                    }
                }
            }

            if (items.isNotEmpty()) {
                item {
                    SectionHeader("Сохранено (${items.size})")
                }
                itemsIndexedUnique(items, key = { _, it -> it.remoteId }) { index, item ->
                    val isCurrent = item.remoteId == playerState.current?.remoteId
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = groupedItemShape(index, items.size),
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlay(tracks, index) }
                                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CoverArt(
                                imageUrl = item.coverUrl,
                                modifier = Modifier.size(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                decodeSizeDp = 72.dp,
                                seed = item.title,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                Text(
                                    text = item.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            if (isCurrent && playerState.isPlaying) {
                                EqualizerIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp),
                                )
                            }
                            IconButton(onClick = {
                                Downloads.cancel(context, item.remoteId)
                                app.downloads.remove(item.remoteId)
                                scope.launch { snackbar?.showSnackbar("Удалено: ${item.title}") }
                            }) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Удалить",
                                    tint = if (isCurrent) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDownloadAllSheet) {
        ExpressiveChoiceSheet(
            title = "Скачать всю библиотеку",
            subtitle = "Выберите формат для сохранения треков на устройство",
            selectedKey = app.settings.downloadQuality,
            options = listOf(
                ExpressiveChoiceOption("HIGH", "Opus 160 kbps", "Оптимально", Icons.Rounded.CloudDownload),
                ExpressiveChoiceOption("NORMAL", "Opus 96 kbps", "Компактно", Icons.Rounded.CloudDownload),
                ExpressiveChoiceOption("LOW", "Opus 64 kbps", "Минимум места", Icons.Rounded.CloudDownload),
                ExpressiveChoiceOption("ORIGINAL", "Оригинал", "FLAC / исходник", Icons.Rounded.CloudDownload),
            ),
            onSelect = { key ->
                showDownloadAllSheet = false
                queueingAll = true
                app.settings.downloadQuality = key
                scope.launch {
                    val result = org.dueattendant149.kwhale.util.suspendRunCatching {
                        val collected = mutableListOf<org.dueattendant149.kwhale.network.model.Track>()
                        var cursor: String? = null
                        do {
                            val page = app.api.libraryTracks(cursor = cursor, limit = 100)
                            collected.addAll(page.items)
                            cursor = page.nextCursor
                        } while (!cursor.isNullOrBlank())
                        collected
                    }
                    result.onSuccess { apiTracks ->
                        val uiTracks = apiTracks.map { t ->
                            with(app.api) {
                                Track(
                                    id = t.id.toLongOrNull() ?: t.id.hashCode().toLong(),
                                    title = t.title,
                                    artist = t.artists.joinToString(", ") { it.name }.ifBlank { "Неизвестный артист" },
                                    artists = t.artists.map { it.name },
                                    album = t.album?.title,
                                    durationSec = (t.durationMs / 1000L).toInt(),
                                    streamUrl = streamUrl(t.id, key.lowercase()),
                                    coverUrl = t.cover?.id?.takeIf { it.isNotBlank() && it != "placeholder" }?.let { imageUrl(it, "sm") },
                                    remoteId = t.id,
                                    isLiked = t.isLiked,
                                )
                            }
                        }
                        Downloads.enqueueAll(context, uiTracks)
                        snackbar?.showSnackbar("В очередь добавлено ${uiTracks.size} треков ($key)")
                    }.onFailure { err ->
                        snackbar?.showSnackbar("Не удалось получить список библиотеки: ${readableNetworkError(err)}")
                    }
                    queueingAll = false
                }
            },
            onDismiss = { showDownloadAllSheet = false },
        )
    }

    if (showClearDialog) {
        ExpressiveConfirmDialog(
            icon = Icons.Rounded.DeleteSweep,
            title = "Удалить все загрузки?",
            message = "Все скачанные треки будут удалены с устройства. Вы сможете скачать их снова позже.",
            confirmLabel = "Удалить",
            destructive = true,
            onConfirm = {
                items.forEach {
                    Downloads.cancel(context, it.remoteId)
                    app.downloads.remove(it.remoteId)
                }
                showClearDialog = false
                scope.launch { snackbar?.showSnackbar("Все загрузки удалены") }
            },
            onDismiss = { showClearDialog = false },
        )
    }
}
