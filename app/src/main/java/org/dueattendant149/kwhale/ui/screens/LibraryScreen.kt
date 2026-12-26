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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import org.dueattendant149.kwhale.ui.components.ExpressiveConfirmDialog
import org.dueattendant149.kwhale.ui.components.ExpressiveConnectedGroup
import org.dueattendant149.kwhale.ui.components.ExpressiveDialogShape
import org.dueattendant149.kwhale.ui.components.ExpressiveSegment
import org.dueattendant149.kwhale.ui.components.ExpressiveTonalTextField
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.readableNetworkError
import org.dueattendant149.kwhale.ui.components.SectionHeader
import org.dueattendant149.kwhale.ui.components.ShimmerBox
import org.dueattendant149.kwhale.ui.components.TrackRow
import org.dueattendant149.kwhale.ui.components.TrackRowSkeleton
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.imageUrl
import org.dueattendant149.kwhale.ui.components.itemsIndexedUnique
import org.dueattendant149.kwhale.ui.components.itemsUnique

private val trackSortModes = listOf(
    ExpressiveSegment("default", "Порядок"),
    ExpressiveSegment("added", "Новые"),
    ExpressiveSegment("title", "Назв."),
    ExpressiveSegment("artist", "Артист"),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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

    val libState by app.library.state.collectAsStateWithLifecycle()
    val likedOverrides by app.reactions.likedOverrides.collectAsStateWithLifecycle()
    val downloadStatuses by app.downloadObserver.statusesByRemoteId.collectAsStateWithLifecycle()
    val activeDownloads by app.downloadObserver.activeDownloads.collectAsStateWithLifecycle()
    val playerState by app.player.state.collectAsStateWithLifecycle()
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
            org.dueattendant149.kwhale.util.suspendRunCatching { uploadAudioTrackFromUri(context, app, uri) }
                .onSuccess {
                    snackbar?.showSnackbar("Трек загружен в библиотеку")
                }
                .onFailure { err ->
                    snackbar?.showSnackbar("Ошибка загрузки: ${readableNetworkError(err, "неизвестная ошибка")}")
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
            snackbar?.showSnackbar("Не удалось обновить: ${readableNetworkError(err)}")
        }
    }

    LaunchedEffect(searchExpanded) {
        if (searchExpanded) {
            org.dueattendant149.kwhale.util.suspendRunCatching { searchFocus.requestFocus() }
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
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 28.dp + miniPlayerBottom,
            ),
        ) {
            item(contentType = "block") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Библиотека",
                        style = MaterialTheme.typography.headlineMediumEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        onClick = {
                            if (searchExpanded) {
                                trackQuery = ""
                                searchExpanded = false
                            } else {
                                searchExpanded = true
                            }
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = if (searchExpanded) "Закрыть поиск" else "Поиск по библиотеке",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Box {
                        Surface(
                            onClick = { showAddMenu = true },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = "Добавить в библиотеку",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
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
                    Surface(
                        onClick = onDownloads,
                        shape = CircleShape,
                        color = if (activeDownloads.isNotEmpty()) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Скачано",
                                tint = if (activeDownloads.isNotEmpty()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            item(contentType = "block") {
                AnimatedVisibility(visible = searchExpanded) {
                    ExpressiveTonalTextField(
                        value = trackQuery,
                        onValueChange = { trackQuery = it },
                        modifier = Modifier
                            .padding(top = 4.dp, bottom = 6.dp)
                            .focusRequester(searchFocus),
                        placeholder = "Поиск по библиотеке",
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = if (trackQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { trackQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = CircleShape,
                    )
                }
            }

            if (uploadingTrack) {
                item(contentType = "block") {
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
                item(contentType = "header") {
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
                item(contentType = "carousel") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsUnique(filteredCollections, key = { it.key }) { collection ->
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
                item(contentType = "block") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Любимые треки",
                                style = MaterialTheme.typography.titleLargeEmphasized,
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
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(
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
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Микс", maxLines = 1, softWrap = false)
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
                                .padding(bottom = 8.dp),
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

                    ExpressiveConnectedGroup(
                        options = trackSortModes,
                        selected = selectedSort,
                        onSelect = { selectedSort = it },
                        compact = true,
                    )
                    Spacer(Modifier.height(10.dp))
                }

                // Omit redundant trailing heart on Liked tracks (+60dp extra room for Cyrillic titles).
                itemsIndexedUnique(displayedTracks, key = { _, track -> track.id }) { index, track ->
                    val isCurrent = track.id == currentRemoteId
                    TrackRow(
                        track = track,
                        api = app.api,
                        liked = app.reactions.isLiked(track.id, track.isLiked, likedOverrides),
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && playerState.isPlaying,
                        showLikeButton = false,
                        groupedShape = groupedItemShape(index, displayedTracks.size),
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
                    item(contentType = "block") {
                        EmptyState(
                            title = "Ничего не найдено",
                            message = "Попробуйте изменить запрос",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else if (filteredCollections.isEmpty() && trackQuery.isNotBlank()) {
                item(contentType = "block") {
                    EmptyState(
                        title = "Ничего не найдено",
                        message = "В библиотеке нет совпадений по «$trackQuery»",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                item(contentType = "block") {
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
        if (libState.isSyncing && !refreshing) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
            )
        }
    }

    if (showDownloadDialog) {
        val missingCount = pendingOfflineTracks.size
        ExpressiveConfirmDialog(
            icon = Icons.Rounded.DownloadForOffline,
            title = if (missingCount > 0) "Скачать на устройство?" else "Всё на устройстве",
            message = if (missingCount > 0) {
                "В офлайн-очередь будет добавлено треков: $missingCount из ${allTracks.size}" +
                    if (offlineDownloadedCount > 0) " (уже скачано $offlineDownloadedCount)." else "."
            } else {
                "Все ${allTracks.size} треков из библиотеки уже сохранены на устройстве."
            },
            confirmLabel = if (missingCount > 0) "Скачать ($missingCount)" else "К загрузкам",
            dismissLabel = "Закрыть",
            onConfirm = {
                showDownloadDialog = false
                if (missingCount > 0) {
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
                } else {
                    onDownloads()
                }
            },
            onDismiss = { showDownloadDialog = false },
        )
    }

    if (showCreatePlaylist) {
        AlertDialog(
            onDismissRequest = { if (!creatingPlaylist) showCreatePlaylist = false },
            shape = ExpressiveDialogShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Новый плейлист", style = MaterialTheme.typography.headlineSmallEmphasized) },
            text = {
                Column {
                    ExpressiveTonalTextField(
                        value = newPlaylistTitle,
                        onValueChange = { newPlaylistTitle = it },
                        label = "Название",
                        singleLine = true,
                        enabled = !creatingPlaylist,
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    )
                    createError?.let { msg ->
                        Spacer(Modifier.height(8.dp))
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    shape = CircleShape,
                    enabled = newPlaylistTitle.trim().isNotEmpty() && !creatingPlaylist,
                    onClick = {
                        val name = newPlaylistTitle.trim()
                        if (name.isEmpty()) return@Button
                        creatingPlaylist = true
                        createError = null
                        scope.launch {
                            org.dueattendant149.kwhale.util.suspendRunCatching { app.api.createPlaylist(PlaylistCreate(title = name)) }
                                .onSuccess { created ->
                                    app.cache.invalidateCollections()
                                    creatingPlaylist = false
                                    showCreatePlaylist = false
                                    onOpenCollection("playlist", created.id)
                                }
                                .onFailure { err ->
                                    creatingPlaylist = false
                                    createError = readableNetworkError(err, "Не удалось создать плейлист")
                                }
                        }
                    },
                ) {
                    if (creatingPlaylist) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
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
    org.dueattendant149.kwhale.design.KwhaleCenteredLoading()
}
