package org.dueattendant149.kwhale.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLogicTest {

    @Test
    fun statusWireValuesRoundTripAndUnknownFallsBackToNull() {
        assertEquals(WidgetStatus.PLAYING, WidgetStatus.fromWire("playing"))
        assertEquals(WidgetStatus.PAUSED, WidgetStatus.fromWire("paused"))
        assertEquals(WidgetStatus.EMPTY, WidgetStatus.fromWire("empty"))
        assertEquals(WidgetStatus.ERROR, WidgetStatus.fromWire("error"))
        assertNull(WidgetStatus.fromWire(null))
        assertNull(WidgetStatus.fromWire("loading"))
        assertNull(WidgetStatus.fromWire(""))
    }

    @Test
    fun transportIconStrictlyFollowsIsPlaying() {
        assertEquals(TransportIcon.PAUSE, transportIconFor(true))
        assertEquals(TransportIcon.PLAY, transportIconFor(false))
    }

    @Test
    fun playingAndPausedMapToTrackWithCorrectPlayFlag() {
        val playing = resolveWidgetUiState(
            title = "  Song ",
            artist = " Artist ",
            isPlaying = true,
            artPath = "/cache/a.jpg",
            statusRaw = "playing",
            errorMsg = "",
            hasQueue = true,
        )
        assertEquals(
            WidgetUiState.Track(
                title = "Song",
                artist = "Artist",
                isPlaying = true,
                artPath = "/cache/a.jpg",
                hasQueue = true,
            ),
            playing,
        )

        val paused = resolveWidgetUiState(
            title = "Song",
            artist = "",
            isPlaying = false,
            artPath = "  ",
            statusRaw = "paused",
            errorMsg = "",
            hasQueue = true,
        )
        assertTrue(paused is WidgetUiState.Track)
        paused as WidgetUiState.Track
        assertFalse(paused.isPlaying)
        assertEquals(DEFAULT_ARTIST_LABEL, paused.artist)
        assertNull(paused.artPath)
    }

    @Test
    fun uninitializedOrBlankTrackNeverProducesInfiniteLoading() {
        // Fresh widget before any publisher push: Preferences are empty -> clean Empty state.
        val fresh = resolveWidgetUiState(
            title = "",
            artist = "",
            isPlaying = false,
            artPath = "",
            statusRaw = null,
            errorMsg = "",
            hasQueue = false,
        )
        assertEquals(WidgetUiState.Empty(hasQueue = false), fresh)

        // Playing flag set but track title missing -> Empty, never a blank track card.
        val noTitle = resolveWidgetUiState(
            title = "   ",
            artist = "Someone",
            isPlaying = true,
            artPath = "",
            statusRaw = "playing",
            errorMsg = "",
            hasQueue = false,
        )
        assertTrue(noTitle is WidgetUiState.Empty)

        val explicitEmpty = resolveWidgetUiState(
            title = "Stale title",
            artist = "Stale artist",
            isPlaying = false,
            artPath = "/tmp/stale.jpg",
            statusRaw = "empty",
            errorMsg = "",
            hasQueue = false,
        )
        assertEquals(WidgetUiState.Empty(hasQueue = false), explicitEmpty)
    }

    @Test
    fun errorStatePreservesTrackContextAndFormatsMessage() {
        val state = resolveWidgetUiState(
            title = "Track",
            artist = "Band",
            isPlaying = false,
            artPath = "/art/1.jpg",
            statusRaw = "error",
            errorMsg = "java.util.concurrent.TimeoutException: timed out",
            hasQueue = true,
        )
        assertEquals(
            WidgetUiState.Error(
                message = "Плеер не ответил вовремя",
                title = "Track",
                artist = "Band",
                artPath = "/art/1.jpg",
                hasQueue = true,
            ),
            state,
        )

        val bareError = resolveWidgetUiState(
            title = "",
            artist = "",
            isPlaying = false,
            artPath = "",
            statusRaw = "error",
            errorMsg = "",
            hasQueue = false,
        )
        assertTrue(bareError is WidgetUiState.Error)
        assertNull((bareError as WidgetUiState.Error).title)
        assertEquals("Не удалось получить состояние плеера", bareError.message)
    }

    @Test
    fun errorFormattingHandlesBlankTimeoutConnectionAndLongInput() {
        assertEquals("Не удалось получить состояние плеера", formatWidgetError(null))
        assertEquals("Не удалось получить состояние плеера", formatWidgetError("   \n "))
        assertEquals("Плеер не ответил вовремя", formatWidgetError("connect timed out after 5000ms"))
        assertEquals("Не удалось подключиться к плееру", formatWidgetError("MediaController is not connected"))
        assertEquals("Короткая ошибка", formatWidgetError("  Короткая\n  ошибка \n"))

        val long = "я".repeat(200)
        val formatted = formatWidgetError(long)
        assertEquals(120, formatted.length)
        assertTrue(formatted.endsWith("…"))
    }

    @Test
    fun adaptiveLayoutFitsEveryWidgetSizeWithAccessibleTouchTargets() {
        for (width in 120..420 step 5) {
            for (height in 84..280 step 2) {
                val spec = widgetLayoutSpec(width.toFloat(), height.toFloat())
                assertTrue("play touch target >= 48dp at ${width}x${height}", spec.playButtonSizeDp >= 48)
                assertTrue("transport touch target >= 48dp at ${width}x${height}", spec.transportButtonSizeDp >= 48)
                assertTrue(
                    "height fits at ${width}x${height}: min=${spec.minRequiredHeightDp} tier=${spec.tier}",
                    spec.minRequiredHeightDp <= height,
                )
                assertTrue(
                    "width fits at ${width}x${height}: min=${spec.minRequiredWidthDp} tier=${spec.tier}",
                    spec.minRequiredWidthDp <= width,
                )
            }
        }
    }

    @Test
    fun adaptiveLayoutSelectsExpectedTiers() {
        val narrowShort = widgetLayoutSpec(250f, 110f)
        assertEquals(WidgetLayoutTier.SINGLE_ROW, narrowShort.tier)
        assertFalse(narrowShort.showPrevNext)
        assertTrue(narrowShort.showCover)

        val wideShort = widgetLayoutSpec(330f, 110f)
        assertEquals(WidgetLayoutTier.SINGLE_ROW, wideShort.tier)
        assertTrue(wideShort.showPrevNext)

        val midStacked = widgetLayoutSpec(250f, 135f)
        assertEquals(WidgetLayoutTier.COMPACT_STACKED, midStacked.tier)
        assertTrue(midStacked.showPrevNext)

        val tallNarrow = widgetLayoutSpec(210f, 220f)
        assertEquals(WidgetLayoutTier.COMPACT_STACKED, tallNarrow.tier)
        assertTrue(tallNarrow.showPrevNext)

        val roomy = widgetLayoutSpec(310f, 200f)
        assertEquals(WidgetLayoutTier.ROOMY_STACKED, roomy.tier)
        assertTrue(roomy.showPrevNext)
        assertEquals(56, roomy.playButtonSizeDp)
        assertEquals(64, roomy.coverSizeDp)
    }

    @Test
    fun emptyAndErrorLayoutsFitMinimumWidgetHeights() {
        for (height in 84..220) {
            assertTrue(
                "empty fits at height=$height",
                emptyMinHeightDp(height.toFloat()) <= height,
            )
        }
        assertTrue(emptyUsesCompactLayout(100f))
        assertFalse(emptyUsesCompactLayout(110f))

        for (height in 110..240) {
            assertTrue(
                "error fits at height=$height",
                errorMinHeightDp(height.toFloat()) <= height,
            )
        }
        assertEquals(1, errorBannerMaxLines(110f))
        assertEquals(2, errorBannerMaxLines(140f))
        assertNotNull(widgetLayoutSpec(250f, 110f))
    }
}
