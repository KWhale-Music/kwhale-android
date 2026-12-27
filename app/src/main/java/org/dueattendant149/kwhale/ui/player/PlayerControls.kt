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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.design.rememberReducedMotionEnabled
import org.dueattendant149.kwhale.player.PlaybackPosition
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Smooth 12-lobe Material 3 Expressive scalloped cookie shape that morphs cleanly
 * to a perfect circle when [morphProgress] approaches 0f.
 */
@Immutable
internal class CookieMorphShape(
    private val morphProgress: Float,
    private val lobes: Int = 12,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val minDim = minOf(size.width, size.height)
        val cx = size.width / 2f
        val cy = size.height / 2f
        val p = morphProgress.coerceIn(0f, 1f)
        val amp = p * 0.034f * minDim
        val baseR = 0.5f * minDim - amp
        val steps = 180
        val path = Path()
        for (i in 0 until steps) {
            val theta = (i.toDouble() / steps.toDouble()) * 2.0 * PI
            val r = baseR + amp * cos(lobes * theta).toFloat()
            val x = cx + r * cos(theta).toFloat()
            val y = cy + r * sin(theta).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }

    override fun equals(other: Any?): Boolean =
        other is CookieMorphShape && other.morphProgress == morphProgress && other.lobes == lobes

    override fun hashCode(): Int = 31 * morphProgress.hashCode() + lobes
}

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
 * Echo Music M3 straight continuous pill scrubber with a prominent round thumb ball,
 * rendered purely in the Draw phase (Canvas) so playback interpolation triggers
 * 0 recompositions/sec.
 *
 * Zero wavy line, zero vertical tick cutout.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayerSeekBar(
    trackId: Long,
    positionFlow: StateFlow<PlaybackPosition>,
    fallbackDurationMs: Long,
    activeColor: Color,
    inactiveColor: Color,
    timeColor: Color,
    onSeek: (Long) -> Unit,
    thumbBorderColor: Color = Color.Transparent,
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
        targetValue = if (isDragging) 10.dp else 8.dp,
        animationSpec = spatialSpec,
        label = "trackHeight",
    )
    val thumbRadiusState = animateDpAsState(
        targetValue = if (isDragging) 12.dp else 10.dp,
        animationSpec = spatialSpec,
        label = "thumbRadius",
    )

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
                .height(42.dp)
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
            val h = trackHeightState.value.toPx()
            val top = (size.height - h) / 2f
            val cy = size.height / 2f
            val r = h / 2f
            val corner = CornerRadius(r, r)
            val thumbR = thumbRadiusState.value.toPx()
            val borderPx = if (thumbBorderColor.alpha > 0f) 2.dp.toPx() else 0f
            val startX = thumbR + borderPx
            val endX = (size.width - thumbR - borderPx).coerceAtLeast(startX)
            val fraction = (if (isDragging) dragFraction else sliderAnim.value).coerceIn(0f, 1f)
            val thumbCx = startX + fraction * (endX - startX)

            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(startX, top),
                size = Size((endX - startX).coerceAtLeast(0f), h),
                cornerRadius = corner,
            )

            val activeW = (thumbCx - startX).coerceAtLeast(0f)
            if (activeW > 0.5f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(startX, top),
                    size = Size(activeW, h),
                    cornerRadius = corner,
                )
            }

            if (isDragging) {
                drawCircle(
                    color = activeColor.copy(alpha = 0.24f),
                    radius = thumbR + borderPx + 4.dp.toPx(),
                    center = Offset(thumbCx, cy),
                )
            }
            if (borderPx > 0f) {
                drawCircle(
                    color = thumbBorderColor,
                    radius = thumbR + borderPx,
                    center = Offset(thumbCx, cy),
                )
            }
            drawCircle(
                color = activeColor,
                radius = thumbR,
                center = Offset(thumbCx, cy),
            )
        }
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
            Text(
                text = formatVkTime(displayedSec * 1000L),
                style = timeStyle,
                color = timeColor,
            )
            Text(
                text = formatVkTime(totalSec * 1000L),
                style = timeStyle,
                color = timeColor,
            )
        }
    }
}

/**
 * PixelPlayer-style uniform tonal surface harmonized with the active cover art.
 * Zero blurred backdrop bleed and zero cover drop shadow.
 */
@Composable
internal fun PlayerBackground(color: Color) {
    Box(
        Modifier
            .fillMaxSize()
            .background(color),
    )
}

internal fun formatVkTime(ms: Long): String {
    val total = (ms / 1000L).toInt().coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}
