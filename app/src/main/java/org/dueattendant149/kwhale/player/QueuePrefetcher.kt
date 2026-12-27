package org.dueattendant149.kwhale.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.SettingsStore

/**
 * Spotify-style head prefetch for the next 2–3 queue items directly in target quality.
 *
 * Waits 2.5s after track start before warming 10–15s of audio per upcoming track.
 * Deliberately does NOT use PriorityTaskManager (0.1.8 regression).
 */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class QueuePrefetcher(
    context: Context,
    private val cacheProvider: () -> Cache?,
    private val upstreamFactoryProvider: () -> DataSource.Factory,
    private val settings: SettingsStore,
    private val player: Player,
) : Player.Listener {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    @Volatile
    private var activeWriter: CacheWriter? = null

    @Volatile
    private var lastWindow: String? = null

    init {
        player.addListener(this)
        schedule()
    }

    override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
        schedule()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        schedule()
    }

    fun onSettingChanged() {
        lastWindow = null
        if (!settings.prefetchEnabled || settings.cacheLimitMb <= 0) {
            job?.cancel()
            activeWriter?.cancel()
        } else {
            schedule()
        }
    }

    fun release() {
        player.removeListener(this)
        job?.cancel()
        activeWriter?.cancel()
        scope.cancel()
    }

    private fun headLimitBytes(quality: String, offset: Int, unmetered: Boolean): Long =
        when (quality.lowercase()) {
            "high" -> when (offset) {
                0 -> 256L * 1024
                1 -> 192L * 1024
                else -> 128L * 1024
            }
            "normal" -> when (offset) {
                0 -> 192L * 1024
                1 -> 128L * 1024
                else -> 96L * 1024
            }
            "low" -> when (offset) {
                0 -> 128L * 1024
                else -> 96L * 1024
            }
            else -> if (unmetered && offset == 0) 2L * 1024 * 1024 else 512L * 1024
        }

    private fun schedule() {
        if (!settings.prefetchEnabled || settings.cacheLimitMb <= 0) {
            lastWindow = null
            job?.cancel()
            activeWriter?.cancel()
            return
        }
        val count = player.mediaItemCount
        if (count == 0) {
            lastWindow = null
            return
        }
        val start = (player.currentMediaItemIndex + 1).coerceAtLeast(0)
        if (start >= count) {
            lastWindow = null
            return
        }
        val end = minOf(count, start + LOOKAHEAD)
        val items = (start until end).map(player::getMediaItemAt)
        val unmetered = isUnmetered()
        val window = "${if (unmetered) "wifi" else "cell"}:" +
            items.joinToString("|") { it.localConfiguration?.customCacheKey ?: it.mediaId }
        if (window == lastWindow) return
        lastWindow = window

        job?.cancel()
        activeWriter?.cancel()
        job = scope.launch {
            // Debounce rapid skipping before burning network requests.
            delay(DEBOUNCE_MS)
            items.forEachIndexed { offset, item ->
                if (!isActive || !settings.prefetchEnabled || settings.cacheLimitMb <= 0) return@launch
                val configuration = item.localConfiguration ?: return@forEachIndexed
                if (configuration.uri.scheme == "file") return@forEachIndexed
                val key = configuration.customCacheKey ?: item.mediaId
                val quality = key.substringAfterLast(':', missingDelimiterValue = "high")
                val limit = headLimitBytes(quality, offset, unmetered)
                if (limit <= 0L) return@forEachIndexed
                val dataSpec = DataSpec.Builder()
                    .setUri(configuration.uri)
                    .setKey(key)
                    .setLength(limit)
                    .build()
                val cache = cacheProvider() ?: return@launch
                val prefetchFactory = CacheDataSource.Factory()
                    .setCache(cache)
                    .setUpstreamDataSourceFactory(upstreamFactoryProvider())
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                val writer = CacheWriter(
                    prefetchFactory.createDataSourceForDownloading(),
                    dataSpec,
                    ByteArray(BUFFER_BYTES),
                    null,
                )
                activeWriter = writer
                try {
                    Log.i(TAG, "prefetch head start $key (${limit / 1024} KiB)")
                    writer.cache()
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (error: Exception) {
                    if (isActive) Log.w(TAG, "prefetch failed $key: ${error.message}")
                } finally {
                    activeWriter = null
                }
            }
        }
    }

    private fun isUnmetered(): Boolean {
        val manager = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    companion object {
        private const val TAG = "KWhalePrefetch"
        private const val LOOKAHEAD = 3
        private const val DEBOUNCE_MS = 2_500L
        private const val BUFFER_BYTES = 64 * 1024
    }
}
