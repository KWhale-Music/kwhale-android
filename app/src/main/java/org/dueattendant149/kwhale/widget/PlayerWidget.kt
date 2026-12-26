package org.dueattendant149.kwhale.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.components.CircleIconButton
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.components.SquareIconButton
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.dueattendant149.kwhale.MainActivity
import org.dueattendant149.kwhale.R

private const val COVER_DECODE_PX = 256
private const val RECEIVER_SYNC_TIMEOUT_MS = 8_000L

private val widgetArtCache = object : LruCache<String, Bitmap>(2) {}

/**
 * Stateless home-screen player widget.
 *
 * Uses [SizeMode.Exact] so non-standard launcher grids (e.g. SquareHome 2 ~235x104dp)
 * never down-bucket into a tiny 56dp row that strips cover and artist. Renders pure
 * system Material You ([GlanceTheme.colors]) with strictly 3 controls: Prev / Play-Pause / Next.
 */
class PlayerWidget : GlanceAppWidget(errorUiLayout = R.layout.widget_error) {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val prefs = currentState<Preferences>()
            GlanceTheme {
                PlayerWidgetContent(prefs)
            }
        }
    }

    override fun onCompositionError(context: Context, glanceId: GlanceId, layoutId: Int, error: Throwable) {
        Log.e(WIDGET_TAG, "composition error for glanceId=$glanceId", error)
        val appContext = context.applicationContext
        try {
            val appWidgetId = try {
                GlanceAppWidgetManager(appContext).getAppWidgetId(glanceId)
            } catch (t: Throwable) {
                Log.w(WIDGET_TAG, "getAppWidgetId failed in onCompositionError, falling back to layoutId", t)
                layoutId
            }
            val intent = openPlayerIntent(appContext)
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val views = RemoteViews(appContext.packageName, R.layout.widget_error).apply {
                setOnClickPendingIntent(R.id.widget_error_root, pendingIntent)
                setOnClickPendingIntent(R.id.widget_error_open, pendingIntent)
                setTextViewText(R.id.widget_error_message, formatWidgetError(error.message))
            }
            AppWidgetManager.getInstance(appContext).updateAppWidget(appWidgetId, views)
        } catch (t: Throwable) {
            Log.e(WIDGET_TAG, "Failed to render fallback error RemoteViews", t)
            super.onCompositionError(context, glanceId, layoutId, error)
        }
    }
}

@Composable
private fun PlayerWidgetContent(prefs: Preferences) {
    val uiState = resolveWidgetUiState(
        title = prefs[WidgetPrefs.title].orEmpty(),
        artist = prefs[WidgetPrefs.artist].orEmpty(),
        isPlaying = prefs[WidgetPrefs.isPlaying] ?: false,
        artPath = prefs[WidgetPrefs.artPath].orEmpty(),
        statusRaw = prefs[WidgetPrefs.status],
        errorMsg = prefs[WidgetPrefs.errorMsg].orEmpty(),
        hasQueue = prefs[WidgetPrefs.hasQueue] ?: false,
        nextTitle = prefs[WidgetPrefs.nextTitle].orEmpty(),
    )
    val size = LocalSize.current
    val layout = widgetLayoutSpec(size.width.value, size.height.value)

    val context = LocalContext.current
    val openPlayerAction = actionStartActivity(openPlayerIntent(context))
    val toggleAction = actionRunCallback<TogglePlaybackAction>()
    val nextAction = actionRunCallback<NextTrackAction>()
    val previousAction = actionRunCallback<PreviousTrackAction>()
    val retryAction = actionRunCallback<RetryWidgetAction>()

    Scaffold(
        modifier = GlanceModifier.fillMaxSize(),
        backgroundColor = GlanceTheme.colors.surface,
        horizontalPadding = 0.dp,
    ) {
        when (uiState) {
            is WidgetUiState.Track -> TrackContent(
                state = uiState,
                layout = layout,
                openPlayerAction = openPlayerAction,
                toggleAction = toggleAction,
                nextAction = nextAction,
                previousAction = previousAction,
            )
            is WidgetUiState.Empty -> EmptyContent(
                state = uiState,
                heightDp = size.height.value,
                widthDp = size.width.value,
                openPlayerAction = openPlayerAction,
                toggleAction = toggleAction,
            )
            is WidgetUiState.Error -> ErrorContent(
                state = uiState,
                heightDp = size.height.value,
                widthDp = size.width.value,
                openPlayerAction = openPlayerAction,
                retryAction = retryAction,
            )
        }
    }
}

