package org.dueattendant149.kwhale.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.download.Downloads
import org.dueattendant149.kwhale.download.TrackDownloadStatus
import org.dueattendant149.kwhale.model.Track
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.EmptyState
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.SectionHeader

@OptIn(ExperimentalMaterial3Api::class)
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
    var showDownloadAllDialog by remember { mutableStateOf(false) }
    var queueingAll by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Скачано") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                }
            },
            actions = {
                IconButton(
                    enabled = !queueingAll,
                    onClick = { showDownloadAllDialog = true },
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
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp + miniPlayerBottom),
        ) {
            if (activeDownloads.isNotEmpty()) {
                item {
                    SectionHeader("Загружаются (${activeDownloads.size})")
                }
                items(activeDownloads, key = { "active-${it.remoteId}" }) { active ->
                    val meta = active.track
                    ListItem(
                        headlineContent = {
                            Text(
                                text = meta?.title ?: "Трек ${active.remoteId}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = {
                            Column {
                                Text(
                                    text = when (val st = active.status) {
                                        TrackDownloadStatus.Queued -> "В очереди..."
                                        is TrackDownloadStatus.Downloading -> "Загрузка ${st.progressPercent}%"
                                        TrackDownloadStatus.Failed -> "Ошибка загрузки"
                                        else -> meta?.artist.orEmpty()
                                    },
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
                                        LinearProgressIndicator(Modifier.fillMaxWidth())
                                    }
                                    is TrackDownloadStatus.Downloading -> {
                                        Spacer(Modifier.height(6.dp))
                                        LinearProgressIndicator(
                                            progress = { st.progressPercent / 100f },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    else -> Unit
                                }
                            }
                        },
                        leadingContent = {
                            CoverArt(
                                imageUrl = meta?.coverUrl,
                                modifier = Modifier.size(48.dp),
                                shape = MaterialTheme.shapes.small,
                                seed = meta?.title ?: active.remoteId,
                            )
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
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
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }

            if (items.isNotEmpty()) {
                item {
                    SectionHeader("Сохранено (${items.size})")
                }
                items(items, key = { it.remoteId }) { item ->
                    val isCurrent = item.remoteId == playerState.current?.remoteId
                    ListItem(
                        headlineContent = {
                            Text(
                                text = item.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        supportingContent = {
                            Text(
                                text = item.artist,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingContent = {
                            CoverArt(
                                imageUrl = item.coverUrl,
                                modifier = Modifier.size(48.dp),
                                shape = MaterialTheme.shapes.small,
                                seed = item.title,
                            )
                        },
                        trailingContent = {
                            IconButton(onClick = {
                                Downloads.cancel(context, item.remoteId)
                                app.downloads.remove(item.remoteId)
                                scope.launch { snackbar?.showSnackbar("Удалено: ${item.title}") }
                            }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Удалить")
                            }
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            } else {
                                Color.Transparent
                            },
                        ),
                        modifier = Modifier.clickable {
                            val index = items.indexOf(item).coerceAtLeast(0)
                            onPlay(tracks, index)
                        },
                    )
                }
            }
        }
    }

    if (showDownloadAllDialog) {
        val options = listOf(
            "HIGH" to "Opus 160 kbps (оптимально)",
            "NORMAL" to "Opus 96 kbps (компактно)",
            "LOW" to "Opus 64 kbps (минимум места)",
            "ORIGINAL" to "Оригинал (FLAC / исходник)",
        )
        AlertDialog(
            onDismissRequest = { showDownloadAllDialog = false },
            title = { Text("Скачать всю библиотеку") },
            text = {
                Column {
                    Text(
                        "Выберите формат для скачивания всех треков библиотеки:",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    options.forEach { (key, label) ->
                        ListItem(
                            headlineContent = { Text(label) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                showDownloadAllDialog = false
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
                                        snackbar?.showSnackbar("Не удалось получить список библиотеки: ${err.message}")
                                    }
                                    queueingAll = false
                                }
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloadAllDialog = false }) { Text("Отмена") }
            },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Удалить все загрузки?") },
            text = { Text("Все скачанные треки будут удалены с устройства. Вы сможете скачать их снова позже.") },
            confirmButton = {
                TextButton(onClick = {
                    items.forEach {
                        Downloads.cancel(context, it.remoteId)
                        app.downloads.remove(it.remoteId)
                    }
                    showClearDialog = false
                    scope.launch { snackbar?.showSnackbar("Все загрузки удалены") }
                }) {
                    Text("Удалить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Отмена") }
            },
        )
    }
}
