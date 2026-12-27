package org.dueattendant149.kwhale.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.MainActivity
import org.dueattendant149.kwhale.R
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.model.Track
import org.dueattendant149.kwhale.widget.WidgetStatePublisher

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private var prefetcher: QueuePrefetcher? = null
    private var cacheLimitListener: (() -> Unit)? = null
    private val mediaFactoryLock = Any()
    private var cachedMediaConfigEpoch: Long = -1L
    private var cachedUpstreamFactory: DataSource.Factory? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Current track straight from ExoPlayer — independent of UI MediaController/QueuePlanner. */
    private val currentUiTrack = MutableStateFlow<Track?>(null)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val widgetPlayPauseCommand = SessionCommand(ACTION_WIDGET_PLAY_PAUSE, Bundle.EMPTY)
    private val widgetNextCommand = SessionCommand(ACTION_WIDGET_NEXT, Bundle.EMPTY)
    private val widgetPreviousCommand = SessionCommand(ACTION_WIDGET_PREVIOUS, Bundle.EMPTY)

    private val exoStateListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_PLAYER_ERROR,
                )
            ) {
                publishFromExoPlayer()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            publishFromExoPlayer(immediate = true)
        }
    }

    private fun currentUpstreamFactory(app: KwhaleApp): DataSource.Factory = synchronized(mediaFactoryLock) {
        val epoch = app.mediaConfigEpoch
        val existing = cachedUpstreamFactory
        if (existing != null && cachedMediaConfigEpoch == epoch) return existing
        val mediaClient = app.api.newMediaHttpClientBuilder().build()
        val httpFactory = AuthHttpDataSourceFactory(
            tokenProvider = { app.api.session()?.accessToken },
            allowedHost = { app.api.config.baseHost },
            refreshToken = { stale -> app.api.refreshSession(stale) },
            refreshIfExpiring = { app.api.ensureFreshSession(60L) },
            consumeBypassEdge = { app.player.consumeEdgeBypassOnOpen() },
            shouldBypassEdgeForUri = { uri -> app.replacedTracks.shouldBypassStreamUri(uri.toString()) },
            delegate = OkHttpDataSource.Factory(mediaClient),
        )
        val upstream = DefaultDataSource.Factory(this, httpFactory)
        cachedUpstreamFactory = upstream
        cachedMediaConfigEpoch = epoch
        upstream
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as KwhaleApp
        val dynamicRemoteFactory = DataSource.Factory {
            val upstream = currentUpstreamFactory(app)
            if (app.settings.cacheLimitMb <= 0) {
                upstream.createDataSource()
            } else {
                val playbackCache = PlaybackCache.get(this, app.settings.cacheLimitMb)
                CacheDataSource.Factory()
                    .setCache(playbackCache.cache)
                    .setUpstreamDataSourceFactory(upstream)
                    // A full/corrupt cache or unset-length stream (e.g. WebM Opus) must never stall playback.
                    .setFlags(
                        CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR or
                            CacheDataSource.FLAG_IGNORE_CACHE_FOR_UNSET_LENGTH_REQUESTS,
                    )
                    .createDataSource()
            }
        }

        val dataSourceFactory = SchemeRoutingDataSourceFactory(
            cached = dynamicRemoteFactory,
            direct = DefaultDataSource.Factory(this),
        )
        val loadErrorPolicy = object : DefaultLoadErrorHandlingPolicy(4) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                when (loadErrorInfo.errorCount) {
                    1 -> 1_000L
                    2 -> 2_000L
                    3 -> 4_000L
                    else -> 6_000L
                }
        }
        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(dataSourceFactory)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy),
            )
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true,
                )
                setHandleAudioBecomingNoisy(true)
            }
        this.exoPlayer = exoPlayer
        exoPlayer.addListener(exoStateListener)

        prefetcher = QueuePrefetcher(
            context = this,
            cacheProvider = {
                if (app.settings.cacheLimitMb > 0) PlaybackCache.get(this, app.settings.cacheLimitMb).cache else null
            },
            upstreamFactoryProvider = { currentUpstreamFactory(app) },
            settings = app.settings,
            player = exoPlayer,
        )
        val listener: () -> Unit = { prefetcher?.onSettingChanged() }
        cacheLimitListener = listener
        app.onCacheLimitChanged = listener

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val toggleLikeCommand = SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY)
        val callback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): MediaSession.ConnectionResult {
                val base = super.onConnect(session, controller)
                val availableCommands = if (isTrustedController(session, controller)) {
                    base.availableSessionCommands
                        .buildUpon()
                        .add(toggleLikeCommand)
                        .add(widgetPlayPauseCommand)
                        .add(widgetNextCommand)
                        .add(widgetPreviousCommand)
                        .build()
                } else {
                    base.availableSessionCommands
                }
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailablePlayerCommands(base.availablePlayerCommands)
                    .setAvailableSessionCommands(availableCommands)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle,
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == ACTION_TOGGLE_LIKE) {
                    if (!isTrustedController(session, controller)) {
                        return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                    }
                    // Read from ExoPlayer-backed state, never app.player.state (planner may be empty).
                    val track = currentUiTrack.value ?: buildUiTrackFromExoPlayer(app, exoPlayer)
                    if (track != null && !track.remoteId.isNullOrBlank()) {
                        app.reactions.toggleLike(track, surface = "notification")
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                if (customCommand.customAction == ACTION_WIDGET_PLAY_PAUSE ||
                    customCommand.customAction == ACTION_WIDGET_NEXT ||
                    customCommand.customAction == ACTION_WIDGET_PREVIOUS
                ) {
                    if (!isTrustedController(session, controller)) {
                        return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                    }
                    return handleWidgetCommand(app, customCommand.customAction)
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(sessionActivity)
            .setCallback(callback)
            .build()

        serviceScope.launch {
            combine(
                currentUiTrack,
                app.reactions.likedOverrides,
            ) { track, overrides ->
                val rid = track?.remoteId
                if (track == null || rid.isNullOrBlank()) {
                    null
                } else {
                    app.reactions.isLiked(rid, track.isLiked, overrides)
                }
            }
                .distinctUntilChanged()
                .collect { liked ->
                    val session = mediaSession ?: return@collect
                    val buttons = if (liked != null) {
                        listOf(buildLikeButton(liked))
                    } else {
                        emptyList()
                    }
                    session.setMediaButtonPreferences(buttons)
                    session.setCustomLayout(buttons)
                }
        }

        // Initial snapshot sync from ExoPlayer (if anything was already loaded).
        publishFromExoPlayer(immediate = true)
    }

    /**
     * Runs widget commands on the main thread directly against ExoPlayer and completes
     * the future only after both the player call and the Glance Preferences push finish.
     */
    private fun handleWidgetCommand(app: KwhaleApp, action: String): ListenableFuture<SessionResult> {
        val resultFuture = SettableFuture.create<SessionResult>()
        mainHandler.post {
            val player = exoPlayer
            if (player == null) {
                resultFuture.set(SessionResult(SessionError.ERROR_SESSION_DISCONNECTED))
                return@post
            }
            val commandResult = try {
                executeWidgetCommand(app, player, action)
            } catch (t: Throwable) {
                Log.e("KWhaleWidget", "Widget command failed: $action", t)
                SessionResult(SessionError.ERROR_UNKNOWN)
            }
            serviceScope.launch {
                try {
                    WidgetStatePublisher.publishNowFromPlayer(
                        applicationContext,
                        player,
                        coverUrlHint = currentUiTrack.value?.coverUrl,
                    )
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.e("KWhaleWidget", "Widget publish after command failed", t)
                    try {
                        WidgetStatePublisher.publishError(applicationContext, "Не удалось обновить состояние виджета")
                    } catch (innerCe: kotlinx.coroutines.CancellationException) {
                        throw innerCe
                    } catch (inner: Throwable) {
                        Log.w("KWhaleWidget", "Fallback error publish failed", inner)
                    }
                } finally {
                    resultFuture.set(commandResult)
                }
            }
        }
        return resultFuture
    }

    private fun executeWidgetCommand(app: KwhaleApp, player: ExoPlayer, action: String): SessionResult {
        return when (action) {
            ACTION_WIDGET_PLAY_PAUSE -> {
                when {
                    player.isPlaying -> player.pause()
                    player.mediaItemCount > 0 -> {
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                        player.play()
                    }
                    else -> {
                        if (!restoreLastTrackIntoPlayer(app, player)) {
                            return SessionResult(SessionError.ERROR_INVALID_STATE)
                        }
                    }
                }
                SessionResult(SessionResult.RESULT_SUCCESS)
            }
            ACTION_WIDGET_NEXT -> {
                if (player.mediaItemCount == 0) {
                    if (!restoreLastTrackIntoPlayer(app, player, startOffset = 1)) {
                        SessionResult(SessionError.ERROR_INVALID_STATE)
                    } else {
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                } else {
                    if (player.hasNextMediaItem()) {
                        player.seekToNextMediaItem()
                    } else {
                        player.seekToDefaultPosition(0)
                    }
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }
            }
            ACTION_WIDGET_PREVIOUS -> {
                if (player.mediaItemCount == 0) {
                    if (!restoreLastTrackIntoPlayer(app, player, startOffset = -1)) {
                        SessionResult(SessionError.ERROR_INVALID_STATE)
                    } else {
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                } else {
                    if (app.settings.previousRestartsTrack && player.currentPosition > 3_000L) {
                        player.seekTo(0L)
                    } else if (player.hasPreviousMediaItem()) {
                        player.seekToPreviousMediaItem()
                    } else {
                        player.seekTo(0L)
                    }
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }
            }
            else -> SessionResult(SessionError.ERROR_NOT_SUPPORTED)
        }
    }

    private fun buildMediaItemForRestore(app: KwhaleApp, track: Track, quality: String): MediaItem? {
        val rid = track.remoteId?.takeIf { it.isNotBlank() }
        val stream = track.streamUrl?.takeIf { it.isNotBlank() }
        val origin = app.api.config.baseUrl
        return when {
            rid != null -> {
                val local = app.downloads.get(rid)?.takeIf { d ->
                    !app.replacedTracks.isLocalRefreshPending(rid) && d.file().exists()
                }
                if (local != null) {
                    mediaItemWithExtras(
                        mediaId = track.id.toString(),
                        uri = local.uri().toString(),
                        cacheKey = PlaybackCache.cacheKey(rid, "local", origin),
                        remoteId = rid,
                        title = track.title,
                        artist = track.artist,
                        coverUrl = track.coverUrl,
                    )
                } else {
                    val rank = listOf("original", "high", "normal", "low")
                    val desiredIdx = rank.indexOf(quality).coerceAtLeast(0)
                    val online = isOnline()
                    val preferredOrder = if (online) rank.subList(0, desiredIdx + 1) else rank
                    val cachedKey = PlaybackCache.getOrNull()?.findBestCachedKey(
                        remoteId = rid,
                        preferredOrder = preferredOrder,
                        serverOrigin = origin,
                        requireNonEmpty = true,
                    )
                    val resolvedQuality = cachedKey?.substringAfterLast(':')?.takeIf { it in rank } ?: quality
                    val resolvedKey = cachedKey ?: PlaybackCache.cacheKey(rid, resolvedQuality, origin)
                    mediaItemWithExtras(
                        mediaId = track.id.toString(),
                        uri = app.api.streamUrl(rid, resolvedQuality),
                        cacheKey = resolvedKey,
                        remoteId = rid,
                        title = track.title,
                        artist = track.artist,
                        coverUrl = track.coverUrl,
                    )
                }
            }
            stream != null -> mediaItemWithExtras(
                mediaId = track.id.toString(),
                uri = stream,
                cacheKey = "widget-restore-${track.id}",
                remoteId = null,
                title = track.title,
                artist = track.artist,
                coverUrl = track.coverUrl,
            )
            else -> null
        }
    }

    private fun isTrustedController(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): Boolean =
        controller.packageName == packageName ||
            session.isMediaNotificationController(controller) ||
            session.isAutoCompanionController(controller) ||
            session.isAutomotiveController(controller)

    private fun isOnline(): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun resolveRestoreQuality(app: KwhaleApp): String {
        val pref = app.settings.streamQuality.uppercase()
        if (pref == "ORIGINAL" || pref == "HIGH" || pref == "NORMAL" || pref == "LOW") {
            return pref.lowercase()
        }
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val downKbps = caps?.linkDownstreamBandwidthKbps ?: 0
        return if (caps != null && downKbps in 1..1499) "normal" else "high"
    }

    private fun restoreLastTrackIntoPlayer(app: KwhaleApp, player: ExoPlayer, startOffset: Int = 0): Boolean {
        val slice = app.widgetSnapshot.loadQueueSlice() ?: return false
        val quality = resolveRestoreQuality(app)
        val items = slice.tracks.mapNotNull { buildMediaItemForRestore(app, it, quality) }
        if (items.isEmpty()) return false
        val targetIndex = (slice.currentIndex + startOffset).let { idx ->
            when {
                idx < 0 -> 0
                idx > items.lastIndex -> 0
                else -> idx
            }
        }

        player.setMediaItems(items, targetIndex, 0L)
        player.prepare()
        player.play()
        return true
    }

    private fun buildUiTrackFromExoPlayer(app: KwhaleApp, player: ExoPlayer?): Track? {
        val item = player?.currentMediaItem ?: return null
        val rid = remoteIdFromMediaItem(item)
        val libTrack = rid?.let { id -> app.library.state.value.tracks.firstOrNull { it.id == id } }
        if (libTrack != null) {
            return libTrack.toUi(app.api, isOfflineCached = app.downloads.get(libTrack.id) != null)
        }
        val serverLiked = rid?.let { id ->
            app.reactions.likedOverrides.value[id] ?: app.library.state.value.tracks
                .firstOrNull { it.id == id }?.isLiked ?: false
        } ?: false
        return fallbackTrackFromMediaItem(item, player.duration, serverLiked)
    }

    private fun publishFromExoPlayer(immediate: Boolean = false) {
        val p = exoPlayer ?: return
        val app = application as KwhaleApp
        val track = buildUiTrackFromExoPlayer(app, p)
        currentUiTrack.value = track
        if (track != null) {
            val count = p.mediaItemCount
            val curIdx = p.currentMediaItemIndex
            if (count > 0 && curIdx in 0 until count) {
                val maxSlice = 100
                val snapshotTracks = ArrayList<Track>(minOf(count, maxSlice))
                val half = maxSlice / 2
                val start = (curIdx - half).coerceAtLeast(0)
                val end = (start + maxSlice).coerceAtMost(count)
                val adjustedStart = (end - maxSlice).coerceAtLeast(0)
                for (i in adjustedStart until end) {
                    val item = p.getMediaItemAt(i)
                    val ui = if (i == curIdx) track else fallbackTrackFromMediaItem(item, 0L, false)
                    if (ui != null) snapshotTracks.add(ui)
                }
                if (snapshotTracks.isNotEmpty()) {
                    app.widgetSnapshot.saveQueue(snapshotTracks, (curIdx - adjustedStart).coerceIn(0, snapshotTracks.lastIndex), p.isPlaying)
                } else {
                    app.widgetSnapshot.save(track, p.isPlaying)
                }
            } else {
                app.widgetSnapshot.save(track, p.isPlaying)
            }
        } else {
            app.widgetSnapshot.setPlaying(false)
        }
        if (immediate) {
            serviceScope.launch {
                try {
                    WidgetStatePublisher.publishNowFromPlayer(applicationContext, p, track?.coverUrl)
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.e("KWhaleWidget", "Immediate widget publish failed", t)
                }
            }
        } else {
            WidgetStatePublisher.scheduleFromPlayer(applicationContext, p, track?.coverUrl)
        }
    }

    private fun buildLikeButton(liked: Boolean): CommandButton =
        CommandButton.Builder(
            if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED,
        )
            .setSessionCommand(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
            .setCustomIconResId(
                if (liked) R.drawable.ic_favorite_filled else R.drawable.ic_favorite,
            )
            .setDisplayName(if (liked) "Убрать лайк" else "Лайк")
            .build()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        val p = exoPlayer
        if (p != null) {
            val app = application as KwhaleApp
            val track = currentUiTrack.value ?: buildUiTrackFromExoPlayer(app, p)
            if (track != null) {
                app.widgetSnapshot.save(track, false)
            }
            // Keep last track visible as paused; do not wipe widget into a blank screen.
            val finalSnapshot = WidgetStatePublisher.snapshotFromPlayer(p, track?.coverUrl).let { snap ->
                if (snap.title.isNotBlank()) snap.copy(isPlaying = false, playerErrorMessage = null) else snap
            }
            WidgetStatePublisher.scheduleSnapshot(applicationContext, finalSnapshot, debounceMs = 0L)
        }
        exoPlayer?.removeListener(exoStateListener)
        val app = application as KwhaleApp
        if (app.onCacheLimitChanged === cacheLimitListener) {
            app.onCacheLimitChanged = null
        }
        cacheLimitListener = null
        serviceScope.cancel()
        prefetcher?.release()
        prefetcher = null
        mediaSession?.run {
            player.release()
            release()
        }
        exoPlayer = null
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_TOGGLE_LIKE = "org.dueattendant149.kwhale.action.TOGGLE_LIKE"
        const val ACTION_WIDGET_PLAY_PAUSE = "org.dueattendant149.kwhale.action.WIDGET_PLAY_PAUSE"
        const val ACTION_WIDGET_NEXT = "org.dueattendant149.kwhale.action.WIDGET_NEXT"
        const val ACTION_WIDGET_PREVIOUS = "org.dueattendant149.kwhale.action.WIDGET_PREVIOUS"
    }
}
