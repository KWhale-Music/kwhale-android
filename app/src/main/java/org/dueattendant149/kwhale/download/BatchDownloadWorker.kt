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

        var completedInBatch = 0
        var batchTotal = queue.pendingCount().coerceAtLeast(1)
        val cancelledAll = AtomicBoolean(false)
        val activeChild = AtomicReference<Job?>(null)
        val activeCancelledItem = AtomicReference<AtomicBoolean?>(null)

        val cancelAllHandler: () -> Unit = {
            cancelledAll.set(true)
            activeCancelledItem.get()?.set(true)
            activeChild.get()?.cancel()
        }
        queue.onCancelAll = cancelAllHandler

        try {
            while (!isStopped && !cancelledAll.get()) {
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
                    completedInBatch += 1
                    continue
                }

                val remaining = queue.pendingCount()
                batchTotal = maxOf(batchTotal, completedInBatch + remaining)
                queue.markDownloading(next.remoteId)
                val initialOverall = computeOverallProgressPercent(completedInBatch, 0, batchTotal)
                runCatching {
                    setForeground(
                        TrackDownloader.createBatchForegroundInfo(
                            context = applicationContext,
                            overallPercent = initialOverall,
                            completed = completedInBatch,
                            total = batchTotal,
                            currentTitle = next.title,
                        ),
                    )
                }.onFailure { err ->
                    android.util.Log.w("KWhaleDL", "setForeground failed: ${err.message}")
                }

                val cancelledItem = AtomicBoolean(false)
                activeCancelledItem.set(cancelledItem)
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
                                isCancelled = { cancelledItem.get() || cancelledAll.get() },
                                onProgress = { percent ->
                                    if (cancelledItem.get() || cancelledAll.get()) return@downloadAndVerify
                                    queue.updateProgress(next.remoteId, percent)
                                    val overall = computeOverallProgressPercent(completedInBatch, percent, batchTotal)
                                    val now = SystemClock.elapsedRealtime()
                                    if (overall != lastNotifPct && (overall == 100 || now - lastNotifMs >= 450L)) {
                                        lastNotifPct = overall
                                        lastNotifMs = now
                                        runCatching {
                                            setForegroundAsync(
                                                TrackDownloader.createBatchForegroundInfo(
                                                    context = applicationContext,
                                                    overallPercent = overall,
                                                    completed = completedInBatch,
                                                    total = batchTotal,
                                                    currentTitle = next.title,
                                                ),
                                            )
                                        }
                                    }
                                },
                            )
                        }
                        activeChild.set(job)
                        if (cancelledItem.get() || cancelledAll.get()) job.cancel()
                        job.join()
                    }
                    if (!cancelledItem.get() && !cancelledAll.get()) {
                        queue.markCompleted(next.remoteId)
                        completedInBatch += 1
                    }
                } catch (ce: CancellationException) {
                    if (cancelledAll.get()) {
                        break
                    } else if (cancelledItem.get()) {
                        queue.remove(next.remoteId)
                    } else {
                        queue.resetToQueued(next.remoteId)
                        throw ce
                    }
                } catch (mismatch: DurationMismatchException) {
                    if (!cancelledItem.get() && !cancelledAll.get()) {
                        queue.markFailedPermanent(next.remoteId, mismatch.message)
                        completedInBatch += 1
                    }
                } catch (apiErr: ApiException) {
                    if (!cancelledItem.get() && !cancelledAll.get()) {
                        if (apiErr.statusCode in 400..499 && apiErr.statusCode != 408 && apiErr.statusCode != 429) {
                            queue.markFailedPermanent(next.remoteId, apiErr.message)
                            completedInBatch += 1
                        } else if (!TrackDownloader.isNetworkConnected(applicationContext, app.settings.downloadWifiOnly)) {
                            queue.resetToQueued(next.remoteId)
                            retryNeeded = true
                        } else {
                            val willRetry = queue.requeueAfterError(next.remoteId, apiErr.message, MAX_ITEM_ATTEMPTS)
                            if (!willRetry) completedInBatch += 1
                        }
                    }
                } catch (err: Exception) {
                    if (!cancelledItem.get() && !cancelledAll.get()) {
                        if (!TrackDownloader.isNetworkConnected(applicationContext, app.settings.downloadWifiOnly)) {
                            queue.resetToQueued(next.remoteId)
                            retryNeeded = true
                        } else {
                            val willRetry = queue.requeueAfterError(next.remoteId, err.message, MAX_ITEM_ATTEMPTS)
                            if (!willRetry) completedInBatch += 1
                        }
                    }
                } finally {
                    if (queue.onCancelRemoteId === cancelHandler) {
                        queue.onCancelRemoteId = null
                    }
                    activeChild.set(null)
                    activeCancelledItem.set(null)
                }
                if (retryNeeded) return Result.retry()
            }
        } finally {
            if (queue.onCancelAll === cancelAllHandler) {
                queue.onCancelAll = null
            }
        }

        // If WorkManager stopped us mid-batch (e.g. app swipe / process recycle),
        // ask it to reschedule and drain the remaining persisted queue.
        if (!cancelledAll.get() && queue.pendingCount() > 0) {
            queue.recoverInterrupted()
            return Result.retry()
        }
        return Result.success()
    }

    private companion object {
        const val MAX_ITEM_ATTEMPTS = 3
    }
}
