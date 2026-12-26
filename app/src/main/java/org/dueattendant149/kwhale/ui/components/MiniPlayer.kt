package org.dueattendant149.kwhale.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import org.dueattendant149.kwhale.design.KwhaleMotion
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.model.Track as UiTrack
import org.dueattendant149.kwhale.player.PlaybackPosition
import kotlin.math.abs

@Composable
internal fun MiniPlayerProgressBar(
    positionFlow: StateFlow<PlaybackPosition>,
    isBuffering: Boolean,
) {
    if (isBuffering) {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        )
        return
    }
    val position by positionFlow.collectAsStateWithLifecycle()
    // Draw-phase read via progress lambda => 0 recompositions/sec during interpolation.
    val animatedProgressState = animateFloatAsState(
        targetValue = position.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 240, easing = LinearEasing),
        label = "miniProgress",
    )
    LinearProgressIndicator(
        progress = { animatedProgressState.value },
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MiniPlayer(
    visible: MutableTransitionState<Boolean>,
    track: UiTrack?,
    queue: List<UiTrack>,
    activeIndex: Int,
    isPlaying: Boolean,
    isBuffering: Boolean,
    positionFlow: StateFlow<PlaybackPosition>,
    reducedMotion: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onJumpTo: (Int) -> Unit,
) {
    val displayTrack = track ?: return
    val safeQueue = remember(queue) { queue }.ifEmpty { listOf(displayTrack) }
    val safeActive = activeIndex.coerceIn(0, (safeQueue.size - 1).coerceAtLeast(0))
    val pagerState = rememberSyncedQueuePagerState(
        queueSize = safeQueue.size,
        activeIndex = safeActive,
        reducedMotion = reducedMotion,
        onSelectPage = onJumpTo,
    )

    val playCorner by animateDpAsState(
        targetValue = if (isPlaying) 12.dp else 20.dp,
        animationSpec = if (reducedMotion) {
            androidx.compose.animation.core.snap()
        } else {
            MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
        },
        label = "miniPlayCorner",
    )

    AnimatedVisibility(
        visibleState = visible,
        enter = if (reducedMotion) {
            fadeIn()
        } else {
            slideInVertically(
                initialOffsetY = { it },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) + fadeIn(tween(160))
        },
        exit = if (reducedMotion) {
            fadeOut()
        } else {
            slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(160, easing = KwhaleMotion.emphasizedAccelerate),
            ) + fadeOut(tween(120))
        },
    ) {
        // Concentric M3 Expressive card: 20.dp outer, 8.dp padding => 12.dp cover radius.
        val cardShape = RoundedCornerShape(20.dp)
        Surface(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .padding(horizontal = KwhaleSpacing.sm, vertical = KwhaleSpacing.xxs)
                .clip(cardShape)
                .pointerInput(onOpen) {
                    var totalDrag = 0f
                    detectVerticalDragGestures(
                        onDragStart = { totalDrag = 0f },
                        onVerticalDrag = { _, dragAmount ->
                            totalDrag += dragAmount
                            if (totalDrag < -36f) {
                                totalDrag = 0f
                                onOpen()
                            }
                        },
                    )
                }
                .semantics {
                    contentDescription = "Открыть плеер: ${displayTrack.title}, ${displayTrack.artist}"
                },
            shape = cardShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 3.dp,
            shadowElevation = 6.dp,
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .padding(start = 8.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HorizontalPager(
                        state = pagerState,
                        flingBehavior = queuePagerFlingBehavior(pagerState),
                        userScrollEnabled = safeQueue.size > 1,
                        beyondViewportPageCount = 1,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) { page ->
                        val pageTrack = safeQueue.getOrNull(page) ?: displayTrack
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(onClickLabel = "Открыть плеер", onClick = onOpen)
                                .padding(end = KwhaleSpacing.xs)
                                .graphicsLayer {
                                    val dist = abs(
                                        (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction,
                                    ).coerceIn(0f, 1f)
                                    alpha = 1f - 0.3f * dist
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CoverArt(
                                imageUrl = pageTrack.coverUrl,
                                modifier = Modifier.size(44.dp),
                                shape = RoundedCornerShape(12.dp),
                                iconSize = 18,
                                decodeSizeDp = 64.dp,
                                seed = pageTrack.title,
                            )
                            Spacer(Modifier.width(KwhaleSpacing.sm))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = pageTrack.title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = pageTrack.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(playCorner))
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable(
                                onClickLabel = if (isPlaying) "Пауза" else "Играть",
                                onClick = onToggle,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Пауза" else "Играть",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Следующий",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                MiniPlayerProgressBar(
                    positionFlow = positionFlow,
                    isBuffering = isBuffering,
                )
            }
        }
    }
}
