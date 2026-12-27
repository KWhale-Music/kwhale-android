package org.dueattendant149.kwhale.ui.sheets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import org.dueattendant149.kwhale.ui.components.ExpressiveInputDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.design.KwhaleLoadingIndicator
import org.dueattendant149.kwhale.design.KwhalePlural
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.network.model.Playlist
import org.dueattendant149.kwhale.network.model.PlaylistCreate
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.ErrorState
import org.dueattendant149.kwhale.ui.components.ExpressiveDialogShape
import org.dueattendant149.kwhale.ui.components.ExpressiveSettingsRow
import org.dueattendant149.kwhale.ui.components.ExpressiveTonalTextField
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.imageUrl
import org.dueattendant149.kwhale.ui.components.itemsIndexedUnique
import org.dueattendant149.kwhale.util.suspendRunCatching

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AddToPlaylistSheet(
    app: KwhaleApp,
    track: ApiTrack,
    onDismiss: () -> Unit,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var createdPlaylist by remember { mutableStateOf<Playlist?>(null) }

    fun loadPlaylists() {
        loading = true
        loadError = null
        scope.launch {
            suspendRunCatching {
                val out = mutableListOf<Playlist>()
                var cursor: String? = null
                for (i in 0 until 50) {
                    val page = app.api.playlists(cursor = cursor, limit = 100)
                    out.addAll(page.items)
                    val next = page.nextCursor
                    if (next == null || next == cursor || page.items.isEmpty()) break
                    cursor = next
                }
                out.distinctBy { it.id }
            }
                .onSuccess {
                    playlists = it
                    loading = false
                }
                .onFailure {
                    loadError = "Не удалось загрузить плейлисты"
                    loading = false
                }
        }
    }

    LaunchedEffect(Unit) {
        loadPlaylists()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KwhaleSpacing.gutter)
            .padding(bottom = 28.dp),
    ) {
        Text(
            text = "В плейлист",
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        actionError?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        when {
            loading -> {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    KwhaleLoadingIndicator(size = 36.dp)
                }
            }
            loadError != null -> {
                ErrorState(
                    message = loadError ?: "Ошибка загрузки",
                    onRetry = { loadPlaylists() },
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
            else -> {
                ExpressiveSettingsRow(
                    title = "Новый плейлист",
                    icon = Icons.Rounded.Add,
                    shape = groupedItemShape(0, 1),
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    enabled = !saving,
                    onClick = { showCreate = true },
                )
                if (playlists.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 400.dp),
                    ) {
                        itemsIndexedUnique(playlists, key = { _, p -> p.id }, contentType = { _, _ -> "playlist" }) { index, playlist ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 1.dp),
                                shape = groupedItemShape(index, playlists.size),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                enabled = !saving,
                                onClick = {
                                    saving = true
                                    actionError = null
                                    scope.launch {
                                        suspendRunCatching { app.api.addPlaylistTracks(playlist.id, listOf(track.id)) }
                                            .onSuccess {
                                                app.events.playlistAdd(track.toUi(app.api), playlist.id, "track_menu")
                                                app.notifyPlaylistMutated(playlist.id)
                                                saving = false
                                                onDone()
                                            }
                                            .onFailure {
                                                saving = false
                                                actionError = "Не удалось добавить в плейлист"
                                            }
                                    }
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CoverArt(
                                        imageUrl = playlist.imageUrl(app.api),
                                        modifier = Modifier.size(44.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        decodeSizeDp = 72.dp,
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = playlist.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = KwhalePlural.tracks(playlist.trackCount),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        ExpressiveInputDialog(
            title = "Новый плейлист",
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            value = newName,
            onValueChange = {
                if (it != newName) {
                    createdPlaylist = null
                }
                newName = it
                if (actionError != null) actionError = null
            },
            label = "Название",
            confirmLabel = if (createdPlaylist != null) "Повторить" else "Создать",
            error = actionError,
            busy = saving,
            confirmEnabled = !saving && newName.trim().isNotEmpty(),
            onConfirm = {
                val name = newName.trim()
                if (name.isNotEmpty()) {
                    saving = true
                    actionError = null
                    scope.launch {
                        val existingCreated = createdPlaylist
                        val targetPlaylist = if (existingCreated != null) {
                            existingCreated
                        } else {
                            val createRes = suspendRunCatching { app.api.createPlaylist(PlaylistCreate(name)) }
                            val created = createRes.getOrNull()
                            if (created == null) {
                                saving = false
                                actionError = "Не удалось создать плейлист"
                                return@launch
                            }
                            createdPlaylist = created
                            if (playlists.none { it.id == created.id }) {
                                playlists = listOf(created) + playlists
                            }
                            created
                        }
                        suspendRunCatching {
                            app.api.addPlaylistTracks(targetPlaylist.id, listOf(track.id))
                        }.onSuccess {
                            app.events.playlistAdd(track.toUi(app.api), targetPlaylist.id, "track_menu")
                            app.notifyPlaylistMutated(targetPlaylist.id)
                            saving = false
                            createdPlaylist = null
                            showCreate = false
                            onDone()
                        }.onFailure {
                            saving = false
                            actionError = "Плейлист создан, но трек не добавился — нажмите «Повторить»"
                        }
                    }
                }
            },
            onDismiss = {
                createdPlaylist = null
                showCreate = false
            },
        )
    }
}
