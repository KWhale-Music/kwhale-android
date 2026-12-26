package org.dueattendant149.kwhale.widget

/**
 * Pure Kotlin state & responsive-layout logic for the Glance player widget.
 * Kept free of Android framework types so it can be unit-tested on the JVM.
 */

enum class WidgetStatus(val wireValue: String) {
    PLAYING("playing"),
    PAUSED("paused"),
    EMPTY("empty"),
    ERROR("error"),
    ;

    companion object {
        fun fromWire(value: String?): WidgetStatus? =
            entries.firstOrNull { it.wireValue == value }
    }
}

enum class TransportIcon { PLAY, PAUSE }

fun transportIconFor(isPlaying: Boolean): TransportIcon =
    if (isPlaying) TransportIcon.PAUSE else TransportIcon.PLAY

sealed interface WidgetUiState {
    data class Track(
        val title: String,
        val artist: String,
        val isPlaying: Boolean,
        val artPath: String?,
        val hasQueue: Boolean,
        val nextTitle: String? = null,
    ) : WidgetUiState

    data class Empty(val hasQueue: Boolean) : WidgetUiState

    data class Error(
        val message: String,
        val title: String?,
        val artist: String?,
        val artPath: String?,
        val hasQueue: Boolean,
    ) : WidgetUiState
}

const val DEFAULT_ARTIST_LABEL = "Неизвестный исполнитель"
private const val MAX_ERROR_LENGTH = 120

fun resolveWidgetUiState(
    title: String,
    artist: String,
    isPlaying: Boolean,
    artPath: String,
    statusRaw: String?,
    errorMsg: String,
    hasQueue: Boolean,
    nextTitle: String = "",
): WidgetUiState {
    val cleanTitle = title.trim()
    val cleanArtist = artist.trim().ifEmpty { DEFAULT_ARTIST_LABEL }
    val cleanArtPath = artPath.trim().takeIf { it.isNotEmpty() }
    val cleanNextTitle = nextTitle.trim().takeIf { it.isNotEmpty() }
    val status = WidgetStatus.fromWire(statusRaw)

    return when (status) {
        WidgetStatus.ERROR -> WidgetUiState.Error(
            message = formatWidgetError(errorMsg),
            title = cleanTitle.ifEmpty { null },
            artist = cleanTitle.takeIf { it.isNotEmpty() }?.let { cleanArtist },
            artPath = cleanArtPath,
            hasQueue = hasQueue,
        )
        WidgetStatus.EMPTY -> WidgetUiState.Empty(hasQueue = hasQueue)
        WidgetStatus.PLAYING, WidgetStatus.PAUSED -> {
            if (cleanTitle.isEmpty()) {
                WidgetUiState.Empty(hasQueue = hasQueue)
            } else {
                WidgetUiState.Track(
                    title = cleanTitle,
                    artist = cleanArtist,
                    isPlaying = isPlaying,
                    artPath = cleanArtPath,
                    hasQueue = hasQueue,
                    nextTitle = cleanNextTitle,
                )
            }
        }
        null -> {
            if (cleanTitle.isNotEmpty()) {
                WidgetUiState.Track(
                    title = cleanTitle,
                    artist = cleanArtist,
                    isPlaying = isPlaying,
                    artPath = cleanArtPath,
                    hasQueue = hasQueue,
                    nextTitle = cleanNextTitle,
                )
            } else {
                WidgetUiState.Empty(hasQueue = hasQueue)
            }
        }
    }
}

fun formatWidgetError(raw: String?): String {
    val collapsed = raw?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
    if (collapsed.isEmpty()) return "Не удалось получить состояние плеера"

    val lower = collapsed.lowercase()
    when {
        "timeout" in lower || "timed out" in lower -> return "Плеер не ответил вовремя"
        "not connected" in lower || "disconnected" in lower || "unable to connect" in lower ->
            return "Не удалось подключиться к плееру"
    }

    return if (collapsed.length > MAX_ERROR_LENGTH) {
        collapsed.take(MAX_ERROR_LENGTH - 1).trimEnd() + "…"
    } else {
        collapsed
    }
}

enum class WidgetLayoutTier { SINGLE_ROW, COMPACT_STACKED, ROOMY_STACKED }

