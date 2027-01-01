package org.dueattendant149.kwhale.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Button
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.ui.components.EmptyState
import org.dueattendant149.kwhale.ui.components.ErrorState
import org.dueattendant149.kwhale.ui.components.ExpressiveConfirmDialog
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.SectionHeader
import org.dueattendant149.kwhale.ui.components.TrackRow
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.itemsIndexedUnique
import org.dueattendant149.kwhale.ui.components.readableNetworkError
import org.dueattendant149.kwhale.util.suspendRunCatching

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HistoryScreen(
    app: KwhaleApp,
    onBack: () -> Unit,
    onPlay: (List<org.dueattendant149.kwhale.model.Track>, Int) -> Unit,
    onTrackMenu: (ApiTrack) -> Unit,
) {
    var tracks by remember { mutableStateOf<List<ApiTrack>>(emptyList()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadMoreJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var clearGeneration by remember { mutableStateOf(0) }
    var clearing by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    val likedOverrides by app.reactions.likedOverrides.collectAsStateWithLifecycle()
    val downloadStatuses by app.downloadObserver.statusesByRemoteId.collectAsStateWithLifecycle()
    val playerState by app.player.state.collectAsStateWithLifecycle()
    val snackbarHost = LocalSnackbarHost.current
    val scope = rememberCoroutineScope()
    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current

    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        suspendRunCatching { app.api.history(limit = 50) }
            .onSuccess { page ->
                tracks = page.items.map { it.track }
                nextCursor = page.nextCursor
            }
            .onFailure { err ->
                error = readableNetworkError(err, "Не удалось загрузить историю")
            }
        loading = false
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Column(
        Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
    ) {
        KwhaleMediumTopAppBar(
            title = "История",
            onBack = onBack,
            scrollBehavior = scrollBehavior,
            actions = {
                if (tracks.isNotEmpty()) {
                    IconButton(
                        enabled = !clearing,
                        onClick = { confirmClear = true },
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Очистить историю")
                    }
                }
            },
        )
        if (loading) {
            org.dueattendant149.kwhale.design.KwhaleCenteredLoading(Modifier.weight(1f).fillMaxWidth())
            return@Column
        }
        if (error != null && tracks.isEmpty()) {
            ErrorState(
                message = error ?: "Ошибка сети",
                onRetry = { reloadKey++ },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            return@Column
        }
        if (tracks.isEmpty()) {
            EmptyState(
                title = "История пуста",
                message = "Здесь появятся прослушанные треки",
                icon = Icons.Rounded.History,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            return@Column
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = KwhaleSpacing.gutter,
                end = KwhaleSpacing.gutter,
                bottom = 24.dp + miniPlayerBottom,
            ),
        ) {
            item { SectionHeader("Недавнее") }
            itemsIndexedUnique(tracks, key = { index, track -> "${track.id}:$index" }) { index, track ->
                val isLiked = app.reactions.isLiked(track.id, track.isLiked, likedOverrides)
                TrackRow(
                    track = track,
                    api = app.api,
                    liked = isLiked,
                    isCurrent = playerState.current?.remoteId == track.id,
                    isPlaying = playerState.isPlaying,
                    groupedShape = groupedItemShape(index, tracks.size),
                    downloadStatus = downloadStatuses[track.id],
                    onClick = {
                        onPlay(tracks.map { it.toUi(app.api) }, index)
                    },
                    onToggleLike = {
                        app.reactions.toggleLike(
                            track = track,
                            api = app.api,
                            surface = "history",
                            onError = { msg -> scope.launch { snackbarHost?.showSnackbar(msg) } },
                        )
                    },
                    onOverflow = { onTrackMenu(track) },
                )
            }
            if (nextCursor != null) {
                item {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        if (loadingMore) {
                            org.dueattendant149.kwhale.design.KwhaleLoadingIndicator(size = 32.dp)
                        } else {
                            Button(
                                shape = CircleShape,
                                onClick = {
                                    val cursor = nextCursor
                                    if (cursor != null && !loadingMore) {
                                        val gen = clearGeneration
                                        loadingMore = true
                                        loadMoreJob = scope.launch {
                                            suspendRunCatching { app.api.history(cursor = cursor, limit = 50) }
                                                .onSuccess { page ->
                                                    if (clearGeneration == gen) {
                                                        tracks = tracks + page.items.map { it.track }
                                                        nextCursor = page.nextCursor
                                                    }
                                                }
                                                .onFailure {
                                                    if (clearGeneration == gen) {
                                                        snackbarHost?.showSnackbar("Не удалось загрузить ещё")
                                                    }
                                                }
                                            if (clearGeneration == gen) {
                                                loadingMore = false
                                            }
                                        }
                                    }
                                },
                            ) {
                                Text("Показать ещё")
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        ExpressiveConfirmDialog(
            icon = Icons.Rounded.DeleteSweep,
            title = "Очистить историю?",
            message = "Список недавно прослушанных треков будет очищен.",
            confirmLabel = "Очистить",
            destructive = true,
            busy = clearing,
            onConfirm = {
                clearing = true
                clearGeneration++
                loadMoreJob?.cancel()
                loadMoreJob = null
                loadingMore = false
                scope.launch {
                    suspendRunCatching { app.api.clearHistory() }
                        .onSuccess {
                            app.events.dropPlaybackHistoryEvents()
                            tracks = emptyList()
                            nextCursor = null
                            confirmClear = false
                            snackbarHost?.showSnackbar("История очищена")
                        }
                        .onFailure { err ->
                            snackbarHost?.showSnackbar(readableNetworkError(err, "Не удалось очистить историю"))
                        }
                    clearing = false
                }
            },
            onDismiss = { if (!clearing) confirmClear = false },
        )
    }
}
