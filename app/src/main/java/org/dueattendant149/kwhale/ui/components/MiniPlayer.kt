package org.dueattendant149.kwhale.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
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
                .height(2.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = Color.Transparent,
        )
        return
    }
    val position by positionFlow.collectAsStateWithLifecycle()
    // The player emits position at 4 Hz; animate between ticks so the
    // hairline does not visibly jump. Isolated here so MiniPlayer does not recompose.
    val animatedProgress by animateFloatAsState(
        targetValue = position.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 240, easing = LinearEasing),
        label = "miniProgress",
    )
    LinearProgressIndicator(
        progress = { animatedProgress },
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = Color.Transparent,
    )
}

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
            ) + fadeIn(tween(180))
        },
        exit = if (reducedMotion) {
            fadeOut()
        } else {
            slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(180, easing = KwhaleMotion.emphasizedAccelerate),
            ) + fadeOut(tween(140))
        },
    ) {
        val pillShape = MaterialTheme.shapes.extraLarge
        Surface(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .padding(horizontal = KwhaleSpacing.xs, vertical = KwhaleSpacing.xxs)
                .clip(pillShape)
                .semantics {
                    contentDescription = "Открыть плеер: ${displayTrack.title}, ${displayTrack.artist}"
                },
            shape = pillShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            ),
            shadowElevation = 8.dp,
        ) {
            Column {
                MiniPlayerProgressBar(
                    positionFlow = positionFlow,
                    isBuffering = isBuffering,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .padding(end = KwhaleSpacing.xs),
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
                                .padding(horizontal = KwhaleSpacing.xs)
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
                                modifier = Modifier.size(46.dp),
                                shape = RoundedCornerShape(10.dp),
                                iconSize = 18,
                                seed = pageTrack.title,
                            )
                            Spacer(Modifier.width(KwhaleSpacing.sm))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = pageTrack.title,
                                    style = MaterialTheme.typography.titleSmall,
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
                    IconButton(onClick = onToggle) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Пауза" else "Играть",
                        )
                    }
                    IconButton(onClick = onNext) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Следующий")
                    }
                }
            }
        }
    }
}
