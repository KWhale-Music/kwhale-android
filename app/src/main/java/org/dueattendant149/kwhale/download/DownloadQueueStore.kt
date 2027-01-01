package org.dueattendant149.kwhale.download

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.dueattendant149.kwhale.model.Track
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@Serializable
enum class DownloadQueueStatus { QUEUED, DOWNLOADING, FAILED }

@Serializable
data class DownloadQueueItem(
    val remoteId: String,
    val streamUrl: String,
    val title: String,
    val artist: String,
    val coverUrl: String? = null,
    val durationSec: Int = 0,
    val status: DownloadQueueStatus = DownloadQueueStatus.QUEUED,
    val progressPercent: Int = 0,
    val attempts: Int = 0,
    val errorMessage: String? = null,
    val replaceExisting: Boolean = false,
    val serverOrigin: String? = null,
    val quality: String? = null,
) {
    fun toUiTrack(): Track = Track(
        id = remoteId.toLongOrNull() ?: remoteId.hashCode().toLong(),
        title = title,
        artist = artist,
        durationSec = durationSec,
        streamUrl = streamUrl.ifBlank { null },
        coverUrl = coverUrl,
        remoteId = remoteId,
    )
}

/**
 * Persistent JSON-backed queue for offline downloads.
 *
 * Replaces per-track `WorkManager` requests (which hit Android's 100-job
 * `JobScheduler` ceiling when downloading full libraries/playlists) with a
 * single durable queue processed sequentially by [BatchDownloadWorker].
 *
 * All reads and mutations synchronize on [ensureLoadedLocked] so cold-start
 * async hydration can never race with [BatchDownloadWorker] or early enqueues.
 */
