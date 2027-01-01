package org.dueattendant149.kwhale.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.design.KwhaleLoadingIndicator
import org.dueattendant149.kwhale.design.KwhaleMotion
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.rememberReducedMotionEnabled
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.player.PlaybackState
import org.dueattendant149.kwhale.player.RepeatMode as PlayerRepeatMode
import org.dueattendant149.kwhale.ui.components.ArtistPickerSheet
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.KwhaleSnackbarHost
import org.dueattendant149.kwhale.ui.components.queuePagerFlingBehavior
import org.dueattendant149.kwhale.ui.components.rememberSyncedQueuePagerState
import org.dueattendant149.kwhale.ui.player.CookieMorphShape
import org.dueattendant149.kwhale.ui.player.EqualizerIndicator
import org.dueattendant149.kwhale.ui.player.PlayerBackground
import org.dueattendant149.kwhale.ui.player.PlayerSeekBar
import org.dueattendant149.kwhale.ui.player.rememberPlayerPalette
import org.dueattendant149.kwhale.ui.sheets.CensorshipReportSheet
import kotlin.math.abs

/**
 * Full-screen player combining:
 * - PixelPlayer: cover presentation + uniform dynamic tonal palette extracted from cover art
 * - Echo Music M3: clean straight scrubber (no wavy line, no quality pill), connected reactions,
 *   12-lobe scalloped M3E Play/Pause morphing to circle, rounded-square Prev/Next + Shuffle/Repeat
 * - Rhythm: flush 4-segment connected bottom utility strip with live queue counter
 */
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

    val palette = rememberPlayerPalette(
        imageUrl = track.coverUrl,
        fallbackSeed = track.title,
    )

    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }

    val likedOverrides by app.reactions.likedOverrides.collectAsStateWithLifecycle()
    val dislikedOverrides by app.reactions.dislikedOverrides.collectAsStateWithLifecycle()
    val downloadStatuses by app.downloadObserver.statusesByRemoteId.collectAsStateWithLifecycle()
    val censorshipOverrides by app.reactions.censorshipOverrides.collectAsStateWithLifecycle()
    val censorshipInFlight by app.reactions.censorshipInFlight.collectAsStateWithLifecycle()
    val playbackError by app.player.playbackError.collectAsStateWithLifecycle()
    val serverConfig by app.serverConfigFlow.collectAsStateWithLifecycle()
    val lyricsEnabled = serverConfig?.features?.lyrics ?: true

    val trackKey = track.remoteId ?: track.id.toString()
    val isLocallyDownloaded = downloadStatuses[trackKey] is org.dueattendant149.kwhale.download.TrackDownloadStatus.Downloaded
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

    val queueList = remember(state.queue) { state.queue }.ifEmpty { listOf(track) }
    val activeQueueIndex = state.index.coerceIn(0, (queueList.size - 1).coerceAtLeast(0))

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
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Surface(
                    onClick = onClose,
                    shape = CircleShape,
                    color = palette.controlSurface,
                    contentColor = palette.onControlSurface,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Свернуть",
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "Сейчас играет",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state.isPlaying) {
                    Spacer(Modifier.width(8.dp))
                    EqualizerIndicator(color = palette.accent)
                }
            }
            Spacer(Modifier.width(12.dp))
            Surface(
                onClick = { onShare(track) },
                shape = RoundedCornerShape(14.dp),
                color = palette.controlSurface,
                contentColor = palette.onControlSurface,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.Share,
                        contentDescription = "Поделиться",
                        modifier = Modifier.size(19.dp),
                    )
                }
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
        val pagerState = rememberSyncedQueuePagerState(
            queueSize = queueList.size,
            activeIndex = activeQueueIndex,
            reducedMotion = reducedMotion,
            onSelectPage = app.player::jumpTo,
        )
        val playingScale by animateFloatAsState(
            targetValue = if (state.isPlaying || reducedMotion) 1f else 0.95f,
            animationSpec = if (reducedMotion) snap() else KwhaleMotion.springy(),
            label = "artworkPlayingScale",
        )

        Box(modifier = modifier) {
            HorizontalPager(
                state = pagerState,
                flingBehavior = queuePagerFlingBehavior(pagerState),
                userScrollEnabled = swipeEnabled && queueList.size > 1,
                beyondViewportPageCount = 1,
                contentPadding = PaddingValues(horizontal = horizontalPadding),
                pageSpacing = 14.dp,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val pageTrack = queueList.getOrNull(page) ?: track
                val isActivePage = page == activeQueueIndex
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
                            val swipeScale = if (reducedMotion) 1f else 1f - 0.045f * dist
                            val s = swipeScale * if (isActivePage) playingScale else 1f
                            scaleX = s
                            scaleY = s
                            alpha = 1f - 0.14f * dist
                            shadowElevation = 0f
                            this.shape = shape
                            clip = true
                        },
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
            targetValue = if (disliked) palette.activeChipSurface else palette.controlSurface,
            animationSpec = if (reducedMotion) snap() else tween(220, easing = KwhaleMotion.emphasized),
            label = "dislikeBg",
        )
        val dislikeTint by animateColorAsState(
            targetValue = if (disliked) palette.onActiveChipSurface else palette.onControlSurface,
            animationSpec = if (reducedMotion) snap() else tween(220, easing = KwhaleMotion.emphasized),
            label = "dislikeTint",
        )
        val likeBg by animateColorAsState(
            targetValue = if (liked) palette.activeChipSurface else palette.controlSurface,
            animationSpec = if (reducedMotion) snap() else tween(220, easing = KwhaleMotion.emphasized),
            label = "likeBg",
        )
        val likeTint by animateColorAsState(
            targetValue = when {
                isLocallyDownloaded -> if (likeBg.luminance() > 0.4f) Color(0xFF146C43) else Color(0xFF6EE7B7)
                liked -> palette.onActiveChipSurface
                else -> palette.onControlSurface
            },
            animationSpec = if (reducedMotion) snap() else tween(220, easing = KwhaleMotion.emphasized),
            label = "likeTint",
        )

        // ── title / connected reaction pill pair (Echo Music M3) ──────────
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
                        style = MaterialTheme.typography.headlineSmallEmphasized.copy(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.3).sp,
                        ),
                        color = palette.onBackground,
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
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = shown.artist,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                        color = palette.onBackgroundMuted,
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

            Spacer(Modifier.width(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(
                    modifier = Modifier
                        .width(46.dp)
                        .height(44.dp)
                        .clip(
                            RoundedCornerShape(
                                topStart = 22.dp,
                                bottomStart = 22.dp,
                                topEnd = 8.dp,
                                bottomEnd = 8.dp,
                            ),
                        )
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
                        tint = dislikeTint,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .width(46.dp)
                        .height(44.dp)
                        .clip(
                            RoundedCornerShape(
                                topStart = 8.dp,
                                bottomStart = 8.dp,
                                topEnd = 22.dp,
                                bottomEnd = 22.dp,
                            ),
                        )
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
                        tint = likeTint,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                val s = likedAnim.value
                                scaleX = s
                                scaleY = s
                            },
                    )
                }
            }
        }

        playbackError?.let { errMsg ->
            Spacer(Modifier.height(KwhaleSpacing.xs))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.errorSurface,
                contentColor = palette.onErrorSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(start = KwhaleSpacing.sm, end = KwhaleSpacing.xxs, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = errMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onErrorSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = { app.player.retryCurrent() }) {
                        Text("Повторить", color = palette.onErrorSurface)
                    }
                    IconButton(onClick = { app.player.clearError() }) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Скрыть ошибку",
                            tint = palette.onErrorSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // ── straight continuous pill scrubber with round thumb ball ────────
        PlayerSeekBar(
            trackId = track.id,
            positionFlow = app.player.position,
            fallbackDurationMs = state.durationMs,
            activeColor = palette.trackActive,
            inactiveColor = palette.trackInactive,
            timeColor = palette.onBackgroundMuted,
            onSeek = app.player::seekTo,
            thumbBorderColor = palette.background,
        )

        Spacer(Modifier.height(22.dp))

        // ── Echo + Shuffle/Repeat 5-button transport (commanding proportions) ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(if (state.shuffle) palette.activeChipSurface else Color.Transparent)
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
                    tint = if (state.shuffle) palette.onActiveChipSurface else palette.onBackgroundMuted,
                    modifier = Modifier.size(21.dp),
                )
            }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = palette.controlSurface,
                contentColor = palette.onControlSurface,
                modifier = Modifier.width(68.dp).height(64.dp),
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
            val cookieMorph by animateFloatAsState(
                targetValue = if (state.isPlaying) 1f else 0f,
                animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "cookieMorph",
            )
            val playScaleState = animateFloatAsState(
                targetValue = if (playPressed && !reducedMotion) 0.94f else 1f,
                animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "playPressScale",
            )
            val cookieShape = remember(cookieMorph) { CookieMorphShape(cookieMorph) }

            Box(
                modifier = Modifier
                    .size(88.dp)
                    .graphicsLayer {
                        val s = playScaleState.value
                        scaleX = s
                        scaleY = s
                    }
                    .clip(cookieShape)
                    .background(palette.accent)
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
                    KwhaleLoadingIndicator(
                        size = 30.dp,
                        color = palette.onAccent,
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
                            tint = palette.onAccent,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = palette.controlSurface,
                contentColor = palette.onControlSurface,
                modifier = Modifier.width(68.dp).height(64.dp),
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

            val repeatDescription = when (state.repeatMode) {
                PlayerRepeatMode.OFF -> "Повтор: выключен"
                PlayerRepeatMode.ALL -> "Повтор: вся очередь"
                PlayerRepeatMode.ONE -> "Повтор: один трек"
            }
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        if (state.repeatMode != PlayerRepeatMode.OFF) palette.activeChipSurface
                        else Color.Transparent,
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
                        palette.onActiveChipSurface
                    } else {
                        palette.onBackgroundMuted
                    },
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }

    @Composable
    fun PlayerSecondaryActionsRow() {
        val queueLabel = if (queueList.isNotEmpty()) "${activeQueueIndex + 1} / ${queueList.size}" else "Очередь"
        val outerStartShape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 10.dp, bottomEnd = 10.dp)
        val midShape = RoundedCornerShape(10.dp)
        val outerEndShape = RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp, topEnd = 24.dp, bottomEnd = 24.dp)

        // Flush 4-segment connected bottom utility strip (Rhythm)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (lyricsEnabled) {
                RhythmStripIconSegment(
                    icon = Icons.Rounded.Lyrics,
                    contentDescription = "Текст",
                    shape = outerStartShape,
                    containerColor = palette.stripSurface,
                    contentColor = palette.onStripSurface,
                    onClick = onLyrics,
                    modifier = Modifier.width(52.dp).fillMaxHeight(),
                )
            }
            RhythmStripLabelSegment(
                icon = if (censorshipReported) Icons.Rounded.Flag else Icons.Outlined.Flag,
                label = if (censorshipReported) "В работе" else "Цензура",
                shape = if (lyricsEnabled) midShape else outerStartShape,
                containerColor = if (censorshipReported) palette.activeChipSurface else palette.stripSurface,
                contentColor = if (censorshipReported) palette.onActiveChipSurface else palette.onStripSurface,
                busy = censorshipBusy,
                onClick = { censorshipSheetOpen = true },
                modifier = Modifier
                    .weight(1.1f)
                    .fillMaxHeight()
                    .semantics {
                        stateDescription = if (censorshipReported) "Отправлено на пересмотр" else "Не отправлено"
                    },
            )
            RhythmStripLabelSegment(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = queueLabel,
                shape = midShape,
                containerColor = palette.stripSurface,
                contentColor = palette.onStripSurface,
                tabularNums = true,
                onClick = onQueue,
                modifier = Modifier
                    .weight(1.2f)
                    .fillMaxHeight(),
            )
            RhythmStripIconSegment(
                icon = Icons.Rounded.MoreVert,
                contentDescription = "Ещё",
                shape = outerEndShape,
                containerColor = palette.stripSurface,
                contentColor = palette.onStripSurface,
                busy = loadingMenu,
                onClick = {
                    if (loadingMenu) return@RhythmStripIconSegment
                    val id = track.remoteId
                    if (id == null) {
                        showPlayerMsg("Меню недоступно для локального файла")
                        return@RhythmStripIconSegment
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
                modifier = Modifier.width(52.dp).fillMaxHeight(),
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
        PlayerBackground(color = palette.background)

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
                        Spacer(Modifier.height(KwhaleSpacing.lg))
                        PlayerSecondaryActionsRow()
                    }
                }
            } else {
                val maxArtworkWidth = (boxMaxWidth - KwhaleSpacing.gutter * 2)
                    .coerceAtLeast(220.dp)
                    .coerceAtMost(boxMaxHeight * 0.48f)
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
                            .heightIn(min = boxMaxHeight)
                            .padding(bottom = KwhaleSpacing.xs),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.padding(horizontal = KwhaleSpacing.gutter)) {
                            PlayerHeader()
                        }
                        PlayerArtworkCard(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalPadding = artworkHorizontalInset,
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = KwhaleSpacing.gutter),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PlayerPrimaryControls()
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = KwhaleSpacing.gutter),
                        ) {
                            PlayerSecondaryActionsRow()
                        }
                    }
                }
            }
        }

        KwhaleSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )

        if (artistPickerOpen && clickableArtists.size > 1) {
            ArtistPickerSheet(
                artists = clickableArtists.map { it.id to it.name },
                onSelect = onOpenArtist,
                onDismiss = { artistPickerOpen = false },
            )
        }

        if (censorshipSheetOpen) {
            val draft = app.reactions.censorshipDraft(track.remoteId)
            CensorshipReportSheet(
                title = track.title,
                artist = track.artist,
                coverUrl = track.coverUrl,
                seed = track.title,
                alreadyReported = censorshipReported,
                busy = censorshipBusy,
                initialReason = draft?.reason ?: "censored",
                initialComment = draft?.comment ?: "",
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
private fun RhythmStripIconSegment(
    icon: ImageVector,
    contentDescription: String,
    shape: RoundedCornerShape,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
) {
    Surface(
        onClick = onClick,
        enabled = !busy,
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (busy) {
                KwhaleLoadingIndicator(size = 18.dp, color = contentColor)
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun RhythmStripLabelSegment(
    icon: ImageVector,
    label: String,
    shape: RoundedCornerShape,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tabularNums: Boolean = false,
    busy: Boolean = false,
) {
    Surface(
        onClick = onClick,
        enabled = !busy,
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (busy) {
                KwhaleLoadingIndicator(size = 16.dp, color = contentColor)
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = if (tabularNums) "tnum" else null,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
