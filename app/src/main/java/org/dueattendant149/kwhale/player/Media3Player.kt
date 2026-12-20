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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.dueattendant149.kwhale.SettingsStore
import org.dueattendant149.kwhale.analytics.EventTracker
import org.dueattendant149.kwhale.download.DownloadStore
import org.dueattendant149.kwhale.model.Track
import java.util.concurrent.atomic.AtomicBoolean

enum class WidgetControlAction { TOGGLE, NEXT, PREVIOUS }

/**
 * UI-side handle for the Media3 playback service. Playback itself lives in
 * [PlaybackService] so it survives screen changes and shows the media notification.
 */
class Media3Player(
    private val context: Context,
    private val scope: CoroutineScope,
    private val downloads: DownloadStore,
    private val events: EventTracker,
    private val settings: SettingsStore,
    private val apiProvider: () -> org.dueattendant149.kwhale.network.KwhaleApi? = { null },
) {

    private val sessionToken = SessionToken(
        context,
        ComponentName(context, PlaybackService::class.java),
    )

    private val controllerFuture: ListenableFuture<MediaController> =
        MediaController.Builder(context, sessionToken).buildAsync()

    private var controller: MediaController? = null
    private val controllerReady = CompletableDeferred<MediaController?>()
    private val bypassEdgeOnNextOpen = AtomicBoolean(false)
    private val planner = QueuePlanner(
        initialShuffle = settings.persistShuffleRepeat && settings.shuffleEnabled,
    )
    private var desiredRepeatMode: RepeatMode =
        if (settings.persistShuffleRepeat) settings.repeatMode else RepeatMode.OFF
    private val queue: List<Track> get() = planner.tracks
    private var pendingQueue: List<Track>? = null
    private var currentSurface: String = "player"
    private var currentMixId: String? = null
    private var lastIndex: Int = 0
    private var playRequestedAt: Long = 0L
    private var loggedReadyKey: String? = null
    private var retriedErrorKey: String? = null
    private var accumulatedListenedMs: Long = 0L
    private var activePlayStartedElapsedMs: Long? = null
    private var completedForIdx: Int = -1
    private var finalizedForIdx: Int = -1
    private var smartShuffleJob: Job? = null

    // Auto-quality degradation window (applies to subsequent tracks, never mid-track).
    @Volatile
    private var degradedQuality: String? = null

    @Volatile
    private var degradedUntilElapsedMs: Long = 0L

    val activeSurface: String get() = currentSurface
    val activeMixId: String? get() = currentMixId

    private val _state = MutableStateFlow(
        PlaybackState(
            shuffle = planner.shuffleEnabled,
            repeatMode = desiredRepeatMode,
        ),
    )
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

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
        completedForIdx = -1
        finalizedForIdx = -1
        lastIndex = index
    }

    private fun finalizeTrack(
        index: Int,
        endedNaturally: Boolean,
        durationHintMs: Long? = null,
        suppressZeroSkip: Boolean = false,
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
            val pos = controller?.currentPosition?.coerceAtLeast(0L) ?: listened
            events.skip(
                track = track,
                surface = currentSurface,
                positionMs = pos,
                listenedMs = listened,
                mixId = currentMixId,
            )
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish()

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (shuffleModeEnabled) {
                controller?.shuffleModeEnabled = false
            }
            publish()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncListenedClock(isPlaying)
            publish()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                val ctrl = controller
                val idx = ctrl?.currentMediaItemIndex ?: lastIndex
                finalizeTrack(idx, endedNaturally = true, durationHintMs = ctrl?.duration)
            }
            if (playbackState == Player.STATE_READY && playRequestedAt > 0L) {
                val idx = controller?.currentMediaItemIndex ?: -1
                val track = queue.getOrNull(idx)
                val key = track?.let { it.remoteId ?: it.id.toString() }
                if (track != null && key != null && key != loggedReadyKey) {
                    val elapsed = SystemClock.elapsedRealtime() - playRequestedAt
                    Log.i("KWhalePrefetch", "first-frame ${elapsed}ms (${track.title})")
                    if (elapsed > 3_000L && settings.streamQuality == "AUTO") {
                        markNetworkDegraded(severe = elapsed > 7_000L)
                    } else if (elapsed < 1_000L && isUnmeteredNetwork()) {
                        degradedQuality = null
                        degradedUntilElapsedMs = 0L
                    }
                    loggedReadyKey = key
                }
            }
            publish()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            playRequestedAt = SystemClock.elapsedRealtime()
            loggedReadyKey = null
            retriedErrorKey = null
            val ctrl = controller
            val prevIdx = lastIndex
            val newIdx = ctrl?.currentMediaItemIndex ?: 0
            when (reason) {
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> {
                    finalizeTrack(prevIdx, endedNaturally = true)
                    resetTrackTelemetry(newIdx)
                    planner.onIndexChanged(newIdx)
                    queue.getOrNull(newIdx)?.let { events.play(it, currentSurface, currentMixId) }
                }
                Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> {
                    if (prevIdx != newIdx) {
                        finalizeTrack(prevIdx, endedNaturally = false)
                        resetTrackTelemetry(newIdx)
                        planner.onIndexChanged(newIdx)
                        queue.getOrNull(newIdx)?.let { events.play(it, currentSurface, currentMixId) }
                    }
                }
                Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> {
                    finalizeTrack(prevIdx, endedNaturally = true)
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
            Log.e("KWhale", "playback error: ${error.errorCodeName}", error)
            _playbackError.value = readablePlaybackError(error)
            val ctrl = controller
            val track = queue.getOrNull(ctrl?.currentMediaItemIndex ?: -1)
            val key = track?.let { it.remoteId ?: it.id.toString() }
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
            if (ctrl != null && key != null && retryableIoError && retriedErrorKey != key) {
                if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT &&
                    settings.streamQuality == "AUTO"
                ) {
                    markNetworkDegraded(severe = true)
                }
                // One quick retry per item: the stream proxy can hit a transient
                // upstream read error, and the token refresh path may have just
                // rotated the Authorization header.
                retriedErrorKey = key
                requestEdgeBypassOnRetry()
                val pos = if (error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE) {
                    0L
                } else {
                    ctrl.currentPosition.coerceAtLeast(0L)
                }
                playRequestedAt = SystemClock.elapsedRealtime()
                loggedReadyKey = null
                ctrl.prepare()
                ctrl.seekTo(pos)
                ctrl.play()
                _playbackError.value = null
                return
            }
            publish()
        }
    }

    init {
        controllerFuture.addListener(
            {
                val ctrl = runCatching { controllerFuture.get() }.getOrNull()
                controller = ctrl
                controllerReady.complete(ctrl)
                if (ctrl != null) {
                    ctrl.addListener(listener)
                    ctrl.shuffleModeEnabled = false
                    ctrl.repeatMode = toPlayerRepeatMode(desiredRepeatMode)
                    if (pendingQueue != null && !planner.isEmpty) {
                        pendingQueue = null
                        applyPlannedQueueToController(ctrl)
                    }
                }
                publish()
            },
            ContextCompat.getMainExecutor(context),
        )

        scope.launch {
            while (isActive) {
                publish()
                delay(250)
            }
        }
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
            finalizeTrack(previous.currentMediaItemIndex, endedNaturally = false, suppressZeroSkip = true)
        }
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
            if (settings.autoOpenPlayerOnPlay) {
                _autoOpenRequests.tryEmit(Unit)
            }
            return
        }
        pendingQueue = null
        applyPlannedQueueToController(current)
        if (planner.shuffleEnabled && settings.smartShuffleEnabled) {
            requestServerSmartShuffle()
        }
        if (settings.autoOpenPlayerOnPlay) {
            _autoOpenRequests.tryEmit(Unit)
        }
        publish()
    }

    private fun applyPlannedQueueToController(current: MediaController) {
        val plannedTracks = planner.tracks
        if (plannedTracks.isEmpty()) return
        val safeIndex = planner.currentIndex.coerceIn(0, plannedTracks.lastIndex)
        current.shuffleModeEnabled = false
        current.repeatMode = toPlayerRepeatMode(desiredRepeatMode)
        playRequestedAt = SystemClock.elapsedRealtime()
        loggedReadyKey = null
        val items = plannedTracks.map(::mediaItemFor)
        setMediaItemsSafely(current, items, safeIndex)
        resetTrackTelemetry(safeIndex, playing = true)
        current.prepare()
        current.play()
        plannedTracks.getOrNull(safeIndex)?.let { events.play(it, currentSurface, currentMixId) }
    }

    /** Insert [track] right after the currently playing item (or start playback if idle). */
    fun playNext(track: Track, surface: String = "player", mixId: String? = null) {
        val current = controller
        if (planner.isEmpty || current == null) {
            playQueue(listOf(track), 0, surface, mixId)
            return
        }
        val liveIdx = current.currentMediaItemIndex
        if (liveIdx in planner.tracks.indices) {
            planner.onIndexChanged(liveIdx)
        }
        val insertIndex = planner.playNext(track)
        current.addMediaItem(insertIndex, mediaItemFor(track))
        publish()
    }

    fun clearError() {
        _playbackError.value = null
    }

    fun requestEdgeBypassOnRetry() {
        bypassEdgeOnNextOpen.set(true)
    }

    fun consumeEdgeBypassOnOpen(): Boolean = bypassEdgeOnNextOpen.getAndSet(false)

    suspend fun handleWidgetAction(action: WidgetControlAction, fallbackTrack: Track?) {
        val ready = controller ?: withTimeoutOrNull(3_000L) { controllerReady.await() }
        withContext(Dispatchers.Main.immediate) {
            if (ready == null) return@withContext
            if (planner.isEmpty) {
                if (fallbackTrack != null) {
                    playQueue(listOf(fallbackTrack), surface = "widget")
                }
                return@withContext
            }
            when (action) {
                WidgetControlAction.TOGGLE -> toggle()
                WidgetControlAction.NEXT -> next()
                WidgetControlAction.PREVIOUS -> previous()
            }
        }
    }

    fun retryCurrent() {
        val current = controller ?: return
        _playbackError.value = null
        playRequestedAt = SystemClock.elapsedRealtime()
        loggedReadyKey = null
        retriedErrorKey = null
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
        } else {
            addMediaItemsChunked(current, current.mediaItemCount, appended.map(::mediaItemFor))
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
        finalizeTrack(curIdx, endedNaturally = false)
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
        if (settings.previousRestartsTrack && current.currentPosition > 3_000L) {
            current.seekTo(0L)
            queue.getOrNull(curIdx)?.let {
                events.seek(it, currentSurface, 0L, currentMixId)
            }
        } else if (current.hasPreviousMediaItem()) {
            finalizeTrack(curIdx, endedNaturally = false)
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
        // not snap back to the stale tick before the next 1s telemetry poll.
        _state.value = _state.value.copy(positionMs = target)
        queue.getOrNull(current.currentMediaItemIndex)?.let {
            events.seek(it, currentSurface, target, currentMixId)
        }
    }

    fun jumpTo(index: Int) {
        val current = controller ?: return
        if (index !in queue.indices) return
        val curIdx = current.currentMediaItemIndex
        finalizeTrack(curIdx, endedNaturally = false)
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
        if (!planner.removeAt(index)) return
        if (completedForIdx == index) completedForIdx = -1
        else if (index < completedForIdx) completedForIdx -= 1
        if (finalizedForIdx == index) finalizedForIdx = -1
        else if (index < finalizedForIdx) finalizedForIdx -= 1
        current.removeMediaItem(index)
        lastIndex = current.currentMediaItemIndex.coerceIn(0, queue.lastIndex)
        planner.onIndexChanged(lastIndex)
        publish()
    }

    fun moveInQueue(fromIndex: Int, toIndex: Int) {
        val current = controller ?: return
        if (!planner.move(fromIndex, toIndex)) return
        completedForIdx = remapMovedIndex(completedForIdx, fromIndex, toIndex)
        finalizedForIdx = remapMovedIndex(finalizedForIdx, fromIndex, toIndex)
        current.moveMediaItem(fromIndex, toIndex)
        lastIndex = current.currentMediaItemIndex.coerceIn(0, queue.lastIndex)
        planner.onIndexChanged(lastIndex)
        publish()
    }

    fun updateTrackLiked(trackId: Long, isLiked: Boolean) {
        planner.updateTrackLiked(trackId, isLiked)
        publish()
    }

    fun setShuffleEnabled(enabled: Boolean) {
        val current = controller
        if (current != null && !planner.isEmpty) {
            val liveIdx = current.currentMediaItemIndex
            if (liveIdx in planner.tracks.indices) planner.onIndexChanged(liveIdx)
        }
        val patch = planner.setShuffle(enabled)
        persistPlaybackModes()
        if (current != null && patch != null) {
            applyQueuePatch(current, patch)
        }
        if (enabled && settings.smartShuffleEnabled) {
            requestServerSmartShuffle()
        } else {
            smartShuffleJob?.cancel()
        }
        publish()
    }

    private fun requestServerSmartShuffle() {
        val api = apiProvider() ?: return
        smartShuffleJob?.cancel()
        val curIdx = planner.currentIndex
        val snapTracks = planner.tracks
        if (curIdx !in snapTracks.indices || curIdx >= snapTracks.lastIndex) return
        val seedRemoteId = snapTracks[curIdx].remoteId
        val tailIds = snapTracks.subList(curIdx + 1, snapTracks.size)
            .mapNotNull { it.remoteId?.takeIf { rid -> rid.isNotBlank() } }
            .take(2000)
        if (tailIds.size <= 1) return
        smartShuffleJob = scope.launch {
            val resp = org.dueattendant149.kwhale.util.suspendRunCatching {
                api.smartShuffle(trackIds = tailIds, seedTrackId = seedRemoteId)
            }.getOrNull() ?: return@launch
            if (!planner.shuffleEnabled) return@launch
            val patch = planner.applySmartOrder(resp.trackIds) ?: return@launch
            val live = controller ?: return@launch
            applyQueuePatch(live, patch)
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
        smartShuffleJob?.cancel()
        if (!planner.isEmpty) {
            val idx = current?.currentMediaItemIndex ?: lastIndex
            finalizeTrack(idx, endedNaturally = false, suppressZeroSkip = true)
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
    }

    fun release() {
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        MediaController.releaseFuture(controllerFuture)
    }

    private fun publish() {
        if (planner.isEmpty) {
            if (_state.value.queue.isNotEmpty() ||
                _state.value.shuffle != planner.shuffleEnabled ||
                _state.value.repeatMode != desiredRepeatMode
            ) {
                _state.value = PlaybackState(
                    shuffle = planner.shuffleEnabled,
                    repeatMode = desiredRepeatMode,
                )
            }
            return
        }
        val current = controller ?: return
        val q = planner.tracks
        val safeIdx = current.currentMediaItemIndex.coerceIn(0, q.lastIndex)
        planner.onIndexChanged(safeIdx)
        val duration = current.duration.takeIf { it > 0L }
            ?: q.getOrNull(safeIdx)?.let { it.durationSec * 1000L }
            ?: 0L
        _state.value = PlaybackState(
            queue = q,
            index = safeIdx,
            isPlaying = current.isPlaying,
            isBuffering = current.playbackState == Player.STATE_BUFFERING,
            positionMs = current.currentPosition.coerceAtLeast(0L),
            shuffle = planner.shuffleEnabled,
            repeatMode = desiredRepeatMode,
            durationMs = duration,
        )
    }

    private fun persistPlaybackModes() {
        if (settings.persistShuffleRepeat) {
            settings.shuffleEnabled = planner.shuffleEnabled
            settings.repeatMode = desiredRepeatMode
        }
    }

    private fun applyQueuePatch(current: MediaController, patch: QueuePatch) {
        current.shuffleModeEnabled = false
        val total = current.mediaItemCount
        if (total == 0) return
        val oldIdx = current.currentMediaItemIndex.coerceIn(0, total - 1)
        if (oldIdx + 1 < total) {
            current.removeMediaItems(oldIdx + 1, total)
        }
        if (oldIdx > 0) {
            current.removeMediaItems(0, oldIdx)
        }
        addMediaItemsChunked(current, current.mediaItemCount, patch.afterCurrent.map(::mediaItemFor))
        addMediaItemsChunked(current, 0, patch.beforeCurrent.map(::mediaItemFor))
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

    @OptIn(UnstableApi::class)
    private fun mediaItemFor(track: Track): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            // Car head units often show the album tag where the app shows the
            // title. Broadcast the title as the album as well; the in-app UI
            // renders Track.album, so nothing changes on screen.
            .setAlbumTitle(track.title)
            .apply {
                track.coverUrl?.takeIf { it.isNotBlank() }?.let {
                    setArtworkUri(Uri.parse(it))
                }
            }
            .build()

        val (resolvedUri, cacheKey) = resolveUriAndCacheKey(track)
        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            // v3 quality-keyed cache entry: avoids mixing FLAC and WebM Opus bytes.
            .setCustomCacheKey(cacheKey)
            .setUri(resolvedUri)
            .setMediaMetadata(metadata)
            .build()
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
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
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

    private fun resolveUriAndCacheKey(track: Track): Pair<Uri, String> {
        val rid = track.remoteId
        val desired = targetStreamQuality()
        val fallbackStreamUrl = rid?.let { apiProvider()?.streamUrl(it, desired) }
            ?: track.streamUrl.orEmpty()

        // 1. Permanent local download wins.
        rid?.let { id ->
            downloads.get(id)?.let { d ->
                val mismatch = d.durationSec > 40 && track.durationSec > 40 &&
                    kotlin.math.abs(d.durationSec - track.durationSec) > 30
                if (!mismatch && d.file().exists()) {
                    return d.uri() to PlaybackCache.cacheKey(id, "local")
                }
            }
        }
        downloads.localUriFor(track.streamUrl)?.let { uri ->
            return uri to PlaybackCache.cacheKey(rid ?: track.id.toString(), "local")
        }

        // 2. Local-first cache check (equal/better quality online, any quality offline).
        if (rid != null && settings.cacheLimitMb > 0) {
            val cache = PlaybackCache.get(context, settings.cacheLimitMb)
            val rank = listOf("original", "high", "normal", "low")
            val desiredIdx = rank.indexOf(desired).coerceAtLeast(0)
            val preferred = if (isOnlineNetwork()) rank.subList(0, desiredIdx + 1) else rank
            for (q in preferred) {
                val key = PlaybackCache.cacheKey(rid, q)
                if (cache.isFullyCached(key)) {
                    val url = apiProvider()?.streamUrl(rid, q) ?: fallbackStreamUrl
                    return Uri.parse(url) to key
                }
            }
        }

        val key = PlaybackCache.cacheKey(rid ?: track.id.toString(), desired)
        return Uri.parse(fallbackStreamUrl) to key
    }

    private companion object {
        const val IPC_MEDIA_ITEM_CHUNK = 250
        const val DEGRADE_TTL_MS = 7L * 60_000L
    }
}
