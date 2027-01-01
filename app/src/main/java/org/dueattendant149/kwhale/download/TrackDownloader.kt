package org.dueattendant149.kwhale.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.MainActivity
import org.dueattendant149.kwhale.R
import org.dueattendant149.kwhale.player.PlaybackCache
import java.io.File

internal class DurationMismatchException(
    expectedSec: Int,
    measuredSec: Int,
) : IllegalStateException("Audio duration mismatch (expected ${expectedSec}s, got ${measuredSec}s)")

internal class InvalidAudioException(message: String) : IllegalStateException(message)

/**
 * Shared download + media-integrity + foreground-notification utilities used by
 * [BatchDownloadWorker] and [DownloadWorker].
 */
internal object TrackDownloader {
    const val NOTIFICATION_ID = 4101
    private const val CHANNEL_ID = "kwhale_downloads"
    private const val MIN_AUDIO_BYTES = 1024L

    // Mirror of server services/downloader.py: rows with junk preview
    // durations (<= 40 s canonical) cannot judge content identity.
    private const val MIN_RELIABLE_DURATION_SEC = 40
    private const val DURATION_TOLERANCE_SEC = 30

    private data class AudioProbe(
        val durationSec: Int,
        val hasAudio: Boolean,
    )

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
        requestedQuality: String? = null,
        isCancelled: () -> Boolean = { false },
        onProgress: (percent: Int) -> Unit,
    ): DownloadedTrack {
        val store = app.downloads
        val origin = normalizeServerOrigin(app.api.config.baseUrl)
        val safeId = remoteId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = store.downloadsDirFor(context, origin)
        val tempDest = File(dir, "$safeId.part")
        var backupDest: File? = null
        try {
            val reqQuality = requestedQuality?.takeIf { it.isNotBlank() }?.lowercase()
                ?: app.settings.downloadQuality.lowercase()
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
            val cleanMime = mime?.substringBefore(";")?.trim()?.lowercase()
            if (cleanMime != null && (cleanMime.startsWith("text/") || cleanMime == "application/json" || cleanMime == "application/xhtml+xml")) {
                throw InvalidAudioException("Server returned non-audio content ($cleanMime)")
            }
            if (!tempDest.isFile || tempDest.length() < MIN_AUDIO_BYTES) {
                throw InvalidAudioException("Downloaded audio file is empty or too small (${tempDest.length()} bytes)")
            }

            // Probe and verify BEFORE touching any existing valid offline file.
            val probe = probeAudioFile(tempDest)
            if (!probe.hasAudio && probe.durationSec <= 0) {
                throw InvalidAudioException("Downloaded file is not recognized as valid audio")
            }

            // Content identity check: skip duration gate on intentional version replacement
            // (wrong_version fixes legitimately change track duration beyond tolerance).
            if (!replaceExisting && probe.durationSec > 0 && durationSec > MIN_RELIABLE_DURATION_SEC &&
                kotlin.math.abs(probe.durationSec - durationSec) > DURATION_TOLERANCE_SEC
            ) {
                throw DurationMismatchException(durationSec, probe.durationSec)
            }

            if (isCancelled()) {
                throw kotlinx.coroutines.CancellationException("Download cancelled for $remoteId")
            }

            val ext = extForMime(cleanMime)
            val finalDest = File(dir, "$safeId.$ext")
            val hadExisting = finalDest.exists()
            if (hadExisting) {
                val backup = File(dir, "$safeId.$ext.bak")
                if (backup.exists()) backup.delete()
                if (!finalDest.renameTo(backup)) {
                    finalDest.copyTo(backup, overwrite = true)
                    finalDest.delete()
                }
                backupDest = backup
            }
            try {
                if (!tempDest.renameTo(finalDest)) {
                    tempDest.copyTo(finalDest, overwrite = true)
                    tempDest.delete()
                }
            } catch (replaceErr: Throwable) {
                if (backupDest != null && backupDest.exists()) {
                    if (finalDest.exists()) finalDest.delete()
                    backupDest.renameTo(finalDest)
                }
                throw replaceErr
            }
            backupDest?.delete()
            backupDest = null

            val saved = DownloadedTrack(
                remoteId = remoteId,
                streamUrl = streamUrl.ifBlank { app.api.streamUrl(remoteId) },
                title = title,
                artist = artist,
                filePath = finalDest.absolutePath,
                coverUrl = coverUrl,
                durationSec = if (probe.durationSec > 0) probe.durationSec else durationSec,
                mimeType = cleanMime ?: "audio/mpeg",
                bytes = finalDest.length(),
                serverOrigin = origin,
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
            runCatching {
                PlaybackCache.getOrNull()?.evictTrack(remoteId, origin)
            }
            return saved
        } catch (t: Throwable) {
            tempDest.delete()
            backupDest?.let { b ->
                if (b.exists()) b.delete()
            }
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

    fun createBatchForegroundInfo(
        context: Context,
        overallPercent: Int,
        completed: Int,
        total: Int,
        currentTitle: String,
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
        val clamped = overallPercent.coerceIn(0, 100)
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelIntent = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_CANCEL_ALL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (total > 1) {
            "Скачивание ($completed/$total) · $clamped%"
        } else {
            "Скачивание треков · $clamped%"
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download_outline_28)
            .setContentTitle(title)
            .setContentText(currentTitle.ifBlank { "Подготовка…" })
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(100, clamped, total <= 0)
            .addAction(0, "Отменить", cancelIntent)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    fun createForegroundInfo(
        context: Context,
        title: String,
        progress: Int,
        remainingCount: Int = 0,
    ): ForegroundInfo = createBatchForegroundInfo(
        context = context,
        overallPercent = progress,
        completed = 0,
        total = remainingCount.coerceAtLeast(1),
        currentTitle = title,
    )

    private fun probeAudioFile(file: File): AudioProbe {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                .equals("yes", ignoreCase = true)
            AudioProbe(durationSec = (ms / 1000L).toInt(), hasAudio = hasAudio)
        } catch (_: Exception) {
            AudioProbe(durationSec = 0, hasAudio = false)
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