@Composable
private fun TrackContent(
    state: WidgetUiState.Track,
    layout: WidgetLayoutSpec,
    openPlayerAction: Action,
    toggleAction: Action,
    nextAction: Action,
    previousAction: Action,
) {
    val iconRes = when (transportIconFor(state.isPlaying)) {
        TransportIcon.PAUSE -> R.drawable.ic_pause
        TransportIcon.PLAY -> R.drawable.player_play
    }
    val iconDescription = if (state.isPlaying) "Пауза" else "Слушать"

    if (layout.tier == WidgetLayoutTier.SINGLE_ROW) {
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(
                    horizontal = layout.horizontalPaddingDp.dp,
                    vertical = layout.verticalPaddingDp.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (layout.showCover) {
                CoverOrPlaceholder(
                    artPath = state.artPath,
                    sizeDp = layout.coverSizeDp,
                    cornerRadiusDp = layout.coverCornerRadiusDp,
                    modifier = GlanceModifier.clickable(openPlayerAction),
                )
                Spacer(GlanceModifier.width(layout.itemSpacingDp.dp))
            }
            TrackTextColumn(
                title = state.title,
                artist = state.artist,
                nextTitle = null,
                showArtist = layout.showArtist,
                titleFontSizeSp = layout.titleFontSizeSp,
                artistFontSizeSp = layout.artistFontSizeSp,
                titleMaxLines = 1,
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(openPlayerAction),
            )
            Spacer(GlanceModifier.width(layout.itemSpacingDp.dp))
            PreviousButton(layout.transportButtonSizeDp, previousAction)
            Spacer(GlanceModifier.width(layout.buttonGapDp.dp))
            PlayPauseButton(layout.playButtonSizeDp, state.isPlaying, iconRes, iconDescription, toggleAction)
            Spacer(GlanceModifier.width(layout.buttonGapDp.dp))
            NextButton(layout.transportButtonSizeDp, nextAction)
        }
        return
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .padding(
                horizontal = layout.horizontalPaddingDp.dp,
                vertical = layout.verticalPaddingDp.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (layout.showCover) {
                CoverOrPlaceholder(
                    artPath = state.artPath,
                    sizeDp = layout.coverSizeDp,
                    cornerRadiusDp = layout.coverCornerRadiusDp,
                    modifier = GlanceModifier.clickable(openPlayerAction),
                )
                Spacer(GlanceModifier.width(if (layout.tier == WidgetLayoutTier.ROOMY_STACKED) 12.dp else 8.dp))
            }
            TrackTextColumn(
                title = state.title,
                artist = state.artist,
                nextTitle = if (layout.showNextUp) state.nextTitle else null,
                showArtist = layout.showArtist,
                titleFontSizeSp = layout.titleFontSizeSp,
                artistFontSizeSp = layout.artistFontSizeSp,
                titleMaxLines = if (layout.tier == WidgetLayoutTier.ROOMY_STACKED) 2 else 1,
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(openPlayerAction),
            )
        }

        Spacer(GlanceModifier.height(layout.itemSpacingDp.dp))

        // Full-width balanced 3-button M3 Expressive dock (Prev / hero Play-Pause / Next).
        val btnH = layout.playButtonSizeDp
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PillTransportButton(
                iconRes = R.drawable.ic_previous,
                contentDescription = "Предыдущий трек",
                heightDp = btnH,
                cornerRadiusDp = btnH / 2,
                backgroundColor = GlanceTheme.colors.secondaryContainer,
                contentColor = GlanceTheme.colors.onSecondaryContainer,
                onClick = previousAction,
                modifier = GlanceModifier.width((btnH + 12).dp),
            )
            Spacer(GlanceModifier.width(layout.buttonGapDp.dp))
            PillTransportButton(
                iconRes = iconRes,
                contentDescription = iconDescription,
                heightDp = btnH,
                cornerRadiusDp = if (state.isPlaying) 14 else btnH / 2,
                backgroundColor = GlanceTheme.colors.primary,
                contentColor = GlanceTheme.colors.onPrimary,
                onClick = toggleAction,
                modifier = GlanceModifier.defaultWeight(),
                iconSizeDp = (btnH * 0.54f).toInt().coerceIn(20, 26),
            )
            Spacer(GlanceModifier.width(layout.buttonGapDp.dp))
            PillTransportButton(
                iconRes = R.drawable.ic_next,
                contentDescription = "Следующий трек",
                heightDp = btnH,
                cornerRadiusDp = btnH / 2,
                backgroundColor = GlanceTheme.colors.secondaryContainer,
                contentColor = GlanceTheme.colors.onSecondaryContainer,
                onClick = nextAction,
                modifier = GlanceModifier.width((btnH + 12).dp),
            )
        }
    }
}

