package org.dueattendant149.kwhale.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.dueattendant149.kwhale.ui.components.KwhaleMediumTopAppBar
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.network.model.Album
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.ui.components.rememberWindowWidthDp
import org.dueattendant149.kwhale.ui.components.AlbumCard
import org.dueattendant149.kwhale.ui.components.EmptyState
import org.dueattendant149.kwhale.ui.components.ErrorState
import org.dueattendant149.kwhale.ui.components.ExpressiveConnectedGroup
import org.dueattendant149.kwhale.ui.components.ExpressiveSegment
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.TrackRow
import org.dueattendant149.kwhale.ui.components.TrackRowSkeleton
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.isSingleLike
import org.dueattendant149.kwhale.ui.components.itemsIndexedUnique
import org.dueattendant149.kwhale.ui.components.primaryArtistId
import org.dueattendant149.kwhale.ui.components.readableNetworkError
import org.dueattendant149.kwhale.ui.components.stableUniqueKeys

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArtistAllScreen(
    app: KwhaleApp,
    artistId: String,
    initialTab: Int,
    onBack: () -> Unit,
    onOpenCollection: (String, String) -> Unit,
    onTrackMenu: (ApiTrack) -> Unit,
) {
    var tab by remember { mutableStateOf(initialTab) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Column(
        Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
    ) {
        KwhaleMediumTopAppBar(
            title = if (tab == 0) "Все треки" else "Все альбомы",
            onBack = onBack,
            scrollBehavior = scrollBehavior,
        )
        ExpressiveConnectedGroup(
            options = remember {
                listOf(
                    ExpressiveSegment(0, "Треки", Icons.Rounded.MusicNote),
                    ExpressiveSegment(1, "Альбомы", Icons.Rounded.Album),
                )
            },
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier.padding(horizontal = KwhaleSpacing.gutter, vertical = 8.dp),
        )
        if (tab == 0) {
            ArtistTracks(app, artistId, onTrackMenu, onOpenCollection)
        } else {
            ArtistAlbums(app, artistId, onOpenCollection)
        }
    }
}

@Composable
private fun ArtistTracks(
    app: KwhaleApp,
    artistId: String,
    onTrackMenu: (ApiTrack) -> Unit,
    onOpenCollection: (String, String) -> Unit,
) {
    var items by remember { mutableStateOf<List<ApiTrack>>(emptyList()) }
    var next by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableStateOf(0) }
    val likedOverrides by app.reactions.likedOverrides.collectAsStateWithLifecycle()
    val downloadStatuses by app.downloadObserver.statusesByRemoteId.collectAsStateWithLifecycle()
    val playerState by app.player.state.collectAsStateWithLifecycle()
    val snackbarHost = LocalSnackbarHost.current
    val scope = rememberCoroutineScope()
    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current

    LaunchedEffect(artistId, refreshKey) {
        loading = items.isEmpty()
        error = null
        org.dueattendant149.kwhale.util.suspendRunCatching { app.api.artistTracks(artistId, limit = 50) }
            .onSuccess {
                items = it.items
                next = it.nextCursor
                error = null
            }
            .onFailure {
                if (items.isEmpty()) {
                    error = readableNetworkError(it)
                } else {
                    snackbarHost?.showSnackbar("Не удалось обновить список")
                }
            }
        loading = false
    }

    fun loadMore() {
        val cursor = next ?: return
        if (loadingMore) return
        loadingMore = true
        loadMoreError = null
        scope.launch {
            org.dueattendant149.kwhale.util.suspendRunCatching { app.api.artistTracks(artistId, cursor, 50) }
                .onSuccess {
                    items = items + it.items
                    next = it.nextCursor
                    loadMoreError = null
                }
                .onFailure { err ->
                    loadMoreError = readableNetworkError(err, "Не удалось загрузить ещё")
                }
            loadingMore = false
        }
    }

    if (loading) {
        Column(Modifier.fillMaxSize().padding(horizontal = KwhaleSpacing.gutter)) {
            repeat(8) { TrackRowSkeleton() }
        }
        return
    }
    if (error != null && items.isEmpty()) {
        ErrorState(
            message = error ?: "Ошибка сети",
            onRetry = {
                loading = true
                error = null
                refreshKey++
            },
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    if (items.isEmpty()) {
        EmptyState(
            "Пока нет треков",
            "У этого артиста ещё нет известных серверу треков",
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KwhaleSpacing.gutter,
            end = KwhaleSpacing.gutter,
            bottom = 24.dp + miniPlayerBottom,
        ),
    ) {
        itemsIndexedUnique(items, key = { index, track -> "${track.id}:$index" }) { index, track ->
            val isLiked = app.reactions.isLiked(track.id, track.isLiked, likedOverrides)
            TrackRow(
                track = track,
                api = app.api,
                liked = isLiked,
                isCurrent = playerState.current?.remoteId == track.id,
                isPlaying = playerState.isPlaying,
                groupedShape = groupedItemShape(index, items.size),
                downloadStatus = downloadStatuses[track.id],
                onClick = { app.player.playQueue(items.map { it.toUi(app.api) }, index, surface = "artist") },
                onToggleLike = {
                    app.reactions.toggleLike(
                        track = track,
                        api = app.api,
                        surface = "artist",
                        onError = { msg -> scope.launch { snackbarHost?.showSnackbar(msg) } },
                    )
                },
                onOverflow = { onTrackMenu(track) },
                onArtistClick = {
                    track.primaryArtistId()
                        ?.takeIf { it != artistId }
                        ?.let { id -> onOpenCollection("artist", id) }
                },
                modifier = Modifier.animateItem(),
            )
        }
        if (next != null) {
            item {
                if (loadMoreError == null) {
                    LaunchedEffect(next, items.size) { loadMore() }
                }
                Box(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val pageErr = loadMoreError
                    if (pageErr != null) {
                        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            androidx.compose.material3.Text(
                                text = pageErr,
                                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                            )
                            androidx.compose.material3.TextButton(onClick = { loadMore() }) {
                                androidx.compose.material3.Text("Повторить")
                            }
                        }
                    } else {
                        org.dueattendant149.kwhale.design.KwhaleLoadingIndicator(size = 36.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistAlbums(
    app: KwhaleApp,
    artistId: String,
    onOpenCollection: (String, String) -> Unit,
) {
    var items by remember { mutableStateOf<List<Album>>(emptyList()) }
    var next by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableStateOf(0) }
    var typeFilter by remember { mutableStateOf("all") }
    val snackbarHost = LocalSnackbarHost.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current

    LaunchedEffect(artistId, refreshKey) {
        loading = items.isEmpty()
        error = null
        org.dueattendant149.kwhale.util.suspendRunCatching { app.api.artistAlbums(artistId, limit = 50) }
            .onSuccess {
                items = it.items
                next = it.nextCursor
                error = null
            }
            .onFailure {
                if (items.isEmpty()) {
                    error = readableNetworkError(it)
                } else {
                    snackbarHost?.showSnackbar("Не удалось обновить список")
                }
            }
        loading = false
    }

    fun loadMore() {
        val cursor = next ?: return
        if (loadingMore) return
        loadingMore = true
        loadMoreError = null
        scope.launch {
            org.dueattendant149.kwhale.util.suspendRunCatching { app.api.artistAlbums(artistId, cursor, 50) }
                .onSuccess {
                    items = items + it.items
                    next = it.nextCursor
                    loadMoreError = null
                }
                .onFailure { err ->
                    loadMoreError = readableNetworkError(err, "Не удалось загрузить ещё")
                }
            loadingMore = false
        }
    }

        if (loading) {
            org.dueattendant149.kwhale.design.KwhaleCenteredLoading()
            return
        }
    if (error != null && items.isEmpty()) {
        ErrorState(
            message = error ?: "Ошибка сети",
            onRetry = {
                loading = true
                error = null
                refreshKey++
            },
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    if (items.isEmpty()) {
        EmptyState(
            "Пока нет альбомов",
            "Дискография ещё не загружена",
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    val screenWidthDp = rememberWindowWidthDp()
    val gridColumns = if (screenWidthDp >= 600) {
        GridCells.Adaptive(minSize = 160.dp)
    } else {
        GridCells.Fixed(2)
    }
    val filteredAlbums = remember(items, typeFilter) {
        items.filter { album ->
            when (typeFilter) {
                "album" -> !isSingleLike(album)
                "single" -> isSingleLike(album)
                else -> true
            }
        }
    }
    val albumKeys = remember(filteredAlbums) { stableUniqueKeys(filteredAlbums) { it.id } }
    LazyVerticalGrid(
        columns = gridColumns,
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KwhaleSpacing.gutter,
            end = KwhaleSpacing.gutter,
            top = 8.dp,
            bottom = 24.dp + miniPlayerBottom,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            ExpressiveConnectedGroup(
                options = remember {
                    listOf(
                        ExpressiveSegment("all", "Все"),
                        ExpressiveSegment("album", "Альбомы"),
                        ExpressiveSegment("single", "Синглы и EP"),
                    )
                },
                selected = typeFilter,
                onSelect = { typeFilter = it },
                compact = true,
            )
        }
        itemsIndexed(
            items = filteredAlbums,
            key = { idx, _ -> albumKeys[idx] },
        ) { _, album ->
            AlbumCard(
                album = album,
                api = app.api,
                onClick = { onOpenCollection("album", album.id) },
                fillWidth = true,
                onArtistClick = {
                    album.primaryArtistId()
                        ?.takeIf { it != artistId }
                        ?.let { id -> onOpenCollection("artist", id) }
                },
            )
        }
        if (next != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (loadMoreError == null) {
                    LaunchedEffect(next, items.size) { loadMore() }
                }
                Box(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val pageErr = loadMoreError
                    if (pageErr != null) {
                        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            androidx.compose.material3.Text(
                                text = pageErr,
                                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                            )
                            androidx.compose.material3.TextButton(onClick = { loadMore() }) {
                                androidx.compose.material3.Text("Повторить")
                            }
                        }
                    } else {
                        org.dueattendant149.kwhale.design.KwhaleLoadingIndicator(size = 36.dp)
                    }
                }
            }
        }
    }
}
