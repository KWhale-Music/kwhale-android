package org.dueattendant149.kwhale.ui.screens

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.PlayArrow
import org.dueattendant149.kwhale.ui.components.KwhaleLinearProgress
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.ContentCache
import org.dueattendant149.kwhale.data.SearchBootstrapSnapshot
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.design.KwhalePlural
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.network.model.SearchResponse
import org.dueattendant149.kwhale.network.model.SearchTop
import org.dueattendant149.kwhale.network.model.Suggestion
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.ui.components.AlbumCard
import org.dueattendant149.kwhale.ui.components.ArtistCard
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.EmptyState
import org.dueattendant149.kwhale.ui.components.ErrorState
import org.dueattendant149.kwhale.ui.components.ExpressiveTonalPill
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.readableNetworkError
import org.dueattendant149.kwhale.ui.components.PlaylistCard
import org.dueattendant149.kwhale.ui.components.SectionHeader
import org.dueattendant149.kwhale.ui.components.TrackRow
import org.dueattendant149.kwhale.ui.components.TrackRowSkeleton
import org.dueattendant149.kwhale.ui.components.artistLine
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.imageUrl
import org.dueattendant149.kwhale.ui.components.isSingleLike
import org.dueattendant149.kwhale.ui.components.itemsIndexedUnique
import org.dueattendant149.kwhale.ui.components.itemsUnique
import org.dueattendant149.kwhale.ui.components.primaryArtistId