@Composable
private fun PillTransportButton(
    iconRes: Int,
    contentDescription: String,
    heightDp: Int,
    cornerRadiusDp: Int,
    backgroundColor: ColorProvider,
    contentColor: ColorProvider,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    iconSizeDp: Int = 20,
) {
    Box(
        modifier = modifier
            .height(heightDp.dp)
            .cornerRadius(cornerRadiusDp.dp)
            .background(backgroundColor)
            .clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(iconRes),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(contentColor),
            modifier = GlanceModifier.size(iconSizeDp.dp),
        )
    }
}

@Composable
private fun TrackTextColumn(
    title: String,
    artist: String,
    nextTitle: String?,
    showArtist: Boolean,
    titleFontSizeSp: Int,
    artistFontSizeSp: Int,
    titleMaxLines: Int,
    modifier: GlanceModifier = GlanceModifier,
) {
    Column(modifier = modifier) {
        if (!nextTitle.isNullOrBlank()) {
            Box(
                modifier = GlanceModifier
                    .cornerRadius(10.dp)
                    .background(GlanceTheme.colors.surfaceVariant)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "Далее: $nextTitle",
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                )
            }
            Spacer(GlanceModifier.height(4.dp))
        }
        Text(
            text = title,
            maxLines = titleMaxLines,
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = titleFontSizeSp.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
        if (showArtist) {
            Spacer(GlanceModifier.height(2.dp))
            Text(
                text = artist,
                maxLines = 1,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurfaceVariant,
                    fontSize = artistFontSizeSp.sp,
                ),
            )
        }
    }
}

/**
 * M3 Expressive play/pause shape morph: rounded square while playing (pause),
 * circle while paused (play), using pure system Material You colors.
 */
@Composable
private fun PlayPauseButton(
    sizeDp: Int,
    isPlaying: Boolean,
    iconRes: Int,
    contentDescription: String,
    onClick: Action,
) {
    if (isPlaying) {
        SquareIconButton(
            imageProvider = ImageProvider(iconRes),
            contentDescription = contentDescription,
            onClick = onClick,
            modifier = GlanceModifier.size(sizeDp.dp),
            backgroundColor = GlanceTheme.colors.primary,
            contentColor = GlanceTheme.colors.onPrimary,
        )
    } else {
        CircleIconButton(
            imageProvider = ImageProvider(iconRes),
            contentDescription = contentDescription,
            onClick = onClick,
            modifier = GlanceModifier.size(sizeDp.dp),
            backgroundColor = GlanceTheme.colors.primary,
            contentColor = GlanceTheme.colors.onPrimary,
        )
    }
}

@Composable
private fun PreviousButton(sizeDp: Int, onClick: Action) {
    CircleIconButton(
        imageProvider = ImageProvider(R.drawable.ic_previous),
        contentDescription = "Предыдущий трек",
        onClick = onClick,
        modifier = GlanceModifier.size(sizeDp.dp),
        backgroundColor = GlanceTheme.colors.secondaryContainer,
        contentColor = GlanceTheme.colors.onSecondaryContainer,
    )
}

