package org.dueattendant149.kwhale.widget

/**
 * Pure, Android-free state and sizing logic for the home-screen player widget.
 *
 * Kept free of framework classes so every branch (state mapping, Play/Pause icon,
 * adaptive layout selection, error text formatting, minimum-size guarantees) is
 * verified by plain JVM unit tests.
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
): WidgetUiState {
    val cleanTitle = title.trim()
    val cleanArtist = artist.trim().ifEmpty { DEFAULT_ARTIST_LABEL }
    val cleanArtPath = artPath.trim().takeIf { it.isNotEmpty() }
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
                )
            }
        }
        null -> {
            // Preferences have not been populated yet (first composition after placement):
            // render a deterministic track or empty card immediately — never a loading spinner.
            if (cleanTitle.isNotEmpty()) {
                WidgetUiState.Track(
                    title = cleanTitle,
                    artist = cleanArtist,
                    isPlaying = isPlaying,
                    artPath = cleanArtPath,
                    hasQueue = hasQueue,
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
            val textBlockHeight = titleFontSizeSp + (if (showArtist) artistFontSizeSp + 4 else 0) + 6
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
            if (tier == WidgetLayoutTier.SINGLE_ROW) {
                val coverPart = if (showCover) coverSizeDp + itemSpacingDp else 0
                val buttonsPart = if (showPrevNext) {
                    2 * transportButtonSizeDp + playButtonSizeDp + 2 * buttonGapDp
                } else {
                    playButtonSizeDp
                }
                return pad + coverPart + MIN_TEXT_COLUMN_DP + itemSpacingDp + buttonsPart
            }
            val transportRow = if (showPrevNext) {
                2 * transportButtonSizeDp + playButtonSizeDp + 2 * buttonGapDp
            } else {
                playButtonSizeDp
            }
            val topRow = if (showCover) coverSizeDp + itemSpacingDp + MIN_TEXT_COLUMN_DP else MIN_TEXT_COLUMN_DP
            return pad + maxOf(transportRow, topRow)
        }

    companion object {
        private const val MIN_TEXT_COLUMN_DP = 48
    }
}

fun widgetLayoutSpec(widthDp: Float, heightDp: Float): WidgetLayoutSpec {
    val w = widthDp.coerceAtLeast(1f)
    val h = heightDp.coerceAtLeast(1f)

    return when {
        h < 120f -> {
            val showPrevNext = w >= 300f
            val showCover = if (showPrevNext) w >= 260f else w >= 190f
            WidgetLayoutSpec(
                tier = WidgetLayoutTier.SINGLE_ROW,
                showCover = showCover,
                coverSizeDp = 48,
                coverCornerRadiusDp = 12,
                showArtist = h >= 92f,
                showPrevNext = showPrevNext,
                playButtonSizeDp = 48,
                transportButtonSizeDp = 48,
                titleFontSizeSp = 14,
                artistFontSizeSp = 12,
                horizontalPaddingDp = if (w >= 200f) 10 else 8,
                verticalPaddingDp = 6,
                itemSpacingDp = if (w >= 200f) 10 else 8,
                buttonGapDp = 6,
            )
        }
        h < 148f || w < 230f -> {
            WidgetLayoutSpec(
                tier = WidgetLayoutTier.COMPACT_STACKED,
                showCover = w >= 150f,
                coverSizeDp = 48,
                coverCornerRadiusDp = 12,
                showArtist = true,
                showPrevNext = w >= 192f,
                playButtonSizeDp = 48,
                transportButtonSizeDp = 48,
                titleFontSizeSp = 14,
                artistFontSizeSp = 12,
                horizontalPaddingDp = 8,
                verticalPaddingDp = 6,
                itemSpacingDp = 4,
                buttonGapDp = 12,
            )
        }
        else -> {
            val widePadding = w >= 300f
            WidgetLayoutSpec(
                tier = WidgetLayoutTier.ROOMY_STACKED,
                showCover = true,
                coverSizeDp = if (h >= 180f) 64 else 56,
                coverCornerRadiusDp = 16,
                showArtist = true,
                showPrevNext = true,
                playButtonSizeDp = 56,
                transportButtonSizeDp = 48,
                titleFontSizeSp = if (w >= 280f) 16 else 15,
                artistFontSizeSp = 13,
                horizontalPaddingDp = if (widePadding) 16 else 12,
                verticalPaddingDp = 10,
                itemSpacingDp = 8,
                buttonGapDp = if (widePadding) 16 else 12,
            )
        }
    }
}

fun emptyUsesCompactLayout(heightDp: Float): Boolean = heightDp < 106f

fun emptyMinHeightDp(heightDp: Float): Int =
    if (emptyUsesCompactLayout(heightDp)) {
        // 40dp icon box + 12dp vertical padding.
        40 + 12
    } else {
        // 40dp top row + 4dp gap + 48dp action button + 12dp vertical padding.
        40 + 4 + 48 + 12
    }

fun errorBannerMaxLines(heightDp: Float): Int = if (heightDp >= 130f) 2 else 1

fun errorMinHeightDp(heightDp: Float): Int {
    val bannerTextHeight = errorBannerMaxLines(heightDp) * 17
    val bannerHeight = bannerTextHeight + 14
    // Banner + 6dp gap + 48dp button + 16dp vertical padding (8dp top/bottom).
    return bannerHeight + 6 + 48 + 16
}