data class WidgetLayoutSpec(
    val tier: WidgetLayoutTier,
    val showCover: Boolean,
    val coverSizeDp: Int,
    val coverCornerRadiusDp: Int,
    val showArtist: Boolean,
    val showPrevNext: Boolean,
    val showNextUp: Boolean,
    val playButtonSizeDp: Int,
    val transportButtonSizeDp: Int,
    val titleFontSizeSp: Int,
    val artistFontSizeSp: Int,
    val horizontalPaddingDp: Int,
    val verticalPaddingDp: Int,
    val itemSpacingDp: Int,
    val buttonGapDp: Int,
) {
    val minRequiredHeightDp: Int
        get() {
            val textBlockHeight = titleFontSizeSp + (if (showArtist) artistFontSizeSp + 4 else 0) +
                (if (showNextUp) 16 else 0) + 6
            if (tier == WidgetLayoutTier.SINGLE_ROW) {
                val rowContent = maxOf(if (showCover) coverSizeDp else 0, playButtonSizeDp)
                return rowContent + 2 * verticalPaddingDp
            }
            val topRow = maxOf(if (showCover) coverSizeDp else 0, textBlockHeight)
            val transportRow = maxOf(playButtonSizeDp, if (showPrevNext) transportButtonSizeDp else 0)
            return topRow + itemSpacingDp + transportRow + 2 * verticalPaddingDp
        }

    val minRequiredWidthDp: Int
        get() {
            val pad = 2 * horizontalPaddingDp
            val buttonsPart = if (showPrevNext) {
                2 * transportButtonSizeDp + playButtonSizeDp + 2 * buttonGapDp
            } else {
                playButtonSizeDp
            }
            if (tier == WidgetLayoutTier.SINGLE_ROW) {
                val coverPart = if (showCover) coverSizeDp + itemSpacingDp else 0
                return pad + coverPart + MIN_TEXT_COLUMN_DP + itemSpacingDp + buttonsPart
            }
            val topRow = if (showCover) coverSizeDp + itemSpacingDp + MIN_TEXT_COLUMN_DP else MIN_TEXT_COLUMN_DP
            return pad + maxOf(buttonsPart, topRow)
        }

    companion object {
        private const val MIN_TEXT_COLUMN_DP = 44
    }
}

/**
 * Guaranteed 3 transport controls (Prev / Play-Pause / Next) at every supported
 * launcher width (>= 180dp). Stacked layout kicks in at 104dp height so standard
 * 4x2 widgets always render the roomy two-row commercial card layout.
 */
fun widgetLayoutSpec(widthDp: Float, heightDp: Float): WidgetLayoutSpec {
    val w = widthDp.coerceAtLeast(1f)
    val h = heightDp.coerceAtLeast(1f)

    return when {
        h < 104f -> {
            val wide = w >= 248f
            val compactButtons = !wide
            WidgetLayoutSpec(
                tier = WidgetLayoutTier.SINGLE_ROW,
                showCover = wide,
                coverSizeDp = 42,
                coverCornerRadiusDp = 12,
                showArtist = h >= 66f,
                showPrevNext = true,
                showNextUp = false,
                playButtonSizeDp = if (compactButtons) 40 else 44,
                transportButtonSizeDp = if (compactButtons) 36 else 40,
                titleFontSizeSp = if (wide) 14 else 13,
                artistFontSizeSp = 11,
                horizontalPaddingDp = if (wide) 8 else 6,
                verticalPaddingDp = 6,
                itemSpacingDp = if (wide) 6 else 4,
                buttonGapDp = 2,
            )
        }
        h < 156f -> {
            val wide = w >= 240f
            WidgetLayoutSpec(
                tier = WidgetLayoutTier.COMPACT_STACKED,
                showCover = w >= 150f,
                coverSizeDp = if (h >= 120f) 52 else 44,
                coverCornerRadiusDp = 14,
                showArtist = true,
                showPrevNext = true,
                showNextUp = false,
                playButtonSizeDp = if (h >= 116f) 48 else 42,
                transportButtonSizeDp = if (h >= 116f) 44 else 40,
                titleFontSizeSp = if (wide) 15 else 14,
                artistFontSizeSp = 12,
                horizontalPaddingDp = if (wide) 14 else 10,
                verticalPaddingDp = 6,
                itemSpacingDp = 4,
                buttonGapDp = if (wide) 16 else 10,
            )
        }
        else -> {
            val wide = w >= 280f
            val narrow = w < 220f
            WidgetLayoutSpec(
                tier = WidgetLayoutTier.ROOMY_STACKED,
                showCover = true,
                coverSizeDp = when {
                    narrow -> 56
                    h >= 180f -> 72
                    else -> 64
                },
                coverCornerRadiusDp = if (narrow) 16 else 18,
                showArtist = true,
                showPrevNext = true,
                showNextUp = true,
                playButtonSizeDp = if (narrow) 52 else 56,
                transportButtonSizeDp = if (narrow) 44 else 48,
                titleFontSizeSp = if (wide) 17 else 15,
                artistFontSizeSp = 13,
                horizontalPaddingDp = when {
                    wide -> 16
                    narrow -> 8
                    else -> 12
                },
                verticalPaddingDp = 10,
                itemSpacingDp = 10,
                buttonGapDp = when {
                    wide -> 18
                    narrow -> 8
                    else -> 14
                },
            )
        }
    }
}

fun emptyUsesCompactLayout(heightDp: Float): Boolean = heightDp < 104f

fun emptyMinHeightDp(heightDp: Float): Int =
    if (emptyUsesCompactLayout(heightDp)) 52 else 104

fun errorBannerMaxLines(heightDp: Float): Int = if (heightDp >= 130f) 2 else 1

fun errorMinHeightDp(heightDp: Float): Int {
    val bannerTextHeight = errorBannerMaxLines(heightDp) * 17
    val bannerHeight = bannerTextHeight + 14
    return bannerHeight + 6 + 48 + 16
}