@Composable
private fun NextButton(sizeDp: Int, onClick: Action) {
    CircleIconButton(
        imageProvider = ImageProvider(R.drawable.ic_next),
        contentDescription = "Следующий трек",
        onClick = onClick,
        modifier = GlanceModifier.size(sizeDp.dp),
        backgroundColor = GlanceTheme.colors.secondaryContainer,
        contentColor = GlanceTheme.colors.onSecondaryContainer,
    )
}

@Composable
private fun CoverOrPlaceholder(
    artPath: String?,
    sizeDp: Int,
    cornerRadiusDp: Int,
    modifier: GlanceModifier = GlanceModifier,
) {
    val bitmap = remember(artPath) { decodeWidgetArt(artPath) }
    if (bitmap != null) {
        Image(
            provider = ImageProvider(bitmap),
            contentDescription = "Обложка трека",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(sizeDp.dp)
                .cornerRadius(cornerRadiusDp.dp),
        )
    } else {
        Box(
            modifier = modifier
                .size(sizeDp.dp)
                .cornerRadius(cornerRadiusDp.dp)
                .background(GlanceTheme.colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_music_note),
                contentDescription = null,
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer),
                modifier = GlanceModifier.size((sizeDp * 0.56).toInt().coerceAtLeast(16).dp),
            )
        }
    }
}

@Composable
private fun MusicNoteBadge(sizeDp: Int, iconSizeDp: Int, cornerRadiusDp: Int) {
    Box(
        modifier = GlanceModifier
            .size(sizeDp.dp)
            .cornerRadius(cornerRadiusDp.dp)
            .background(GlanceTheme.colors.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_music_note),
            contentDescription = null,
            colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer),
            modifier = GlanceModifier.size(iconSizeDp.dp),
        )
    }
}

