package org.dueattendant149.kwhale.player

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.dueattendant149.kwhale.SettingsStore
import org.dueattendant149.kwhale.analytics.EventTracker
import org.dueattendant149.kwhale.download.DownloadStore
import org.dueattendant149.kwhale.model.Track
import java.util.concurrent.atomic.AtomicBoolean

/**
 * UI-side handle for the Media3 playback service. Playback itself lives in
 * [PlaybackService] so it survives screen changes and shows the media notification.
 */
class Media3Player(
    private val context: Context,
    private val scope: CoroutineScope,
    private val downloads: DownloadStore,
    private val eventsProvider: () -> EventTracker,
    private val settings: SettingsStore,
    private val apiProvider: () -> org.dueattendant149.kwhale.network.KwhaleApi? = { null },
) {

    private val events: EventTracker get() = eventsProvider()

    private val sessionToken = SessionToken(
        context,
        ComponentName(context, PlaybackService::class.java),
    )

    private var controllerFuture: ListenableFuture<MediaController> =
        MediaController.Builder(context, sessionToken).buildAsync()

    private var controller: MediaController? = null
    private var controllerReady = CompletableDeferred<MediaController?>()
    private val bypassEdgeOnNextOpen = AtomicBoolean(false)
    private val planner = QueuePlanner(
        initialShuffle = settings.persistShuffleRepeat && settings.shuffleEnabled,
    )
    private var desiredRepeatMode: RepeatMode =
        if (settings.persistShuffleRepeat) settings.repeatMode else RepeatMode.OFF
    private val queue: List<Track> get() = planner.tracks
    private val replacedStore by lazy { org.dueattendant149.kwhale.data.ReplacedTrackStore(context) }
    private var pendingQueue: List<Track>? = null
    private var currentSurface: String = "player"
    private var currentMixId: String? = null
    private var lastIndex: Int = 0
    private var lastKnownPositionMs: Long = 0L
    private var queueEpoch: Long = 0L
    private var navigatedSinceQueueStart: Boolean = false
    private var playRequestedAt: Long = 0L
    private var loggedReadyKey: String? = null
    private var errorRecoveryKey: String? = null
    private var errorRecoveryStep: Int = 0
    private var accumulatedListenedMs: Long = 0L
    private var activePlayStartedElapsedMs: Long? = null
    private var completedForIdx: Int = -1
    private var finalizedForIdx: Int = -1
    private var smartShuffleJob: Job? = null
    private var queueBuildJob: Job? = null
    private var bufferingWatchdogJob: Job? = null

    // Auto-quality degradation window (applies to subsequent tracks, never mid-track).
    @Volatile
    private var degradedQuality: String? = null

    @Volatile
    private var degradedUntilElapsedMs: Long = 0L

    private var consecutiveSlowStarts: Int = 0

    val activeSurface: String get() = currentSurface
    val activeMixId: String? get() = currentMixId

    private val _state = MutableStateFlow(
        PlaybackState(
            shuffle = planner.shuffleEnabled,
            repeatMode = desiredRepeatMode,
        ),
    )
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _position = MutableStateFlow(PlaybackPosition())
    val position: StateFlow<PlaybackPosition> = _position.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    private val _autoOpenRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val autoOpenRequests: SharedFlow<Unit> = _autoOpenRequests.asSharedFlow()

    private fun syncListenedClock(isPlayingNow: Boolean) {
        val started = activePlayStartedElapsedMs
        if (started != null) {
            accumulatedListenedMs += (SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)
            activePlayStartedElapsedMs = null
        }
        if (isPlayingNow) {
            activePlayStartedElapsedMs = SystemClock.elapsedRealtime()
        }
    }

    private fun currentListenedMs(): Long {
        val active = activePlayStartedElapsedMs?.let { (SystemClock.elapsedRealtime() - it).coerceAtLeast(0L) } ?: 0L
        return accumulatedListenedMs + active
    }

    private fun resetTrackTelemetry(index: Int, playing: Boolean = controller?.isPlaying == true) {
        accumulatedListenedMs = 0L
        activePlayStartedElapsedMs = if (playing) SystemClock.elapsedRealtime() else null
        lastKnownPositionMs = 0L
        completedForIdx = -1
        finalizedForIdx = -1
        lastIndex = index
    }

    private fun finalizeTrack(
        index: Int,
        endedNaturally: Boolean,
        durationHintMs: Long? = null,
        suppressZeroSkip: Boolean = false,
        positionHintMs: Long? = null,
    ) {
        if (index == finalizedForIdx || index !in queue.indices) return
        finalizedForIdx = index
        syncListenedClock(false)
        val track = queue[index]
        val listened = currentListenedMs().coerceAtLeast(0L)
        val durMs = durationHintMs?.takeIf { it > 0L }
            ?: controller?.duration?.takeIf { it > 0L }
            ?: (track.durationSec.toLong() * 1000L)
        val thresholdMs = if (durMs > 0L) {
            minOf(180_000L, (durMs * 0.80).toLong()).coerceAtLeast(15_000L)
        } else {
            30_000L
        }
        if (endedNaturally || listened >= thresholdMs) {
            if (index != completedForIdx) {
                completedForIdx = index
                events.complete(
                    track = track,
                    surface = currentSurface,
                    durationMs = durMs.takeIf { it > 0L },
                    listenedMs = if (endedNaturally && listened == 0L) durMs else listened,
                    mixId = currentMixId,
                )
            }
        } else {
            if (suppressZeroSkip && listened == 0L) return
            val pos = (positionHintMs ?: lastKnownPositionMs.takeIf { it > 0L } ?: controller?.currentPosition ?: listened)
                .coerceAtLeast(0L)
            events.skip(
                track = track,
                surface = currentSurface,
                positionMs = pos,
                listenedMs = listened,
                mixId = currentMixId,
            )
        }
    }

    private fun scheduleBufferingWatchdog(ctrl: MediaController) {
        bufferingWatchdogJob?.cancel()
        if (!ctrl.playWhenReady) return
        val expectedEpoch = queueEpoch
        val expectedIdx = ctrl.currentMediaItemIndex
        bufferingWatchdogJob = scope.launch {
            delay(BUFFERING_WATCHDOG_MS)
            val live = controller ?: return@launch
            if (queueEpoch != expectedEpoch || live.currentMediaItemIndex != expectedIdx) return@launch
            if (live.playbackState == Player.STATE_BUFFERING && live.playWhenReady) {
                val track = queue.getOrNull(expectedIdx) ?: return@launch
                Log.w("KWhale", "buffering watchdog triggered for ${track.title} (step=$errorRecoveryStep)")
                triggerRecovery(live, track, "watchdog", forceFromPos = lastKnownPositionMs)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun triggerRecovery(
        ctrl: MediaController,
        track: Track,
        reason: String,
        errorCode: Int? = null,
        forceFromPos: Long? = null,
    ): Boolean {
        val key = track.remoteId ?: track.id.toString()
        if (errorRecoveryKey != key) {
            errorRecoveryKey = key
            errorRecoveryStep = 0
        }
        val pos = if (errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE) {
            0L
        } else {
            (forceFromPos ?: ctrl.currentPosition).coerceAtLeast(lastKnownPositionMs).coerceAtLeast(0L)
        }
        val idx = ctrl.currentMediaItemIndex
        when (errorRecoveryStep) {
            0 -> {
                // Step 1: retry while bypassing Edge cache.
                errorRecoveryStep = 1
                Log.i("KWhale", "recovery step 1 (bypass edge) for $key ($reason)")
                requestEdgeBypassOnRetry()
                playRequestedAt = SystemClock.elapsedRealtime()
                loggedReadyKey = null
                ctrl.prepare()
                ctrl.seekTo(pos)
                ctrl.play()
                _playbackError.value = null
                return true
            }
            1 -> {
                // Step 2: evict potentially corrupt local cache key and retry fresh.
                errorRecoveryStep = 2
                val cacheKey = ctrl.currentMediaItem?.localConfiguration?.customCacheKey
                    ?: ctrl.currentMediaItem?.mediaMetadata?.extras?.getString(EXTRA_CACHE_KEY)
                if (settings.cacheLimitMb > 0) {
                    val pc = PlaybackCache.get(context, settings.cacheLimitMb)
                    val rid = track.remoteId
                    if (!cacheKey.isNullOrBlank()) {
                        pc.removeKey(cacheKey)
                    } else if (!rid.isNullOrBlank()) {
                        pc.removeKey(PlaybackCache.cacheKey(rid, targetStreamQuality(), apiProvider()?.config?.baseUrl))
                    }
                }
                Log.i("KWhale", "recovery step 2 (evict cache + bypass) for $key ($reason)")
                requestEdgeBypassOnRetry()
                playRequestedAt = SystemClock.elapsedRealtime()
                loggedReadyKey = null
                ctrl.prepare()
                ctrl.seekTo(pos)
                ctrl.play()
                _playbackError.value = null
                return true
            }
            2 -> {
                // Step 3: fall back directly to original /stream URL.
                val rid = track.remoteId
                val originalUrl = rid?.let { apiProvider()?.streamUrl(it, "original") }
                if (!rid.isNullOrBlank() && !originalUrl.isNullOrBlank() && idx in 0 until ctrl.mediaItemCount) {
                    errorRecoveryStep = 3
                    Log.i("KWhale", "recovery step 3 (fallback original) for $key ($reason)")
                    val origKey = PlaybackCache.cacheKey(rid, "original", apiProvider()?.config?.baseUrl)
                    val fallbackItem = buildMediaItem(track, originalUrl, origKey)
                    requestEdgeBypassOnRetry()
                    playRequestedAt = SystemClock.elapsedRealtime()
                    loggedReadyKey = null
                    ctrl.replaceMediaItem(idx, fallbackItem)
                    ctrl.prepare()
                    ctrl.seekTo(pos)
                    ctrl.play()
                    _playbackError.value = null
                    return true
                }
                errorRecoveryStep = 3
                return false
            }
            else -> return false
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_PLAYER_ERROR,
                    Player.EVENT_POSITION_DISCONTINUITY,
                )
            ) {
                publish()
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (shuffleModeEnabled) {
                controller?.shuffleModeEnabled = false
            }
            publish()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncListenedClock(isPlaying)
            val ctrl = controller
            if (ctrl != null && ctrl.playbackState == Player.STATE_BUFFERING && ctrl.playWhenReady) {
                scheduleBufferingWatchdog(ctrl)
            } else if (isPlaying) {
                bufferingWatchdogJob?.cancel()
            }
            publish()
        }

        @OptIn(UnstableApi::class)
        override fun onPlaybackStateChanged(playbackState: Int) {
            val ctrl = controller
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (ctrl != null) scheduleBufferingWatchdog(ctrl)
                }
                Player.STATE_READY -> {
                    bufferingWatchdogJob?.cancel()
                    errorRecoveryStep = 0
                    errorRecoveryKey = null
                    if (playRequestedAt > 0L) {
                        val idx = ctrl?.currentMediaItemIndex ?: -1
                        val track = queue.getOrNull(idx)
                        val key = track?.let { it.remoteId ?: it.id.toString() }
                        if (track != null && key != null && key != loggedReadyKey) {
                            val elapsed = SystemClock.elapsedRealtime() - playRequestedAt
                            Log.i("KWhalePrefetch", "first-frame ${elapsed}ms (${track.title})")
                            val curItem = ctrl?.currentMediaItem
                            val curUri = curItem?.localConfiguration?.uri
                            val curCacheKey = curItem?.mediaMetadata?.extras?.getString(EXTRA_CACHE_KEY)
                            val isLocalOrCached = curUri?.scheme == "file" ||
                                curCacheKey?.endsWith(":local") == true ||
                                (curCacheKey != null && settings.cacheLimitMb > 0 &&
                                    PlaybackCache.get(context, settings.cacheLimitMb).isFullyCached(curCacheKey))
                            if (isLocalOrCached) {
                                consecutiveSlowStarts = 0
                            } else if (settings.streamQuality == "AUTO") {
                                if (elapsed > 3_000L) {
                                    consecutiveSlowStarts += 1
                                    if (consecutiveSlowStarts >= 2) {
                                        markNetworkDegraded(severe = elapsed > 7_000L)
                                        consecutiveSlowStarts = 0
                                    }
                                } else {
                                    consecutiveSlowStarts = 0
                                    if (elapsed < 1_000L && isUnmeteredNetwork()) {
                                        degradedQuality = null
                                        degradedUntilElapsedMs = 0L
                                    }
                                }
                            } else {
                                consecutiveSlowStarts = 0
                            }
                            loggedReadyKey = key
                        }
                    }
                }
                Player.STATE_ENDED -> {
                    bufferingWatchdogJob?.cancel()
                    val idx = ctrl?.currentMediaItemIndex ?: lastIndex
                    finalizeTrack(idx, endedNaturally = true, durationHintMs = ctrl?.duration)
                }
                Player.STATE_IDLE -> bufferingWatchdogJob?.cancel()
            }
            publish()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            bufferingWatchdogJob?.cancel()
            playRequestedAt = SystemClock.elapsedRealtime()
            loggedReadyKey = null
            errorRecoveryKey = null
            errorRecoveryStep = 0
            val ctrl = controller
            val prevIdx = lastIndex
            val newIdx = ctrl?.currentMediaItemIndex ?: 0
            val prevPos = lastKnownPositionMs
            when (reason) {
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> {
                    finalizeTrack(prevIdx, endedNaturally = true, positionHintMs = prevPos)
                    resetTrackTelemetry(newIdx)
                    planner.onIndexChanged(newIdx)
                    queue.getOrNull(newIdx)?.let { events.play(it, currentSurface, currentMixId) }
                }
                Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> {
                    if (prevIdx != newIdx) {
                        navigatedSinceQueueStart = true
                        finalizeTrack(prevIdx, endedNaturally = false, positionHintMs = prevPos)
                        resetTrackTelemetry(newIdx)
                        planner.onIndexChanged(newIdx)
                        queue.getOrNull(newIdx)?.let { events.play(it, currentSurface, currentMixId) }
                    }
                }
                Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> {
                    finalizeTrack(prevIdx, endedNaturally = true, positionHintMs = prevPos)
                    resetTrackTelemetry(newIdx)
                    planner.onIndexChanged(newIdx)
                    queue.getOrNull(newIdx)?.let { events.repeat(it, currentSurface, 0L, currentMixId) }
                }
                else -> {
                    lastIndex = newIdx
                    planner.onIndexChanged(newIdx)
                }
            }
            publish()
        }

        override fun onPlayerError(error: PlaybackException) {
            bufferingWatchdogJob?.cancel()
            Log.e("KWhale", "playback error: ${error.errorCodeName}", error)
            val ctrl = controller
            val track = queue.getOrNull(ctrl?.currentMediaItemIndex ?: -1)
            val retryableIoError = error.errorCode in setOf(
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
                PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            )
            if (ctrl != null && track != null && retryableIoError) {
                if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT &&
                    settings.streamQuality == "AUTO"
                ) {
                    markNetworkDegraded(severe = true)
                }
                if (triggerRecovery(ctrl, track, error.errorCodeName, error.errorCode)) {
                    return
                }
            }
            _playbackError.value = readablePlaybackError(error)
            publish()
        }
    }

    init {
        attachControllerListener(controllerFuture, attempt = 0)

        scope.launch {
            combine(
                _state.map { it.isPlaying }.distinctUntilChanged(),
                _position.subscriptionCount.map { it > 0 }.distinctUntilChanged(),
            ) { isPlaying, hasSubscribers ->
                isPlaying && hasSubscribers
            }.distinctUntilChanged().collectLatest { shouldTick ->
                if (!shouldTick) return@collectLatest
                while (isActive) {
                    publishPosition()
                    delay(250)
                }
            }
        }
    }

    private fun attachControllerListener(future: ListenableFuture<MediaController>, attempt: Int) {
        future.addListener(
            {
                val ctrl = runCatching { future.get() }.getOrNull()
                if (ctrl == null) {
                    controllerReady.complete(null)
                    if (attempt < 3) {
                        scope.launch {
                            delay(1_000L * (attempt + 1))
                            if (controller == null) {
                                controllerReady = CompletableDeferred()
                                val nextFuture = MediaController.Builder(context, sessionToken).buildAsync()
                                controllerFuture = nextFuture
                                attachControllerListener(nextFuture, attempt + 1)
                            }
                        }
                    }
                    return@addListener
                }
                if (controller === ctrl) return@addListener
                controller = ctrl
                controllerReady.complete(ctrl)
                ctrl.addListener(listener)
                ctrl.shuffleModeEnabled = false
                ctrl.repeatMode = toPlayerRepeatMode(desiredRepeatMode)
                if (pendingQueue != null && !planner.isEmpty) {
                    pendingQueue = null
                    applyPlannedQueueToController(ctrl)
                }
                publish()
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    fun playQueue(
        tracks: List<Track>,
        startIndex: Int = 0,
        surface: String = "player",
        mixId: String? = null,
        shuffleOverride: Boolean? = null,
    ) {
        if (tracks.isEmpty()) return
        val previous = controller
        if (!planner.isEmpty && previous != null) {
            lastKnownPositionMs = previous.currentPosition.coerceAtLeast(0L)
            finalizeTrack(
                previous.currentMediaItemIndex,
                endedNaturally = false,
                suppressZeroSkip = true,
                positionHintMs = lastKnownPositionMs,
            )
        }
        queueEpoch += 1L
        navigatedSinceQueueStart = false
        queueBuildJob?.cancel()
        smartShuffleJob?.cancel()
        bufferingWatchdogJob?.cancel()
        errorRecoveryKey = null
        errorRecoveryStep = 0
        currentSurface = surface
        currentMixId = mixId?.takeIf { it.isNotBlank() }
        events.setPlaybackContext(currentSurface, currentMixId)
        _playbackError.value = null

        val changed = planner.playQueue(
            items = tracks,
            startIndex = startIndex,
            shuffleOverride = shuffleOverride,
            preserveUpNext = settings.preserveUpNextOnQueueReplace,
        )
        if (!changed) return
        persistPlaybackModes()

        val plannedTracks = planner.tracks
        val safeIndex = planner.currentIndex.coerceIn(0, plannedTracks.lastIndex)
        val current = controller
        if (current == null) {
            pendingQueue = plannedTracks
            // Publish optimistic buffering state before MediaController finishes binding
            // so cold-start deep links do not immediately collapse the full-screen player.
            _state.value = PlaybackState(
                queue = plannedTracks,
                index = safeIndex,
                isPlaying = false,
                isBuffering = true,
                shuffle = planner.shuffleEnabled,
                repeatMode = desiredRepeatMode,
                durationMs = plannedTracks[safeIndex].durationSec * 1000L,
            )
            _position.value = PlaybackPosition(
                positionMs = 0L,
                durationMs = plannedTracks[safeIndex].durationSec * 1000L,
            )
            if (settings.autoOpenPlayerOnPlay) {
                _autoOpenRequests.tryEmit(Unit)
            }
            return
        }
        pendingQueue = null
        applyPlannedQueueToController(current, requestSmartShuffleAfter = planner.shuffleEnabled && settings.smartShuffleLevel > 0)
        if (settings.autoOpenPlayerOnPlay) {
            _autoOpenRequests.tryEmit(Unit)
        }
        publish()
    }

    private fun applyPlannedQueueToController(
        current: MediaController,
        requestSmartShuffleAfter: Boolean = false,
    ) {
        val plannedTracks = planner.tracks
        if (plannedTracks.isEmpty()) return
        val expectedEpoch = queueEpoch
        val safeIndex = planner.currentIndex.coerceIn(0, plannedTracks.lastIndex)
        current.shuffleModeEnabled = false
        current.repeatMode = toPlayerRepeatMode(desiredRepeatMode)
        playRequestedAt = SystemClock.elapsedRealtime()
        loggedReadyKey = null
        resetTrackTelemetry(safeIndex, playing = true)
        queueBuildJob?.cancel()

        // Start the active track immediately; construct large queue tails off the Main thread.
        val snap = snapshotMediaContext()
        val firstItem = mediaItemFor(plannedTracks[safeIndex], snap)
        current.setMediaItems(listOf(firstItem), 0, 0L)
        current.prepare()
        current.play()
        plannedTracks.getOrNull(safeIndex)?.let { events.play(it, currentSurface, currentMixId) }

        if (plannedTracks.size > 1) {
            queueBuildJob = scope.launch {
                val (beforeItems, afterItems) = withContext(Dispatchers.Default) {
                    val bgSnap = snapshotMediaContext()
                    val before = if (safeIndex > 0) {
                        plannedTracks.subList(0, safeIndex).map { mediaItemFor(it, bgSnap) }
                    } else {
                        emptyList()
                    }
                    val after = if (safeIndex + 1 < plannedTracks.size) {
                        plannedTracks.subList(safeIndex + 1, plannedTracks.size).map { mediaItemFor(it, bgSnap) }
                    } else {
                        emptyList()
                    }
                    before to after
                }
                if (queueEpoch != expectedEpoch) return@launch
                val live = controller ?: return@launch
                addMediaItemsChunked(live, 0, beforeItems)
                addMediaItemsChunked(live, live.mediaItemCount, afterItems)
                if (requestSmartShuffleAfter && !navigatedSinceQueueStart && planner.shuffleEnabled) {
                    requestServerSmartShuffle(fromAutoStart = true)
                }
            }
        } else if (requestSmartShuffleAfter) {
            requestServerSmartShuffle(fromAutoStart = true)
        }
    }

    /** Insert [track] right after the currently playing item (or start playback if idle). */
    fun playNext(track: Track, surface: String = "player", mixId: String? = null) {
        val current = controller
        if (planner.isEmpty || current == null) {
            playQueue(listOf(track), 0, surface, mixId)
            return
        }
        val wasBuilding = queueBuildJob?.isActive == true
        queueEpoch += 1L
        queueBuildJob?.cancel()
        smartShuffleJob?.cancel()
        if (!wasBuilding && current.mediaItemCount == planner.tracks.size) {
            val liveIdx = current.currentMediaItemIndex
            if (liveIdx in planner.tracks.indices) {
                planner.onIndexChanged(liveIdx)
            }
        }
        val insertIndex = planner.playNext(track)
        navigatedSinceQueueStart = true
        if (wasBuilding) {
            rebuildControllerAroundCurrent(current)
        } else {
            current.addMediaItem(insertIndex, mediaItemFor(track, snapshotMediaContext()))
        }
        publish()
    }

    fun clearError() {
        _playbackError.value = null
    }

    fun requestEdgeBypassOnRetry() {
        bypassEdgeOnNextOpen.set(true)
    }

    fun consumeEdgeBypassOnOpen(): Boolean = bypassEdgeOnNextOpen.getAndSet(false)

    fun retryCurrent() {
        val current = controller ?: return
        _playbackError.value = null
        playRequestedAt = SystemClock.elapsedRealtime()
        loggedReadyKey = null
        errorRecoveryKey = null
        errorRecoveryStep = 0
        requestEdgeBypassOnRetry()
        current.prepare()
        current.play()
        publish()
    }

    /** Append [tracks] to the end of the queue without interrupting playback. */
    fun addQueue(tracks: List<Track>, surface: String = "player", mixId: String? = null) {
        if (tracks.isEmpty()) return
        if (planner.isEmpty) {
            currentSurface = surface
            currentMixId = mixId?.takeIf { it.isNotBlank() }
            events.setPlaybackContext(currentSurface, currentMixId)
        }
        val wasBuilding = queueBuildJob?.isActive == true
        queueEpoch += 1L
        queueBuildJob?.cancel()
        smartShuffleJob?.cancel()
        val wasEmpty = planner.isEmpty
        val appended = planner.addQueue(tracks)
        if (appended.isEmpty()) return

        val current = controller
        if (current == null) {
            pendingQueue = planner.tracks
            val idx = planner.currentIndex.coerceIn(0, planner.tracks.lastIndex)
            _state.value = _state.value.copy(
                queue = planner.tracks,
                index = idx,
                shuffle = planner.shuffleEnabled,
                repeatMode = desiredRepeatMode,
            )
            return
        }
        if (wasEmpty) {
            pendingQueue = null
            applyPlannedQueueToController(current)
        } else if (wasBuilding) {
            rebuildControllerAroundCurrent(current)
        } else {
            val snap = snapshotMediaContext()
            addMediaItemsChunked(current, current.mediaItemCount, appended.map { mediaItemFor(it, snap) })
        }
        publish()
    }

    fun toggle() {
        val current = controller ?: return
        val track = queue.getOrNull(current.currentMediaItemIndex)
        val pos = current.currentPosition.coerceAtLeast(0L)
        if (current.isPlaying) {
            current.pause()
            if (track != null) events.pause(track, currentSurface, pos, currentMixId)
        } else {
            current.play()
            if (track != null) events.resume(track, currentSurface, pos, currentMixId)
        }
    }

    fun next() {
        val current = controller ?: return
        val curIdx = current.currentMediaItemIndex
        lastKnownPositionMs = current.currentPosition.coerceAtLeast(0L)
        navigatedSinceQueueStart = true
        finalizeTrack(curIdx, endedNaturally = false, positionHintMs = lastKnownPositionMs)
        if (current.hasNextMediaItem()) {
            val singleItem = queue.size <= 1
            current.seekToNextMediaItem()
            if (singleItem) {
                resetTrackTelemetry(0, playing = true)
                queue.getOrNull(0)?.let { events.play(it, currentSurface, currentMixId) }
            }
        } else if (queue.isNotEmpty()) {
            val alreadyFirst = curIdx == 0
            current.seekToDefaultPosition(0)
            if (alreadyFirst) {
                resetTrackTelemetry(0, playing = true)
                queue.getOrNull(0)?.let { events.play(it, currentSurface, currentMixId) }
            }
        }
    }

    fun previous() {
        val current = controller ?: return
        val curIdx = current.currentMediaItemIndex
        lastKnownPositionMs = current.currentPosition.coerceAtLeast(0L)
        if (settings.previousRestartsTrack && lastKnownPositionMs > 3_000L) {
            current.seekTo(0L)
            queue.getOrNull(curIdx)?.let {
                events.seek(it, currentSurface, 0L, currentMixId)
            }
        } else if (current.hasPreviousMediaItem()) {
            navigatedSinceQueueStart = true
            finalizeTrack(curIdx, endedNaturally = false, positionHintMs = lastKnownPositionMs)
            val singleItem = queue.size <= 1
            current.seekToPreviousMediaItem()
            if (singleItem) {
                resetTrackTelemetry(0, playing = true)
                queue.getOrNull(0)?.let { events.play(it, currentSurface, currentMixId) }
            }
        } else {
            current.seekTo(0L)
        }
    }

    fun seekTo(positionMs: Long) {
        val current = controller ?: return
        val duration = _state.value.durationMs.takeIf { it > 0L } ?: current.duration.coerceAtLeast(0L)
        val target = positionMs.coerceIn(0L, duration.takeIf { it > 0L } ?: Long.MAX_VALUE)
        current.seekTo(target)
        // Optimistically update exposed position immediately so UI sliders do
        // not snap back to the stale tick before the next poll.
        lastKnownPositionMs = target
        _position.value = PlaybackPosition(positionMs = target, durationMs = duration)
        queue.getOrNull(current.currentMediaItemIndex)?.let {
            events.seek(it, currentSurface, target, currentMixId)
        }
    }

    fun jumpTo(index: Int) {
        val current = controller ?: return
        if (index !in queue.indices) return
        val curIdx = current.currentMediaItemIndex
        lastKnownPositionMs = current.currentPosition.coerceAtLeast(0L)
        navigatedSinceQueueStart = true
        finalizeTrack(curIdx, endedNaturally = false, positionHintMs = lastKnownPositionMs)
        playRequestedAt = SystemClock.elapsedRealtime()
        loggedReadyKey = null
        current.seekToDefaultPosition(index)
        current.play()
        if (curIdx == index) {
            resetTrackTelemetry(index, playing = true)
            queue.getOrNull(index)?.let { events.play(it, currentSurface, currentMixId) }
        }
        publish()
    }

    fun removeFromQueue(index: Int) {
        val current = controller ?: return
        if (index !in queue.indices) return
        if (queue.size <= 1) {
            stop()
            return
        }
        val wasBuilding = queueBuildJob?.isActive == true
        val prevCurIdx = if (wasBuilding) planner.currentIndex else current.currentMediaItemIndex
        queueEpoch += 1L
        queueBuildJob?.cancel()
        smartShuffleJob?.cancel()
        if (!planner.removeAt(index)) return
        navigatedSinceQueueStart = true
        if (completedForIdx == index) completedForIdx = -1
        else if (index < completedForIdx) completedForIdx -= 1
        if (finalizedForIdx == index) finalizedForIdx = -1
        else if (index < finalizedForIdx) finalizedForIdx -= 1
        if (wasBuilding) {
            if (index == prevCurIdx) {
                applyPlannedQueueToController(current)
            } else {
                rebuildControllerAroundCurrent(current)
            }
        } else {
            current.removeMediaItem(index)
            lastIndex = current.currentMediaItemIndex.coerceIn(0, queue.lastIndex)
            planner.onIndexChanged(lastIndex)
        }
        publish()
    }

    fun moveInQueue(fromIndex: Int, toIndex: Int) {
        val current = controller ?: return
        val wasBuilding = queueBuildJob?.isActive == true
        queueEpoch += 1L
        queueBuildJob?.cancel()
        smartShuffleJob?.cancel()
        if (!planner.move(fromIndex, toIndex)) return
        navigatedSinceQueueStart = true
        completedForIdx = remapMovedIndex(completedForIdx, fromIndex, toIndex)
        finalizedForIdx = remapMovedIndex(finalizedForIdx, fromIndex, toIndex)
        if (wasBuilding) {
            rebuildControllerAroundCurrent(current)
        } else {
            current.moveMediaItem(fromIndex, toIndex)
            lastIndex = current.currentMediaItemIndex.coerceIn(0, queue.lastIndex)
            planner.onIndexChanged(lastIndex)
        }
        publish()
    }

    fun updateTrackLiked(trackId: Long, isLiked: Boolean) {
        planner.updateTrackLiked(trackId, isLiked)
        publish()
    }

    fun setShuffleEnabled(enabled: Boolean) {
        val current = controller
        val wasBuilding = queueBuildJob?.isActive == true
        queueEpoch += 1L
        queueBuildJob?.cancel()
        smartShuffleJob?.cancel()
        if (current != null && !planner.isEmpty && !wasBuilding && current.mediaItemCount == planner.tracks.size) {
            val liveIdx = current.currentMediaItemIndex
            if (liveIdx in planner.tracks.indices) planner.onIndexChanged(liveIdx)
        }
        val patch = planner.setShuffle(enabled)
        persistPlaybackModes()
        if (current != null && patch != null) {
            val snap = snapshotMediaContext()
            applyQueuePatch(
                current,
                patch,
                tailOnly = false,
                prebuiltAfter = patch.afterCurrent.map { mediaItemFor(it, snap) },
                prebuiltBefore = patch.beforeCurrent.map { mediaItemFor(it, snap) },
            )
        } else if (current != null && wasBuilding) {
            rebuildControllerAroundCurrent(current)
        }
        if (enabled && settings.smartShuffleLevel > 0) {
            requestServerSmartShuffle(fromAutoStart = false)
        }
        publish()
    }

    private fun rebuildControllerAroundCurrent(current: MediaController) {
        val tracks = planner.tracks
        val curIdx = planner.currentIndex
        if (tracks.isEmpty() || curIdx !in tracks.indices) return
        val before = if (curIdx > 0) tracks.subList(0, curIdx) else emptyList()
        val after = if (curIdx + 1 < tracks.size) tracks.subList(curIdx + 1, tracks.size) else emptyList()
        val snap = snapshotMediaContext()
        val expectedEpoch = queueEpoch
        queueBuildJob = scope.launch {
            val (beforeItems, afterItems) = withContext(Dispatchers.Default) {
                before.map { mediaItemFor(it, snap) } to after.map { mediaItemFor(it, snap) }
            }
            if (queueEpoch != expectedEpoch) return@launch
            val live = controller ?: return@launch
            val oldIdx = live.currentMediaItemIndex.coerceIn(0, (live.mediaItemCount - 1).coerceAtLeast(0))
            if (oldIdx + 1 < live.mediaItemCount) {
                live.removeMediaItems(oldIdx + 1, live.mediaItemCount)
            }
            if (oldIdx > 0) {
                live.removeMediaItems(0, oldIdx)
            }
            addMediaItemsChunked(live, 0, beforeItems)
            addMediaItemsChunked(live, live.mediaItemCount, afterItems)
            val newIdx = live.currentMediaItemIndex.coerceIn(0, planner.tracks.lastIndex.coerceAtLeast(0))
            lastIndex = newIdx
            planner.onIndexChanged(newIdx)
            publish()
        }
    }

    private fun requestServerSmartShuffle(fromAutoStart: Boolean = false) {
        val api = apiProvider() ?: return
        smartShuffleJob?.cancel()
        val expectedEpoch = queueEpoch
        val curIdx = planner.currentIndex
        val snapTracks = planner.tracks
        if (curIdx !in snapTracks.indices || curIdx >= snapTracks.lastIndex) return
        val seedRemoteId = snapTracks[curIdx].remoteId
        val tailIds = snapTracks.subList(curIdx + 1, snapTracks.size)
            .mapNotNull { it.remoteId?.takeIf { rid -> rid.isNotBlank() } }
            .take(2000)
        if (tailIds.size <= 1) return
        val level = settings.smartShuffleLevel.coerceIn(0, 10)
        if (level == 0) return
        smartShuffleJob = scope.launch {
            val resp = org.dueattendant149.kwhale.util.suspendRunCatching {
                api.smartShuffle(
                    trackIds = tailIds,
                    seedTrackId = seedRemoteId,
                    smartness = level,
                )
            }.getOrNull() ?: return@launch
            // Keep the queue strictly static if the user replaced/navigated it while waiting.
            if (queueEpoch != expectedEpoch || !planner.shuffleEnabled) return@launch
            if (fromAutoStart && navigatedSinceQueueStart) return@launch
            val patch = planner.applySmartOrder(resp.trackIds) ?: return@launch
            val afterItems = withContext(Dispatchers.Default) {
                val bgSnap = snapshotMediaContext()
                patch.afterCurrent.map { mediaItemFor(it, bgSnap) }
            }
            if (queueEpoch != expectedEpoch || !planner.shuffleEnabled) return@launch
            if (fromAutoStart && navigatedSinceQueueStart) return@launch
            val live = controller ?: return@launch
            applyQueuePatch(live, patch, tailOnly = true, prebuiltAfter = afterItems)
            publish()
        }
    }

    fun toggleShuffle() {
        setShuffleEnabled(!planner.shuffleEnabled)
    }

    fun toggleRepeat() {
        desiredRepeatMode = when (desiredRepeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        val current = controller
        if (current != null) {
            current.repeatMode = toPlayerRepeatMode(desiredRepeatMode)
        }
        persistPlaybackModes()
        publish()
    }

    fun stop() {
        val current = controller
        queueEpoch += 1L
        navigatedSinceQueueStart = false
        queueBuildJob?.cancel()
        smartShuffleJob?.cancel()
        bufferingWatchdogJob?.cancel()
        errorRecoveryKey = null
        errorRecoveryStep = 0
        if (!planner.isEmpty) {
            val idx = current?.currentMediaItemIndex ?: lastIndex
            lastKnownPositionMs = current?.currentPosition?.coerceAtLeast(0L) ?: lastKnownPositionMs
            finalizeTrack(idx, endedNaturally = false, suppressZeroSkip = true, positionHintMs = lastKnownPositionMs)
        }
        events.flushNow()
        current?.run {
            stop()
            clearMediaItems()
        }
        planner.clear()
        pendingQueue = null
        resetTrackTelemetry(0, playing = false)
        _state.value = PlaybackState(
            shuffle = planner.shuffleEnabled,
            repeatMode = desiredRepeatMode,
        )
        _position.value = PlaybackPosition()
    }

    fun release() {
        queueBuildJob?.cancel()
        smartShuffleJob?.cancel()
        bufferingWatchdogJob?.cancel()
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        MediaController.releaseFuture(controllerFuture)
    }

    private fun publishPosition() {
        val current = controller ?: return
        val pos = current.currentPosition.coerceAtLeast(0L)
        if (pos > 0L) lastKnownPositionMs = pos
        val duration = current.duration.takeIf { it > 0L }
            ?: _state.value.durationMs.takeIf { it > 0L }
            ?: 0L
        _position.value = PlaybackPosition(positionMs = pos, durationMs = duration)
    }

    private fun publish() {
        val current = controller ?: return
        if (planner.isEmpty) {
            if (current.mediaItemCount == 0) {
                if (_state.value.queue.isNotEmpty() ||
                    _state.value.isPlaying ||
                    _state.value.isBuffering ||
                    _state.value.shuffle != planner.shuffleEnabled ||
                    _state.value.repeatMode != desiredRepeatMode
                ) {
                    _state.value = PlaybackState(
                        shuffle = planner.shuffleEnabled,
                        repeatMode = desiredRepeatMode,
                    )
                }
                _position.value = PlaybackPosition()
                return
            }
            // Service has items but local planner is empty (cold start / widget restore / reconnect):
            // reconstruct the full queue directly from MediaController so QueueSheet sees everything.
            val count = current.mediaItemCount
            val curIdx = current.currentMediaItemIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
            val restored = ArrayList<Track>(count)
            for (i in 0 until count) {
                val item = current.getMediaItemAt(i)
                val rid = remoteIdFromMediaItem(item)
                val liked = rid?.let { appReactionsIsLikedFallback(it) } ?: false
                val dur = if (i == curIdx) current.duration else 0L
                fallbackTrackFromMediaItem(item, dur, liked)?.let(restored::add)
            }
            if (restored.isNotEmpty()) {
                val safeIdx = curIdx.coerceIn(0, restored.lastIndex)
                planner.restoreQueue(restored, safeIdx)
                lastIndex = safeIdx
            } else {
                return
            }
        }
        val q = planner.tracks
        val safeIdx = current.currentMediaItemIndex.coerceIn(0, q.lastIndex)
        planner.onIndexChanged(safeIdx)
        val pos = current.currentPosition.coerceAtLeast(0L)
        if (pos > 0L) lastKnownPositionMs = pos
        val duration = current.duration.takeIf { it > 0L }
            ?: q.getOrNull(safeIdx)?.let { it.durationSec * 1000L }
            ?: 0L
        _state.value = PlaybackState(
            queue = q,
            index = safeIdx,
            isPlaying = current.isPlaying,
            isBuffering = current.playbackState == Player.STATE_BUFFERING,
            shuffle = planner.shuffleEnabled,
            repeatMode = desiredRepeatMode,
            durationMs = duration,
        )
        _position.value = PlaybackPosition(positionMs = pos, durationMs = duration)
    }

    private fun appReactionsIsLikedFallback(remoteId: String): Boolean =
        (context.applicationContext as? org.dueattendant149.kwhale.KwhaleApp)
            ?.let { app -> app.reactions.isLiked(remoteId, false) } ?: false

    private fun persistPlaybackModes() {
        if (settings.persistShuffleRepeat) {
            settings.shuffleEnabled = planner.shuffleEnabled
            settings.repeatMode = desiredRepeatMode
        }
    }

    private fun applyQueuePatch(
        current: MediaController,
        patch: QueuePatch,
        tailOnly: Boolean = false,
        prebuiltAfter: List<MediaItem>? = null,
        prebuiltBefore: List<MediaItem>? = null,
    ) {
        current.shuffleModeEnabled = false
        val total = current.mediaItemCount
        if (total == 0) return
        val oldIdx = current.currentMediaItemIndex.coerceIn(0, total - 1)
        if (oldIdx + 1 < total) {
            current.removeMediaItems(oldIdx + 1, total)
        }
        val afterItems = prebuiltAfter ?: run {
            val snap = snapshotMediaContext()
            patch.afterCurrent.map { mediaItemFor(it, snap) }
        }
        addMediaItemsChunked(current, current.mediaItemCount, afterItems)
        if (!tailOnly) {
            if (oldIdx > 0) {
                current.removeMediaItems(0, oldIdx)
            }
            val beforeItems = prebuiltBefore ?: run {
                val snap = snapshotMediaContext()
                patch.beforeCurrent.map { mediaItemFor(it, snap) }
            }
            addMediaItemsChunked(current, 0, beforeItems)
        }
        val newIdx = current.currentMediaItemIndex.coerceIn(0, planner.tracks.lastIndex.coerceAtLeast(0))
        completedForIdx = if (completedForIdx == oldIdx) newIdx else -1
        finalizedForIdx = if (finalizedForIdx == oldIdx) newIdx else -1
        lastIndex = newIdx
        planner.onIndexChanged(newIdx)
    }

    private fun setMediaItemsSafely(
        current: MediaController,
        items: List<MediaItem>,
        startIndex: Int,
    ) {
        if (items.size <= IPC_MEDIA_ITEM_CHUNK) {
            current.setMediaItems(items, startIndex, 0L)
            return
        }
        current.setMediaItems(listOf(items[startIndex]), 0, 0L)
        addMediaItemsChunked(current, 0, items.subList(0, startIndex))
        addMediaItemsChunked(current, current.mediaItemCount, items.subList(startIndex + 1, items.size))
    }

    private fun addMediaItemsChunked(
        current: MediaController,
        startIndex: Int,
        items: List<MediaItem>,
    ) {
        if (items.isEmpty()) return
        var cursor = startIndex
        for (chunk in items.chunked(IPC_MEDIA_ITEM_CHUNK)) {
            current.addMediaItems(cursor, chunk)
            cursor += chunk.size
        }
    }

    private fun remapMovedIndex(idx: Int, fromIndex: Int, toIndex: Int): Int = when {
        idx < 0 -> idx
        idx == fromIndex -> toIndex
        fromIndex < idx && toIndex >= idx -> idx - 1
        fromIndex > idx && toIndex <= idx -> idx + 1
        else -> idx
    }

    private fun toPlayerRepeatMode(mode: RepeatMode): Int = when (mode) {
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    }

    private fun readablePlaybackError(error: PlaybackException): String = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> "Нет связи с сервером"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        -> "Аудиопоток сейчас недоступен"
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        -> "Не удалось декодировать аудиофайл"
        else -> "Ошибка воспроизведения (${error.errorCodeName})"
    }

    private data class MediaBuildSnapshot(
        val online: Boolean,
        val desiredQuality: String,
        val cache: PlaybackCache?,
        val cacheKeys: Set<String>,
        val api: org.dueattendant149.kwhale.network.KwhaleApi?,
    )

    @OptIn(UnstableApi::class)
    private fun snapshotMediaContext(): MediaBuildSnapshot {
        val online = isOnlineNetwork()
        val desired = targetStreamQuality()
        val cacheLimit = settings.cacheLimitMb
        val pc = if (cacheLimit > 0) PlaybackCache.get(context, cacheLimit) else null
        val keys = pc?.let { runCatching { it.cache.keys.toSet() }.getOrNull() } ?: emptySet()
        return MediaBuildSnapshot(
            online = online,
            desiredQuality = desired,
            cache = pc,
            cacheKeys = keys,
            api = apiProvider(),
        )
    }

    @OptIn(UnstableApi::class)
    private fun buildMediaItem(track: Track, resolvedUri: String, cacheKey: String): MediaItem {
        val extras = android.os.Bundle().apply {
            putString(EXTRA_CACHE_KEY, cacheKey)
            if (!track.remoteId.isNullOrBlank()) putString(PlayerExtras.REMOTE_ID, track.remoteId)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.title)
            .setExtras(extras)
            .apply {
                track.coverUrl?.takeIf { it.isNotBlank() }?.let {
                    setArtworkUri(Uri.parse(it))
                }
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setCustomCacheKey(cacheKey)
            .setUri(Uri.parse(resolvedUri))
            .setMediaMetadata(metadata)
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun mediaItemFor(track: Track, snap: MediaBuildSnapshot): MediaItem {
        val (resolvedUri, cacheKey) = resolveUriAndCacheKey(track, snap)
        return buildMediaItem(track, resolvedUri.toString(), cacheKey)
    }

    private fun markNetworkDegraded(severe: Boolean) {
        degradedQuality = if (severe) "low" else "normal"
        degradedUntilElapsedMs = SystemClock.elapsedRealtime() + DEGRADE_TTL_MS
        Log.i("KWhaleQuality", "Auto quality degraded to $degradedQuality for 7m")
    }

    private fun isUnmeteredNetwork(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun isOnlineNetwork(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun targetStreamQuality(): String {
        val pref = settings.streamQuality.uppercase()
        if (pref != "AUTO") return pref.lowercase()
        val now = SystemClock.elapsedRealtime()
        val degraded = degradedQuality
        if (degraded != null && now < degradedUntilElapsedMs) {
            return degraded
        }
        degradedQuality = null
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val downKbps = caps?.linkDownstreamBandwidthKbps ?: 0
        if (caps != null && downKbps in 1..1499) {
            return "normal"
        }
        return "high"
    }

    private fun resolveUriAndCacheKey(track: Track, snap: MediaBuildSnapshot): Pair<Uri, String> {
        val rid = track.remoteId
        val desired = snap.desiredQuality
        val origin = snap.api?.config?.baseUrl
        val fallbackStreamUrl = rid?.let { snap.api?.streamUrl(it, desired) }
            ?: track.streamUrl.orEmpty()

        val localRefreshPending = rid?.let { replacedStore.isLocalRefreshPending(it) } == true

        // 1. Permanent local download wins (unless a fresh server replacement is still re-downloading).
        if (!localRefreshPending) {
            rid?.let { id ->
                downloads.get(id)?.let { d ->
                    val mismatch = d.durationSec > 40 && track.durationSec > 40 &&
                        kotlin.math.abs(d.durationSec - track.durationSec) > 30
                    if (!mismatch && d.file().exists()) {
                        return d.uri() to PlaybackCache.cacheKey(id, "local", origin)
                    }
                }
            }
            downloads.localUriFor(track.streamUrl)?.let { uri ->
                return uri to PlaybackCache.cacheKey(rid ?: track.id.toString(), "local", origin)
            }
        }

        // 2. Local-first cache check using pre-snapshotted keys (avoids lock storms on big queues).
        if (rid != null && snap.cache != null && snap.cacheKeys.isNotEmpty()) {
            val rank = listOf("original", "high", "normal", "low")
            val desiredIdx = rank.indexOf(desired).coerceAtLeast(0)
            val preferred = if (snap.online) rank.subList(0, desiredIdx + 1) else rank
            for (q in preferred) {
                val key = PlaybackCache.cacheKey(rid, q, origin)
                if (key in snap.cacheKeys && snap.cache.isFullyCached(key)) {
                    val url = snap.api?.streamUrl(rid, q) ?: fallbackStreamUrl
                    return Uri.parse(url) to key
                }
            }
        }

        val key = PlaybackCache.cacheKey(rid ?: track.id.toString(), desired, origin)
        return Uri.parse(fallbackStreamUrl) to key
    }

    private companion object {
        const val IPC_MEDIA_ITEM_CHUNK = 250
        const val DEGRADE_TTL_MS = 7L * 60_000L
        const val BUFFERING_WATCHDOG_MS = 14_000L
        const val EXTRA_CACHE_KEY = "kwhale_cache_key"
    }
}
