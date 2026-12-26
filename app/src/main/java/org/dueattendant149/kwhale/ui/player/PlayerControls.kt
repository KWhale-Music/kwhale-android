package org.dueattendant149.kwhale.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.design.KwhaleCoverPalette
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

@OptIn(ExperimentalMaterial3Api::class)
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
            val delta = abs(progress - sliderAnim.value)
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
internal fun PlayerBackground(coverUrl: String?, seed: String, isLight: Boolean) {
    val gradient = remember(seed, isLight) { KwhaleCoverPalette.gradient(seed, dark = !isLight) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(gradient)),
    ) {
        if (!coverUrl.isNullOrBlank()) {
            val context = LocalContext.current
            val smallUrl = remember(coverUrl) {
                if (coverUrl.contains("/images/") && coverUrl.contains("size=lg")) {
                    coverUrl.replace("size=lg", "size=sm")
                } else {
                    coverUrl
                }
            }
            val request = remember(smallUrl) {
                ImageRequest.Builder(context)
                    .data(smallUrl)
                    .size(128)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(32.dp),
            )
        }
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

internal fun formatVkTime(ms: Long): String {
    val total = (ms / 1000L).toInt().coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}
