package org.dueattendant149.kwhale.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.design.rememberReducedMotionEnabled
import org.dueattendant149.kwhale.player.PlaybackPosition
import kotlin.math.abs

/**
 * Three-bar "playing" indicator.
 */
@Composable
internal fun EqualizerIndicator(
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
                    repeatMode = RepeatMode.Reverse,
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

/**
 * Continuous Material 3 media scrubber rendered purely in the Draw phase (Canvas)
 * so playback interpolation triggers 0 recompositions/sec.
 *
 * Geometry: seamless rounded track (4.dp resting, 5.dp dragging) with zero gap cutouts
 * and a sleek circular thumb (6.dp radius resting, 8.dp radius dragging).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayerSeekBar(
    trackId: Long,
    positionFlow: StateFlow<PlaybackPosition>,
    fallbackDurationMs: Long,
    accent: Color,
    content: Color,
    secondary: Color,
    onSeek: (Long) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotionEnabled()
    val positionState = positionFlow.collectAsStateWithLifecycle()
    val durationMs by remember(fallbackDurationMs) {
        derivedStateOf { positionState.value.durationMs.takeIf { it > 0L } ?: fallbackDurationMs }
    }
    val elapsedSec by remember(trackId) {
        derivedStateOf { (positionState.value.positionMs / 1000L).coerceAtLeast(0L) }
    }
    val targetProgress by remember(trackId, fallbackDurationMs) {
        derivedStateOf {
            val dur = positionState.value.durationMs.takeIf { it > 0L } ?: fallbackDurationMs
            if (dur <= 0L) 0f else (positionState.value.positionMs.toFloat() / dur).coerceIn(0f, 1f)
        }
    }

    var isDragging by remember(trackId) { mutableStateOf(false) }
    var dragFraction by remember(trackId) { mutableFloatStateOf(0f) }
    val sliderAnim = remember(trackId) { Animatable(targetProgress) }

    LaunchedEffect(targetProgress, isDragging) {
        if (!isDragging) {
            val delta = abs(targetProgress - sliderAnim.value)
            if (reducedMotion) {
                sliderAnim.snapTo(targetProgress)
            } else if (delta > 0.025f) {
                sliderAnim.animateTo(
                    targetValue = targetProgress,
                    animationSpec = tween(durationMillis = 70, easing = FastOutSlowInEasing),
                )
            } else {
                sliderAnim.animateTo(
                    targetValue = targetProgress,
                    animationSpec = tween(durationMillis = 240, easing = LinearEasing),
                )
            }
        }
    }

    val spatialSpec = if (reducedMotion) {
        snap()
    } else {
        MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    }
    val trackHeightState = animateDpAsState(
        targetValue = if (isDragging) 5.dp else 4.dp,
        animationSpec = spatialSpec,
        label = "trackHeight",
    )
    val thumbRadiusState = animateDpAsState(
        targetValue = if (isDragging) 8.dp else 6.dp,
        animationSpec = spatialSpec,
        label = "thumbRadius",
    )
    val surfaceColor = MaterialTheme.colorScheme.surface
    val inactiveTrackColor = remember(content) { content.copy(alpha = 0.18f) }

    val displayedSec by remember(trackId, fallbackDurationMs) {
        derivedStateOf {
            if (isDragging) {
                ((dragFraction * durationMs).toLong() / 1000L).coerceAtLeast(0L)
            } else {
                elapsedSec
            }
        }
    }
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .semantics {
                    contentDescription = "Позиция воспроизведения"
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = if (isDragging) dragFraction else targetProgress,
                        range = 0f..1f,
                    )
                    setProgress { value ->
                        val clamped = value.coerceIn(0f, 1f)
                        if (durationMs > 0L) {
                            scope.launch { sliderAnim.snapTo(clamped) }
                            onSeek((clamped * durationMs).toLong())
                            true
                        } else {
                            false
                        }
                    }
                }
                .pointerInput(trackId, durationMs) {
                    if (durationMs <= 0L) return@pointerInput
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        scope.launch { sliderAnim.snapTo(frac) }
                        onSeek((frac * durationMs).toLong())
                    }
                }
                .pointerInput(trackId, durationMs) {
                    if (durationMs <= 0L) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            dragFraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        },
                        onDragCancel = {
                            isDragging = false
                        },
                        onDragEnd = {
                            val clamped = dragFraction.coerceIn(0f, 1f)
                            isDragging = false
                            scope.launch { sliderAnim.snapTo(clamped) }
                            onSeek((clamped * durationMs).toLong())
                        },
                    )
                },
        ) {
            val cy = size.height / 2f
            val stroke = trackHeightState.value.toPx()
            val radius = thumbRadiusState.value.toPx()
            val trackStart = radius
            val trackEnd = (size.width - radius).coerceAtLeast(trackStart)
            val fraction = (if (isDragging) dragFraction else sliderAnim.value).coerceIn(0f, 1f)
            val thumbCx = trackStart + fraction * (trackEnd - trackStart)

            // Full continuous inactive track.
            drawLine(
                color = inactiveTrackColor,
                start = Offset(trackStart, cy),
                end = Offset(trackEnd, cy),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )

            // Seamless active track up to thumb center (no gap cutout).
            if (thumbCx > trackStart) {
                drawLine(
                    color = accent,
                    start = Offset(trackStart, cy),
                    end = Offset(thumbCx, cy),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }

            if (isDragging) {
                drawCircle(
                    color = surfaceColor,
                    radius = radius + 2.dp.toPx(),
                    center = Offset(thumbCx, cy),
                )
            }
            drawCircle(
                color = accent,
                radius = radius,
                center = Offset(thumbCx, cy),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val timeStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
            Text(
                text = formatVkTime(displayedSec * 1000L),
                style = timeStyle,
                color = secondary,
            )
            Text(
                text = formatVkTime(totalSec * 1000L),
                style = timeStyle,
                color = secondary,
            )
        }
    }
}

/**
 * Calm, unified full-screen Material 3 tonal surface for the player.
 * Eliminates dark blurred artwork stains bleeding beneath header and controls.
 */
@Composable
internal fun PlayerBackground() {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    )
}

internal fun formatVkTime(ms: Long): String {
    val total = (ms / 1000L).toInt().coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}
