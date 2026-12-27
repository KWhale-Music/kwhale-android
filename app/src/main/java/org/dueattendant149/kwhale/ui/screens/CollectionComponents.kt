package org.dueattendant149.kwhale.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import org.dueattendant149.kwhale.ui.components.KwhaleSnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.filterAndSortLibraryTracks
import org.dueattendant149.kwhale.design.KwhaleCenteredLoading
import org.dueattendant149.kwhale.design.KwhaleLoadingIndicator
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.network.KwhaleApi
import org.dueattendant149.kwhale.network.model.Album
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.network.model.TracksPage
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.ExpressiveModalBottomSheet
import org.dueattendant149.kwhale.ui.components.ExpressiveTonalTextField
import org.dueattendant149.kwhale.ui.components.artistLine
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.imageUrl
import org.dueattendant149.kwhale.ui.components.itemsIndexedUnique
import org.dueattendant149.kwhale.ui.components.readableNetworkError
import org.dueattendant149.kwhale.util.suspendRunCatching

@Composable
internal fun PlaylistEditTrackRow(
    track: ApiTrack,
    api: KwhaleApi,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    removing: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    shape: Shape = RoundedCornerShape(18.dp),
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(
                imageUrl = track.imageUrl(api, size = "sm"),
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(12.dp),
                seed = track.title,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artistLine(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onMoveUp, enabled = canMoveUp && !removing) {
                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Переместить выше")
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown && !removing) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Переместить ниже")
            }
            if (removing) {
                org.dueattendant149.kwhale.design.KwhaleLoadingIndicator(
                    size = 20.dp,
                    modifier = Modifier.padding(12.dp),
                )
            } else {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Rounded.Close, contentDescription = "Убрать из плейлиста")
                }
            }
        }
    }
}

@Composable
internal fun ActionItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
    Column(
        modifier = Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                alpha = if (enabled) 1f else 0.38f,
            ),
            maxLines = 1,
        )
    }
}

@Composable
internal fun CollectionSkeleton() {
    KwhaleCenteredLoading()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AddTracksSheet(
    app: KwhaleApp,
    playlistId: String,
    existingIds: Set<String>,
    onDismiss: () -> Unit,
    onAdded: (List<ApiTrack>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetSnackbar = remember { SnackbarHostState() }
    val libState by app.library.state.collectAsStateWithLifecycle()
    val all = libState.tracks
    val ready = !libState.isInitialLoading || all.isNotEmpty()
    val loading = libState.isInitialLoading && all.isEmpty()
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(reloadKey) {
        val res = app.library.ensureSynced(force = reloadKey > 0)
        loadError = res.exceptionOrNull()?.let { readableNetworkError(it) }
    }

    val filtered = remember(all, query, existingIds) {
        filterAndSortLibraryTracks(all, query = query, sort = "default")
            .filter { track -> track.id !in existingIds }
    }
    val searching = false

    ExpressiveModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Box(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KwhaleSpacing.gutter)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Добавить треки", style = MaterialTheme.typography.headlineSmallEmphasized)
                ExpressiveTonalTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = "Поиск в библиотеке",
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                )
                when {
                    !ready || loading || searching -> Box(
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) { KwhaleLoadingIndicator(size = 36.dp) }
                    loadError != null && all.isEmpty() -> Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "Не удалось загрузить библиотеку",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(shape = CircleShape, onClick = { reloadKey++ }) { Text("Повторить") }
                    }
                    filtered.isEmpty() -> Text(
                        if (all.isEmpty()) "В библиотеке пока нет треков" else "Ничего не найдено",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                    else -> LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                        itemsIndexedUnique(filtered, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { index, track ->
                            val checked = track.id in selected
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 1.dp),
                                shape = groupedItemShape(index, filtered.size),
                                color = if (checked) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                onClick = {
                                    selected = if (checked) selected - track.id else selected + track.id
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CoverArt(
                                        imageUrl = track.imageUrl(app.api, size = "sm"),
                                        modifier = Modifier.size(44.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        decodeSizeDp = 72.dp,
                                        seed = track.title,
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            track.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            track.artistLine(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = null,
                                    )
                                }
                            }
                        }
                    }
                }
                Button(
                    onClick = {
                        if (selected.isEmpty() || saving) return@Button
                        saving = true
                        scope.launch {
                            suspendRunCatching { app.api.addPlaylistTracks(playlistId, selected.toList()) }
                                .onSuccess { playlist ->
                                    val returnedById = playlist.tracks.associateBy { it.id }
                                    val allById = all.associateBy { it.id }
                                    val added = selected.mapNotNull { id -> returnedById[id] ?: allById[id] }
                                    onAdded(added)
                                }
                                .onFailure {
                                    sheetSnackbar.showSnackbar("Не удалось добавить треки")
                                }
                            saving = false
                        }
                    },
                    enabled = selected.isNotEmpty() && !saving,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(if (selected.isEmpty()) "Выберите треки" else "Добавить (${selected.size})")
                    }
                }
            }
            KwhaleSnackbarHost(
                hostState = sheetSnackbar,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
internal fun LatestReleaseCard(
    album: Album,
    app: KwhaleApp,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = RoundedCornerShape(22.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(
                imageUrl = album.imageUrl(app.api),
                modifier = Modifier.size(72.dp),
                shape = RoundedCornerShape(16.dp),
                iconSize = 24,
                seed = album.title,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = album.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = album.releaseDate?.take(10) ?: album.year?.toString().orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal suspend fun collectPagedTracks(
    fetch: suspend (cursor: String?) -> TracksPage,
): List<ApiTrack> {
    val result = mutableListOf<ApiTrack>()
    val seen = HashSet<String>(128)
    var cursor: String? = null
    var safety = 0
    do {
        val page = fetch(cursor)
        for (item in page.items) {
            if (seen.add(item.id)) result.add(item)
        }
        val next = page.nextCursor
        if (next == null || next == cursor || page.items.isEmpty() || ++safety > 100) break
        cursor = next
    } while (true)
    return result
}
