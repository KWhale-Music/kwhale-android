package org.dueattendant149.kwhale.download

import android.content.Context
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.network.ApiException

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

            var lastNotifMs = 0L
            var lastNotifPct = -1
            try {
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
                    onProgress = { percent ->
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
                queue.markCompleted(next.remoteId)
            } catch (ce: CancellationException) {
                queue.resetToQueued(next.remoteId)
                throw ce
            } catch (mismatch: DurationMismatchException) {
                queue.markFailedPermanent(next.remoteId, mismatch.message)
            } catch (apiErr: ApiException) {
                if (apiErr.statusCode in 400..499 && apiErr.statusCode != 408 && apiErr.statusCode != 429) {
                    queue.markFailedPermanent(next.remoteId, apiErr.message)
                } else if (!TrackDownloader.isNetworkConnected(applicationContext, app.settings.downloadWifiOnly)) {
                    queue.resetToQueued(next.remoteId)
                    return Result.retry()
                } else {
                    queue.requeueAfterError(next.remoteId, apiErr.message, MAX_ITEM_ATTEMPTS)
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (err: Exception) {
                if (!TrackDownloader.isNetworkConnected(applicationContext, app.settings.downloadWifiOnly)) {
                    queue.resetToQueued(next.remoteId)
                    return Result.retry()
                }
                queue.requeueAfterError(next.remoteId, err.message, MAX_ITEM_ATTEMPTS)
            }
        }

        return Result.success()
    }

    private companion object {
        const val MAX_ITEM_ATTEMPTS = 3
    }
}
