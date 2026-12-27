package org.dueattendant149.kwhale.widget

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.dueattendant149.kwhale.player.PlaybackService

internal object WidgetPrefs {
    val title = stringPreferencesKey("title")
    val artist = stringPreferencesKey("artist")
    val nextTitle = stringPreferencesKey("next_title")
    val isPlaying = booleanPreferencesKey("is_playing")
    val artPath = stringPreferencesKey("art_path")
    val artSource = stringPreferencesKey("art_source")
    val status = stringPreferencesKey("status")
    val errorMsg = stringPreferencesKey("error_msg")
    val updatedAtMs = longPreferencesKey("updated_at_ms")
    val hasQueue = booleanPreferencesKey("has_queue")
}

/** Immutable snapshot of player state captured on the player's thread. */
data class WidgetSnapshotData(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val hasQueue: Boolean,
    val coverUrl: String?,
    val playerErrorMessage: String?,
    val nextTitle: String = "",
)

internal const val WIDGET_TAG = "KWhaleWidget"
private const val COVER_PX = 256
private const val COVER_TIMEOUT_MS = 12_000L
private const val MAX_CACHED_COVERS = 12

internal suspend fun <T : Any> awaitFuture(
    context: Context,
    future: ListenableFuture<T>,
    timeoutMs: Long,
): T? {
    if (future.isDone) {
        return try {
            future.get()
        } catch (t: Throwable) {
            Log.w(WIDGET_TAG, "Future completed exceptionally", t)
            null
        }
    }
    return withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            future.addListener(
                {
                    if (cont.isActive) {
                        val value = try {
                            future.get()
                        } catch (t: Throwable) {
                            Log.w(WIDGET_TAG, "Future failed on completion", t)
                            null
                        }
                        cont.resume(value)
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
            cont.invokeOnCancellation { future.cancel(false) }
        }
    }
}

internal suspend fun releaseControllerFuture(future: ListenableFuture<MediaController>) {
    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main.immediate) {
        try {
            MediaController.releaseFuture(future)
        } catch (t: Throwable) {
            Log.w(WIDGET_TAG, "MediaController.releaseFuture failed", t)
        }
    }
}

/**
 * Single writer that projects real player state into Glance Preferences and asks
 * [PlayerWidget] to recompose. Runs outside Glance composition; `provideContent`
 * itself only reads Preferences and never touches player, network or Coil.
 */
object WidgetStatePublisher {

    internal val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scope get() = widgetScope
    private val pushMutex = Mutex()

    @Volatile
    private var debounceJob: Job? = null

    @Volatile
    private var coverJob: Job? = null

    fun snapshotFromPlayer(player: Player, coverUrlHint: String? = null): WidgetSnapshotData {
        val item = player.currentMediaItem
        val md = item?.mediaMetadata
        val title = md?.title?.toString().orEmpty()
        val artist = md?.artist?.toString().orEmpty()
        val cover = coverUrlHint?.takeIf { it.isNotBlank() } ?: md?.artworkUri?.toString()
        val nextTitle = if (player.hasNextMediaItem() && player.nextMediaItemIndex in 0 until player.mediaItemCount) {
            player.getMediaItemAt(player.nextMediaItemIndex).mediaMetadata.title?.toString().orEmpty()
        } else {
            ""
        }
        return WidgetSnapshotData(
            title = title,
            artist = artist,
            isPlaying = player.isPlaying,
            hasQueue = player.mediaItemCount > 0 || item != null,
            coverUrl = cover,
            playerErrorMessage = player.playerError?.let(::readablePlayerError),
            nextTitle = nextTitle,
        )
    }

    /** Debounced push from PlaybackService listener callbacks. Call on player/main thread. */
    fun scheduleFromPlayer(
        context: Context,
        player: Player,
        coverUrlHint: String? = null,
        debounceMs: Long = 180L,
    ) {
        scheduleSnapshot(context, snapshotFromPlayer(player, coverUrlHint), debounceMs)
    }

