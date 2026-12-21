package org.dueattendant149.kwhale.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Material 3 Expressive morphing loading indicator replacing full-screen skeletons. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KwhaleLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        LoadingIndicator(
            modifier = Modifier.size(size),
            color = color,
        )
    }
}

/** Full-viewport centered expressive loader without double status-bar padding. */
@Composable
fun KwhaleCenteredLoading(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        KwhaleLoadingIndicator(size = size, color = color)
    }
}

private fun fnvHash(seed: String): Int {
    var h = -0x7ee3623b
    for (ch in seed.ifBlank { "kwhale" }) {
        h = h xor ch.code
        h *= 0x01000193
    }
    return abs(if (h == Int.MIN_VALUE) 0 else h)
}

private class SeededRng(seed: Int) {
    private var state: Long = (seed.toLong() and 0xFFFFFFFFL) xor 0x5DEECE66DL

    fun nextFloat(): Float {
        state = (state * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1)
        return ((state ushr 24) and 0xFFFFFFL).toFloat() / 0x1000000L.toFloat()
    }

    fun range(min: Float, max: Float): Float = min + (max - min) * nextFloat()
}

/**
 * Deterministic procedural abstract artwork drawn with Compose [Canvas].
 * Four archetypes chosen by hash: Aura/Mesh, Bauhaus/Swiss, Vinyl/Ripples, Fluid Waves.
 */
