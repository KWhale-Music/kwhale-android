package org.dueattendant149.kwhale.download

import android.content.Context
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.network.ApiException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Single sequential WorkManager worker draining [DownloadQueueStore].
 *
 * Keeps at most one active job in Android's `JobScheduler` even when downloading
 * thousands of library or playlist tracks, and survives app restarts cleanly.
 */
class BatchDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as KwhaleApp
        val queue = app.downloadQueue
        val store = app.downloads
        queue.recoverInterrupted()

        while (!isStopped) {
            queue.clearNeedsDrain()
            val next = queue.nextPending()
            if (next == null) {
                if (!queue.consumeNeedsDrain()) break
                continue
            }

            // Skip if file already appeared on disk (unless explicit replaceExisting re-download).
            val existing = store.get(next.remoteId)
            if (existing != null && existing.file().exists() && !next.replaceExisting) {
                queue.markCompleted(next.remoteId)
                continue
            }

            val remaining = queue.pendingCount()
            queue.markDownloading(next.remoteId)
            setForeground(
                TrackDownloader.createForegroundInfo(
                    context = applicationContext,
                    title = next.title,
                    progress = 0,
                    remainingCount = remaining,
                ),
            )

            val cancelledItem = AtomicBoolean(false)
            val activeChild = AtomicReference<Job?>(null)
            val cancelHandler: (String) -> Unit = { id ->
                if (id == next.remoteId) {
                    cancelledItem.set(true)
                    activeChild.get()?.cancel()
                }
            }
            queue.onCancelRemoteId = cancelHandler

            var lastNotifMs = 0L
            var lastNotifPct = -1
            var retryNeeded = false
            try {
                val itemQuality = next.quality?.takeIf { it.isNotBlank() }
                    ?: app.settings.downloadQuality.lowercase()
                coroutineScope {
                    val job = launch {
                        TrackDownloader.downloadAndVerify(
                            context = applicationContext,
                            app = app,
                            remoteId = next.remoteId,
                            streamUrl = next.streamUrl,
                            title = next.title,
                            artist = next.artist,
                            coverUrl = next.coverUrl,
                            durationSec = next.durationSec,
                            replaceExisting = next.replaceExisting,
                            requestedQuality = itemQuality,
                            isCancelled = { cancelledItem.get() },
                            onProgress = { percent ->
                                if (cancelledItem.get()) return@downloadAndVerify
                                queue.updateProgress(next.remoteId, percent)
                                val now = SystemClock.elapsedRealtime()
                                if (percent != lastNotifPct && (percent == 100 || now - lastNotifMs >= 450L)) {
                                    lastNotifPct = percent
                                    lastNotifMs = now
                                    setForegroundAsync(
                                        TrackDownloader.createForegroundInfo(
                                            context = applicationContext,
                                            title = next.title,
                                            progress = percent,
                                            remainingCount = remaining,
                                        ),
                                    )
                                }
                            },
                        )
                    }
                    activeChild.set(job)
                    if (cancelledItem.get()) job.cancel()
                    job.join()
                }
                if (!cancelledItem.get()) {
                    queue.markCompleted(next.remoteId)
                }
            } catch (ce: CancellationException) {
                if (cancelledItem.get()) {
                    queue.remove(next.remoteId)
                } else {
                    queue.resetToQueued(next.remoteId)
                    throw ce
                }
            } catch (mismatch: DurationMismatchException) {
                if (!cancelledItem.get()) {
                    queue.markFailedPermanent(next.remoteId, mismatch.message)
                }
            } catch (apiErr: ApiException) {
                if (!cancelledItem.get()) {
                    if (apiErr.statusCode in 400..499 && apiErr.statusCode != 408 && apiErr.statusCode != 429) {
                        queue.markFailedPermanent(next.remoteId, apiErr.message)
                    } else if (!TrackDownloader.isNetworkConnected(applicationContext, app.settings.downloadWifiOnly)) {
                        queue.resetToQueued(next.remoteId)
                        retryNeeded = true
                    } else {
                        queue.requeueAfterError(next.remoteId, apiErr.message, MAX_ITEM_ATTEMPTS)
                    }
                }
            } catch (err: Exception) {
                if (!cancelledItem.get()) {
                    if (!TrackDownloader.isNetworkConnected(applicationContext, app.settings.downloadWifiOnly)) {
                        queue.resetToQueued(next.remoteId)
                        retryNeeded = true
                    } else {
                        queue.requeueAfterError(next.remoteId, err.message, MAX_ITEM_ATTEMPTS)
                    }
                }
            } finally {
                if (queue.onCancelRemoteId === cancelHandler) {
                    queue.onCancelRemoteId = null
                }
            }
            if (retryNeeded) return Result.retry()
        }

        return Result.success()
    }

    private companion object {
        const val MAX_ITEM_ATTEMPTS = 3
    }
}