    fun scheduleSnapshot(context: Context, snapshot: WidgetSnapshotData, debounceMs: Long = 180L) {
        val appContext = context.applicationContext
        debounceJob?.cancel()
        debounceJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            writeSnapshot(appContext, snapshot)
        }
    }

    suspend fun publishNowFromPlayer(
        context: Context,
        player: Player,
        coverUrlHint: String? = null,
    ) {
        val snapshot = snapshotFromPlayer(player, coverUrlHint)
        debounceJob?.cancel()
        writeSnapshot(context.applicationContext, snapshot)
    }

    suspend fun writeSnapshot(context: Context, snap: WidgetSnapshotData) {
        val appContext = context.applicationContext
        val hasTrack = snap.title.isNotBlank()
        val targetFile = if (hasTrack) snap.coverUrl?.takeIf { it.isNotBlank() }?.let { coverFileFor(appContext, it) } else null
        val cachedPath = targetFile?.takeIf { it.isFile && it.length() > 0L }?.absolutePath.orEmpty()

        val status = when {
            snap.playerErrorMessage != null -> WidgetStatus.ERROR
            !hasTrack -> WidgetStatus.EMPTY
            snap.isPlaying -> WidgetStatus.PLAYING
            else -> WidgetStatus.PAUSED
        }
        val isTrackVisible = status != WidgetStatus.EMPTY
        val nextTitleValue = if (isTrackVisible) snap.nextTitle else ""
        val titleValue = if (isTrackVisible) snap.title else ""
        val artistValue = if (isTrackVisible) snap.artist else ""
        val isPlayingValue = if (isTrackVisible) snap.isPlaying else false
        val artPathValue = if (isTrackVisible) cachedPath else ""
        val artSourceValue = if (isTrackVisible) snap.coverUrl.orEmpty() else ""
        val errorMsgValue = snap.playerErrorMessage.orEmpty()
        val now = System.currentTimeMillis()

        pushMutex.withLock {
            val ids = widgetIds(appContext)
            if (ids.isEmpty()) return@withLock
            val widget = PlayerWidget()
            for (id in ids) {
                try {
                    var changed = false
                    updateAppWidgetState(appContext, PreferencesGlanceStateDefinition, id) { prefs ->
                        val unchanged =
                            prefs[WidgetPrefs.title] == titleValue &&
                                prefs[WidgetPrefs.artist] == artistValue &&
                                prefs[WidgetPrefs.nextTitle] == nextTitleValue &&
                                prefs[WidgetPrefs.isPlaying] == isPlayingValue &&
                                prefs[WidgetPrefs.artPath] == artPathValue &&
                                prefs[WidgetPrefs.artSource] == artSourceValue &&
                                prefs[WidgetPrefs.status] == status.wireValue &&
                                prefs[WidgetPrefs.errorMsg] == errorMsgValue &&
                                prefs[WidgetPrefs.hasQueue] == snap.hasQueue
                        if (unchanged) {
                            prefs
                        } else {
                            changed = true
                            prefs.toMutablePreferences().apply {
                                this[WidgetPrefs.title] = titleValue
                                this[WidgetPrefs.artist] = artistValue
                                this[WidgetPrefs.nextTitle] = nextTitleValue
                                this[WidgetPrefs.isPlaying] = isPlayingValue
                                this[WidgetPrefs.artPath] = artPathValue
                                this[WidgetPrefs.artSource] = artSourceValue
                                this[WidgetPrefs.status] = status.wireValue
                                this[WidgetPrefs.errorMsg] = errorMsgValue
                                this[WidgetPrefs.hasQueue] = snap.hasQueue
                                this[WidgetPrefs.updatedAtMs] = now
                            }
                        }
                    }
                    if (changed) widget.update(appContext, id)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.e(WIDGET_TAG, "Failed to write widget Preferences for $id", t)
                }
            }
        }

        if (isTrackVisible && targetFile != null && cachedPath.isEmpty()) {
            scheduleCoverFetch(appContext, snap.coverUrl!!, targetFile)
        }
    }

    /** Preserves the last known track info in Preferences while surfacing a readable error card. */
    suspend fun publishError(context: Context, message: String) {
        val appContext = context.applicationContext
        val formatted = formatWidgetError(message)
        val now = System.currentTimeMillis()
        pushMutex.withLock {
            updateAllPreferences(appContext) { prefs ->
                prefs.toMutablePreferences().apply {
                    this[WidgetPrefs.status] = WidgetStatus.ERROR.wireValue
                    this[WidgetPrefs.errorMsg] = formatted
                    this[WidgetPrefs.updatedAtMs] = now
                }
            }
        }
    }

    suspend fun publishEmpty(context: Context) {
        debounceJob?.cancel()
        coverJob?.cancel()
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        pushMutex.withLock {
            updateAllPreferences(appContext) { _ ->
                androidx.datastore.preferences.core.mutablePreferencesOf(
                    WidgetPrefs.title to "",
                    WidgetPrefs.artist to "",
                    WidgetPrefs.nextTitle to "",
                    WidgetPrefs.isPlaying to false,
                    WidgetPrefs.artPath to "",
                    WidgetPrefs.artSource to "",
                    WidgetPrefs.status to WidgetStatus.EMPTY.wireValue,
                    WidgetPrefs.errorMsg to "",
                    WidgetPrefs.hasQueue to false,
                    WidgetPrefs.updatedAtMs to now,
                )
            }
        }
    }

    /** Reads live state from an already-connected controller (must be called on Main or hops to Main). */
    suspend fun refreshFromController(context: Context, controller: MediaController) {
        val snap = withContext(Dispatchers.Main.immediate) {
            val item = controller.currentMediaItem
            val md = item?.mediaMetadata
            val nextTitle = if (controller.hasNextMediaItem() && controller.nextMediaItemIndex in 0 until controller.mediaItemCount) {
                controller.getMediaItemAt(controller.nextMediaItemIndex).mediaMetadata.title?.toString().orEmpty()
            } else {
                ""
            }
            WidgetSnapshotData(
                title = md?.title?.toString().orEmpty(),
                artist = md?.artist?.toString().orEmpty(),
                isPlaying = controller.isPlaying,
                hasQueue = controller.mediaItemCount > 0 || item != null,
                coverUrl = md?.artworkUri?.toString(),
                playerErrorMessage = controller.playerError?.let(::readablePlayerError),
                nextTitle = nextTitle,
            )
        }
        writeSnapshot(context.applicationContext, snap)
    }

    /**
     * Cold-start / retry sync: connects a dedicated MediaController to PlaybackService,
     * reads real playback state without changing it, releases the controller afterwards.
     */
    suspend fun refreshFromMediaController(
        context: Context,
        connectTimeoutMs: Long = 4_000L,
        showErrorOnFailure: Boolean = false,
    ): Boolean {
        val appContext = context.applicationContext
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future: ListenableFuture<MediaController> = withContext(Dispatchers.Main.immediate) {
            MediaController.Builder(appContext, token).buildAsync()
        }
        try {
            val controller = awaitFuture(appContext, future, connectTimeoutMs)
            return if (controller != null) {
                refreshFromController(appContext, controller)
                true
            } else {
                Log.w(WIDGET_TAG, "MediaController connect timed out after ${connectTimeoutMs}ms")
                handleRefreshFailure(appContext, "Плеер не ответил на подключение", showErrorOnFailure)
                false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(WIDGET_TAG, "refreshFromMediaController failed", t)
            handleRefreshFailure(appContext, t.message ?: "Не удалось подключиться к плееру", showErrorOnFailure)
            return false
        } finally {
            releaseControllerFuture(future)
        }
    }

    /** Writes state ONLY to widget instances that do not have any persisted status yet. */
    suspend fun ensureInitialized(context: Context) {
        val appContext = context.applicationContext
        val ids = widgetIds(appContext)
        if (ids.isEmpty()) return
        val widget = PlayerWidget()
        pushMutex.withLock {
            var sourcePrefs: androidx.datastore.preferences.core.Preferences? = null
            val uninitializedIds = mutableListOf<GlanceId>()
            for (id in ids) {
                try {
                    val current = getAppWidgetState(appContext, PreferencesGlanceStateDefinition, id)
                    if (current[WidgetPrefs.status] == null) {
                        uninitializedIds.add(id)
                    } else if (sourcePrefs == null) {
                        sourcePrefs = current
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(WIDGET_TAG, "ensureInitialized failed reading $id", t)
                }
            }
            val now = System.currentTimeMillis()
            for (id in uninitializedIds) {
                try {
                    updateAppWidgetState(appContext, PreferencesGlanceStateDefinition, id) { prefs ->
                        val template = sourcePrefs
                        if (template != null) {
                            prefs.toMutablePreferences().apply {
                                this[WidgetPrefs.title] = template[WidgetPrefs.title] ?: ""
                                this[WidgetPrefs.artist] = template[WidgetPrefs.artist] ?: ""
                                this[WidgetPrefs.nextTitle] = template[WidgetPrefs.nextTitle] ?: ""
                                this[WidgetPrefs.isPlaying] = template[WidgetPrefs.isPlaying] ?: false
                                this[WidgetPrefs.artPath] = template[WidgetPrefs.artPath] ?: ""
                                this[WidgetPrefs.artSource] = template[WidgetPrefs.artSource] ?: ""
                                this[WidgetPrefs.status] = template[WidgetPrefs.status] ?: WidgetStatus.EMPTY.wireValue
                                this[WidgetPrefs.errorMsg] = template[WidgetPrefs.errorMsg] ?: ""
                                this[WidgetPrefs.hasQueue] = template[WidgetPrefs.hasQueue] ?: false
                                this[WidgetPrefs.updatedAtMs] = template[WidgetPrefs.updatedAtMs] ?: now
                            }
                        } else {
                            prefs.toMutablePreferences().apply {
                                this[WidgetPrefs.title] = ""
                                this[WidgetPrefs.artist] = ""
                                this[WidgetPrefs.nextTitle] = ""
                                this[WidgetPrefs.isPlaying] = false
                                this[WidgetPrefs.artPath] = ""
                                this[WidgetPrefs.artSource] = ""
                                this[WidgetPrefs.status] = WidgetStatus.EMPTY.wireValue
                                this[WidgetPrefs.errorMsg] = ""
                                this[WidgetPrefs.hasQueue] = false
                                this[WidgetPrefs.updatedAtMs] = now
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(WIDGET_TAG, "ensureInitialized failed writing $id", t)
                }
            }
        }
        // Trigger recomposition so newly placed widgets immediately draw Preferences.
        for (id in ids) {
            try {
                widget.update(appContext, id)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(WIDGET_TAG, "Widget update failed during ensureInitialized", t)
            }
        }
    }

    private suspend fun handleRefreshFailure(
        appContext: Context,
        message: String,
        showErrorOnFailure: Boolean,
    ) {
        if (showErrorOnFailure) {
            publishError(appContext, message)
        } else {
            ensureInitialized(appContext)
        }
    }

    private suspend fun updateAllPreferences(
        appContext: Context,
        transform: (Preferences) -> androidx.datastore.preferences.core.MutablePreferences,
    ) {
        val ids = widgetIds(appContext)
        if (ids.isEmpty()) return
        val widget = PlayerWidget()
        for (id in ids) {
            try {
                updateAppWidgetState(appContext, PreferencesGlanceStateDefinition, id) { prefs ->
                    transform(prefs)
                }
                widget.update(appContext, id)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(WIDGET_TAG, "Failed to write widget Preferences for $id", t)
            }
        }
    }

    private suspend fun widgetIds(context: Context): List<GlanceId> =
        try {
            GlanceAppWidgetManager(context).getGlanceIds(PlayerWidget::class.java)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(WIDGET_TAG, "Failed to enumerate Glance widget ids", t)
            emptyList()
        }

    private fun scheduleCoverFetch(appContext: Context, coverUrl: String, targetFile: File) {
        coverJob?.cancel()
        coverJob = scope.launch {
            val bitmap = try {
                withTimeoutOrNull(COVER_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) {
                        val result = Coil.imageLoader(appContext).execute(
                            ImageRequest.Builder(appContext)
                                .data(coverUrl)
                                .size(COVER_PX)
                                .scale(Scale.FILL)
                                .allowHardware(false)
                                .build(),
                        )
                        (result as? SuccessResult)?.drawable
                            ?.toBitmap(COVER_PX, COVER_PX, Bitmap.Config.ARGB_8888)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(WIDGET_TAG, "Cover download failed for ${coverUrl.substringBefore('?')}", t)
                null
            }

            if (bitmap == null) {
                Log.w(WIDGET_TAG, "Cover unavailable, keeping music-note placeholder (${coverUrl.substringBefore('?')})")
                return@launch
            }

            val saved = try {
                withContext(Dispatchers.IO) {
                    writeBitmapAtomically(targetFile, bitmap)
                    cleanupArtCache(targetFile.parentFile, targetFile)
                    true
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(WIDGET_TAG, "Failed to persist widget cover", t)
                false
            }
            if (!saved) return@launch

            // Atomic compare-and-set on artSource: never overwrite art of a newer track.
            val path = targetFile.absolutePath
            val ids = widgetIds(appContext)
            val widget = PlayerWidget()
            for (id in ids) {
                try {
                    var applied = false
                    updateAppWidgetState(appContext, PreferencesGlanceStateDefinition, id) { prefs ->
                        val mutable = prefs.toMutablePreferences()
                        if (prefs[WidgetPrefs.artSource] == coverUrl &&
                            prefs[WidgetPrefs.status] != WidgetStatus.EMPTY.wireValue
                        ) {
                            mutable[WidgetPrefs.artPath] = path
                            applied = true
                        }
                        mutable
                    }
                    if (applied) widget.update(appContext, id)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.e(WIDGET_TAG, "Failed to attach downloaded cover to widget $id", t)
                }
            }
        }
    }

    private fun coverFileFor(context: Context, coverUrl: String): File {
        val dir = File(context.cacheDir, "widget_art")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "${sha256Hex(coverUrl).take(32)}.jpg")
    }

    private fun writeBitmapAtomically(target: File, bitmap: Bitmap) {
        val parent = target.parentFile ?: error("Cover target has no parent directory")
        if (!parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${target.name}.${System.nanoTime()}.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)) {
                    error("Bitmap.compress returned false")
                }
                out.flush()
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun cleanupArtCache(dir: File?, keepFile: File) {
        if (dir == null || !dir.isDirectory) return
        val now = System.currentTimeMillis()
        val files = dir.listFiles() ?: return
        val covers = files.filter { it.isFile && it.name.endsWith(".jpg") }
            .sortedByDescending { it.lastModified() }
        for (f in files) {
            if (f.isFile && f.name.endsWith(".tmp") && now - f.lastModified() > 3_600_000L) {
                f.delete()
            }
        }
        covers.forEachIndexed { index, file ->
            if (file != keepFile && index >= MAX_CACHED_COVERS) {
                file.delete()
            }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) append("%02x".format(b))
        }
    }

    private fun readablePlayerError(error: PlaybackException): String =
        when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_TIMEOUT,
            -> "Таймаут сети при загрузке трека"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            -> "Ошибка сети или доступа к аудиофайлу"
            else -> error.message?.takeIf { it.isNotBlank() } ?: error.errorCodeName
        }
}
