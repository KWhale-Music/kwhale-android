package org.dueattendant149.kwhale.ui

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import org.dueattendant149.kwhale.player.PlaybackPosition
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.abs
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.design.KwhaleCoverPalette
import org.dueattendant149.kwhale.design.KwhaleMotion
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.rememberReducedMotionEnabled
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.player.PlaybackState
import org.dueattendant149.kwhale.player.RepeatMode as PlayerRepeatMode
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.queuePagerFlingBehavior
import org.dueattendant149.kwhale.ui.components.rememberSyncedQueuePagerState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    app: KwhaleApp,
    state: PlaybackState,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onClose: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
    onMenu: (ApiTrack) -> Unit,
    onShare: (org.dueattendant149.kwhale.model.Track) -> Unit,
) {
    val track = state.current ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotionEnabled()

    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val content = if (isLight) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.inverseSurface
    val secondary = content.copy(alpha = 0.68f)
    val accent = MaterialTheme.colorScheme.primary

    val likedOverrides by app.reactions.likedOverrides.collectAsStateWithLifecycle()
    val dislikedOverrides by app.reactions.dislikedOverrides.collectAsStateWithLifecycle()
    val censorshipOverrides by app.reactions.censorshipOverrides.collectAsStateWithLifecycle()
    val censorshipInFlight by app.reactions.censorshipInFlight.collectAsStateWithLifecycle()
    val playbackError by app.player.playbackError.collectAsStateWithLifecycle()
    val serverConfig by app.serverConfigFlow.collectAsStateWithLifecycle()
    val lyricsEnabled = serverConfig?.features?.lyrics ?: true

    val trackKey = track.remoteId ?: track.id.toString()
    val liked = app.reactions.isLiked(trackKey, track.isLiked, likedOverrides)
    val disliked = app.reactions.isDisliked(trackKey, track.isDisliked, dislikedOverrides)
    val censorshipReported = app.reactions.isCensorshipReported(
        trackId = trackKey,
        serverReported = track.isCensorshipReported,
        overrides = censorshipOverrides,
    )
    val censorshipBusy = trackKey in censorshipInFlight
    var censorshipDialogOpen by remember(track.remoteId) { mutableStateOf(false) }

    var loadingMenu by remember(track.id) { mutableStateOf(false) }
    var artistPickerOpen by remember(track.id) { mutableStateOf(false) }
    val clickableArtists = remember(track.artistCredits, track.artistRemoteId, track.artist) {
        val fromCredits = track.artistCredits.filter { !it.id.startsWith("unknown-") && it.name.isNotBlank() }
        if (fromCredits.isNotEmpty()) {
            fromCredits
        } else {
            val rid = track.artistRemoteId?.takeIf { it.isNotBlank() && !it.startsWith("unknown-") }
            if (rid != null) listOf(org.dueattendant149.kwhale.model.ArtistCredit(id = rid, name = track.artist))
            else emptyList()
        }
    }

    val likedAnim = remember { Animatable(1f) }
    var prevLikedTrack by remember { mutableStateOf(track.id to liked) }
    LaunchedEffect(track.id, liked) {
        val (prevId, prevLiked) = prevLikedTrack
        prevLikedTrack = track.id to liked
        if (prevId == track.id && !prevLiked && liked && !reducedMotion) {
            likedAnim.snapTo(1f)
            likedAnim.animateTo(
                1.22f,
                spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
            )
            likedAnim.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
            )
        } else {
            likedAnim.snapTo(1f)
        }
    }

    fun showPlayerMsg(message: String) {
        scope.launch {
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
        }
    }

    @Composable
    fun PlayerHeader() {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Свернуть",
                    tint = content,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Сейчас играет",
                    style = MaterialTheme.typography.labelMedium,
                    color = secondary,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.isPlaying) {
                        EqualizerIndicator(color = accent, modifier = Modifier.padding(end = 6.dp))
                    }
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.titleSmall,
                        color = content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = { onShare(track) }) {
                Icon(
                    Icons.Rounded.Share,
                    contentDescription = "Поделиться",
                    tint = content,
                )
            }
        }
    }

    @Composable
    fun PlayerArtworkCard(
        modifier: Modifier = Modifier,
        horizontalPadding: Dp = 0.dp,
    ) {
        val shape = RoundedCornerShape(20.dp)
        val swipeEnabled = app.settings.artworkSwipeEnabled
        val queue = remember(state.queue) { state.queue }.ifEmpty { listOf(track) }
        val activeIndex = state.index.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        val pagerState = rememberSyncedQueuePagerState(
            queueSize = queue.size,
            activeIndex = activeIndex,
            reducedMotion = reducedMotion,
            onSelectPage = app.player::jumpTo,
        )

        Box(modifier = modifier) {
            HorizontalPager(
                state = pagerState,
                flingBehavior = queuePagerFlingBehavior(pagerState),
                userScrollEnabled = swipeEnabled && queue.size > 1,
                beyondViewportPageCount = 1,
                contentPadding = PaddingValues(horizontal = horizontalPadding),
                pageSpacing = 14.dp,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val pageTrack = queue.getOrNull(page) ?: track
                CoverArt(
                    imageUrl = pageTrack.coverUrl,
                    contentDescription = "Обложка: ${pageTrack.title}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .graphicsLayer {
                            val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                                .coerceIn(-1f, 1f)
                            val dist = abs(pageOffset)
                            val s = if (reducedMotion) 1f else 1f - 0.045f * dist
                            scaleX = s
                            scaleY = s
                            alpha = 1f - 0.16f * dist
                            if (isLight) {
                                shadowElevation = 16.dp.toPx() * (1f - 0.5f * dist)
                                this.shape = shape
                                clip = true
                            }
                        },
                    shape = shape,
                    iconSize = 64,
                    seed = pageTrack.title,
                )
            }
        }
    }

    @Composable
    fun PlayerPrimaryControls() {
        // ── title / actions ──────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedContent(
                targetState = track,
                contentKey = { it.id },
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(100)) togetherWith fadeOut(tween(80))
                    } else {
                        fadeIn(
                            tween(180, easing = KwhaleMotion.emphasizedDecelerate),
                        ) togetherWith fadeOut(
                            tween(110, easing = KwhaleMotion.emphasizedAccelerate),
                        )
                    }
                },
                modifier = Modifier.weight(1f),
                label = "trackMeta",
            ) { shown ->
                val canOpenCollection = !shown.albumRemoteId.isNullOrBlank() || !shown.artistRemoteId.isNullOrBlank()
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = shown.title,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Medium,
                        color = content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(
                            enabled = canOpenCollection,
                            onClickLabel = "Открыть альбом",
                        ) {
                            val albumId = shown.albumRemoteId
                            if (!albumId.isNullOrBlank()) onOpenAlbum(albumId)
                            else shown.artistRemoteId?.let(onOpenArtist)
                        },
                    )
                    Text(
                        text = shown.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(
                            enabled = clickableArtists.isNotEmpty(),
                            onClickLabel = "Открыть исполнителя",
                        ) {
                            when (clickableArtists.size) {
                                0 -> Unit
                                1 -> onOpenArtist(clickableArtists.first().id)
                                else -> artistPickerOpen = true
                            }
                        },
                    )
                }
            }

            IconButton(
                onClick = {
                    app.reactions.toggleDislike(
                        track = track,
                        surface = "player",
                        onChanged = { nowDisliked ->
                            if (nowDisliked && app.settings.skipOnDislike) app.player.next()
                        },
                        onError = ::showPlayerMsg,
                    )
                },
                modifier = Modifier.semantics {
                    stateDescription = if (disliked) "Скрыто" else "Не скрыто"
                },
            ) {
                Icon(
                    Icons.Outlined.ThumbDown,
                    contentDescription = "Скрыть из рекомендаций",
                    tint = if (disliked) accent else secondary,
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        stateDescription = if (liked) "В моей музыке" else "Не в моей музыке"
                    }
                    .clickable(
                        onClickLabel = if (liked) "Убрать из моей музыки" else "В мою музыку",
                    ) {
                        app.reactions.toggleLike(
                            track = track,
                            surface = "player",
                            onError = ::showPlayerMsg,
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (liked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = if (liked) "Убрать из моей музыки" else "В мою музыку",
                    tint = if (liked) accent else secondary,
                    modifier = Modifier
                        .size(26.dp)
                        .graphicsLayer {
                            val s = likedAnim.value
                            scaleX = s
                            scaleY = s
                        },
                )
            }
        }

        playbackError?.let { errMsg ->
            Spacer(Modifier.height(KwhaleSpacing.xs))
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(start = KwhaleSpacing.sm, end = KwhaleSpacing.xxs, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = errMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = { app.player.retryCurrent() }) {
                        Text("Повторить", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                    IconButton(onClick = { app.player.clearError() }) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Скрыть ошибку",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(KwhaleSpacing.sm))

        // ── progress (isolated leaf composable so PlayerScreen does not recompose at 4 Hz) ──
        PlayerSeekBar(
            trackId = track.id,
            positionFlow = app.player.position,
            fallbackDurationMs = state.durationMs,
            accent = accent,
            content = content,
            secondary = secondary,
            onSeek = app.player::seekTo,
        )

        Spacer(Modifier.height(KwhaleSpacing.md))

        // ── transport ────────────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val repeatDescription = when (state.repeatMode) {
                PlayerRepeatMode.OFF -> "Повтор: выключен"
                PlayerRepeatMode.ALL -> "Повтор: вся очередь"
                PlayerRepeatMode.ONE -> "Повтор: один трек"
            }
            IconButton(
                onClick = app.player::toggleRepeat,
                modifier = Modifier.semantics { stateDescription = repeatDescription },
            ) {
                Icon(
                    imageVector = if (state.repeatMode == PlayerRepeatMode.ONE) {
                        Icons.Rounded.RepeatOne
                    } else {
                        Icons.Rounded.Repeat
                    },
                    contentDescription = repeatDescription,
                    tint = if (state.repeatMode != PlayerRepeatMode.OFF) accent else content,
                )
            }
            IconButton(onClick = app.player::previous, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Rounded.SkipPrevious,
                    contentDescription = "Предыдущий",
                    tint = content,
                    modifier = Modifier.size(36.dp),
                )
            }
            val playInteraction = remember { MutableInteractionSource() }
            val playPressed by playInteraction.collectIsPressedAsState()
            val playScale by animateFloatAsState(
                targetValue = if (playPressed && !reducedMotion) 0.93f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "playPressScale",
            )
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .graphicsLayer {
                        scaleX = playScale
                        scaleY = playScale
                    }
                    .clip(CircleShape)
                    .background(if (isLight) content.copy(alpha = 0.12f) else MaterialTheme.colorScheme.inverseSurface)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        stateDescription = when {
                            state.isBuffering -> "Буферизация"
                            state.isPlaying -> "Играет"
                            else -> "Пауза"
                        }
                    }
                    .clickable(
                        interactionSource = playInteraction,
                        indication = LocalIndication.current,
                        onClickLabel = if (state.isPlaying) "Пауза" else "Играть",
                        onClick = app.player::toggle,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (state.isBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(64.dp),
                        strokeWidth = 2.5.dp,
                        color = accent,
                    )
                }
                AnimatedContent(
                    targetState = state.isPlaying,
                    transitionSpec = {
                        fadeIn(tween(120)) togetherWith fadeOut(tween(80))
                    },
                    label = "playPause",
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "Пауза" else "Играть",
                        tint = if (isLight) accent else MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            IconButton(onClick = app.player::next, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Rounded.SkipNext,
                    contentDescription = "Следующий",
                    tint = content,
                    modifier = Modifier.size(36.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(if (state.shuffle) accent.copy(alpha = 0.16f) else Color.Transparent)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        stateDescription = if (state.shuffle) "Включено" else "Выключено"
                    }
                    .clickable(
                        onClickLabel = "Перемешать",
                        onClick = app.player::toggleShuffle,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Shuffle,
                    contentDescription = "Перемешать",
                    tint = if (state.shuffle) accent else content,
                )
            }
        }
    }

    @Composable
    fun PlayerSecondaryActionsRow() {
        // ── secondary row: Текст (icon) | Цензура (1 клик) | Очередь | Ещё ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = KwhaleSpacing.xs),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (lyricsEnabled) {
                IconButton(onClick = onLyrics) {
                    Icon(
                        Icons.Rounded.Lyrics,
                        contentDescription = "Текст",
                        tint = content,
                    )
                }
            }
            IconButton(
                enabled = !censorshipBusy,
                onClick = {
                    app.reactions.reportCensorshipOneClick(
                        track = track,
                        positionMs = app.player.position.value.positionMs,
                        onAlreadyReported = {
                            scope.launch {
                                val res = snackbarHostState.showSnackbar(
                                    message = "Трек уже отмечен",
                                    actionLabel = "Комментарий",
                                    duration = SnackbarDuration.Long,
                                )
                                if (res == SnackbarResult.ActionPerformed) {
                                    censorshipDialogOpen = true
                                }
                            }
                        },
                        onSent = {
                            scope.launch {
                                val res = snackbarHostState.showSnackbar(
                                    message = "Отправлено на пересмотр",
                                    actionLabel = "Комментарий",
                                    duration = SnackbarDuration.Long,
                                )
                                if (res == SnackbarResult.ActionPerformed) {
                                    censorshipDialogOpen = true
                                }
                            }
                        },
                        onError = ::showPlayerMsg,
                    )
                },
                modifier = Modifier.semantics {
                    stateDescription = if (censorshipReported) "Отправлено на пересмотр" else "Не отправлено"
                },
            ) {
                if (censorshipBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = content,
                    )
                } else {
                    Icon(
                        imageVector = if (censorshipReported) Icons.Rounded.Flag else Icons.Outlined.Flag,
                        contentDescription = if (censorshipReported) {
                            "Отправлено на пересмотр (цензура)"
                        } else {
                            "Отправить на цензуру"
                        },
                        tint = if (censorshipReported) MaterialTheme.colorScheme.error else content,
                    )
                }
            }
            IconButton(onClick = onQueue) {
                Icon(
                    Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = "Очередь",
                    tint = content,
                )
            }
            IconButton(
                enabled = !loadingMenu,
                onClick = {
                    val id = track.remoteId
                    if (id == null) {
                        showPlayerMsg("Меню недоступно для локального файла")
                        return@IconButton
                    }
                    loadingMenu = true
                    scope.launch {
                        runCatching { app.api.track(id) }
                            .onSuccess {
                                loadingMenu = false
                                onMenu(it)
                            }
                            .onFailure {
                                loadingMenu = false
                                showPlayerMsg("Не удалось загрузить меню трека")
                            }
                    }
                },
            ) {
                if (loadingMenu) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = content,
                    )
                } else {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Ещё", tint = content)
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        val bgKey = track.coverUrl ?: track.title
        AnimatedContent(
            targetState = Triple(bgKey, track.coverUrl, track.title),
            contentKey = { it.first },
            transitionSpec = {
                fadeIn(tween(240, easing = KwhaleMotion.emphasizedDecelerate)) togetherWith
                    fadeOut(tween(160, easing = KwhaleMotion.emphasizedAccelerate))
            },
            label = "playerBackground",
            modifier = Modifier.fillMaxSize(),
        ) { (_, coverUrl, title) ->
            PlayerBackground(
                coverUrl = coverUrl,
                seed = title,
                isLight = isLight,
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            val boxMaxWidth = maxWidth
            val boxMaxHeight = maxHeight
            val isTwoPane = boxMaxWidth >= 600.dp || boxMaxWidth > boxMaxHeight
            if (isTwoPane) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = KwhaleSpacing.gutter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(KwhaleSpacing.xl),
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        PlayerArtworkCard(
                            modifier = Modifier.widthIn(
                                max = (boxMaxHeight * 0.78f).coerceAtLeast(180.dp).coerceAtMost(380.dp),
                            ),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        PlayerHeader()
                        Spacer(Modifier.height(KwhaleSpacing.sm))
                        PlayerPrimaryControls()
                        Spacer(Modifier.height(KwhaleSpacing.md))
                        PlayerSecondaryActionsRow()
                    }
                }
            } else {
                val maxArtworkWidth = (boxMaxHeight * 0.46f)
                    .coerceAtLeast(180.dp)
                    .coerceAtMost((boxMaxWidth - KwhaleSpacing.gutter * 2).coerceAtLeast(180.dp))
                val artworkHorizontalInset = ((boxMaxWidth - maxArtworkWidth) / 2f)
                    .coerceAtLeast(KwhaleSpacing.gutter)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = boxMaxHeight),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.padding(horizontal = KwhaleSpacing.gutter)) {
                                PlayerHeader()
                            }
                            Spacer(Modifier.height(KwhaleSpacing.sm))
                            PlayerArtworkCard(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalPadding = artworkHorizontalInset,
                            )
                            Spacer(Modifier.height(KwhaleSpacing.lg))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = KwhaleSpacing.gutter),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                PlayerPrimaryControls()
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = KwhaleSpacing.gutter)
                                .padding(top = KwhaleSpacing.md),
                        ) {
                            PlayerSecondaryActionsRow()
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = KwhaleSpacing.md, vertical = KwhaleSpacing.sm),
        )

        if (artistPickerOpen && clickableArtists.size > 1) {
            AlertDialog(
                onDismissRequest = { artistPickerOpen = false },
                title = { Text("Выберите исполнителя") },
                text = {
                    Column {
                        clickableArtists.forEach { credit ->
                            TextButton(
                                onClick = {
                                    artistPickerOpen = false
                                    onOpenArtist(credit.id)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = credit.name,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { artistPickerOpen = false }) { Text("Закрыть") }
                },
            )
        }

        if (censorshipDialogOpen) {
            var reason by remember(track.remoteId) { mutableStateOf("censored") }
            var comment by remember(track.remoteId) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { censorshipDialogOpen = false },
                title = { Text("Причина жалобы") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "censored" to "Цензура",
                            "wrong_version" to "Не та версия / slowed",
                            "bad_quality" to "Плохое качество",
                        ).forEach { (key, label) ->
                            FilterChip(
                                selected = reason == key,
                                onClick = { reason = key },
                                label = { Text(label) },
                            )
                        }
                        OutlinedTextField(
                            value = comment,
                            onValueChange = { comment = it },
                            label = { Text("Комментарий (необязательно)") },
                            singleLine = false,
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            censorshipDialogOpen = false
                            app.reactions.updateCensorshipReport(
                                track = track,
                                reason = reason,
                                comment = comment,
                                positionMs = app.player.position.value.positionMs,
                                onSaved = { showPlayerMsg("Комментарий сохранён") },
                                onError = ::showPlayerMsg,
                            )
                        },
                    ) { Text("Сохранить") }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                censorshipDialogOpen = false
                                app.reactions.cancelCensorshipReport(
                                    track = track,
                                    onCancelled = { showPlayerMsg("Заявка отменена") },
                                    onError = ::showPlayerMsg,
                                )
                            },
                        ) { Text("Отменить заявку", color = MaterialTheme.colorScheme.error) }
                        TextButton(onClick = { censorshipDialogOpen = false }) { Text("Закрыть") }
                    }
                },
            )
        }
    }
}

