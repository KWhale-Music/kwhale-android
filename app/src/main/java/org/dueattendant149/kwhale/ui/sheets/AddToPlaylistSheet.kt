package org.dueattendant149.kwhale.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.design.KwhaleLoadingIndicator
import org.dueattendant149.kwhale.design.KwhalePlural
import org.dueattendant149.kwhale.network.model.Playlist
import org.dueattendant149.kwhale.network.model.PlaylistCreate
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.ErrorState
import org.dueattendant149.kwhale.ui.components.imageUrl
import org.dueattendant149.kwhale.util.suspendRunCatching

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

    fun loadPlaylists() {
        loading = true
        loadError = null
        scope.launch {
            suspendRunCatching { app.api.playlists(limit = 100).items }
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
            .padding(bottom = 24.dp),
    ) {
        Text(
            text = "В плейлист",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        actionError?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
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
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                ) {
                    itemsIndexed(playlists, key = { _, p -> p.id }, contentType = { _, _ -> "playlist" }) { _, playlist ->
                        ListItem(
                            headlineContent = { Text(playlist.title) },
                            supportingContent = { Text(KwhalePlural.tracks(playlist.trackCount)) },
                            leadingContent = {
                                CoverArt(
                                    imageUrl = playlist.imageUrl(app.api),
                                    modifier = Modifier.size(44.dp),
                                    shape = MaterialTheme.shapes.small,
                                )
                            },
                            trailingContent = {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable(enabled = !saving) {
                                saving = true
                                actionError = null
                                scope.launch {
                                    suspendRunCatching { app.api.addPlaylistTracks(playlist.id, listOf(track.id)) }
                                        .onSuccess {
                                            app.events.playlistAdd(track.toUi(app.api), playlist.id, "track_menu")
                                            saving = false
                                            onDone()
                                        }
                                        .onFailure {
                                            saving = false
                                            actionError = "Не удалось добавить в плейлист"
                                        }
                                }
                            },
                        )
                    }
                    item(contentType = "create") {
                        ListItem(
                            headlineContent = { Text("Новый плейлист") },
                            leadingContent = { Icon(Icons.Rounded.Add, null) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable(enabled = !saving) { showCreate = true },
                        )
                    }
                }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { if (!saving) showCreate = false },
            title = { Text("Новый плейлист") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        enabled = !saving,
                        label = { Text("Название") },
                    )
                    actionError?.let { msg ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !saving && newName.trim().isNotEmpty(),
                    onClick = {
                        val name = newName.trim()
                        if (name.isNotEmpty()) {
                            saving = true
                            actionError = null
                            scope.launch {
                                suspendRunCatching {
                                    val created = app.api.createPlaylist(PlaylistCreate(name))
                                    app.api.addPlaylistTracks(created.id, listOf(track.id))
                                    created.id
                                }.onSuccess { createdId ->
                                    app.events.playlistAdd(track.toUi(app.api), createdId, "track_menu")
                                    saving = false
                                    showCreate = false
                                    onDone()
                                }.onFailure {
                                    saving = false
                                    actionError = "Не удалось создать плейлист"
                                }
                            }
                        }
                    },
                ) {
                    if (saving) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Создать")
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = !saving, onClick = { showCreate = false }) { Text("Отмена") }
            },
        )
    }
}