class DownloadQueueStore(
    private val queueFile: File,
    deferLoad: Boolean = false,
    initialOrigin: String? = null,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(DownloadQueueItem.serializer())
    private val lock = Any()
    private val needsDrain = AtomicBoolean(false)

    @Volatile
    var onCancelRemoteId: ((String) -> Unit)? = null

    @Volatile
    var onCancelAll: (() -> Unit)? = null

    private val _storageError = MutableStateFlow<String?>(null)
    val storageError: StateFlow<String?> = _storageError.asStateFlow()

    @Volatile
    private var activeOrigin: String? = normalizeServerOrigin(initialOrigin)

    @Volatile
    private var diskLoaded = false

    private var allItems: List<DownloadQueueItem> = emptyList()
    private val _items = MutableStateFlow<List<DownloadQueueItem>>(emptyList())
    val items: StateFlow<List<DownloadQueueItem>> = _items.asStateFlow()

    init {
        if (!deferLoad) {
            synchronized(lock) {
                ensureLoadedLocked()
            }
        }
    }

    /** Hydrates queued items off the main thread before first access. */
    fun hydrateAsync(scope: CoroutineScope, onHydrated: (() -> Unit)? = null) {
        if (diskLoaded) {
            onHydrated?.invoke()
            return
        }
        scope.launch(Dispatchers.IO) {
            synchronized(lock) {
                ensureLoadedLocked()
            }
            onHydrated?.invoke()
        }
    }

    /**
     * Scopes reads and mutations to [originOrBaseUrl], losslessly migrating any
     * legacy items with `serverOrigin == null` to that origin on first bind.
     */
    fun setActiveOrigin(originOrBaseUrl: String?) {
        val normalized = normalizeServerOrigin(originOrBaseUrl)
        synchronized(lock) {
            activeOrigin = normalized
            if (diskLoaded) {
                if (normalized != null && allItems.any { it.serverOrigin.isNullOrBlank() }) {
                    val migrated = allItems.map { item ->
                        if (item.serverOrigin.isNullOrBlank()) item.copy(serverOrigin = normalized) else item
                    }
                    persistAllLocked(migrated)
                } else {
                    publishActiveLocked()
                }
            }
        }
    }

    fun currentOrigin(): String? = activeOrigin

    fun all(): List<DownloadQueueItem> = synchronized(lock) {
        ensureLoadedLocked()
        activeItemsLocked()
    }

    fun find(remoteId: String): DownloadQueueItem? = synchronized(lock) {
        ensureLoadedLocked()
        activeItemsLocked().firstOrNull { it.remoteId == remoteId }
    }

    /**
     * Adds [tracks] missing from [alreadyDownloadedIds] into the queue.
     * Writes the queue file at most once per batch.
     */
    fun enqueueBatch(
        tracks: List<Track>,
        alreadyDownloadedIds: Set<String> = emptySet(),
        replaceExisting: Boolean = false,
        quality: String? = null,
    ): Int {
        if (tracks.isEmpty()) return 0
        val normalizedQuality = quality?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        var addedCount = 0
        synchronized(lock) {
            ensureLoadedLocked()
            val origin = activeOrigin
            val current = allItems.toMutableList()
            val indexById = HashMap<String, Int>(current.size + tracks.size)
            current.forEachIndexed { idx, item ->
                if (matchesOrigin(item, origin)) {
                    indexById[item.remoteId] = idx
                }
            }

            for (track in tracks) {
                val rid = track.remoteId?.takeIf { it.isNotBlank() } ?: continue
                if (!replaceExisting && rid in alreadyDownloadedIds) continue

                val existingIdx = indexById[rid]
                if (existingIdx != null) {
                    val existing = current[existingIdx]
                    if (replaceExisting || existing.status == DownloadQueueStatus.FAILED) {
                        current[existingIdx] = DownloadQueueItem(
                            remoteId = rid,
                            streamUrl = track.streamUrl.orEmpty(),
                            title = track.title,
                            artist = track.artist,
                            coverUrl = track.coverUrl,
                            durationSec = track.durationSec,
                            status = DownloadQueueStatus.QUEUED,
                            progressPercent = 0,
                            attempts = 0,
                            errorMessage = null,
                            replaceExisting = replaceExisting || existing.replaceExisting,
                            serverOrigin = origin,
                            quality = normalizedQuality ?: existing.quality,
                        )
                        addedCount++
                    }
                } else {
                    indexById[rid] = current.size
                    current.add(
                        DownloadQueueItem(
                            remoteId = rid,
                            streamUrl = track.streamUrl.orEmpty(),
                            title = track.title,
                            artist = track.artist,
                            coverUrl = track.coverUrl,
                            durationSec = track.durationSec,
                            replaceExisting = replaceExisting,
                            serverOrigin = origin,
                            quality = normalizedQuality,
                        ),
                    )
                    addedCount++
                }
            }
            if (addedCount > 0) {
                persistAllLocked(current)
                needsDrain.set(true)
            }
        }
        return addedCount
    }

    fun recoverInterrupted() = synchronized(lock) {
        ensureLoadedLocked()
        val origin = activeOrigin
        if (allItems.none { matchesOrigin(it, origin) && it.status == DownloadQueueStatus.DOWNLOADING }) {
            return@synchronized
        }
        val updated = allItems.map { item ->
            if (matchesOrigin(item, origin) && item.status == DownloadQueueStatus.DOWNLOADING) {
                item.copy(status = DownloadQueueStatus.QUEUED, progressPercent = 0)
            } else {
                item
            }
        }
        persistAllLocked(updated)
    }

    fun nextPending(): DownloadQueueItem? = synchronized(lock) {
        ensureLoadedLocked()
        activeItemsLocked().firstOrNull { it.status == DownloadQueueStatus.QUEUED }
    }

    fun pendingCount(): Int = synchronized(lock) {
        ensureLoadedLocked()
        activeItemsLocked().count {
            it.status == DownloadQueueStatus.QUEUED || it.status == DownloadQueueStatus.DOWNLOADING
        }
    }

    fun markDownloading(remoteId: String) = synchronized(lock) {
        ensureLoadedLocked()
        updateItemLocked(remoteId, persistToDisk = true) { item ->
            item.copy(
                status = DownloadQueueStatus.DOWNLOADING,
                progressPercent = 0,
                errorMessage = null,
            )
        }
    }

    fun updateProgress(remoteId: String, progressPercent: Int) {
        val clamped = progressPercent.coerceIn(0, 100)
        synchronized(lock) {
            ensureLoadedLocked()
            val origin = activeOrigin
            val idx = allItems.indexOfFirst { it.remoteId == remoteId && matchesOrigin(it, origin) }
            if (idx < 0) return
            val existing = allItems[idx]
            if (existing.progressPercent == clamped && existing.status == DownloadQueueStatus.DOWNLOADING) return
            val mutable = allItems.toMutableList()
            mutable[idx] = existing.copy(
                status = DownloadQueueStatus.DOWNLOADING,
                progressPercent = clamped,
            )
            // In-memory update only to avoid disk thrash during streaming progress ticks.
            allItems = mutable
            publishActiveLocked()
        }
    }

    fun markCompleted(remoteId: String) = synchronized(lock) {
        ensureLoadedLocked()
        val origin = activeOrigin
        val updated = allItems.filterNot { it.remoteId == remoteId && matchesOrigin(it, origin) }
        if (updated.size != allItems.size) {
            persistAllLocked(updated)
        }
    }

    fun requeueAfterError(remoteId: String, errorMessage: String?, maxAttempts: Int): Boolean {
        var willRetry = false
        synchronized(lock) {
            ensureLoadedLocked()
            updateItemLocked(remoteId, persistToDisk = true) { item ->
                val nextAttempts = item.attempts + 1
                if (nextAttempts < maxAttempts) {
                    willRetry = true
                    item.copy(
                        status = DownloadQueueStatus.QUEUED,
                        progressPercent = 0,
                        attempts = nextAttempts,
                        errorMessage = errorMessage,
                    )
                } else {
                    willRetry = false
                    item.copy(
                        status = DownloadQueueStatus.FAILED,
                        progressPercent = 0,
                        attempts = nextAttempts,
                        errorMessage = errorMessage,
                    )
                }
            }
        }
        return willRetry
    }

    fun resetToQueued(remoteId: String) = synchronized(lock) {
        ensureLoadedLocked()
        updateItemLocked(remoteId, persistToDisk = true) { item ->
            item.copy(status = DownloadQueueStatus.QUEUED, progressPercent = 0)
        }
    }

    fun markFailedPermanent(remoteId: String, errorMessage: String?) = synchronized(lock) {
        ensureLoadedLocked()
        updateItemLocked(remoteId, persistToDisk = true) { item ->
            item.copy(
                status = DownloadQueueStatus.FAILED,
                progressPercent = 0,
                errorMessage = errorMessage,
            )
        }
    }

    fun remove(remoteId: String) = synchronized(lock) {
        ensureLoadedLocked()
        val origin = activeOrigin
        val updated = allItems.filterNot { it.remoteId == remoteId && matchesOrigin(it, origin) }
        if (updated.size != allItems.size) {
            persistAllLocked(updated)
        }
    }

    /** Removes [remoteId] and notifies any active [BatchDownloadWorker] to abort it immediately. */
    fun cancelItem(remoteId: String) {
        remove(remoteId)
        onCancelRemoteId?.invoke(remoteId)
    }

    fun clearPending() = synchronized(lock) {
        ensureLoadedLocked()
        val origin = activeOrigin
        val updated = allItems.filterNot { matchesOrigin(it, origin) && it.status != DownloadQueueStatus.FAILED }
        if (updated.size != allItems.size) {
            persistAllLocked(updated)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            ensureLoadedLocked()
            val origin = activeOrigin
            val updated = allItems.filterNot { matchesOrigin(it, origin) }
            if (updated.size != allItems.size) {
                persistAllLocked(updated)
            }
        }
        onCancelAll?.invoke()
    }

    fun clearNeedsDrain() {
        needsDrain.set(false)
    }

    fun consumeNeedsDrain(): Boolean = needsDrain.getAndSet(false)

    private fun ensureLoadedLocked() {
        if (diskLoaded) return
        val fromDisk = readLocked()
        val origin = activeOrigin
        var migrated = false
        allItems = if (origin != null) {
            fromDisk.map { item ->
                if (item.serverOrigin.isNullOrBlank()) {
                    migrated = true
                    item.copy(serverOrigin = origin)
                } else {
                    item
                }
            }
        } else {
            fromDisk
        }
        diskLoaded = true
        if (migrated) {
            persistAllLocked(allItems)
        } else {
            publishActiveLocked()
        }
    }

    private fun matchesOrigin(item: DownloadQueueItem, origin: String?): Boolean =
        origin == null || item.serverOrigin == origin

    private fun activeItemsLocked(): List<DownloadQueueItem> {
        val origin = activeOrigin
        return if (origin == null) allItems else allItems.filter { it.serverOrigin == origin }
    }

    private fun publishActiveLocked() {
        _items.value = activeItemsLocked()
    }

    private inline fun updateItemLocked(
        remoteId: String,
        persistToDisk: Boolean,
        transform: (DownloadQueueItem) -> DownloadQueueItem,
    ) {
        val origin = activeOrigin
        val idx = allItems.indexOfFirst { it.remoteId == remoteId && matchesOrigin(it, origin) }
        if (idx < 0) return
        val mutable = allItems.toMutableList()
        mutable[idx] = transform(mutable[idx])
        if (persistToDisk) {
            persistAllLocked(mutable)
        } else {
            allItems = mutable
            publishActiveLocked()
        }
    }

    private fun readLocked(): List<DownloadQueueItem> {
        if (!queueFile.isFile) return emptyList()
        return try {
            json.decodeFromString(serializer, queueFile.readText()).also {
                _storageError.value = null
            }
        } catch (t: Throwable) {
            val msg = "Не удалось прочитать очередь загрузок: ${t.message ?: t::class.java.simpleName}"
            _storageError.value = msg
            runCatching {
                val backup = File(queueFile.parentFile, "${queueFile.name}.corrupt.${System.currentTimeMillis()}")
                queueFile.copyTo(backup, overwrite = true)
            }
            runCatching { android.util.Log.e("KWhaleDLQ", msg, t) }
            emptyList()
        }
    }

    private fun persistAllLocked(list: List<DownloadQueueItem>) {
        allItems = list
        publishActiveLocked()
        try {
            queueFile.parentFile?.mkdirs()
            val tmp = File(queueFile.parentFile, "${queueFile.name}.tmp")
            tmp.writeText(json.encodeToString(serializer, list))
            if (!tmp.renameTo(queueFile)) {
                tmp.copyTo(queueFile, overwrite = true)
                tmp.delete()
            }
            _storageError.value = null
        } catch (t: Throwable) {
            val msg = "Не удалось сохранить очередь загрузок: ${t.message ?: t::class.java.simpleName}"
            _storageError.value = msg
            runCatching { android.util.Log.e("KWhaleDLQ", msg, t) }
        }
    }
}
