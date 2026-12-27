package org.dueattendant149.kwhale.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.ui.components.ArtistPickerSheet
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.ExpressiveSettingsRow
import org.dueattendant149.kwhale.ui.components.artistLine
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.imageUrl

/**
 * Preview sheet shown when opening a shared track deep link (`kwhale://share/...` or
 * `kwhale://track/...`).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SharedTrackSheet(
    app: KwhaleApp,
    track: ApiTrack,
    hasActiveQueue: Boolean,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onMoreActions: () -> Unit,
) {
    val validArtists = remember(track.artists) {
        track.artists.filter { !it.id.startsWith("unknown-") && it.name.isNotBlank() }
    }
    var showArtistPicker by remember { mutableStateOf(false) }

    val metaLine = remember(track.album, track.durationMs) {
        buildList {
            track.album?.title?.takeIf { it.isNotBlank() }?.let(::add)
            if (track.durationMs > 0L) add(formatSharedDuration(track.durationMs))
        }.joinToString(" · ")
    }

    if (showArtistPicker) {
        ArtistPickerSheet(
            artists = validArtists.map { it.id to it.name },
            onSelect = onOpenArtist,
            onDismiss = { showArtistPicker = false },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KwhaleSpacing.gutter)
            .padding(bottom = 28.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(
                imageUrl = track.imageUrl(app.api),
                modifier = Modifier.size(72.dp),
                shape = RoundedCornerShape(16.dp),
                iconSize = 28,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.artistLine(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (metaLine.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onPlayNow,
                shape = CircleShape,
                modifier = Modifier.weight(1f).height(48.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text("Слушать", maxLines = 1)
            }
            if (hasActiveQueue) {
                FilledTonalButton(
                    onClick = onPlayNext,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.PlaylistPlay,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Следующим", maxLines = 1)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        val rows = buildList {
            track.album?.let { album ->
                add(Triple(Icons.Rounded.Album, "Открыть альбом" to album.title) { onOpenAlbum(album.id) })
            }
            val primaryArtist = validArtists.firstOrNull()
            if (primaryArtist != null) {
                add(
                    Triple(
                        Icons.Rounded.Person,
                        "Открыть исполнителя" to validArtists.joinToString(", ") { it.name },
                    ) {
                        if (validArtists.size == 1) onOpenArtist(primaryArtist.id) else showArtistPicker = true
                    },
                )
            }
            add(
                Triple(
                    Icons.Rounded.MoreHoriz,
                    "Ещё действия" to "В избранное, в плейлист, скачать",
                    onMoreActions,
                ),
            )
        }
        rows.forEachIndexed { index, (icon, texts, action) ->
            ExpressiveSettingsRow(
                title = texts.first,
                subtitle = texts.second,
                icon = icon,
                shape = groupedItemShape(index, rows.size),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                onClick = action,
            )
        }
    }
}

private fun formatSharedDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}
