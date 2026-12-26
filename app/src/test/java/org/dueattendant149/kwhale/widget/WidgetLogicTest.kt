package org.dueattendant149.kwhale.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLogicTest {

    @Test
    fun resolveTrackMapsNextTitleAndDefaultArtist() {
        val state = resolveWidgetUiState(
            title = " Track One ",
            artist = "   ",
            isPlaying = true,
            artPath = "",
            statusRaw = WidgetStatus.PLAYING.wireValue,
            errorMsg = "",
            hasQueue = true,
            nextTitle = " Next Track ",
        )
        assertTrue(state is WidgetUiState.Track)
        val t = state as WidgetUiState.Track
        assertEquals("Track One", t.title)
        assertEquals(DEFAULT_ARTIST_LABEL, t.artist)
        assertEquals("Next Track", t.nextTitle)
        assertNull(t.artPath)
        assertTrue(t.isPlaying)
    }

    @Test
    fun resolveEmptyAndErrorStates() {
        val empty = resolveWidgetUiState(
            title = "",
            artist = "",
            isPlaying = false,
            artPath = "",
            statusRaw = WidgetStatus.EMPTY.wireValue,
            errorMsg = "",
            hasQueue = false,
        )
        assertTrue(empty is WidgetUiState.Empty)

        val error = resolveWidgetUiState(
            title = "Track",
            artist = "Artist",
            isPlaying = false,
            artPath = "",
            statusRaw = WidgetStatus.ERROR.wireValue,
            errorMsg = "Request timed out",
            hasQueue = true,
        )
        assertTrue(error is WidgetUiState.Error)
        assertEquals("Плеер не ответил вовремя", (error as WidgetUiState.Error).message)
    }

    @Test
    fun allSupportedSizesAlwaysShowThreeTransportButtonsAndFit() {
        val widths = listOf(180f, 200f, 230f, 250f, 276f, 300f, 360f, 420f)
        val heights = listOf(56f, 68f, 84f, 104f, 110f, 120f, 140f, 156f, 168f, 200f, 240f)
        for (w in widths) {
            for (h in heights) {
                val spec = widgetLayoutSpec(w, h)
                assertTrue("Expected Prev/Next visible at ${w}x${h}", spec.showPrevNext)
                assertTrue(
                    "minRequiredWidth=${spec.minRequiredWidthDp} exceeds w=$w at ${w}x${h} (tier=${spec.tier})",
                    spec.minRequiredWidthDp <= w.toInt(),
                )
                assertTrue(
                    "minRequiredHeight=${spec.minRequiredHeightDp} exceeds h=$h at ${w}x${h} (tier=${spec.tier})",
                    spec.minRequiredHeightDp <= h.toInt(),
                )
            }
        }
    }

    @Test
    fun stackedLayoutStartsAt84dpAndMatchesSquareHomeTile() {
        val row = widgetLayoutSpec(300f, 70f)
        assertEquals(WidgetLayoutTier.SINGLE_ROW, row.tier)
        assertTrue(row.showCover)
        assertTrue(row.showArtist)
        assertTrue(row.showPrevNext)
        assertFalse(row.showNextUp)

        val squareHome = widgetLayoutSpec(235f, 104f)
        assertEquals(WidgetLayoutTier.COMPACT_STACKED, squareHome.tier)
        assertTrue(squareHome.showCover)
        assertTrue(squareHome.showArtist)
        assertTrue(squareHome.showPrevNext)
        assertFalse(squareHome.showNextUp)
        assertTrue(squareHome.minRequiredWidthDp <= 235)
        assertTrue(squareHome.minRequiredHeightDp <= 104)

        val roomy = widgetLayoutSpec(300f, 176f)
        assertEquals(WidgetLayoutTier.ROOMY_STACKED, roomy.tier)
        assertTrue(roomy.showCover)
        assertTrue(roomy.showPrevNext)
        assertTrue(roomy.showNextUp)
        assertTrue(roomy.minRequiredWidthDp <= 300)
        assertTrue(roomy.minRequiredHeightDp <= 176)
    }
}