@Composable
fun ProceduralCoverArt(
    seed: String,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = remember(seed, dark) {
        val h = fnvHash(seed)
        val baseHue = (h % 360).toFloat()
        val accentHue = (baseHue + 42f + (h / 7 % 110)) % 360f
        val thirdHue = (baseHue + 190f + (h / 13 % 60)) % 360f
        if (dark) {
            listOf(
                Color.hsl(baseHue, 0.36f, 0.14f),
                Color.hsl(baseHue, 0.56f, 0.42f),
                Color.hsl(accentHue, 0.62f, 0.52f),
                Color.hsl(thirdHue, 0.48f, 0.36f),
            )
        } else {
            listOf(
                Color.hsl(baseHue, 0.40f, 0.90f),
                Color.hsl(baseHue, 0.62f, 0.68f),
                Color.hsl(accentHue, 0.65f, 0.58f),
                Color.hsl(thirdHue, 0.50f, 0.72f),
            )
        }
    }
    val hashVal = remember(seed) { fnvHash(seed) }
    val archetype = hashVal % 4

    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height
                val minDim = minOf(w, h)
                if (w <= 0f || h <= 0f) {
                    return@drawWithCache onDrawBehind { }
                }
                val rng = SeededRng(hashVal)
                val bgBrush = Brush.linearGradient(
                    colors = listOf(palette[0], palette[1].copy(alpha = 0.85f)),
                    start = Offset.Zero,
                    end = Offset(w, h),
                )
                when (archetype) {
                    0 -> {
                        val blobs = List(4) { i ->
                            val cx = rng.range(0.12f, 0.88f) * w
                            val cy = rng.range(0.12f, 0.88f) * h
                            val rad = rng.range(0.45f, 0.85f) * minDim
                            val c = palette[(i % 3) + 1]
                            Triple(
                                Offset(cx, cy),
                                rad,
                                Brush.radialGradient(
                                    colors = listOf(c.copy(alpha = 0.68f), c.copy(alpha = 0f)),
                                    center = Offset(cx, cy),
                                    radius = rad,
                                ),
                            )
                        }
                        val dotColor = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
                        val step = (minDim / 9f).coerceAtLeast(6f)
                        val dots = mutableListOf<Offset>()
                        var y = step * 0.5f
                        while (y < h) {
                            var x = step * 0.5f
                            while (x < w) {
                                if (rng.nextFloat() > 0.35f) dots.add(Offset(x, y))
                                x += step
                            }
                            y += step
                        }
                        val dotRad = (minDim * 0.012f).coerceAtLeast(1f)
                        onDrawBehind {
                            drawRect(brush = bgBrush)
                            for ((center, rad, brush) in blobs) {
                                drawCircle(brush = brush, radius = rad, center = center)
                            }
                            for (pt in dots) {
                                drawCircle(dotColor, radius = dotRad, center = pt)
                            }
                        }
                    }

                    1 -> {
                        val deg = rng.range(-18f, 18f)
                        val rectTopLeft = Offset(w * rng.range(-0.15f, 0.35f), h * rng.range(0.05f, 0.45f))
                        val rectSize = Size(w * rng.range(0.55f, 0.85f), h * rng.range(0.28f, 0.52f))
                        val rectRadius = CornerRadius(minDim * 0.08f, minDim * 0.08f)
                        val circleRad = minDim * rng.range(0.24f, 0.36f)
                        val circleCenter = Offset(w * rng.range(0.22f, 0.78f), h * rng.range(0.22f, 0.78f))
                        val startAngle = rng.range(0f, 180f)
                        val sweepAngle = rng.range(110f, 210f)
                        val arcColor = if (dark) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.14f)
                        val arcStroke = Stroke(width = (minDim * 0.05f).coerceAtLeast(2f))
                        onDrawBehind {
                            drawRect(brush = bgBrush)
                            rotate(degrees = deg, pivot = Offset(w * 0.5f, h * 0.5f)) {
                                drawRoundRect(
                                    color = palette[2].copy(alpha = 0.78f),
                                    topLeft = rectTopLeft,
                                    size = rectSize,
                                    cornerRadius = rectRadius,
                                )
                            }
                            drawCircle(color = palette[3].copy(alpha = 0.82f), radius = circleRad, center = circleCenter)
                            drawArc(
                                color = arcColor,
                                startAngle = startAngle,
                                sweepAngle = sweepAngle,
                                useCenter = false,
                                topLeft = Offset(w * 0.12f, h * 0.12f),
                                size = Size(w * 0.76f, h * 0.76f),
                                style = arcStroke,
                            )
                        }
                    }

                    2 -> {
                        val center = Offset(w * rng.range(0.30f, 0.70f), h * rng.range(0.30f, 0.70f))
                        val stroke = Stroke(width = (minDim * 0.045f).coerceAtLeast(1.5f))
                        val rings = (1..6).map { i ->
                            Triple(
                                (i / 6f) * minDim * 0.78f,
                                (if (i % 2 == 0) palette[2] else palette[3]).copy(alpha = 0.55f - i * 0.05f),
                                stroke,
                            )
                        }
                        onDrawBehind {
                            drawRect(brush = bgBrush)
                            for ((rad, col, st) in rings) {
                                drawCircle(color = col, radius = rad, center = center, style = st)
                            }
                            drawCircle(color = palette[2].copy(alpha = 0.9f), radius = minDim * 0.14f, center = center)
                            drawCircle(color = palette[0], radius = minDim * 0.045f, center = center)
                        }
                    }

                    else -> {
                        val wavePaths = (0 until 4).map { layer ->
                            val baseY = h * (0.28f + layer * 0.17f)
                            val amp = h * rng.range(0.06f, 0.16f)
                            val phase = rng.range(0f, (2.0 * PI).toFloat())
                            val path = Path().apply {
                                moveTo(0f, h)
                                lineTo(0f, baseY + sin(phase) * amp)
                                val steps = 8
                                for (s in 1..steps) {
                                    val x = (s.toFloat() / steps) * w
                                    val y = baseY + sin(phase + s * 0.9f) * amp
                                    val prevX = ((s - 0.5f) / steps) * w
                                    val ctrlY = baseY + sin(phase + (s - 0.5f) * 0.9f) * amp * 1.15f
                                    quadraticTo(prevX, ctrlY, x, y)
                                }
                                lineTo(w, h)
                                close()
                            }
                            path to palette[(layer % 3) + 1].copy(alpha = 0.42f + layer * 0.12f)
                        }
                        onDrawBehind {
                            drawRect(brush = bgBrush)
                            for ((path, col) in wavePaths) {
                                drawPath(path = path, color = col)
                            }
                        }
                    }
                }
            },
    )
}
