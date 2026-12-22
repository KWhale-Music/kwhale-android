package org.dueattendant149.kwhale.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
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
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.MainActivity
import org.dueattendant149.kwhale.R
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.model.Track
import org.dueattendant149.kwhale.widget.PlayerWidget

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private var prefetcher: QueuePrefetcher? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Current track straight from ExoPlayer — independent of UI MediaController/QueuePlanner. */
    private val currentUiTrack = MutableStateFlow<Track?>(null)
    private var widgetPushJob: Job? = null

    private val exoStateListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            publishFromExoPlayer()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as KwhaleApp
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
        val upstreamFactory = DefaultDataSource.Factory(this, httpFactory)
        val playbackCache = PlaybackCache.get(this, app.settings.cacheLimitMb)

        val cachedFactory = CacheDataSource.Factory()
            .setCache(playbackCache.cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            // A full/corrupt cache or unset-length stream (e.g. WebM Opus) must never stall playback.
            .setFlags(
                CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR or
                    CacheDataSource.FLAG_IGNORE_CACHE_FOR_UNSET_LENGTH_REQUESTS,
            )

        val dataSourceFactory = SchemeRoutingDataSourceFactory(
            cached = if (app.settings.cacheLimitMb > 0) cachedFactory else upstreamFactory,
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
            cache = playbackCache.cache,
            upstreamFactory = upstreamFactory,
            settings = app.settings,
            player = exoPlayer,
        )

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
                val availableCommands = base.availableSessionCommands
                    .buildUpon()
                    .add(toggleLikeCommand)
                    .build()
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
                    // Read from ExoPlayer-backed state, never app.player.state (planner may be empty).
                    val track = currentUiTrack.value ?: buildUiTrackFromExoPlayer(app, exoPlayer)
                    if (track != null && !track.remoteId.isNullOrBlank()) {
                        app.reactions.toggleLike(track, surface = "notification")
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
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
        publishFromExoPlayer()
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

    private fun publishFromExoPlayer() {
        val p = exoPlayer ?: return
        val app = application as KwhaleApp
        val track = buildUiTrackFromExoPlayer(app, p)
        currentUiTrack.value = track
        if (track != null) {
            app.widgetSnapshot.save(track, p.isPlaying)
        } else {
            app.widgetSnapshot.setPlaying(false)
        }
        // Debounce bursts of ExoPlayer events so Glance sees one coherent update per change.
        widgetPushJob?.cancel()
        widgetPushJob = serviceScope.launch {
            delay(100L)
            runCatching { PlayerWidget.syncAll(applicationContext) }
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
        exoPlayer?.removeListener(exoStateListener)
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
    }
}
