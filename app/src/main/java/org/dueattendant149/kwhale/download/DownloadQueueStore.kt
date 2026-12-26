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
 */
class DownloadQueueStore(
    private val queueFile: File,
    deferLoad: Boolean = false,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(DownloadQueueItem.serializer())
    private val lock = Any()
    private val needsDrain = AtomicBoolean(false)

    @Volatile
    private var diskLoaded = !deferLoad
    private val _items = MutableStateFlow(if (deferLoad) emptyList() else readLocked())
    val items: StateFlow<List<DownloadQueueItem>> = _items.asStateFlow()

    /** Hydrates queued items off the main thread while preserving any items added early. */
    fun hydrateAsync(scope: CoroutineScope) {
        if (diskLoaded) return
        scope.launch(Dispatchers.IO) {
            synchronized(lock) {
                if (diskLoaded) return@launch
                val fromDisk = readLocked()
                val existing = _items.value
                val merged = if (existing.isEmpty()) {
                    fromDisk
                } else {
                    val existingIds = existing.mapTo(HashSet()) { it.remoteId }
                    fromDisk.filterNot { it.remoteId in existingIds } + existing
                }
                _items.value = merged
                diskLoaded = true
            }
        }
    }

    fun all(): List<DownloadQueueItem> = _items.value

    fun find(remoteId: String): DownloadQueueItem? =
        _items.value.firstOrNull { it.remoteId == remoteId }

    /**
     * Adds [tracks] missing from [alreadyDownloadedIds] into the queue.
     * Writes the queue file at most once per batch.
     */
    fun enqueueBatch(
        tracks: List<Track>,
        alreadyDownloadedIds: Set<String> = emptySet(),
        replaceExisting: Boolean = false,
    ): Int {
        if (tracks.isEmpty()) return 0
        var addedCount = 0
        synchronized(lock) {
            val current = _items.value.toMutableList()
            val indexById = HashMap<String, Int>(current.size + tracks.size)
            current.forEachIndexed { idx, item -> indexById[item.remoteId] = idx }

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
                        ),
                    )
                    addedCount++
                }
            }
            if (addedCount > 0) {
                persistLocked(current)
                needsDrain.set(true)
            }
        }
        return addedCount
    }

    fun recoverInterrupted() = synchronized(lock) {
        val current = _items.value
        if (current.none { it.status == DownloadQueueStatus.DOWNLOADING }) return@synchronized
        val updated = current.map { item ->
            if (item.status == DownloadQueueStatus.DOWNLOADING) {
                item.copy(status = DownloadQueueStatus.QUEUED, progressPercent = 0)
            } else {
                item
            }
        }
        persistLocked(updated)
    }

    fun nextPending(): DownloadQueueItem? = synchronized(lock) {
        _items.value.firstOrNull { it.status == DownloadQueueStatus.QUEUED }
    }

    fun pendingCount(): Int = synchronized(lock) {
        _items.value.count {
            it.status == DownloadQueueStatus.QUEUED || it.status == DownloadQueueStatus.DOWNLOADING
        }
    }

    fun markDownloading(remoteId: String) = synchronized(lock) {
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
            val current = _items.value
            val idx = current.indexOfFirst { it.remoteId == remoteId }
            if (idx < 0) return
            val existing = current[idx]
            if (existing.progressPercent == clamped && existing.status == DownloadQueueStatus.DOWNLOADING) return
            val mutable = current.toMutableList()
            mutable[idx] = existing.copy(
                status = DownloadQueueStatus.DOWNLOADING,
                progressPercent = clamped,
            )
            // In-memory update only to avoid disk thrash during streaming progress ticks.
            _items.value = mutable
        }
    }

    fun markCompleted(remoteId: String) = synchronized(lock) {
        val current = _items.value
        val updated = current.filterNot { it.remoteId == remoteId }
        if (updated.size != current.size) {
            persistLocked(updated)
        }
    }

    fun requeueAfterError(remoteId: String, errorMessage: String?, maxAttempts: Int): Boolean {
        var willRetry = false
        synchronized(lock) {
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
        updateItemLocked(remoteId, persistToDisk = true) { item ->
            item.copy(status = DownloadQueueStatus.QUEUED, progressPercent = 0)
        }
    }

    fun markFailedPermanent(remoteId: String, errorMessage: String?) = synchronized(lock) {
        updateItemLocked(remoteId, persistToDisk = true) { item ->
            item.copy(
                status = DownloadQueueStatus.FAILED,
                progressPercent = 0,
                errorMessage = errorMessage,
            )
        }
    }

    fun remove(remoteId: String) = synchronized(lock) {
        val current = _items.value
        val updated = current.filterNot { it.remoteId == remoteId }
        if (updated.size != current.size) {
            persistLocked(updated)
        }
    }

    fun clearPending() = synchronized(lock) {
        val current = _items.value
        val updated = current.filter { it.status == DownloadQueueStatus.FAILED }
        if (updated.size != current.size) {
            persistLocked(updated)
        }
    }

    fun clearAll() = synchronized(lock) {
        if (_items.value.isNotEmpty()) {
            persistLocked(emptyList())
        }
    }

    fun clearNeedsDrain() {
        needsDrain.set(false)
    }

    fun consumeNeedsDrain(): Boolean = needsDrain.getAndSet(false)

    private inline fun updateItemLocked(
        remoteId: String,
        persistToDisk: Boolean,
        transform: (DownloadQueueItem) -> DownloadQueueItem,
    ) {
        val current = _items.value
        val idx = current.indexOfFirst { it.remoteId == remoteId }
        if (idx < 0) return
        val mutable = current.toMutableList()
        mutable[idx] = transform(mutable[idx])
        if (persistToDisk) {
            persistLocked(mutable)
        } else {
            _items.value = mutable
        }
    }

    private fun readLocked(): List<DownloadQueueItem> = runCatching {
        if (!queueFile.isFile) return emptyList()
        json.decodeFromString(serializer, queueFile.readText())
    }.getOrElse { emptyList() }

    private fun persistLocked(list: List<DownloadQueueItem>) {
        _items.value = list
        runCatching {
            queueFile.parentFile?.mkdirs()
            val tmp = File(queueFile.parentFile, "${queueFile.name}.tmp")
            tmp.writeText(json.encodeToString(serializer, list))
            if (!tmp.renameTo(queueFile)) {
                queueFile.delete()
                tmp.renameTo(queueFile)
            }
        }
    }
}
