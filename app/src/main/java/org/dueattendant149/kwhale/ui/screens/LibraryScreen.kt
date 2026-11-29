package org.dueattendant149.kwhale.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.filterAndSortLibraryTracks
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.data.uploadAudioTrackFromUri
import org.dueattendant149.kwhale.design.KwhalePlural
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.download.Downloads
import org.dueattendant149.kwhale.download.TrackDownloadStatus
import org.dueattendant149.kwhale.network.model.PlaylistCreate
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.ui.components.AlbumCard
import org.dueattendant149.kwhale.ui.components.CardCarouselSkeleton
import org.dueattendant149.kwhale.ui.components.EmptyState
import org.dueattendant149.kwhale.ui.components.ErrorState
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.SectionHeader
import org.dueattendant149.kwhale.ui.components.ShimmerBox
import org.dueattendant149.kwhale.ui.components.TrackRow
import org.dueattendant149.kwhale.ui.components.TrackRowSkeleton
import org.dueattendant149.kwhale.ui.components.imageUrl

private val trackSortModes = listOf(
    "default" to "Порядок",
    "added" to "Новые",
    "title" to "Название",
    "artist" to "Артист",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    app: KwhaleApp,
    onOpenCollection: (String, String) -> Unit,
    onSeeAll: (String) -> Unit,
    onTrackMenu: (ApiTrack) -> Unit,
    onDownloads: () -> Unit,
    onSearch: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbarHost.current
    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current

    val libState by app.library.state.collectAsState()
    val likedOverrides by app.reactions.likedOverrides.collectAsState()
    val downloadStatuses by app.downloadObserver.statusesByRemoteId.collectAsState()
    val activeDownloads by app.downloadObserver.activeDownloads.collectAsState()
    val playerState by app.player.state.collectAsState()
    val currentRemoteId = playerState.current?.remoteId

    var selectedSort by remember { mutableStateOf("default") }
    var trackQuery by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    var refreshing by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    var showAddMenu by remember { mutableStateOf(false) }
    var uploadingTrack by remember { mutableStateOf(false) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var newPlaylistTitle by remember { mutableStateOf("") }
    var creatingPlaylist by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }
    var showDownloadDialog by remember { mutableStateOf(false) }

    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null || uploadingTrack) return@rememberLauncherForActivityResult
        uploadingTrack = true
        scope.launch {
            runCatching { uploadAudioTrackFromUri(context, app, uri) }
                .onSuccess {
                    snackbar?.showSnackbar("Трек загружен в библиотеку")
                }
                .onFailure { err ->
                    snackbar?.showSnackbar("Ошибка загрузки: ${err.message ?: "неизвестная ошибка"}")
                }
            uploadingTrack = false
        }
    }

    LaunchedEffect(reload) {
        val force = reload > 0
        val res = app.library.ensureSynced(force = force)
        refreshing = false
        val err = res.exceptionOrNull()
        val hasContent = libState.tracks.isNotEmpty() || libState.playlists.isNotEmpty() || libState.albums.isNotEmpty()
        if (err != null && hasContent && force) {
            snackbar?.showSnackbar("Не удалось обновить: ${err.message ?: "ошибка сети"}")
        }
    }

    LaunchedEffect(searchExpanded) {
        if (searchExpanded) {
            runCatching { searchFocus.requestFocus() }
        }
    }

    val allTracks = libState.tracks
    val playlists = libState.playlists
    val albums = libState.albums

    if (libState.isInitialLoading && allTracks.isEmpty() && playlists.isEmpty() && albums.isEmpty()) {
        LibrarySkeleton()
        return
    }
    if (libState.syncError != null && allTracks.isEmpty() && playlists.isEmpty() && albums.isEmpty()) {
        ErrorState(
            message = libState.syncError ?: "Ошибка сети",
            onRetry = { reload++ },
            secondaryAction = "Скачанные треки",
            onSecondaryAction = onDownloads,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    // Library albums are explicitly saved cards only. They are NOT derived from
    // liked tracks: liking one track must not add its whole album to the library.
    val collections = remember(playlists, albums, app) {
        (playlists.map { playlist ->
            LibraryCollection(
                key = "p-${playlist.id}",
                kind = "playlist",
                id = playlist.id,
                title = playlist.title,
                subtitle = KwhalePlural.tracks(playlist.trackCount),
                coverUrl = playlist.imageUrl(app.api),
                addedAt = playlist.createdAt,
            )
        } + albums.map { album ->
            LibraryCollection(
                key = "a-${album.id}",
                kind = "album",
                id = album.id,
                title = album.title,
                subtitle = album.artists.joinToString(", ") { it.name }.ifBlank { "Альбом" },
                coverUrl = album.imageUrl(app.api),
                addedAt = album.addedAt,
            )
        }).sortedWith(
            compareByDescending<LibraryCollection> { it.addedAt ?: "" }
                .thenBy { it.title.lowercase() },
        )
    }

    val filteredCollections = remember(collections, trackQuery) {
        val needle = trackQuery.trim().lowercase()
        if (needle.isEmpty()) collections
        else collections.filter {
            it.title.lowercase().contains(needle) || it.subtitle.lowercase().contains(needle)
        }
    }

    val displayedTracks = remember(allTracks, trackQuery, selectedSort) {
        filterAndSortLibraryTracks(allTracks, query = trackQuery, sort = selectedSort)
    }

    val playableTracks = remember(displayedTracks, likedOverrides) {
        displayedTracks.filter { track -> app.reactions.isLiked(track.id, track.isLiked, likedOverrides) }
    }

    val offlineDownloadedCount = remember(allTracks, downloadStatuses) {
        allTracks.count { downloadStatuses[it.id] is TrackDownloadStatus.Downloaded }
    }
    val offlineActiveCount = remember(allTracks, downloadStatuses) {
        allTracks.count { st ->
            val d = downloadStatuses[st.id]
            d is TrackDownloadStatus.Downloading || d is TrackDownloadStatus.Queued
        }
    }
    val pendingOfflineTracks = remember(allTracks, downloadStatuses) {
        allTracks.filter { track ->
            val st = downloadStatuses[track.id]
            st !is TrackDownloadStatus.Downloaded &&
                st !is TrackDownloadStatus.Downloading &&
                st !is TrackDownloadStatus.Queued
        }
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            if (!refreshing) {
                refreshing = true
                reload++
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 8.dp,
                bottom = 28.dp + miniPlayerBottom,
            ),
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Библиотека",
                        style = MaterialTheme.typography.headlineLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            if (searchExpanded) {
                                trackQuery = ""
                                searchExpanded = false
                            } else {
                                searchExpanded = true
                            }
                        },
                    ) {
                        Icon(
                            imageVector = if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = if (searchExpanded) "Закрыть поиск" else "Поиск по библиотеке",
                        )
                    }
                    Box {
                        IconButton(onClick = { showAddMenu = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = "Добавить в библиотеку")
                        }
                        DropdownMenu(
                            expanded = showAddMenu,
                            onDismissRequest = { showAddMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Загрузить трек") },
                                leadingIcon = { Icon(Icons.Rounded.Upload, contentDescription = null) },
                                onClick = {
                                    showAddMenu = false
                                    uploadLauncher.launch(arrayOf("audio/*"))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Создать плейлист") },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                                },
                                onClick = {
                                    showAddMenu = false
                                    createError = null
                                    newPlaylistTitle = ""
                                    showCreatePlaylist = true
                                },
                            )
                        }
                    }
                    IconButton(onClick = onDownloads) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Скачано",
                            tint = if (activeDownloads.isNotEmpty()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }

            item {
                AnimatedVisibility(visible = searchExpanded) {
                    OutlinedTextField(
                        value = trackQuery,
                        onValueChange = { trackQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 6.dp)
                            .focusRequester(searchFocus),
                        placeholder = { Text("Поиск по библиотеке") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (trackQuery.isNotEmpty()) {
                                IconButton(onClick = { trackQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                    )
                }
            }

            if (uploadingTrack) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Загрузка трека в библиотеку…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }

            if (filteredCollections.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = "Коллекции",
                        action = if (trackQuery.isBlank()) "Все" else null,
                        onAction = if (trackQuery.isBlank()) {
                            { onSeeAll("collections") }
                        } else {
                            null
                        },
                        topPadding = 4.dp,
                    )
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(filteredCollections, key = { it.key }) { collection ->
                            AlbumCard(
                                title = collection.title,
                                artist = collection.subtitle,
                                coverUrl = collection.coverUrl,
                                coverTitle = if (collection.kind == "playlist") collection.title else null,
                                onClick = { onOpenCollection(collection.kind, collection.id) },
                            )
                        }
                    }
                }
            }

            if (allTracks.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Любимые треки",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val countText = if (trackQuery.isNotBlank()) {
                                "Найдено: ${displayedTracks.size} из ${allTracks.size}"
                            } else {
                                KwhalePlural.tracks(maxOf(allTracks.size, libState.totalTracks))
                            }
                            Text(
                                text = countText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalIconButton(
                            onClick = {
                                val queueSource = playableTracks.ifEmpty { displayedTracks }
                                if (queueSource.isNotEmpty()) {
                                    app.player.playQueue(
                                        tracks = queueSource.map { it.toUi(app.api) },
                                        startIndex = -1,
                                        surface = "library",
                                        shuffleOverride = true,
                                    )
                                }
                            },
                            enabled = displayedTracks.isNotEmpty(),
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = "Перемешать всё")
                        }
                        FilledTonalIconButton(
                            onClick = { showDownloadDialog = true },
                            enabled = allTracks.isNotEmpty(),
                        ) {
                            Icon(
                                imageVector = if (pendingOfflineTracks.isEmpty() && allTracks.isNotEmpty()) {
                                    Icons.Rounded.DownloadDone
                                } else {
                                    Icons.Rounded.DownloadForOffline
                                },
                                contentDescription = "Скачать библиотеку офлайн",
                            )
                        }
                    }

                    if (offlineActiveCount > 0 || offlineDownloadedCount > 0) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (offlineActiveCount > 0) {
                                    "Офлайн-загрузка: $offlineDownloadedCount из ${allTracks.size} · в очереди $offlineActiveCount"
                                } else {
                                    "Доступно офлайн: $offlineDownloadedCount из ${allTracks.size}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (offlineActiveCount > 0) {
                                val progress = offlineDownloadedCount.toFloat() / allTracks.size.coerceAtLeast(1)
                                LinearProgressIndicator(
                                    progress = { progress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(trackSortModes, key = { it.first }) { (sortKey, label) ->
                            FilterChip(
                                selected = selectedSort == sortKey,
                                onClick = { selectedSort = sortKey },
                                label = { Text(label) },
                            )
                        }
                    }
                    Spacer(Modifier.size(4.dp))
                }

                if (libState.isSyncing) {
                    item {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                        )
                    }
                }

                itemsIndexed(displayedTracks, key = { _, track -> track.id }) { index, track ->
                    TrackRow(
                        track = track,
                        api = app.api,
                        liked = app.reactions.isLiked(track.id, track.isLiked, likedOverrides),
                        isCurrent = track.id == currentRemoteId,
                        onClick = {
                            app.player.playQueue(
                                tracks = displayedTracks.map { it.toUi(app.api) },
                                startIndex = index,
                                surface = "library",
                            )
                        },
                        onToggleLike = {
                            app.reactions.toggleLike(track, app.api, "library") { msg ->
                                scope.launch { snackbar?.showSnackbar(msg) }
                            }
                        },
                        onOverflow = { onTrackMenu(track) },
                        modifier = Modifier.animateItem(),
                    )
                }

                if (displayedTracks.isEmpty()) {
                    item {
                        EmptyState(
                            title = "Ничего не найдено",
                            message = "Попробуйте изменить запрос",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else if (filteredCollections.isEmpty() && trackQuery.isNotBlank()) {
                item {
                    EmptyState(
                        title = "Ничего не найдено",
                        message = "В библиотеке нет совпадений по «$trackQuery»",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                item {
                    EmptyState(
                        title = "Пока пусто",
                        message = "Лайкните трек или загрузите свой аудиофайл",
                        action = "Найти музыку",
                        onAction = onSearch,
                        secondaryAction = "Скачано",
                        onSecondaryAction = onDownloads,
                    )
                }
            }
        }
    }

    if (showDownloadDialog) {
        val missingCount = pendingOfflineTracks.size
        AlertDialog(
            onDismissRequest = { showDownloadDialog = false },
            title = {
                Text(if (missingCount > 0) "Скачать на устройство?" else "Всё на устройстве")
            },
            text = {
                Text(
                    if (missingCount > 0) {
                        "В офлайн-очередь будет добавлено треков: $missingCount из ${allTracks.size}" +
                            if (offlineDownloadedCount > 0) " (уже скачано $offlineDownloadedCount)." else "."
                    } else {
                        "Все ${allTracks.size} треков из библиотеки уже сохранены на устройстве."
                    },
                )
            },
            confirmButton = {
                if (missingCount > 0) {
                    TextButton(onClick = {
                        showDownloadDialog = false
                        val queued = Downloads.enqueueAll(
                            context = context,
                            tracks = pendingOfflineTracks.map { it.toUi(app.api) },
                        )
                        scope.launch {
                            snackbar?.showSnackbar(
                                if (queued > 0) "Добавлено в загрузки: $queued"
                                else "Нечего скачивать",
                            )
                        }
                    }) {
                        Text("Скачать ($missingCount)")
                    }
                } else {
                    TextButton(onClick = {
                        showDownloadDialog = false
                        onDownloads()
                    }) {
                        Text("К загрузкам")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showDownloadDialog = false }) {
                    Text("Закрыть")
                }
            },
        )
    }

    if (showCreatePlaylist) {
        AlertDialog(
            onDismissRequest = { if (!creatingPlaylist) showCreatePlaylist = false },
            title = { Text("Новый плейлист") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newPlaylistTitle,
                        onValueChange = { newPlaylistTitle = it },
                        label = { Text("Название") },
                        singleLine = true,
                        enabled = !creatingPlaylist,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    createError?.let { msg ->
                        Spacer(Modifier.height(8.dp))
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newPlaylistTitle.trim().isNotEmpty() && !creatingPlaylist,
                    onClick = {
                        val name = newPlaylistTitle.trim()
                        if (name.isEmpty()) return@TextButton
                        creatingPlaylist = true
                        createError = null
                        scope.launch {
                            runCatching { app.api.createPlaylist(PlaylistCreate(title = name)) }
                                .onSuccess { created ->
                                    app.cache.invalidateLibrary()
                                    creatingPlaylist = false
                                    showCreatePlaylist = false
                                    onOpenCollection("playlist", created.id)
                                }
                                .onFailure { err ->
                                    creatingPlaylist = false
                                    createError = err.message ?: "Не удалось создать плейлист"
                                }
                        }
                    },
                ) {
                    if (creatingPlaylist) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Создать")
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = !creatingPlaylist, onClick = { showCreatePlaylist = false }) {
                    Text("Отмена")
                }
            },
        )
    }
}

@Composable
private fun LibrarySkeleton() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShimmerBox(Modifier.width(150.dp).height(30.dp))
            Spacer(Modifier.weight(1f))
            ShimmerBox(Modifier.size(40.dp), CircleShape)
        }
        Spacer(Modifier.size(16.dp))
        ShimmerBox(Modifier.width(140.dp).height(22.dp))
        Spacer(Modifier.size(10.dp))
        CardCarouselSkeleton(cardWidth = 140, count = 3)
        Spacer(Modifier.size(20.dp))
        ShimmerBox(Modifier.width(170.dp).height(22.dp))
        Spacer(Modifier.size(10.dp))
        repeat(6) { TrackRowSkeleton() }
    }
}
