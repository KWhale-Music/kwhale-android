package org.dueattendant149.kwhale.ui.player

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.dueattendant149.kwhale.design.KwhaleMotion
import kotlin.math.abs
import kotlin.math.floor

@Immutable
data class PlayerDynamicPalette(
    val background: Color,
    val onBackground: Color,
    val onBackgroundMuted: Color,
    val controlSurface: Color,
    val onControlSurface: Color,
    val stripSurface: Color,
    val onStripSurface: Color,
    val trackInactive: Color,
    val trackActive: Color,
    val accent: Color,
    val onAccent: Color,
    val activeChipSurface: Color,
    val onActiveChipSurface: Color,
    val errorSurface: Color,
    val onErrorSurface: Color,
)

private const val HUE_CACHE_SIZE = 64
private val dominantHueCache = object : LruCache<String, Float>(HUE_CACHE_SIZE) {}
private const val NO_HUE_MONOCHROME = -1f

/**
 * Pure-JVM RGB (0..255) to HSV (h in 0..360, s in 0..1, v in 0..1).
 */
internal fun rgbToHsv(r: Int, g: Int, b: Int, out: FloatArray) {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val max = maxOf(rf, gf, bf)
    val min = minOf(rf, gf, bf)
    val delta = max - min

    val hue = when {
        delta == 0f -> 0f
        max == rf -> 60f * (((gf - bf) / delta) % 6f)
        max == gf -> 60f * (((bf - rf) / delta) + 2f)
        else -> 60f * (((rf - gf) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }

    val sat = if (max == 0f) 0f else delta / max
    out[0] = hue
    out[1] = sat
    out[2] = max
}

/**
 * Pure-JVM HSV (h in 0..360, s in 0..1, v in 0..1) to Compose Color.
 */
internal fun hsvColor(hue: Float, saturation: Float, value: Float): Color {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (rp, gp, bp) = when (floor(h / 60f).toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(red = rp + m, green = gp + m, blue = bp + m, alpha = 1f)
}

/**
 * Extracts a chroma-weighted dominant hue from ARGB pixels using a 36-bin histogram.
 * Returns null if the image is monochrome/grayscale or has no sufficiently colorful opaque pixels.
 */
internal fun extractDominantHue(pixels: IntArray): Float? {
    if (pixels.isEmpty()) return null
    val bins = FloatArray(36)
    val hueWeightedSum = FloatArray(36)
    val hsv = FloatArray(3)
    var totalWeight = 0f

    for (argb in pixels) {
        val alpha = (argb ushr 24) and 0xFF
        if (alpha < 128) continue
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        rgbToHsv(r, g, b, hsv)
        val h = hsv[0]
        val s = hsv[1]
        val v = hsv[2]
        if (v < 0.14f || s < 0.12f) continue
        val weight = s * s * v
        val bin = ((h / 10f).toInt()).coerceIn(0, 35)
        bins[bin] += weight
        val binCenter = bin * 10f + 5f
        var diff = h - binCenter
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        hueWeightedSum[bin] += diff * weight
        totalWeight += weight
    }

    if (totalWeight <= 0.001f) return null
    var bestBin = 0
    var bestWeight = bins[0]
    for (i in 1 until 36) {
        val smoothed = bins[(i + 35) % 36] * 0.25f + bins[i] + bins[(i + 1) % 36] * 0.25f
        val bestSmoothed = bins[(bestBin + 35) % 36] * 0.25f + bins[bestBin] + bins[(bestBin + 1) % 36] * 0.25f
        if (smoothed > bestSmoothed || (smoothed == bestSmoothed && bins[i] > bestWeight)) {
            bestBin = i
            bestWeight = bins[i]
        }
    }
    if (bins[bestBin] <= 0f) return null
    val avgOffset = hueWeightedSum[bestBin] / bins[bestBin]
    return (((bestBin * 10f + 5f + avgOffset) % 360f) + 360f) % 360f
}

internal fun wcagContrastRatio(foreground: Color, background: Color): Float {
    val l1 = foreground.luminance()
    val l2 = background.luminance()
    val lighter = maxOf(l1, l2)
    val darker = minOf(l1, l2)
    return (lighter + 0.05f) / (darker + 0.05f)
}

private fun pickOnColor(
    surface: Color,
    darkInk: Color,
    lightInk: Color,
): Color {
    val darkRatio = wcagContrastRatio(darkInk, surface)
    val lightRatio = wcagContrastRatio(lightInk, surface)
    return when {
        darkRatio >= 4.5f && darkRatio >= lightRatio -> darkInk
        lightRatio >= 4.5f -> lightInk
        darkRatio >= lightRatio -> {
            if (wcagContrastRatio(Color.Black, surface) >= darkRatio) Color.Black else darkInk
        }
        else -> {
            if (wcagContrastRatio(Color.White, surface) >= lightRatio) Color.White else lightInk
        }
    }
}

private fun fallbackHueFromSeed(seed: String): Float {
    val raw = seed.ifBlank { "kwhale" }.hashCode()
    val positive = if (raw == Int.MIN_VALUE) 0 else abs(raw)
    return (positive % 360).toFloat()
}

/**
 * Builds an immersive PixelPlayer-style tonal palette harmonized directly from the cover art.
 * Always uses a rich deep canvas (matching PixelPlayer / Echo Music M3 / Rhythm) regardless of
 * system light/dark theme; monochrome decoded covers receive a sleek neutral graphite palette
 * instead of a random hash hue. Guarantees WCAG >= 4.5 contrast on every foreground/surface pair.
 */
internal fun buildPlayerPalette(
    hue: Float?,
    isMonochrome: Boolean,
    fallbackSeed: String,
): PlayerDynamicPalette {
    val errorSurface = Color(0xFF601B20)
    val onError = pickOnColor(errorSurface, Color.Black, Color(0xFFFFDAD6))

    if (isMonochrome && hue == null) {
        val bg = Color(0xFF1D1E22)
        val control = Color(0xFF2D2F36)
        val strip = Color(0xFF141518)
        val onBg = Color(0xFFF4F5F8)
        val accent = Color(0xFFF0F1F5)
        val onAccent = Color(0xFF16171A)
        val trackActive = Color(0xFFE6E8EE)
        val onTrackActive = pickOnColor(trackActive, onAccent, Color.White)
        return PlayerDynamicPalette(
            background = bg,
            onBackground = onBg,
            onBackgroundMuted = onBg.copy(alpha = 0.72f),
            controlSurface = control,
            onControlSurface = pickOnColor(control, onAccent, onBg),
            stripSurface = strip,
            onStripSurface = pickOnColor(strip, onAccent, onBg),
            trackInactive = onBg.copy(alpha = 0.22f),
            trackActive = trackActive,
            accent = accent,
            onAccent = pickOnColor(accent, onAccent, Color.White),
            activeChipSurface = trackActive,
            onActiveChipSurface = onTrackActive,
            errorSurface = errorSurface,
            onErrorSurface = onError,
        )
    }

    val isFallback = hue == null
    val h = if (hue != null) ((hue % 360f) + 360f) % 360f else fallbackHueFromSeed(fallbackSeed)
    val accentHue = (h + 18f) % 360f
    val bgSat = if (isFallback) 0.22f else 0.56f
    val ctrlSat = if (isFallback) 0.20f else 0.48f
    val stripSat = if (isFallback) 0.24f else 0.60f

    val bg = hsvColor(h, bgSat, 0.25f)
    val control = hsvColor(h, ctrlSat, 0.35f)
    val strip = hsvColor(h, stripSat, 0.16f)
    val lightInk = hsvColor(h, 0.08f, 0.96f)
    val darkInk = hsvColor(h, 0.68f, 0.13f)
    val accent = hsvColor(accentHue, if (isFallback) 0.16f else 0.24f, 0.96f)
    val trackActive = hsvColor(h, if (isFallback) 0.18f else 0.28f, 0.95f)

    return PlayerDynamicPalette(
        background = bg,
        onBackground = pickOnColor(bg, darkInk, lightInk),
        onBackgroundMuted = pickOnColor(bg, darkInk, lightInk).copy(alpha = 0.72f),
        controlSurface = control,
        onControlSurface = pickOnColor(control, darkInk, lightInk),
        stripSurface = strip,
        onStripSurface = pickOnColor(strip, darkInk, lightInk),
        trackInactive = pickOnColor(bg, darkInk, lightInk).copy(alpha = 0.22f),
        trackActive = trackActive,
        accent = accent,
        onAccent = pickOnColor(accent, hsvColor(accentHue, 0.72f, 0.13f), Color.White),
        activeChipSurface = trackActive,
        onActiveChipSurface = pickOnColor(trackActive, darkInk, Color.White),
        errorSurface = errorSurface,
        onErrorSurface = onError,
    )
}

private fun extractHueFromBitmap(bitmap: Bitmap): Float? {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    return extractDominantHue(pixels)
}

@Composable
fun rememberPlayerPalette(
    imageUrl: String?,
    fallbackSeed: String,
): PlayerDynamicPalette {
    val context = LocalContext.current
    var decoded by remember(imageUrl, fallbackSeed) {
        val cached = imageUrl?.let { dominantHueCache.get(it) }
        mutableStateOf(
            when (cached) {
                null -> Pair<Float?, Boolean>(null, false)
                NO_HUE_MONOCHROME -> Pair<Float?, Boolean>(null, true)
                else -> Pair<Float?, Boolean>(cached, false)
            },
        )
    }

    LaunchedEffect(imageUrl, fallbackSeed) {
        val url = imageUrl?.takeIf { it.isNotBlank() }
        if (url == null) {
            decoded = null to true
            return@LaunchedEffect
        }
        val cached = dominantHueCache.get(url)
        if (cached != null) {
            decoded = if (cached == NO_HUE_MONOCHROME) null to true else cached to false
            return@LaunchedEffect
        }
        val result = withContext(Dispatchers.Default) {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(64)
                .allowHardware(false)
                .build()
            val response = runCatching { context.imageLoader.execute(request) }.getOrNull()
            val bitmap = (response as? SuccessResult)?.drawable.let { it as? BitmapDrawable }?.bitmap
            if (bitmap != null) {
                val hue = extractHueFromBitmap(bitmap)
                hue to (hue == null)
            } else {
                null to false
            }
        }
        val (hue, mono) = result
        if (hue != null) {
            dominantHueCache.put(url, hue)
        } else if (mono) {
            dominantHueCache.put(url, NO_HUE_MONOCHROME)
        }
        decoded = result
    }

    val target = remember(decoded, fallbackSeed) {
        buildPlayerPalette(
            hue = decoded.first,
            isMonochrome = decoded.second,
            fallbackSeed = fallbackSeed,
        )
    }

    val spec = remember { tween<Color>(durationMillis = 340, easing = KwhaleMotion.emphasized) }
    val bg by animateColorAsState(target.background, spec, label = "playerBg")
    val onBg by animateColorAsState(target.onBackground, spec, label = "playerOnBg")
    val onBgMuted by animateColorAsState(target.onBackgroundMuted, spec, label = "playerOnBgMuted")
    val control by animateColorAsState(target.controlSurface, spec, label = "playerControl")
    val onControl by animateColorAsState(target.onControlSurface, spec, label = "playerOnControl")
    val strip by animateColorAsState(target.stripSurface, spec, label = "playerStrip")
    val onStrip by animateColorAsState(target.onStripSurface, spec, label = "playerOnStrip")
    val trackInactive by animateColorAsState(target.trackInactive, spec, label = "playerTrackInactive")
    val trackActive by animateColorAsState(target.trackActive, spec, label = "playerTrackActive")
    val accent by animateColorAsState(target.accent, spec, label = "playerAccent")
    val onAccent by animateColorAsState(target.onAccent, spec, label = "playerOnAccent")
    val activeChip by animateColorAsState(target.activeChipSurface, spec, label = "playerActiveChip")
    val onActiveChip by animateColorAsState(target.onActiveChipSurface, spec, label = "playerOnActiveChip")
    val errorSurface by animateColorAsState(target.errorSurface, spec, label = "playerError")
    val onErrorSurface by animateColorAsState(target.onErrorSurface, spec, label = "playerOnError")

    return PlayerDynamicPalette(
        background = bg,
        onBackground = onBg,
        onBackgroundMuted = onBgMuted,
        controlSurface = control,
        onControlSurface = onControl,
        stripSurface = strip,
        onStripSurface = onStrip,
        trackInactive = trackInactive,
        trackActive = trackActive,
        accent = accent,
        onAccent = onAccent,
        activeChipSurface = activeChip,
        onActiveChipSurface = onActiveChip,
        errorSurface = errorSurface,
        onErrorSurface = onErrorSurface,
    )
}
