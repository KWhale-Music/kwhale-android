package org.dueattendant149.kwhale.ui.player

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlayerPaletteTest {

    private fun solidPixels(argb: Int, count: Int = 64): IntArray = IntArray(count) { argb }

    private fun hueDistance(a: Float, b: Float): Float {
        val diff = abs(a - b) % 360f
        return minOf(diff, 360f - diff)
    }

    @Test
    fun extractDominantHue_detectsRepresentativeColors() {
        val olive = extractDominantHue(solidPixels(0xFF7B6F18.toInt()))
        assertNotNull(olive)
        assertTrue("Expected olive hue ~52, got $olive", hueDistance(olive!!, 52f) < 12f)

        val magenta = extractDominantHue(solidPixels(0xFFD92694.toInt()))
        assertNotNull(magenta)
        assertTrue("Expected magenta hue ~323, got $magenta", hueDistance(magenta!!, 323f) < 12f)

        val rust = extractDominantHue(solidPixels(0xFFB8452A.toInt()))
        assertNotNull(rust)
        assertTrue("Expected rust hue ~12, got $rust", hueDistance(rust!!, 12f) < 12f)

        val indigo = extractDominantHue(solidPixels(0xFF3355A8.toInt()))
        assertNotNull(indigo)
        assertTrue("Expected indigo hue ~222, got $indigo", hueDistance(indigo!!, 222f) < 12f)
    }

    @Test
    fun extractDominantHue_returnsNullForMonochromeOrEmpty() {
        assertNull(extractDominantHue(intArrayOf()))
        assertNull(extractDominantHue(solidPixels(0xFF000000.toInt())))
        assertNull(extractDominantHue(solidPixels(0xFFFFFFFF.toInt())))
        assertNull(extractDominantHue(solidPixels(0xFF808080.toInt())))
        assertNull(extractDominantHue(solidPixels(0x00FF0000)))
    }

    @Test
    fun buildPlayerPalette_meetsWcagContrastAcrossAllHues() {
        for (dark in listOf(true, false)) {
            for (h in 0 until 360 step 30) {
                val p = buildPlayerPalette(hue = h.toFloat(), dark = dark, fallbackSeed = "track-$h")
                val mode = if (dark) "dark" else "light"
                assertTrue(
                    "$mode h=$h onBg contrast",
                    wcagContrastRatio(p.onBackground, p.background) >= 4.5f,
                )
                assertTrue(
                    "$mode h=$h onControl contrast",
                    wcagContrastRatio(p.onControlSurface, p.controlSurface) >= 4.5f,
                )
                assertTrue(
                    "$mode h=$h onStrip contrast",
                    wcagContrastRatio(p.onStripSurface, p.stripSurface) >= 4.5f,
                )
                assertTrue(
                    "$mode h=$h onAccent contrast",
                    wcagContrastRatio(p.onAccent, p.accent) >= 4.5f,
                )
                assertTrue(
                    "$mode h=$h onActiveChip contrast",
                    wcagContrastRatio(p.onActiveChipSurface, p.activeChipSurface) >= 4.5f,
                )
                assertTrue(
                    "$mode h=$h onError contrast",
                    wcagContrastRatio(p.onErrorSurface, p.errorSurface) >= 4.5f,
                )
            }
        }
    }

    @Test
    fun buildPlayerPalette_nullHueUsesDeterministicFallback() {
        val a = buildPlayerPalette(hue = null, dark = true, fallbackSeed = "seed-abc")
        val b = buildPlayerPalette(hue = null, dark = true, fallbackSeed = "seed-abc")
        assertTrue(a == b)
    }
}
