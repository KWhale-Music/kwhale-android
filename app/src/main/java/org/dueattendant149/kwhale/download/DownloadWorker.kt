package org.dueattendant149.kwhale.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.dueattendant149.kwhale.KwhaleApp

/**
 * Legacy single-track worker retained for any pre-existing queued WorkManager
 * jobs across upgrades; delegates to [TrackDownloader].
 */
class DownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val remoteId = inputData.getString(KEY_ID) ?: return Result.failure()
        val streamUrl = inputData.getString(KEY_STREAM_URL).orEmpty()
        val title = inputData.getString(KEY_TITLE).orEmpty()
        val artist = inputData.getString(KEY_ARTIST).orEmpty()
        val coverUrl = inputData.getString(KEY_COVER_URL)
        val durationSec = inputData.getInt(KEY_DURATION_SEC, 0)

        val app = applicationContext as KwhaleApp
        setForeground(TrackDownloader.createForegroundInfo(applicationContext, title, 0))
        return try {
            val saved = TrackDownloader.downloadAndVerify(
                context = applicationContext,
                app = app,
                remoteId = remoteId,
                streamUrl = streamUrl,
                title = title,
                artist = artist,
                coverUrl = coverUrl,
                durationSec = durationSec,
                onProgress = { percent ->
                    setProgressAsync(workDataOf(KEY_PROGRESS to percent))
                },
            )
            Result.success(workDataOf(KEY_PATH to saved.filePath))
        } catch (_: DurationMismatchException) {
            Result.failure()
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val KEY_ID = "remote_id"
        const val KEY_STREAM_URL = "stream_url"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_COVER_URL = "cover_url"
        const val KEY_DURATION_SEC = "duration_sec"
        const val KEY_PROGRESS = "progress"
        const val KEY_PATH = "path"
    }
}
