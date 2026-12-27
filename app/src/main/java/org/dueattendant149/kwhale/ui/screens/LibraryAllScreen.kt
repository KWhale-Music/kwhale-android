package org.dueattendant149.kwhale.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.dueattendant149.kwhale.design.KwhaleLoadingIndicator
import org.dueattendant149.kwhale.ui.components.KwhaleMediumTopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.network.model.Album
import org.dueattendant149.kwhale.network.model.Playlist
import org.dueattendant149.kwhale.network.model.PlaylistCreate
import org.dueattendant149.kwhale.util.suspendRunCatching
import org.dueattendant149.kwhale.ui.components.rememberWindowWidthDp
import org.dueattendant149.kwhale.ui.components.AlbumCard
import org.dueattendant149.kwhale.ui.components.EmptyState
import org.dueattendant149.kwhale.ui.components.ErrorState
import org.dueattendant149.kwhale.ui.components.ExpressiveConnectedGroup
import org.dueattendant149.kwhale.ui.components.ExpressiveModalBottomSheet
import org.dueattendant149.kwhale.ui.components.ExpressiveSegment
import org.dueattendant149.kwhale.ui.components.ExpressiveTonalTextField
import org.dueattendant149.kwhale.ui.components.PlaylistCard
import org.dueattendant149.kwhale.ui.components.readableNetworkError
import org.dueattendant149.kwhale.ui.components.stableUniqueKeys
import org.dueattendant149.kwhale.ui.components.ShimmerBox

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibraryAllScreen(
    app: KwhaleApp,
    kind: String,
    onBack: () -> Unit,
    onOpenCollection: (String, String) -> Unit,
) {
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = albums, 1 = playlists

    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newDescription by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current

    val title = when (kind) {
        "collections" -> "Коллекции"
        "playlists" -> "Плейлисты"
        else -> "Альбомы"
    }
    val canCreatePlaylist = kind == "albums" || kind == "collections" || kind == "playlists"

    LaunchedEffect(kind, reload) {
        loading = true
        error = null
        suspendRunCatching {
            suspend fun fetchAllPlaylists(): List<Playlist> {
                val out = mutableListOf<Playlist>()
                var cursor: String? = null
                repeat(50) {
                    val page = app.api.libraryPlaylists(cursor = cursor, limit = 100)
                    out.addAll(page.items)
                    val next = page.nextCursor
                    if (next == null || next == cursor || page.items.isEmpty()) return out.distinctBy { it.id }
                    cursor = next
                }
                return out.distinctBy { it.id }
            }
            suspend fun fetchAllAlbums(): List<Album> {
                val out = mutableListOf<Album>()
                var cursor: String? = null
                repeat(50) {
                    val page = app.api.libraryAlbums(cursor = cursor, limit = 100)
                    out.addAll(page.items)
                    val next = page.nextCursor
                    if (next == null || next == cursor || page.items.isEmpty()) return out.distinctBy { it.id }
                    cursor = next
                }
                return out.distinctBy { it.id }
            }
            when (kind) {
                "playlists" -> playlists = fetchAllPlaylists()
                "albums" -> albums = fetchAllAlbums()
                else -> {
                    playlists = fetchAllPlaylists()
                    albums = fetchAllAlbums()
                }
            }
        }.onFailure { err ->
            error = readableNetworkError(err, "Ошибка загрузки")
        }
        loading = false
    }

    fun createPlaylist() {
        val name = newName.trim()
        if (name.isEmpty() || creating) return
        creating = true
        createError = null
        scope.launch {
            suspendRunCatching {
                app.api.createPlaylist(
                    PlaylistCreate(
                        title = name,
                        description = newDescription.trim().ifBlank { null },
                    ),
                )
            }.onSuccess { playlist ->
                app.cache.invalidateCollections()
                showCreate = false
                newName = ""
                newDescription = ""
                onOpenCollection("playlist", playlist.id)
            }.onFailure {
                createError = readableNetworkError(it, "Не удалось создать плейлист")
            }
            creating = false
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        ) {
        KwhaleMediumTopAppBar(
            title = title,
            onBack = onBack,
            scrollBehavior = scrollBehavior,
            actions = {
                if (canCreatePlaylist) {
                    IconButton(onClick = { showCreate = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "Создать плейлист")
                    }
                }
            },
        )

        if (kind == "collections") {
            ExpressiveConnectedGroup(
                options = remember {
                    listOf(
                        ExpressiveSegment(0, "Альбомы", Icons.Rounded.Album),
                        ExpressiveSegment(1, "Плейлисты", Icons.AutoMirrored.Rounded.QueueMusic),
                    )
                },
                selected = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.padding(horizontal = KwhaleSpacing.gutter, vertical = 8.dp),
            )
        }

        if (error != null) {
            ErrorState(
                message = error ?: "Ошибка загрузки",
                onRetry = { reload++ },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            return@Column
        }

        when (kind) {
            "collections" -> {
                if (selectedTab == 0) {
                    AlbumGrid(
                        albums = albums,
                        app = app,
                        miniPlayerBottom = miniPlayerBottom,
                        onOpenCollection = onOpenCollection,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    PlaylistGrid(
                        playlists = playlists,
                        app = app,
                        miniPlayerBottom = miniPlayerBottom,
                        onOpenCollection = onOpenCollection,
                        onCreate = { showCreate = true },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            "playlists" -> PlaylistGrid(
                playlists = playlists,
                app = app,
                miniPlayerBottom = miniPlayerBottom,
                onOpenCollection = onOpenCollection,
                onCreate = { showCreate = true },
                modifier = Modifier.weight(1f),
            )
            "albums" -> AlbumGrid(
                albums = albums,
                app = app,
                miniPlayerBottom = miniPlayerBottom,
                onOpenCollection = onOpenCollection,
                modifier = Modifier.weight(1f),
            )
            else -> EmptyState(
                title = "Пока пусто",
                message = "Здесь пока ничего нет",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
        }
        if (loading) {
            org.dueattendant149.kwhale.design.KwhaleCenteredLoading()
        }
    }

    if (showCreate) {
        ExpressiveModalBottomSheet(onDismissRequest = { if (!creating) showCreate = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KwhaleSpacing.gutter)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Новый плейлист", style = MaterialTheme.typography.headlineSmallEmphasized)
                ExpressiveTonalTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = "Название",
                    singleLine = true,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                )
                ExpressiveTonalTextField(
                    value = newDescription,
                    onValueChange = { newDescription = it },
                    label = "Описание (необязательно)",
                    singleLine = false,
                    minLines = 2,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                )
                createError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Button(
                    onClick = { createPlaylist() },
                    enabled = newName.isNotBlank() && !creating,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    if (creating) {
                        KwhaleLoadingIndicator(
                            size = 20.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text("Создать")
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumGrid(
    albums: List<Album>,
    app: KwhaleApp,
    miniPlayerBottom: androidx.compose.ui.unit.Dp,
    onOpenCollection: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (albums.isEmpty()) {
        EmptyState(
            "Пока нет альбомов",
            "Сохраните альбом кнопкой «Добавить» на его экране",
            modifier = modifier.fillMaxWidth(),
        )
        return
    }
    val screenWidthDp = rememberWindowWidthDp()
    val gridColumns = if (screenWidthDp >= 600) {
        GridCells.Adaptive(minSize = 160.dp)
    } else {
        GridCells.Fixed(2)
    }
    val albumKeys = remember(albums) { stableUniqueKeys(albums) { it.id } }
    LazyVerticalGrid(
        columns = gridColumns,
        modifier = modifier,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = 24.dp + miniPlayerBottom,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(albums, key = { idx, _ -> albumKeys[idx] }) { _, album ->
            AlbumCard(
                album = album,
                api = app.api,
                onClick = { onOpenCollection("album", album.id) },
                fillWidth = true,
            )
        }
    }
}

@Composable
private fun PlaylistGrid(
    playlists: List<Playlist>,
    app: KwhaleApp,
    miniPlayerBottom: androidx.compose.ui.unit.Dp,
    onOpenCollection: (String, String) -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (playlists.isEmpty()) {
        EmptyState(
            "Пока нет плейлистов",
            "Создайте первый плейлист и добавьте в него треки",
            action = "Создать плейлист",
            onAction = onCreate,
            modifier = modifier.fillMaxWidth(),
        )
        return
    }
    val screenWidthDp = rememberWindowWidthDp()
    val gridColumns = if (screenWidthDp >= 600) {
        GridCells.Adaptive(minSize = 160.dp)
    } else {
        GridCells.Fixed(2)
    }
    val playlistKeys = remember(playlists) { stableUniqueKeys(playlists) { it.id } }
    LazyVerticalGrid(
        columns = gridColumns,
        modifier = modifier,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = 24.dp + miniPlayerBottom,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(playlists, key = { idx, _ -> playlistKeys[idx] }) { _, playlist ->
            PlaylistCard(
                playlist = playlist,
                api = app.api,
                onClick = { onOpenCollection("playlist", playlist.id) },
                fillWidth = true,
            )
        }
    }
}

@Composable
private fun LibraryAllSkeleton() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        org.dueattendant149.kwhale.design.KwhaleLoadingIndicator()
    }
}
