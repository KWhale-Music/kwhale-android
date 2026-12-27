package org.dueattendant149.kwhale.ui.sheets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlaylistRemove
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.download.Downloads
import org.dueattendant149.kwhale.download.TrackDownloadStatus
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.ui.components.ArtistPickerSheet
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.ExpressiveModalBottomSheet
import org.dueattendant149.kwhale.ui.components.ExpressiveSettingsRow
import org.dueattendant149.kwhale.ui.components.artistLine
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.imageUrl

private data class SheetActionItem(
    val icon: ImageVector,
    val title: String,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TrackMenuSheet(
    app: KwhaleApp,
    track: ApiTrack,
    onDismiss: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onShare: () -> Unit,
    onDownload: () -> Unit,
    onMessage: (String) -> Unit = {},
    onRemoveFromPlaylist: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val likedOverrides by app.reactions.likedOverrides.collectAsStateWithLifecycle()
    val dislikedOverrides by app.reactions.dislikedOverrides.collectAsStateWithLifecycle()
    val censorshipOverrides by app.reactions.censorshipOverrides.collectAsStateWithLifecycle()
    val censorshipInFlight by app.reactions.censorshipInFlight.collectAsStateWithLifecycle()
    val downloadStatuses by app.downloadObserver.statusesByRemoteId.collectAsStateWithLifecycle()

    val liked = app.reactions.isLiked(track.id, track.isLiked, likedOverrides)
    val disliked = app.reactions.isDisliked(track.id, track.isDisliked, dislikedOverrides)
    val censorshipReported = app.reactions.isCensorshipReported(
        trackId = track.id,
        serverReported = track.isCensorshipReported,
        overrides = censorshipOverrides,
    )
    val censorshipBusy = track.id in censorshipInFlight
    val downloadStatus = app.downloadObserver.statusOf(track.id, downloadStatuses)

    val validArtists = remember(track.artists) {
        track.artists.filter { !it.id.startsWith("unknown-") && it.name.isNotBlank() }
    }
    var showArtistPicker by remember { mutableStateOf(false) }
    var showCensorshipSheet by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }

    val queueGroup = buildList {
        add(
            SheetActionItem(
                icon = if (liked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                title = if (liked) "Убрать из моей музыки" else "В мою музыку",
                onClick = { app.reactions.toggleLike(track, app.api, "track_menu", onError = onMessage) },
            ),
        )
        add(
            SheetActionItem(
                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                title = "Включить следующим",
                onClick = {
                    app.player.playNext(track.toUi(app.api), surface = "track_menu")
                    onMessage("Включим следующим")
                    onDismiss()
                },
            ),
        )
        add(
            SheetActionItem(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                title = "Добавить в очередь",
                onClick = {
                    app.player.addQueue(listOf(track.toUi(app.api)), surface = "track_menu")
                    onMessage("Добавлено в очередь")
                    onDismiss()
                },
            ),
        )
        add(
            SheetActionItem(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                title = "В плейлист",
                onClick = onAddToPlaylist,
            ),
        )
        onRemoveFromPlaylist?.let { removeAction ->
            add(
                SheetActionItem(
                    icon = Icons.Outlined.PlaylistRemove,
                    title = "Убрать из плейлиста",
                    onClick = {
                        removeAction()
                        onDismiss()
                    },
                ),
            )
        }
    }

    val mediaGroup = buildList {
        when (downloadStatus) {
            TrackDownloadStatus.NotDownloaded -> add(
                SheetActionItem(Icons.Outlined.Download, "Скачать на устройство", onClick = onDownload),
            )
            TrackDownloadStatus.Queued,
            is TrackDownloadStatus.Downloading, -> {
                val label = if (downloadStatus is TrackDownloadStatus.Downloading) {
                    "Отменить скачивание (${downloadStatus.progressPercent}%)"
                } else {
                    "Отменить скачивание"
                }
                add(
                    SheetActionItem(Icons.Outlined.Close, label) {
                        Downloads.cancel(context, track.id)
                        onMessage("Скачивание отменено")
                        onDismiss()
                    },
                )
            }
            is TrackDownloadStatus.Downloaded -> add(
                SheetActionItem(Icons.Outlined.Delete, "Удалить с устройства") {
                    Downloads.cancel(context, track.id)
                    app.downloads.remove(track.id)
                    onMessage("Удалено из загрузок")
                    onDismiss()
                },
            )
            TrackDownloadStatus.Failed -> add(
                SheetActionItem(Icons.Outlined.Refresh, "Повторить скачивание") {
                    Downloads.enqueue(context, track.toUi(app.api), replaceExisting = true)
                    onMessage("Повторное скачивание")
                    onDismiss()
                },
            )
        }
        if (validArtists.isNotEmpty()) {
            add(
                SheetActionItem(
                    icon = Icons.Rounded.Person,
                    title = if (validArtists.size == 1) {
                        "К артисту: ${validArtists.first().name}"
                    } else {
                        "Перейти к артисту"
                    },
                    onClick = {
                        if (validArtists.size == 1) {
                            onOpenArtist(validArtists.first().id)
                        } else {
                            showArtistPicker = true
                        }
                    },
                ),
            )
        }
        track.album?.id?.let { albumId ->
            add(
                SheetActionItem(Icons.Rounded.Album, "Перейти к альбому") { onOpenAlbum(albumId) },
            )
        }
        add(
            SheetActionItem(Icons.Rounded.Share, "Поделиться") {
                onShare()
                onDismiss()
            },
        )
        add(
            SheetActionItem(Icons.Outlined.Info, "О треке") { showInfo = true },
        )
    }

    val moderationGroup = listOf(
        SheetActionItem(
            icon = if (censorshipReported) Icons.Rounded.Flag else Icons.Outlined.Flag,
            title = if (censorshipReported) "Заявка на цензуру" else "Отправить на цензуру",
            onClick = { showCensorshipSheet = true },
        ),
        SheetActionItem(
            icon = Icons.Outlined.ThumbDown,
            title = if (disliked) "Убрать дизлайк" else "Скрыть из рекомендаций",
            destructive = true,
            onClick = {
                app.reactions.toggleDislike(
                    track = track.toUi(app.api),
                    surface = "track_menu",
                    onChanged = { nowDisliked ->
                        if (nowDisliked && app.settings.skipOnDislike && app.player.state.value.current?.remoteId == track.id) {
                            app.player.next()
                        }
                        onMessage(if (nowDisliked) "Трек скрыт из рекомендаций" else "Дизлайк убран")
                    },
                    onError = onMessage,
                )
                onDismiss()
            },
        ),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = KwhaleSpacing.gutter)
            .padding(bottom = 28.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(
                imageUrl = track.imageUrl(app.api),
                modifier = Modifier.size(56.dp),
                shape = RoundedCornerShape(14.dp),
                iconSize = 22,
                decodeSizeDp = 72.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artistLine(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        ActionGroupCard(queueGroup)
        Spacer(Modifier.height(12.dp))
        ActionGroupCard(mediaGroup)
        Spacer(Modifier.height(12.dp))
        ActionGroupCard(moderationGroup)
    }

    if (showArtistPicker) {
        ArtistPickerSheet(
            artists = validArtists.map { it.id to it.name },
            onSelect = onOpenArtist,
            onDismiss = { showArtistPicker = false },
        )
    }

    if (showCensorshipSheet) {
        val ui = track.toUi(app.api)
        val draft = app.reactions.censorshipDraft(track.id)
        CensorshipReportSheet(
            title = track.title,
            artist = track.artistLine(),
            coverUrl = track.imageUrl(app.api),
            seed = track.title,
            alreadyReported = censorshipReported,
            busy = censorshipBusy,
            initialReason = draft?.reason ?: "censored",
            initialComment = draft?.comment ?: "",
            onSubmit = { reason, comment ->
                showCensorshipSheet = false
                app.reactions.updateCensorshipReport(
                    track = ui,
                    reason = reason,
                    comment = comment,
                    positionMs = app.player.position.value.positionMs.takeIf {
                        app.player.state.value.current?.remoteId == track.id
                    },
                    onSaved = {
                        onMessage(
                            if (censorshipReported) "Комментарий сохранён"
                            else "Отправлено на пересмотр",
                        )
                    },
                    onError = onMessage,
                )
                onDismiss()
            },
            onCancelReport = if (censorshipReported) {
                {
                    showCensorshipSheet = false
                    app.reactions.cancelCensorshipReport(
                        track = ui,
                        onCancelled = { onMessage("Заявка отменена") },
                        onError = onMessage,
                    )
                    onDismiss()
                }
            } else {
                null
            },
            onDismiss = { showCensorshipSheet = false },
        )
    }

    if (showInfo) {
        ExpressiveModalBottomSheet(onDismissRequest = { showInfo = false }) {
            TrackInfoSheet(app = app, track = track, onDismiss = { showInfo = false })
        }
    }
}

@Composable
private fun ActionGroupCard(items: List<SheetActionItem>) {
    items.forEachIndexed { index, item ->
        ExpressiveSettingsRow(
            title = item.title,
            icon = item.icon,
            destructive = item.destructive,
            shape = groupedItemShape(index, items.size),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            showChevron = false,
            onClick = item.onClick,
        )
    }
}
