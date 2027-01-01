package org.dueattendant149.kwhale.download

import android.app.NotificationManager
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.model.Track
import org.dueattendant149.kwhale.util.suspendRunCatching

object Downloads {

    const val WORK_TAG = "kwhale-download"
    const val BATCH_WORK_NAME = "kwhale-batch-download"

    fun enqueue(context: Context, track: Track, replaceExisting: Boolean = false) {
        enqueueAll(context, listOf(track), replaceExisting = replaceExisting)
    }

    fun enqueueAll(
        context: Context,
        tracks: List<Track>,
        replaceExisting: Boolean = false,
        quality: String? = null,
    ): Int {
        if (tracks.isEmpty()) return 0
        val app = context.applicationContext as KwhaleApp
        val downloadedIds = app.downloads.all()
            .asSequence()
            .filter { it.file().exists() }
            .map { it.remoteId }
            .toSet()

        val queued = app.downloadQueue.enqueueBatch(
            tracks = tracks,
            alreadyDownloadedIds = downloadedIds,
            replaceExisting = replaceExisting,
            quality = (quality ?: app.settings.downloadQuality).lowercase(),
        )
        if (queued > 0) {
            scheduleWorker(context, wifiOnly = app.settings.downloadWifiOnly, replaceConstraints = false)
        }
        return queued
    }

    /**
     * Fetches all liked tracks via full cursor pagination on [KwhaleApp.appScope]
     * (so leaving the calling screen never cancels it) and enqueues every track
     * that is not already downloaded on disk.
     */
    suspend fun enqueueAllLiked(app: KwhaleApp, quality: String? = null): Result<Int> =
        app.appScope.async(Dispatchers.IO) {
            suspendRunCatching {
                val collected = mutableListOf<org.dueattendant149.kwhale.network.model.Track>()
                var cursor: String? = null
                do {
                    val page = app.api.libraryTracks(cursor = cursor, limit = 100)
                    collected.addAll(page.items)
                    cursor = page.nextCursor
                } while (!cursor.isNullOrBlank())
                val uiTracks = collected.map { it.toUi(app.api) }
                enqueueAll(app, uiTracks, quality = quality)
            }
        }.await()

    fun cancel(context: Context, remoteId: String) {
        val app = context.applicationContext as KwhaleApp
        app.downloadQueue.cancelItem(remoteId)
        WorkManager.getInstance(context).cancelUniqueWork("download-$remoteId")
        if (app.downloadQueue.pendingCount() == 0) {
            WorkManager.getInstance(context).cancelUniqueWork(BATCH_WORK_NAME)
        }
    }

    fun cancelAllPending(context: Context) {
        val appContext = context.applicationContext
        val app = appContext as KwhaleApp
        app.downloadQueue.clearAll()
        WorkManager.getInstance(appContext).cancelUniqueWork(BATCH_WORK_NAME)
        runCatching {
            appContext.getSystemService(NotificationManager::class.java)
                ?.cancel(TrackDownloader.NOTIFICATION_ID)
        }
    }

    /**
     * Cancels pending queue, deletes every locally downloaded audio file, and
     * returns the number of removed tracks.
     */
    fun deleteAllDownloaded(context: Context): Int {
        val appContext = context.applicationContext
        val app = appContext as KwhaleApp
        cancelAllPending(appContext)
        val existing = app.downloads.all()
        existing.forEach { app.downloads.remove(it.remoteId) }
        return existing.size
    }

    /**
     * Recovers interrupted `DOWNLOADING` entries and restarts [BatchDownloadWorker]
     * if items remain in the queue with no live/enqueued WorkManager job.
     */
    fun ensureWorkerRunning(context: Context) {
        val appContext = context.applicationContext
        val app = appContext as KwhaleApp
        if (app.downloadQueue.pendingCount() == 0) return
        val wm = WorkManager.getInstance(appContext)
        val future = wm.getWorkInfosForUniqueWork(BATCH_WORK_NAME)
        future.addListener(
            {
                val infos = runCatching { future.get() }.getOrNull().orEmpty()
                if (app.downloadQueue.pendingCount() == 0) return@addListener
                val hasActive = infos.any {
                    it.state == WorkInfo.State.RUNNING ||
                        it.state == WorkInfo.State.ENQUEUED ||
                        it.state == WorkInfo.State.BLOCKED
                }
                if (!hasActive) {
                    app.downloadQueue.recoverInterrupted()
                    scheduleWorker(
                        appContext,
                        wifiOnly = app.settings.downloadWifiOnly,
                        replaceConstraints = true,
                    )
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun rescheduleIfPending(context: Context) {
        val app = context.applicationContext as KwhaleApp
        if (app.downloadQueue.pendingCount() > 0) {
            scheduleWorker(context, wifiOnly = app.settings.downloadWifiOnly, replaceConstraints = true)
        }
    }

    fun pendingMetadata(context: Context, remoteId: String): Track? {
        val app = context.applicationContext as KwhaleApp
        return app.downloadQueue.find(remoteId)?.toUiTrack()
    }

    private fun scheduleWorker(
        context: Context,
        wifiOnly: Boolean,
        replaceConstraints: Boolean,
    ) {
        val appContext = context.applicationContext
        val wm = WorkManager.getInstance(appContext)
        val request = buildBatchRequest(wifiOnly)

        if (replaceConstraints) {
            wm.enqueueUniqueWork(BATCH_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
            return
        }

        val future = wm.getWorkInfosForUniqueWork(BATCH_WORK_NAME)
        future.addListener(
            {
                val infos = runCatching { future.get() }.getOrNull().orEmpty()
                val app = appContext as KwhaleApp
                if (app.downloadQueue.pendingCount() == 0) return@addListener
                val hasQueued = infos.any {
                    it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED
                }
                if (hasQueued) return@addListener
                val isRunning = infos.any { it.state == WorkInfo.State.RUNNING }
                val policy = if (isRunning) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
                wm.enqueueUniqueWork(BATCH_WORK_NAME, policy, request)
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    private fun buildBatchRequest(wifiOnly: Boolean) =
        OneTimeWorkRequestBuilder<BatchDownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .build(),
            )
            .addTag(WORK_TAG)
            .build()
}

internal fun computeOverallProgressPercent(
    completed: Int,
    currentTrackPercent: Int,
    total: Int,
): Int {
    if (total <= 0) return 0
    val safeCompleted = completed.coerceIn(0, total)
    val frac = currentTrackPercent.coerceIn(0, 100) / 100f
    return (((safeCompleted + frac) / total.toFloat()) * 100f).toInt().coerceIn(0, 100)
}