@Composable
private fun EmptyContent(
    state: WidgetUiState.Empty,
    heightDp: Float,
    widthDp: Float,
    openPlayerAction: Action,
    toggleAction: Action,
) {
    if (emptyUsesCompactLayout(heightDp)) {
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .clickable(openPlayerAction)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MusicNoteBadge(sizeDp = 40, iconSizeDp = 24, cornerRadiusDp = 12)
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = "Ничего не играет",
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                Text(
                    text = "Открыть плеер",
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }
        return
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(openPlayerAction)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MusicNoteBadge(sizeDp = 40, iconSizeDp = 24, cornerRadiusDp = 12)
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = "Ничего не играет",
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                if (heightDp >= 116f) {
                    Text(
                        text = "KWhale",
                        maxLines = 1,
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 12.sp,
                        ),
                    )
                }
            }
        }

        Spacer(GlanceModifier.height(4.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val showPill = !state.hasQueue || widthDp >= 230f
            if (showPill) {
                WidgetPillButton(
                    text = "Открыть плеер",
                    onClick = openPlayerAction,
                    backgroundColor = GlanceTheme.colors.primary,
                    contentColor = GlanceTheme.colors.onPrimary,
                )
            }
            if (state.hasQueue) {
                if (showPill) Spacer(GlanceModifier.width(10.dp))
                CircleIconButton(
                    imageProvider = ImageProvider(R.drawable.player_play),
                    contentDescription = "Слушать",
                    onClick = toggleAction,
                    modifier = GlanceModifier.size(48.dp),
                    backgroundColor = GlanceTheme.colors.primaryContainer,
                    contentColor = GlanceTheme.colors.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun ErrorContent(
    state: WidgetUiState.Error,
    heightDp: Float,
    widthDp: Float,
    openPlayerAction: Action,
    retryAction: Action,
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(openPlayerAction)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!state.title.isNullOrBlank() && heightDp >= 180f) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverOrPlaceholder(
                    artPath = state.artPath,
                    sizeDp = 32,
                    cornerRadiusDp = 8,
                )
                Spacer(GlanceModifier.width(8.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = state.title,
                        maxLines = 1,
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                    if (!state.artist.isNullOrBlank()) {
                        Text(
                            text = state.artist,
                            maxLines = 1,
                            style = TextStyle(
                                color = GlanceTheme.colors.onSurfaceVariant,
                                fontSize = 11.sp,
                            ),
                        )
                    }
                }
            }
            Spacer(GlanceModifier.height(6.dp))
        }

        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(GlanceTheme.colors.errorContainer)
                .cornerRadius(14.dp)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = state.message,
                maxLines = errorBannerMaxLines(heightDp),
                style = TextStyle(
                    color = GlanceTheme.colors.onErrorContainer,
                    fontSize = 12.sp,
                ),
            )
        }

        Spacer(GlanceModifier.height(6.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            WidgetPillButton(
                text = "Повторить",
                onClick = retryAction,
                backgroundColor = GlanceTheme.colors.primary,
                contentColor = GlanceTheme.colors.onPrimary,
            )
            if (widthDp >= 270f) {
                Spacer(GlanceModifier.width(8.dp))
                WidgetPillButton(
                    text = "Открыть плеер",
                    onClick = openPlayerAction,
                    backgroundColor = GlanceTheme.colors.secondaryContainer,
                    contentColor = GlanceTheme.colors.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun WidgetPillButton(
    text: String,
    onClick: Action,
    backgroundColor: ColorProvider,
    contentColor: ColorProvider,
) {
    Box(
        modifier = GlanceModifier
            .height(48.dp)
            .background(backgroundColor)
            .cornerRadius(24.dp)
            .clickable(onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            maxLines = 1,
            style = TextStyle(
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}

private fun decodeWidgetArt(artPath: String?): Bitmap? {
    if (artPath.isNullOrBlank()) return null
    val cached = synchronized(widgetArtCache) { widgetArtCache.get(artPath) }
    if (cached != null && !cached.isRecycled) return cached

    val file = File(artPath)
    if (!file.isFile || file.length() <= 0L) return null
    return try {
        val result = if (artPath.contains("/widget_art/")) {
            // WidgetStatePublisher already saves covers resized to 256x256 JPEG.
            BitmapFactory.decodeFile(artPath)
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(artPath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= COVER_DECODE_PX &&
                bounds.outHeight / (sample * 2) >= COVER_DECODE_PX
            ) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(artPath, options) ?: return null
            if (maxOf(decoded.width, decoded.height) > COVER_DECODE_PX) {
                val ratio = minOf(
                    COVER_DECODE_PX.toFloat() / decoded.width,
                    COVER_DECODE_PX.toFloat() / decoded.height,
                )
                val scaled = Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true,
                )
                if (scaled !== decoded) decoded.recycle()
                scaled
            } else {
                decoded
            }
        }
        if (result != null) {
            synchronized(widgetArtCache) { widgetArtCache.put(artPath, result) }
        }
        result
    } catch (t: Throwable) {
        Log.w(WIDGET_TAG, "Failed to decode local widget cover at $artPath", t)
        null
    }
}

private fun openPlayerIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java).apply {
        putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

class PlayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlayerWidget()

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        syncWithPlayerAsync(context, refreshController = true)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        syncWithPlayerAsync(context, refreshController = false)
    }

    // Do NOT call goAsync() here: GlanceAppWidgetReceiver.onUpdate()/onEnabled() already
    // owns the BroadcastReceiver PendingResult, so a second goAsync() returns null and
    // crashes with NullPointerException in PendingResult.finish().
    private fun syncWithPlayerAsync(context: Context, refreshController: Boolean) {
        if (!syncInFlight.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        WidgetStatePublisher.widgetScope.launch {
            try {
                withTimeoutOrNull(RECEIVER_SYNC_TIMEOUT_MS) {
                    if (refreshController) {
                        WidgetStatePublisher.refreshFromMediaController(
                            appContext,
                            connectTimeoutMs = 4_000L,
                            showErrorOnFailure = false,
                        )
                    }
                    WidgetStatePublisher.ensureInitialized(appContext)
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(WIDGET_TAG, "Receiver widget sync failed", t)
                try {
                    WidgetStatePublisher.ensureInitialized(appContext)
                } catch (innerCe: kotlinx.coroutines.CancellationException) {
                    throw innerCe
                } catch (inner: Throwable) {
                    Log.w(WIDGET_TAG, "ensureInitialized fallback failed", inner)
                }
            } finally {
                syncInFlight.set(false)
            }
        }
    }

    companion object {
        private val syncInFlight = AtomicBoolean(false)
    }
}
