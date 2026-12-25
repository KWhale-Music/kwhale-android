package org.dueattendant149.kwhale.design

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class KwhaleThemeContrastTest {

    private fun contrastRatio(a: Color, b: Color): Float {
        val l1 = a.luminance()
        val l2 = b.luminance()
        return (maxOf(l1, l2) + 0.05f) / (minOf(l1, l2) + 0.05f)
    }

    private fun assertSchemeContrast(schemeName: String, accent: KwhaleAccent, scheme: ColorScheme) {
        val pairs = listOf(
            "primary/onPrimary" to (scheme.primary to scheme.onPrimary),
            "secondary/onSecondary" to (scheme.secondary to scheme.onSecondary),
            "primaryContainer/onPrimaryContainer" to (scheme.primaryContainer to scheme.onPrimaryContainer),
            "secondaryContainer/onSecondaryContainer" to (scheme.secondaryContainer to scheme.onSecondaryContainer),
        )
        for ((pairName, pair) in pairs) {
            val cr = contrastRatio(pair.first, pair.second)
            assertTrue(
                "$schemeName accent='${accent.name}' (id=${accent.id}) $pairName contrast=$cr < 4.5",
                cr >= 4.5f,
            )
        }
    }

    @Test
    fun allAccentsMeetWcagAaContrastInAllModes() {
        assertTrue("Expected populated accent catalog", AllKwhaleAccents.isNotEmpty())
        for (accent in AllKwhaleAccents) {
            assertSchemeContrast("Dark", accent, darkScheme(accent.color, amoled = false))
            assertSchemeContrast("AMOLED", accent, darkScheme(accent.color, amoled = true))
            assertSchemeContrast("Light", accent, lightScheme(accent.color))
        }
    }
}
