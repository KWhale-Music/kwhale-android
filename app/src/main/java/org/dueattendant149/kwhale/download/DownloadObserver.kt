package org.dueattendant149.kwhale.download

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.dueattendant149.kwhale.model.Track

sealed interface TrackDownloadStatus {
    data object NotDownloaded : TrackDownloadStatus
    data object Queued : TrackDownloadStatus
    data class Downloading(val progressPercent: Int) : TrackDownloadStatus
    data class Downloaded(val track: DownloadedTrack) : TrackDownloadStatus
    data object Failed : TrackDownloadStatus
}

data class ActiveDownloadItem(
    val remoteId: String,
    val status: TrackDownloadStatus,
    val track: Track? = null,
)

/**
 * Combines persistent [DownloadStore] entries with durable [DownloadQueueStore]
 * items so track menus, collection pages, library, and DownloadsScreen update in real time.
 */
class DownloadObserver(
    store: DownloadStore,
    queueStore: DownloadQueueStore,
    scope: CoroutineScope,
) {
    val downloadedTracks: StateFlow<List<DownloadedTrack>> = store.tracks

    val statusesByRemoteId: StateFlow<Map<String, TrackDownloadStatus>> = combine(
        store.tracks,
        queueStore.items,
    ) { completed, queued ->
        val map = LinkedHashMap<String, TrackDownloadStatus>(completed.size + queued.size)
        completed.forEach { track ->
            map[track.remoteId] = TrackDownloadStatus.Downloaded(track)
        }
        queued.forEach { item ->
            if (map[item.remoteId] is TrackDownloadStatus.Downloaded) return@forEach
            map[item.remoteId] = when (item.status) {
                DownloadQueueStatus.QUEUED -> TrackDownloadStatus.Queued
                DownloadQueueStatus.DOWNLOADING -> TrackDownloadStatus.Downloading(item.progressPercent.coerceIn(0, 100))
                DownloadQueueStatus.FAILED -> TrackDownloadStatus.Failed
            }
        }
        map
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    val activeDownloads: StateFlow<List<ActiveDownloadItem>> = queueStore.items
        .map { queued ->
            queued.map { item ->
                val status = when (item.status) {
                    DownloadQueueStatus.QUEUED -> TrackDownloadStatus.Queued
                    DownloadQueueStatus.DOWNLOADING -> TrackDownloadStatus.Downloading(item.progressPercent.coerceIn(0, 100))
                    DownloadQueueStatus.FAILED -> TrackDownloadStatus.Failed
                }
                ActiveDownloadItem(
                    remoteId = item.remoteId,
                    status = status,
                    track = item.toUiTrack(),
                )
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun statusOf(remoteId: String?, map: Map<String, TrackDownloadStatus> = statusesByRemoteId.value): TrackDownloadStatus =
        if (remoteId.isNullOrBlank()) TrackDownloadStatus.NotDownloaded
        else map[remoteId] ?: TrackDownloadStatus.NotDownloaded
}