private val searchTypes = listOf(
    "all" to "Всё",
    "tracks" to "Треки",
    "albums" to "Альбомы",
    "artists" to "Артисты",
    "playlists" to "Плейлисты",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    app: KwhaleApp,
    onOpenCollection: (String, String) -> Unit,
    onTrackMenu: (ApiTrack) -> Unit,
) {
    val cached = remember { app.cache.read(ContentCache.SEARCH_BOOTSTRAP, SearchBootstrapSnapshot.serializer()) }
    // Query/results live in the app-scoped session so returning from an artist
    // page restores the previous search instead of an empty screen.
    val session = app.searchSession
    var query by remember { session.query }
    var selectedType by remember { session.selectedType }
    var results by remember { session.results }
    var albumFilter by remember { mutableStateOf("all") }
    var suggestions by remember { mutableStateOf<List<Suggestion>>(emptyList()) }
    var history by remember { mutableStateOf(cached?.history.orEmpty()) }
    var genres by remember { mutableStateOf(cached?.genres.orEmpty()) }
    var topArtists by remember { mutableStateOf(cached?.artists.orEmpty()) }
    var loading by remember { mutableStateOf(false) }
    var refiningSlowResults by remember { mutableStateOf(false) }
    var refineError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var searchTick by remember { mutableIntStateOf(0) }
    var immediateSearch by remember { mutableStateOf(false) }

    val likedOverrides by app.reactions.likedOverrides.collectAsStateWithLifecycle()
    val downloadStatuses by app.downloadObserver.statusesByRemoteId.collectAsStateWithLifecycle()
    val playerState by app.player.state.collectAsStateWithLifecycle()
    val currentRemoteId = playerState.current?.remoteId
    val snackbar = LocalSnackbarHost.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current

    LaunchedEffect(Unit) {
        if (cached != null && app.cache.isFresh(ContentCache.SEARCH_BOOTSTRAP, 60_000)) return@LaunchedEffect
        val historyRes = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.searchHistory().items }
        val genresRes = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.genres().items }
        val artistsRes = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.topArtists(limit = 12).items }
        historyRes.onSuccess { history = it }
        genresRes.onSuccess { genres = it }
        artistsRes.onSuccess { topArtists = it }
        if (historyRes.isSuccess && genresRes.isSuccess && artistsRes.isSuccess) {
            app.cache.write(
                ContentCache.SEARCH_BOOTSTRAP,
                SearchBootstrapSnapshot.serializer(),
                SearchBootstrapSnapshot(
                    history = historyRes.getOrThrow(),
                    genres = genresRes.getOrThrow(),
                    artists = artistsRes.getOrThrow(),
                ),
            )
        }
    }

    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(180)
        suggestions = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.suggestions(trimmed).items }
            .getOrDefault(emptyList())
            .filter { !it.text.equals(trimmed, ignoreCase = true) }
    }

    LaunchedEffect(query, selectedType, searchTick) {
        if (query.isBlank()) {
            results = null
            error = null
            refineError = null
            loading = false
            refiningSlowResults = false
            immediateSearch = false
            return@LaunchedEffect
        }
        val trimmed = query.trim()
        // Back from an artist page: restored results already match this query
        // and category — keep them, don't blank the screen into skeletons.
        if (searchTick == 0 && !immediateSearch && results?.query == trimmed && session.resultsType.value == selectedType) {
            return@LaunchedEffect
        }
        val runImmediate = immediateSearch
        immediateSearch = false
        if (!runImmediate) {
            delay(350)
        }
        loading = true
        refiningSlowResults = false
        refineError = null
        error = null
        try {
            // Two-wave search: show fast local hits right away, then wait for external sources.
            val quick = app.api.search(trimmed, type = selectedType, limit = 30, wait = false)
            results = quick
            session.resultsType.value = selectedType
            app.cache.invalidateSearchBootstrap()
            loading = false
            if (quick.partial) {
                if (!runImmediate) {
                    delay(300) // Total 650ms quiet window before external fan-out.
                }
                refiningSlowResults = true
                try {
                    results = app.api.search(trimmed, type = selectedType, limit = 30, wait = true)
                    refineError = null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keep quick partial results and expose an inline retry banner.
                    refineError = "Не все источники ответили"
                } finally {
                    refiningSlowResults = false
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            results = null
            refiningSlowResults = false
            refineError = null
            error = "Не удалось выполнить поиск: ${readableNetworkError(e)}"
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // Contained M3 Expressive pill SearchBar (unified 16.dp horizontal margin).
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .height(52.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Треки, альбомы, артисты",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            focusManager.clearFocus()
                            if (query.isNotBlank()) {
                                immediateSearch = true
                                searchTick++
                            }
                        }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotBlank()) {
                    IconButton(
                        onClick = { query = ""; suggestions = emptyList() },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.Clear, contentDescription = "Очистить")
                    }
                }
            }
        }

        if (query.isNotBlank()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            ) {
                searchTypes.forEach { (typeKey, label) ->
                    ExpressiveTonalPill(
                        label = label,
                        selected = selectedType == typeKey,
                        onClick = { selectedType = typeKey },
                    )
                }
            }
            if (suggestions.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    itemsUnique(suggestions.take(8), key = { "${it.type}-${it.text}" }) { suggestion ->
                        ExpressiveTonalPill(
                            label = suggestion.text,
                            selected = false,
                            onClick = {
                                query = suggestion.text
                                focusManager.clearFocus()
                            },
                        )
                    }
                }
            }
            if (refiningSlowResults) {
                KwhaleLinearProgress(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            } else if (refineError != null && results != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = refineError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        androidx.compose.material3.TextButton(
                            onClick = {
                                immediateSearch = true
                                searchTick++
                            },
                        ) {
                            Text("Повторить")
                        }
                    }
                }
            }
        }

        if (query.isBlank()) {
            val uniqueHistory = remember(history) {
                history.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(6)
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 28.dp + miniPlayerBottom),
            ) {
                if (uniqueHistory.isNotEmpty()) {
                    item {
                        SectionHeader(
                            title = "Недавние запросы",
                            modifier = Modifier.padding(horizontal = 16.dp),
                            action = "Очистить",
                            onAction = {
                                scope.launch {
                                    org.dueattendant149.kwhale.util.suspendRunCatching { app.api.clearSearchHistory() }
                                        .onSuccess {
                                            history = emptyList()
                                            app.cache.invalidateSearchBootstrap()
                                        }
                                        .onFailure {
                                            snackbar?.showSnackbar("Не удалось очистить историю поиска")
                                        }
                                }
                            },
                        )
                    }
                    itemsIndexedUnique(
                        items = uniqueHistory,
                        key = { _, q -> "hist:$q" },
                        contentType = { _, _ -> "history" },
                    ) { index, q ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 1.dp),
                            shape = groupedItemShape(index, uniqueHistory.size),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            onClick = {
                                query = q
                                focusManager.clearFocus()
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = q,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (genres.isNotEmpty()) {
                    item { SectionHeader("Жанры", modifier = Modifier.padding(horizontal = 16.dp)) }
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                        ) {
                            itemsUnique(genres.take(12), key = { it.id }, contentType = { "genre" }) { genre ->
                                ExpressiveTonalPill(
                                    label = genre.name,
                                    selected = false,
                                    onClick = {
                                        query = genre.name
                                        focusManager.clearFocus()
                                    },
                                )
                            }
                        }
                    }
                }
                if (topArtists.isNotEmpty()) {
                    item { SectionHeader("Популярные артисты", modifier = Modifier.padding(horizontal = 16.dp)) }
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                        ) {
                            itemsUnique(topArtists, key = { it.id }, contentType = { "artist" }) { artist ->
                                ArtistCard(
                                    artist = artist,
                                    api = app.api,
                                    onClick = { onOpenCollection("artist", artist.id) },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (loading) {
                org.dueattendant149.kwhale.design.KwhaleCenteredLoading(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            } else {
                val data = results
                val err = error
                val noHits = data == null || (data.tracks.isEmpty() && data.albums.isEmpty() && data.artists.isEmpty() && data.playlists.isEmpty())
                when {
                    err != null -> {
                        ErrorState(
                            message = err,
                            onRetry = { searchTick++ },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                    noHits -> {
                        EmptyState(
                            title = "Ничего не найдено",
                            message = "Попробуйте изменить запрос или выбрать категорию «Всё»",
                            icon = Icons.Rounded.Search,
                            action = if (selectedType != "all") "Показать все категории" else null,
                            onAction = if (selectedType != "all") ({ selectedType = "all" }) else null,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                    else -> {
                        val resultData = data ?: return@Column
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 28.dp + miniPlayerBottom),
                        ) {
                            item {
                                Box(Modifier.padding(horizontal = 16.dp)) {
                                    TopResult(resultData.top, app, onOpenCollection)
                                }
                            }
                            val top = resultData.top
                            val tracks = resultData.tracks.filterNot {
                                top?.type == "track" && it.id == top.track?.id
                            }
                            val albums = resultData.albums.filterNot {
                                top?.type == "album" && it.id == top.album?.id
                            }
                            val artists = resultData.artists.filterNot {
                                top?.type == "artist" && it.id == top.artist?.id
                            }
                            val playlists = resultData.playlists.filterNot {
                                top?.type == "playlist" && it.id == top.playlist?.id
                            }
                            if (tracks.isNotEmpty()) {
                                item { SectionHeader("Треки", modifier = Modifier.padding(horizontal = 16.dp)) }
                                itemsIndexedUnique(tracks, key = { _, track -> track.id }) { index, track ->
                                    TrackRow(
                                        track = track,
                                        api = app.api,
                                        liked = app.reactions.isLiked(track.id, track.isLiked, likedOverrides),
                                        isCurrent = track.id == currentRemoteId,
                                        groupedShape = groupedItemShape(index, tracks.size),
                                        downloadStatus = downloadStatuses[track.id],
                                        onClick = {
                                            focusManager.clearFocus()
                                            app.player.playQueue(tracks.map { it.toUi(app.api) }, index, surface = "search")
                                        },
                                        onToggleLike = {
                                            app.reactions.toggleLike(track, app.api, "search") { msg ->
                                                scope.launch { snackbar?.showSnackbar(msg) }
                                            }
                                        },
                                        onOverflow = { onTrackMenu(track) },
                                        onArtistClick = {
                                            track.primaryArtistId()?.let { onOpenCollection("artist", it) }
                                        },
                                        modifier = Modifier.animateItem().padding(horizontal = 16.dp),
                                    )
                                }
                            }
                            if (albums.isNotEmpty()) {
                                item {
                                    SectionHeader("Альбомы", modifier = Modifier.padding(horizontal = 16.dp))
                                }
                                item {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        listOf("all" to "Все", "album" to "Альбомы", "single" to "Синглы и EP").forEach { (key, label) ->
                                            ExpressiveTonalPill(
                                                label = label,
                                                selected = albumFilter == key,
                                                onClick = { albumFilter = key },
                                            )
                                        }
                                    }
                                }
                                val filteredAlbums = when (albumFilter) {
                                    "album" -> albums.filterNot { isSingleLike(it) }
                                    "single" -> albums.filter { isSingleLike(it) }
                                    else -> albums
                                }
                                if (filteredAlbums.isEmpty()) {
                                    item {
                                        Text(
                                            text = "В этой категории ничего нет",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                        )
                                    }
                                } else {
                                    item {
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                        ) {
                                            itemsUnique(filteredAlbums, key = { it.id }, contentType = { "album" }) { album ->
                                                AlbumCard(
                                                    album = album,
                                                    api = app.api,
                                                    onClick = { onOpenCollection("album", album.id) },
                                                    onArtistClick = {
                                                        album.primaryArtistId()?.let { onOpenCollection("artist", it) }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (playlists.isNotEmpty()) {
                                item { SectionHeader("Плейлисты", modifier = Modifier.padding(horizontal = 16.dp)) }
                                item {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                    ) {
                                        itemsUnique(playlists, key = { it.id }, contentType = { "playlist" }) { playlist ->
                                            PlaylistCard(
                                                playlist = playlist,
                                                api = app.api,
                                                onClick = { onOpenCollection("playlist", playlist.id) },
                                            )
                                        }
                                    }
                                }
                            }
                            if (artists.isNotEmpty()) {
                                item { SectionHeader("Артисты", modifier = Modifier.padding(horizontal = 16.dp)) }
                                item {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                    ) {
                                        itemsUnique(artists, key = { it.id }, contentType = { "artist" }) { artist ->
                                            ArtistCard(
                                                artist = artist,
                                                api = app.api,
                                                onClick = { onOpenCollection("artist", artist.id) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopResult(
    top: SearchTop?,
    app: KwhaleApp,
    onOpenCollection: (String, String) -> Unit,
) {
    val result = when (top?.type) {
        "artist" -> top.artist?.let {
            Quad(
                it.name,
                "Артист",
                it.imageUrl(app.api),
                { onOpenCollection("artist", it.id) },
                null,
            )
        }
        "album" -> top.album?.let { album ->
            Quad(
                album.title,
                album.artists.joinToString(", ") { artist -> artist.name },
                album.imageUrl(app.api),
                { onOpenCollection("album", album.id) },
                { album.primaryArtistId()?.let { id -> onOpenCollection("artist", id) } },
            )
        }
        "track" -> top.track?.let { track ->
            Quad(
                track.title,
                track.artistLine(),
                track.imageUrl(app.api),
                { app.player.playQueue(listOf(track.toUi(app.api)), 0, surface = "search") },
                { track.primaryArtistId()?.let { id -> onOpenCollection("artist", id) } },
            )
        }
        "playlist" -> top.playlist?.let {
            Quad(
                it.title,
                KwhalePlural.tracks(it.trackCount),
                it.imageUrl(app.api),
                { onOpenCollection("playlist", it.id) },
                null,
            )
        }
        else -> null
    } ?: return
    val (title, subtitle, cover, onClick, onArtistClick) = result

    SectionHeader("Лучший результат")
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(
                imageUrl = cover,
                modifier = Modifier.size(64.dp),
                shape = RoundedCornerShape(16.dp),
                iconSize = 24,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (onArtistClick != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (onArtistClick != null) {
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = LocalIndication.current,
                                onClickLabel = "Открыть исполнителя",
                                onClick = onArtistClick,
                            )
                    } else Modifier,
                )
            }
            Spacer(Modifier.width(10.dp))
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

private data class Quad(
    val title: String,
    val subtitle: String,
    val cover: String?,
    val onClick: () -> Unit,
    val onArtistClick: (() -> Unit)? = null,
)