/**
 * Three-bar "playing" indicator.
 *
 * The player header used to be static text; a moving indicator makes the
 * paused/playing distinction readable at a glance.
 */
@Composable
private fun EqualizerIndicator(
    color: Color,
    modifier: Modifier = Modifier,
    bars: Int = 3,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    if (reducedMotion) {
        val staticFractions = remember(bars) { List(bars) { i -> if (i % 2 == 0) 0.55f else 0.9f } }
        Row(
            modifier = modifier.height(12.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            staticFractions.forEach { f ->
                Box(
                    Modifier
                        .width(2.5.dp)
                        .height((12f * f).dp)
                        .background(color, RoundedCornerShape(2.dp)),
                )
            }
        }
        return
    }
    val transition = rememberInfiniteTransition(label = "eq")
    Row(
        modifier = modifier.height(12.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        repeat(bars) { index ->
            val barFraction = transition.animateFloat(
                initialValue = 0.30f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 420 + index * 130,
                        easing = FastOutSlowInEasing,
                    ),
                    repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
                ),
                label = "eqBar$index",
            )
            Box(
                Modifier
                    .width(2.5.dp)
                    .height(12.dp)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        scaleY = barFraction.value
                    }
                    .background(color, RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
private fun PlayerSeekBar(
    trackId: Long,
    positionFlow: StateFlow<PlaybackPosition>,
    fallbackDurationMs: Long,
    accent: Color,
    content: Color,
    secondary: Color,
    onSeek: (Long) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val position by positionFlow.collectAsStateWithLifecycle()
    val durationMs = position.durationMs.takeIf { it > 0L } ?: fallbackDurationMs
    val progress = if (durationMs <= 0L) 0f else (position.positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val sliderAnim = remember(trackId) { Animatable(progress) }
    LaunchedEffect(progress, dragValue) {
        val dragging = dragValue
        if (dragging != null) {
            sliderAnim.snapTo(dragging.coerceIn(0f, 1f))
        } else {
            val delta = kotlin.math.abs(progress - sliderAnim.value)
            if (delta > 0.025f) {
                sliderAnim.animateTo(
                    targetValue = progress,
                    animationSpec = tween(durationMillis = 70, easing = FastOutSlowInEasing),
                )
            } else {
                sliderAnim.animateTo(
                    targetValue = progress,
                    animationSpec = tween(durationMillis = 240, easing = LinearEasing),
                )
            }
        }
    }

    val sliderValue = dragValue ?: sliderAnim.value
    Slider(
        value = sliderValue,
        onValueChange = { dragValue = it.coerceIn(0f, 1f) },
        onValueChangeFinished = {
            val finished = dragValue
            dragValue = null
            finished?.let { target ->
                val clamped = target.coerceIn(0f, 1f)
                scope.launch { sliderAnim.snapTo(clamped) }
                onSeek((clamped * durationMs).toLong())
            }
        },
        modifier = Modifier.fillMaxWidth(),
        thumb = {
            Box(
                Modifier
                    .size(20.dp)
                    .background(accent, CircleShape),
            )
        },
        colors = SliderDefaults.colors(
            activeTrackColor = accent,
            inactiveTrackColor = content.copy(alpha = 0.22f),
        ),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = formatVkTime(dragValue?.let { (it * durationMs).toLong() } ?: position.positionMs),
            style = MaterialTheme.typography.labelSmall,
            color = secondary,
        )
        Text(
            text = formatVkTime(durationMs),
            style = MaterialTheme.typography.labelSmall,
            color = secondary,
        )
    }
}

@Composable
private fun PlayerBackground(coverUrl: String?, seed: String, isLight: Boolean) {
    val gradient = remember(seed, isLight) { KwhaleCoverPalette.gradient(seed, dark = !isLight) }
    // The gradient plate is always painted: while the next cover is loading
    // the old one has already faded out, and a transparent layer would show
    // the window background for a second.
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(gradient)),
    ) {
        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(32.dp),
            )
        }
        // Scrim keeps text legible over any artwork brightness.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    if (isLight) MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                    else MaterialTheme.colorScheme.scrim.copy(alpha = 0.52f),
                ),
        )
    }
}

private fun formatVkTime(ms: Long): String {
    val total = (ms / 1000L).toInt().coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}