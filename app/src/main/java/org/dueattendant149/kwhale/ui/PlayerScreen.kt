package org.dueattendant149.kwhale.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.design.KwhaleMotion
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.rememberReducedMotionEnabled
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.player.PlaybackState
import org.dueattendant149.kwhale.player.RepeatMode as PlayerRepeatMode
import org.dueattendant149.kwhale.ui.components.ArtistPickerSheet
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.queuePagerFlingBehavior
import org.dueattendant149.kwhale.ui.components.rememberSyncedQueuePagerState
import org.dueattendant149.kwhale.ui.player.EqualizerIndicator
import org.dueattendant149.kwhale.ui.player.PlayerBackground
import org.dueattendant149.kwhale.ui.player.PlayerSeekBar
import org.dueattendant149.kwhale.ui.sheets.CensorshipReportSheet
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotionEnabled()

    val content = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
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
    var censorshipSheetOpen by remember(track.remoteId) { mutableStateOf(false) }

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
        val shape = RoundedCornerShape(24.dp)
        val swipeEnabled = app.settings.artworkSwipeEnabled
        val queue = remember(state.queue) { state.queue }.ifEmpty { listOf(track) }
        val activeIndex = state.index.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        val pagerState = rememberSyncedQueuePagerState(
            queueSize = queue.size,
            activeIndex = activeIndex,
            reducedMotion = reducedMotion,
            onSelectPage = app.player::jumpTo,
        )
        val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)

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
                            alpha = 1f - 0.14f * dist
                            shadowElevation = 0f
                            this.shape = shape
                            clip = true
                        }
                        .border(BorderStroke(1.dp, borderColor), shape),
                    shape = shape,
                    iconSize = 64,
                    decodeSizeDp = 360.dp,
                    seed = pageTrack.title,
                )
            }
        }
    }

    @Composable
    fun PlayerPrimaryControls() {
        val dislikeBg by animateColorAsState(
            targetValue = if (disliked) MaterialTheme.colorScheme.errorContainer else Color.Transparent,
            animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "dislikeBg",
        )
        val likeBg by animateColorAsState(
            targetValue = if (liked) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "likeBg",
        )

        // ── title / symmetrical reactions ─────────────────────────────────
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
                        style = MaterialTheme.typography.headlineSmallEmphasized,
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
                        text = listOfNotNull(shown.artist, shown.album?.takeIf { it.isNotBlank() }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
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

            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(dislikeBg)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        stateDescription = if (disliked) "Скрыто" else "Не скрыто"
                    }
                    .clickable(onClickLabel = "Скрыть из рекомендаций") {
                        app.reactions.toggleDislike(
                            track = track,
                            surface = "player",
                            onChanged = { nowDisliked ->
                                if (nowDisliked && app.settings.skipOnDislike) app.player.next()
                            },
                            onError = ::showPlayerMsg,
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (disliked) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown,
                    contentDescription = "Скрыть из рекомендаций",
                    tint = if (disliked) MaterialTheme.colorScheme.error else secondary,
                    modifier = Modifier.size(22.dp),
                )
            }

            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(likeBg)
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
                        .size(24.dp)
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
                color = MaterialTheme.colorScheme.errorContainer,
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

        // ── continuous M3 scrubber (Draw-phase Canvas, 0 recompositions/sec) ──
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

        // ── harmonious transport (CircleShape secondary controls + morphing hero primary) ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val repeatDescription = when (state.repeatMode) {
                PlayerRepeatMode.OFF -> "Повтор: выключен"
                PlayerRepeatMode.ALL -> "Повтор: вся очередь"
                PlayerRepeatMode.ONE -> "Повтор: один трек"
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (state.repeatMode != PlayerRepeatMode.OFF) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            Color.Transparent
                        },
                    )
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        stateDescription = repeatDescription
                    }
                    .clickable(
                        onClickLabel = repeatDescription,
                        onClick = app.player::toggleRepeat,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (state.repeatMode == PlayerRepeatMode.ONE) {
                        Icons.Rounded.RepeatOne
                    } else {
                        Icons.Rounded.Repeat
                    },
                    contentDescription = repeatDescription,
                    tint = if (state.repeatMode != PlayerRepeatMode.OFF) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        secondary
                    },
                )
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(52.dp),
                onClick = app.player::previous,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = "Предыдущий",
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            val playInteraction = remember { MutableInteractionSource() }
            val playPressed by playInteraction.collectIsPressedAsState()
            val spatialSpec = if (reducedMotion) {
                snap<Dp>()
            } else {
                MaterialTheme.motionScheme.fastSpatialSpec()
            }
            val playCorner by animateDpAsState(
                targetValue = if (state.isPlaying) 22.dp else 34.dp,
                animationSpec = spatialSpec,
                label = "playCornerMorph",
            )
            val playScaleState = animateFloatAsState(
                targetValue = if (playPressed && !reducedMotion) 0.94f else 1f,
                animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "playPressScale",
            )
            Box(
                modifier = Modifier
                    .width(84.dp)
                    .height(68.dp)
                    .graphicsLayer {
                        val s = playScaleState.value
                        scaleX = s
                        scaleY = s
                    }
                    .clip(RoundedCornerShape(playCorner))
                    .background(MaterialTheme.colorScheme.primary)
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
                    org.dueattendant149.kwhale.design.KwhaleLoadingIndicator(
                        size = 32.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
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
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(52.dp),
                onClick = app.player::next,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = "Следующий",
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (state.shuffle) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            Color.Transparent
                        },
                    )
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
                    tint = if (state.shuffle) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        secondary
                    },
                )
            }
        }
    }

    @Composable
    fun PlayerSecondaryActionsRow() {
        // Unified utility actions directly on the player surface (no detached pill container).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = KwhaleSpacing.xs),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (lyricsEnabled) {
                PlayerUtilityAction(
                    icon = Icons.Rounded.Lyrics,
                    label = "Текст",
                    tint = secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onLyrics,
                )
            }
            PlayerUtilityAction(
                icon = if (censorshipReported) Icons.Rounded.Flag else Icons.Outlined.Flag,
                label = "Цензура",
                tint = if (censorshipReported) MaterialTheme.colorScheme.error else secondary,
                busy = censorshipBusy,
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        stateDescription = if (censorshipReported) "Отправлено на пересмотр" else "Не отправлено"
                    },
                onClick = { censorshipSheetOpen = true },
            )
            PlayerUtilityAction(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = "Очередь",
                tint = secondary,
                modifier = Modifier.weight(1f),
                onClick = onQueue,
            )
            PlayerUtilityAction(
                icon = Icons.Rounded.MoreVert,
                label = "Ещё",
                tint = secondary,
                busy = loadingMenu,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (loadingMenu) return@PlayerUtilityAction
                    val id = track.remoteId
                    if (id == null) {
                        showPlayerMsg("Меню недоступно для локального файла")
                        return@PlayerUtilityAction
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
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
        PlayerBackground()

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
            ArtistPickerSheet(
                artists = clickableArtists.map { it.id to it.name },
                onSelect = onOpenArtist,
                onDismiss = { artistPickerOpen = false },
            )
        }

        if (censorshipSheetOpen) {
            CensorshipReportSheet(
                title = track.title,
                artist = track.artist,
                coverUrl = track.coverUrl,
                seed = track.title,
                alreadyReported = censorshipReported,
                busy = censorshipBusy,
                onSubmit = { reason, comment ->
                    if (track.remoteId.isNullOrBlank()) {
                        censorshipSheetOpen = false
                        showPlayerMsg("Локальный трек не связан с каталогом сервера")
                        return@CensorshipReportSheet
                    }
                    censorshipSheetOpen = false
                    app.reactions.updateCensorshipReport(
                        track = track,
                        reason = reason,
                        comment = comment,
                        positionMs = app.player.position.value.positionMs,
                        onSaved = {
                            showPlayerMsg(
                                if (censorshipReported) "Комментарий сохранён"
                                else "Отправлено на пересмотр",
                            )
                        },
                        onError = ::showPlayerMsg,
                    )
                },
                onCancelReport = if (censorshipReported) {
                    {
                        censorshipSheetOpen = false
                        app.reactions.cancelCensorshipReport(
                            track = track,
                            onCancelled = { showPlayerMsg("Заявка отменена") },
                            onError = ::showPlayerMsg,
                        )
                    }
                } else {
                    null
                },
                onDismiss = { censorshipSheetOpen = false },
            )
        }
    }
}

@Composable
private fun PlayerUtilityAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = !busy, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.dp,
                color = tint,
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
