package org.dueattendant149.kwhale.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.R
import java.io.File

internal class DurationMismatchException(
    expectedSec: Int,
    measuredSec: Int,
) : IllegalStateException("Audio duration mismatch (expected ${expectedSec}s, got ${measuredSec}s)")

/**
 * Shared download + media-integrity + foreground-notification utilities used by
 * [BatchDownloadWorker] and [DownloadWorker].
 */
internal object TrackDownloader {
    const val NOTIFICATION_ID = 4101
    private const val CHANNEL_ID = "kwhale_downloads"

    // Mirror of server services/downloader.py: rows with junk preview
    // durations (<= 40 s canonical) cannot judge content identity.
    private const val MIN_RELIABLE_DURATION_SEC = 40
    private const val DURATION_TOLERANCE_SEC = 30

    suspend fun downloadAndVerify(
        context: Context,
        app: KwhaleApp,
        remoteId: String,
        streamUrl: String,
        title: String,
        artist: String,
        coverUrl: String?,
        durationSec: Int,
        replaceExisting: Boolean = false,
        onProgress: (percent: Int) -> Unit,
    ): DownloadedTrack {
        val store = app.downloads
        val safeId = remoteId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = store.downloadsDir(context)
        val tempDest = File(dir, "$safeId.part")
        try {
            val reqQuality = app.settings.downloadQuality.lowercase()
            val mime = app.api.downloadTrack(
                remoteId,
                tempDest,
                onProgress = { downloaded, total ->
                    val percent = if (total != null && total > 0) {
                        ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                    } else {
                        0
                    }
                    onProgress(percent)
                },
                quality = reqQuality,
                bypassEdge = replaceExisting || app.replacedTracks.shouldBypassEdge(remoteId),
            )
            val ext = extForMime(mime)
            val finalDest = File(dir, "$safeId.$ext")
            if (finalDest.exists()) finalDest.delete()
            if (!tempDest.renameTo(finalDest)) {
                tempDest.copyTo(finalDest, overwrite = true)
                tempDest.delete()
            }

            // Content identity check: skip duration gate on intentional version replacement
            // (wrong_version fixes legitimately change track duration beyond tolerance).
            val measuredSec = measuredDurationSec(finalDest)
            if (!replaceExisting && measuredSec > 0 && durationSec > MIN_RELIABLE_DURATION_SEC &&
                kotlin.math.abs(measuredSec - durationSec) > DURATION_TOLERANCE_SEC
            ) {
                finalDest.delete()
                throw DurationMismatchException(durationSec, measuredSec)
            }

            val saved = DownloadedTrack(
                remoteId = remoteId,
                streamUrl = streamUrl.ifBlank { app.api.streamUrl(remoteId) },
                title = title,
                artist = artist,
                filePath = finalDest.absolutePath,
                coverUrl = coverUrl,
                durationSec = if (measuredSec > 0) measuredSec else durationSec,
                mimeType = mime?.substringBefore(";")?.lowercase() ?: "audio/mpeg",
                bytes = finalDest.length(),
            )
            store.save(saved)
            app.replacedTracks.markLocalRefreshed(remoteId)
            // Clean up stale files with a different extension from before replacement
            // (e.g. old .mp3 after switching to .flac) — DownloadStore now points to finalDest.
            runCatching {
                dir.listFiles()
                    ?.filter { f ->
                        f.isFile && f.name.startsWith("$safeId.") &&
                            f.name != finalDest.name && f.name != tempDest.name
                    }
                    ?.forEach { stale -> stale.delete() }
            }
            // Avoid keeping a duplicate streaming cache entry once permanently downloaded.
            runCatching { org.dueattendant149.kwhale.player.PlaybackCache.get(context, app.settings.cacheLimitMb).evictTrack(remoteId) }
            return saved
        } catch (t: Throwable) {
            tempDest.delete()
            throw t
        }
    }

    fun isNetworkConnected(context: Context, requireUnmetered: Boolean = false): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        return if (requireUnmetered) {
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } else {
            true
        }
    }

    fun createForegroundInfo(
        context: Context,
        title: String,
        progress: Int,
        remainingCount: Int = 0,
    ): ForegroundInfo {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Скачивание",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val statusText = buildString {
            if (progress > 0) append("$progress%") else append("Загрузка…")
            if (remainingCount > 1) append(" · осталось $remainingCount")
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download_outline_28)
            .setContentTitle(title.ifBlank { "Скачивание трека" })
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, progress <= 0)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun measuredDurationSec(file: File): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            (ms / 1000L).toInt()
        } catch (_: Exception) {
            0
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extForMime(mime: String?): String = when (mime?.substringBefore(";")?.lowercase()) {
        "audio/webm", "video/webm" -> "webm"
        "audio/opus" -> "opus"
        "audio/flac", "audio/x-flac" -> "flac"
        "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
        "audio/ogg", "application/ogg" -> "ogg"
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/aac" -> "aac"
        else -> "mp3"
    }
}
