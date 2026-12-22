package org.dueattendant149.kwhale.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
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
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.MainActivity
import org.dueattendant149.kwhale.R
import org.dueattendant149.kwhale.design.ThemeMode
import org.dueattendant149.kwhale.player.PlaybackCache
import org.dueattendant149.kwhale.player.PlaybackService
import org.dueattendant149.kwhale.player.WidgetControlAction
import org.dueattendant149.kwhale.player.mediaItemWithExtras
import kotlin.coroutines.resume

/**
 * Home-screen player widget with reactive Glance state, cover-tinted radial
 * backdrop, native single-line ellipsizing, and cold-start queue restore.
 */
class PlayerWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(180.dp, 84.dp),
            DpSize(250.dp, 100.dp),
            DpSize(320.dp, 116.dp),
        ),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val resolved = resolveWidgetDisplayState(context, id)
        val assets = loadWidgetVisuals(context, resolved.coverUrl, resolved.darkTheme)

        val rootAction = actionStartActivity(
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
        )
        val queueAction = actionStartActivity(
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_QUEUE, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
        )

        provideContent {
            // `resolved` comes from PlaybackService's live snapshot and matches `assets` cover.
            val title = resolved.title
            val artist = resolved.artist
            val isPlaying = resolved.isPlaying

            val widgetSize = LocalSize.current
            val compact = widgetSize.width < 230.dp || widgetSize.height < 96.dp
            val wide = widgetSize.width >= 300.dp
            val coverSize = when {
                compact -> 66.dp
                wide -> 94.dp
                else -> 86.dp
            }
            val outerPad = if (compact) 9.dp else 11.dp

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(26.dp)
                    .background(assets.surfaceFallback)
                    .clickable(rootAction),
            ) {
                Image(
                    provider = ImageProvider(assets.backdrop),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = GlanceModifier.fillMaxSize(),
                )

                Row(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .padding(horizontal = outerPad, vertical = outerPad),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (assets.cover != null) {
                        Image(
                            provider = ImageProvider(assets.cover),
                            contentDescription = "Обложка",
                            contentScale = ContentScale.Crop,
                            modifier = GlanceModifier.size(coverSize),
                        )
                    } else {
                        Box(
                            modifier = GlanceModifier
                                .size(coverSize)
                                .cornerRadius(if (compact) 14.dp else 18.dp)
                                .background(assets.placeholderBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                provider = ImageProvider(R.drawable.ic_music_note),
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(ColorProvider(assets.artistColor)),
                                modifier = GlanceModifier.size(if (compact) 28.dp else 36.dp),
                            )
                        }
                    }

                    Spacer(GlanceModifier.width(if (compact) 10.dp else 14.dp))

                    Column(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .fillMaxHeight(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Row(
                            modifier = GlanceModifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(
                                modifier = GlanceModifier
                                    .defaultWeight()
                                    .padding(top = if (compact) 0.dp else 2.dp),
                            ) {
                                Text(
                                    text = title,
                                    maxLines = 1,
                                    style = TextStyle(
                                        color = ColorProvider(assets.titleColor),
                                        fontSize = if (compact) 15.sp else 17.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                )
                                Spacer(GlanceModifier.height(if (compact) 1.dp else 2.dp))
                                Text(
                                    text = artist,
                                    maxLines = 1,
                                    style = TextStyle(
                                        color = ColorProvider(assets.artistColor),
                                        fontSize = if (compact) 12.sp else 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                )
                            }

                            Box(
                                modifier = GlanceModifier
                                    .size(if (compact) 28.dp else 32.dp)
                                    .cornerRadius(16.dp)
                                    .clickable(queueAction),
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    provider = ImageProvider(R.drawable.ic_queue_music),
                                    contentDescription = "Очередь",
                                    colorFilter = ColorFilter.tint(ColorProvider(assets.controlTint)),
                                    modifier = GlanceModifier.size(if (compact) 19.dp else 22.dp),
                                )
                            }
                        }

                        Spacer(GlanceModifier.defaultWeight())

                        Row(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .padding(bottom = if (compact) 0.dp else 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ControlButton(
                                icon = R.drawable.ic_previous,
                                hitSize = if (compact) 36 else 44,
                                iconSize = if (compact) 22 else 26,
                                description = "Предыдущий трек",
                                tint = assets.controlTint,
                                action = actionRunCallback<PreviousTrackAction>(),
                            )
                            Spacer(GlanceModifier.width(if (compact) 8.dp else 20.dp))
                            ControlButton(
                                icon = if (isPlaying) R.drawable.ic_pause else R.drawable.player_play,
                                hitSize = if (compact) 40 else 48,
                                iconSize = if (compact) 28 else 34,
                                description = if (isPlaying) "Пауза" else "Играть",
                                tint = assets.controlTint,
                                action = actionRunCallback<TogglePlaybackAction>(),
                            )
                            Spacer(GlanceModifier.width(if (compact) 8.dp else 20.dp))
                            ControlButton(
                                icon = R.drawable.ic_next,
                                hitSize = if (compact) 36 else 44,
                                iconSize = if (compact) 22 else 26,
                                description = "Следующий трек",
                                tint = assets.controlTint,
                                action = actionRunCallback<NextTrackAction>(),
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun loadWidgetVisuals(
        context: Context,
        url: String?,
        darkTheme: Boolean,
    ): WidgetVisuals {
        val cacheKey = "$darkTheme|${url.orEmpty()}"
        synchronized(visualsCache) {
            val hit = visualsCache[cacheKey]
            if (hit != null) {
                // Keep misses briefly (60s) so offline/error covers never re-run network on every tap.
                if (hit.second.cover != null || System.currentTimeMillis() - hit.first < 60_000L) {
                    return hit.second
                }
            }
        }

        val rawCover = if (url.isNullOrBlank()) {
            null
        } else {
            withTimeoutOrNull(2_000) {
                withContext(Dispatchers.IO) {
                    org.dueattendant149.kwhale.util.suspendRunCatching {
                        val result = Coil.imageLoader(context).execute(
                            ImageRequest.Builder(context)
                                .data(url)
                                .allowHardware(false)
                                .size(COVER_PX)
                                .build(),
                        )
                        val drawable = (result as? SuccessResult)?.drawable ?: return@suspendRunCatching null
                        drawable.toBitmap(COVER_PX, COVER_PX, Bitmap.Config.ARGB_8888)
                    }.getOrNull()
                }
            }
        }
        val visuals = withContext(Dispatchers.Default) {
            val useDarkBackdrop = rawCover != null || darkTheme
            val palette = extractPalette(rawCover, darkTheme = useDarkBackdrop)
            val roundedCover = rawCover?.let { roundBitmap(it, it.width * 0.19f) }
            val backdrop = buildBackdropBitmap(palette.primaryGlow, palette.secondaryGlow, useDarkBackdrop)
            WidgetVisuals(
                cover = roundedCover,
                backdrop = backdrop,
                surfaceFallback = if (useDarkBackdrop) Color(0xFF141218) else Color(0xFFF3F4F8),
                placeholderBg = if (useDarkBackdrop) Color(0xFF231E33) else Color(0xFFE3E6F0),
                titleColor = if (useDarkBackdrop) Color(0xFFF8F9FB) else Color(0xFF151821),
                artistColor = Color(palette.artistTint),
                controlTint = if (useDarkBackdrop) Color(0xF5FFFFFF) else Color(0xFF1C202B),
            )
        }
        synchronized(visualsCache) {
            visualsCache[cacheKey] = System.currentTimeMillis() to visuals
        }
        return visuals
    }

    private fun extractPalette(bitmap: Bitmap?, darkTheme: Boolean): WidgetPalette {
        if (bitmap == null) {
            return if (darkTheme) {
                WidgetPalette(
                    primaryGlow = 0xFF3E3168.toInt(),
                    secondaryGlow = 0xFF22304C.toInt(),
                    artistTint = 0xFFB8BDD0.toInt(),
                )
            } else {
                WidgetPalette(
                    primaryGlow = 0xFFD9DFF2.toInt(),
                    secondaryGlow = 0xFFE7ECF8.toInt(),
                    artistTint = 0xFF4F5A73.toInt(),
                )
            }
        }
        val sample = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
        val hsl = FloatArray(3)
        var bestScore = -1f
        var bestHue = 260f
        var bestSat = 0.45f
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        val count = sample.width * sample.height

        for (y in 0 until sample.height) {
            for (x in 0 until sample.width) {
                val px = sample.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                sumR += r
                sumG += g
                sumB += b

                ColorUtils.RGBToHSL(r, g, b, hsl)
                val s = hsl[1]
                val l = hsl[2]
                if (l in 0.12f..0.85f && s > 0.16f) {
                    val lightnessWeight = 1f - kotlin.math.abs(l - 0.45f)
                    val score = s * 2.2f + lightnessWeight * 0.5f
                    if (score > bestScore) {
                        bestScore = score
                        bestHue = hsl[0]
                        bestSat = s
                    }
                }
            }
        }
        if (sample !== bitmap) sample.recycle()

        if (bestScore < 0f) {
            val avg = ((sumR / count).toInt() shl 16) or
                ((sumG / count).toInt() shl 8) or
                (sumB / count).toInt() or
                (0xFF shl 24)
            ColorUtils.colorToHSL(avg, hsl)
            bestHue = hsl[0]
            bestSat = hsl[1].coerceAtLeast(0.18f)
        }

        val primaryGlow = ColorUtils.HSLToColor(
            floatArrayOf(bestHue, bestSat.coerceIn(0.40f, 0.88f), 0.25f),
        )
        val secondaryHue = (bestHue + 18f) % 360f
        val secondaryGlow = ColorUtils.HSLToColor(
            floatArrayOf(secondaryHue, bestSat.coerceIn(0.30f, 0.75f), 0.21f),
        )
        val artistTint = ColorUtils.HSLToColor(
            floatArrayOf(bestHue, bestSat.coerceIn(0.24f, 0.52f), 0.74f),
        )
        return WidgetPalette(primaryGlow, secondaryGlow, artistTint)
    }

    private fun buildBackdropBitmap(primaryGlow: Int, secondaryGlow: Int, darkTheme: Boolean): Bitmap {
        val w = BACKDROP_W
        val h = BACKDROP_H
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val foundationStart = if (darkTheme) 0xFF131118.toInt() else 0xFFF3F4F8.toInt()
        val foundationMid = if (darkTheme) 0xFF121017.toInt() else 0xFFECEFF6.toInt()
        val foundationEnd = if (darkTheme) 0xFF16131D.toInt() else 0xFFE6EBF5.toInt()
        val baseTop = ColorUtils.blendARGB(foundationStart, primaryGlow, 0.28f)
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(baseTop, foundationMid, foundationEnd),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), basePaint)

        val leftGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.16f,
                h * 0.45f,
                w * 0.46f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(primaryGlow, if (darkTheme) 215 else 150),
                    ColorUtils.setAlphaComponent(primaryGlow, if (darkTheme) 85 else 50),
                    0x00000000,
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), leftGlowPaint)

        val rightGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.90f,
                h * 0.12f,
                w * 0.42f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(secondaryGlow, if (darkTheme) 170 else 120),
                    ColorUtils.setAlphaComponent(secondaryGlow, if (darkTheme) 55 else 40),
                    0x00000000,
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), rightGlowPaint)
        return out
    }

    private fun roundBitmap(source: Bitmap, radius: Float): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(
            RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()),
            radius,
            radius,
            paint,
        )
        return output
    }

    private data class ResolvedWidgetState(
        val title: String,
        val artist: String,
        val coverUrl: String?,
        val isPlaying: Boolean,
        val darkTheme: Boolean,
    )

    private data class WidgetPalette(
        val primaryGlow: Int,
        val secondaryGlow: Int,
        val artistTint: Int,
    )

    private data class WidgetVisuals(
        val cover: Bitmap?,
        val backdrop: Bitmap,
        val surfaceFallback: Color,
        val placeholderBg: Color,
        val titleColor: Color,
        val artistColor: Color,
        val controlTint: Color,
    )

    companion object {
        private const val COVER_PX = 160
        private const val BACKDROP_W = 320
        private const val BACKDROP_H = 128

        val KEY_TITLE = stringPreferencesKey("widget_title")
        val KEY_ARTIST = stringPreferencesKey("widget_artist")
        val KEY_COVER = stringPreferencesKey("widget_cover_url")
        val KEY_PLAYING = booleanPreferencesKey("widget_is_playing")

        private fun isDarkTheme(context: Context, mode: ThemeMode): Boolean = when (mode) {
            ThemeMode.DARK, ThemeMode.AMOLED -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> (
                context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                ) == Configuration.UI_MODE_NIGHT_YES
        }

        private val syncMutex = Mutex()
        private val lastRenderedSignature = mutableMapOf<String, String>()
        private val visualsCache = object : LinkedHashMap<String, Pair<Long, WidgetVisuals>>(12, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Pair<Long, WidgetVisuals>>?,
            ): Boolean = size > 8
        }

        private suspend fun resolveWidgetDisplayState(
            context: Context,
            glanceId: GlanceId? = null,
        ): ResolvedWidgetState {
            val app = context.applicationContext as KwhaleApp
            val darkTheme = isDarkTheme(context, app.settings.themeMode)
            // PlaybackService writes this snapshot straight from ExoPlayer — single source of truth.
            val snapshot = app.widgetSnapshot.load()
            if (snapshot != null && snapshot.title.isNotBlank()) {
                return ResolvedWidgetState(
                    title = snapshot.title,
                    artist = snapshot.artist,
                    coverUrl = snapshot.coverUrl,
                    isPlaying = snapshot.isPlaying,
                    darkTheme = darkTheme,
                )
            }
            if (glanceId != null) {
                val prefs = org.dueattendant149.kwhale.util.suspendRunCatching {
                    getAppWidgetState<Preferences>(context, PreferencesGlanceStateDefinition, glanceId)
                }.getOrNull()
                if (prefs != null && prefs[KEY_TITLE] != null) {
                    return ResolvedWidgetState(
                        title = prefs[KEY_TITLE] ?: "KWhale",
                        artist = prefs[KEY_ARTIST] ?: "Нет активного трека",
                        coverUrl = prefs[KEY_COVER],
                        isPlaying = prefs[KEY_PLAYING] ?: false,
                        darkTheme = darkTheme,
                    )
                }
            }
            if (!app.settings.loggedIn) {
                return ResolvedWidgetState(
                    title = "KWhale",
                    artist = "Войдите в аккаунт",
                    coverUrl = null,
                    isPlaying = false,
                    darkTheme = darkTheme,
                )
            }
            return ResolvedWidgetState(
                title = "KWhale",
                artist = "Нет активного трека",
                coverUrl = null,
                isPlaying = false,
                darkTheme = darkTheme,
            )
        }

        suspend fun syncAll(context: Context) {
            syncMutex.withLock {
                val manager = GlanceAppWidgetManager(context)
                val ids = org.dueattendant149.kwhale.util.suspendRunCatching {
                    manager.getGlanceIds(PlayerWidget::class.java)
                }.getOrDefault(emptyList())
                val liveKeys = ids.map { it.toString() }.toSet()
                lastRenderedSignature.keys.retainAll(liveKeys)
                if (ids.isEmpty()) return@withLock

                // Read snapshot INSIDE the lock so a queued call never pushes an older state over a newer one.
                val resolved = resolveWidgetDisplayState(context)
                val signature = listOf(
                    resolved.title,
                    resolved.artist,
                    resolved.coverUrl.orEmpty(),
                    resolved.isPlaying.toString(),
                    resolved.darkTheme.toString(),
                ).joinToString("|")
                val widget = PlayerWidget()
                for (gid in ids) {
                    org.dueattendant149.kwhale.util.suspendRunCatching {
                        val cur = getAppWidgetState<Preferences>(
                            context,
                            PreferencesGlanceStateDefinition,
                            gid,
                        )
                        val prefsMatch = cur[KEY_TITLE] == resolved.title &&
                            cur[KEY_ARTIST] == resolved.artist &&
                            cur[KEY_PLAYING] == resolved.isPlaying &&
                            cur[KEY_COVER] == resolved.coverUrl
                        if (!prefsMatch) {
                            updateAppWidgetState(context, PreferencesGlanceStateDefinition, gid) { prefs ->
                                prefs.toMutablePreferences().apply {
                                    this[KEY_TITLE] = resolved.title
                                    this[KEY_ARTIST] = resolved.artist
                                    if (resolved.coverUrl != null) {
                                        this[KEY_COVER] = resolved.coverUrl
                                    } else {
                                        remove(KEY_COVER)
                                    }
                                    this[KEY_PLAYING] = resolved.isPlaying
                                }
                            }
                        }
                        val key = gid.toString()
                        if (lastRenderedSignature[key] != signature || !prefsMatch) {
                            widget.update(context, gid)
                            lastRenderedSignature[key] = signature
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlButton(
    icon: Int,
    hitSize: Int,
    iconSize: Int,
    description: String,
    tint: Color,
    action: Action,
) {
    Box(
        modifier = GlanceModifier
            .size(hitSize.dp)
            .cornerRadius((hitSize / 2).dp)
            .clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = description,
            colorFilter = ColorFilter.tint(ColorProvider(tint)),
            modifier = GlanceModifier.size(iconSize.dp),
        )
    }
}

class PlayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlayerWidget()
}

private suspend fun handleTransportAction(context: Context, action: WidgetControlAction) {
    val app = context.applicationContext as KwhaleApp
    // Bind a dedicated MediaController straight to PlaybackService (runs inside PlaybackService's
    // process on ExoPlayer via session binder; bindService is allowed from background and does not
    // depend on Application's QueuePlanner or on ActionCallback lifetime after return).
    val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
    val future: ListenableFuture<MediaController> = MediaController.Builder(context, sessionToken).buildAsync()
    try {
        val ctrl = withTimeoutOrNull(5_000L) { awaitMediaController(context, future) }
        if (ctrl != null) {
            withContext(Dispatchers.Main.immediate) {
                when (action) {
                    WidgetControlAction.TOGGLE -> {
                        if (ctrl.isPlaying) {
                            ctrl.pause()
                        } else {
                            if (ctrl.mediaItemCount == 0) restoreSnapshotQueue(app, ctrl)
                            if (ctrl.playbackState == Player.STATE_ENDED) ctrl.seekToDefaultPosition(0)
                            if (ctrl.playbackState == Player.STATE_IDLE && ctrl.mediaItemCount > 0) ctrl.prepare()
                            ctrl.play()
                        }
                    }
                    WidgetControlAction.NEXT -> {
                        if (ctrl.mediaItemCount == 0) {
                            restoreSnapshotQueue(app, ctrl)
                        } else if (ctrl.hasNextMediaItem()) {
                            ctrl.seekToNextMediaItem()
                        } else {
                            ctrl.seekToDefaultPosition(0)
                        }
                    }
                    WidgetControlAction.PREVIOUS -> {
                        if (ctrl.mediaItemCount == 0) {
                            restoreSnapshotQueue(app, ctrl)
                        } else if (app.settings.previousRestartsTrack && ctrl.currentPosition > 3_000L) {
                            ctrl.seekTo(0L)
                        } else if (ctrl.hasPreviousMediaItem()) {
                            ctrl.seekToPreviousMediaItem()
                        } else {
                            ctrl.seekTo(0L)
                        }
                    }
                }
            }
        }
    } finally {
        MediaController.releaseFuture(future)
    }
    runCatching { PlayerWidget.syncAll(context) }
}

private suspend fun awaitMediaController(
    context: Context,
    future: ListenableFuture<MediaController>,
): MediaController? = suspendCancellableCoroutine { cont ->
    future.addListener(
        {
            val c = runCatching { future.get() }.getOrNull()
            if (cont.isActive) cont.resume(c)
        },
        ContextCompat.getMainExecutor(context),
    )
    cont.invokeOnCancellation { future.cancel(true) }
}

private fun restoreSnapshotQueue(app: KwhaleApp, ctrl: MediaController) {
    val snap = app.widgetSnapshot.load() ?: return
    val rid = snap.remoteId
    val q = app.settings.streamQuality.lowercase().let {
        if (it in setOf("high", "normal", "low")) it else "high"
    }
    val item = if (rid != null) {
        val local = app.downloads.get(rid)?.takeIf {
            !app.replacedTracks.isLocalRefreshPending(rid) && it.file().exists()
        }
        if (local != null) {
            mediaItemWithExtras(
                mediaId = snap.trackId.toString(),
                uri = local.uri().toString(),
                cacheKey = PlaybackCache.cacheKey(rid, "local"),
                remoteId = rid,
                title = snap.title,
                artist = snap.artist,
                coverUrl = snap.coverUrl,
            )
        } else {
            mediaItemWithExtras(
                mediaId = snap.trackId.toString(),
                uri = app.api.streamUrl(rid, q),
                cacheKey = PlaybackCache.cacheKey(rid, q),
                remoteId = rid,
                title = snap.title,
                artist = snap.artist,
                coverUrl = snap.coverUrl,
            )
        }
    } else {
        val last = app.widgetSnapshot.loadLastTrack()
        val uri = last?.streamUrl?.takeIf { it.isNotBlank() } ?: return
        mediaItemWithExtras(
            mediaId = snap.trackId.toString(),
            uri = uri,
            cacheKey = "widget-restore-${snap.trackId}",
            remoteId = null,
            title = snap.title,
            artist = snap.artist,
            coverUrl = snap.coverUrl,
        )
    }
    ctrl.setMediaItem(item)
    ctrl.prepare()
}

class TogglePlaybackAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: androidx.glance.action.ActionParameters,
    ) {
        handleTransportAction(context, WidgetControlAction.TOGGLE)
    }
}

class NextTrackAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: androidx.glance.action.ActionParameters,
    ) {
        handleTransportAction(context, WidgetControlAction.NEXT)
    }
}

class PreviousTrackAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: androidx.glance.action.ActionParameters,
    ) {
        handleTransportAction(context, WidgetControlAction.PREVIOUS)
    }
}
