package org.dueattendant149.kwhale.player

import android.content.Context
import android.os.StatFs
import android.util.Log
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Process-wide ExoPlayer cache for streamed audio (v3 quality-keyed entries).
 *
 * Dynamic cap: min(userCapBytes, max(128 MiB, freeBytes * 0.15)).
 * Manual downloads are stored separately in filesDir and evicted from here once saved.
 */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class PlaybackCache private constructor(context: Context, maxBytes: Long) {

    val cache: SimpleCache
    private val dir = File(context.cacheDir, "playback-cache")
    val effectiveMaxBytes: Long = maxBytes

    init {
        val databaseProvider = StandaloneDatabaseProvider(context.applicationContext)
        val evictor = LeastRecentlyUsedCacheEvictor(effectiveMaxBytes.coerceAtLeast(1L))
        cache = runCatching {
            SimpleCache(dir, evictor, databaseProvider)
        }.getOrElse { exc ->
            Log.w(TAG, "SimpleCache open failed (${exc::class.java.simpleName}: ${exc.message}); resetting cache", exc)
            SimpleCache.delete(dir, databaseProvider)
            SimpleCache(dir, LeastRecentlyUsedCacheEvictor(effectiveMaxBytes.coerceAtLeast(1L)), databaseProvider)
        }
    }

    val usedBytes: Long get() = runCatching { cache.cacheSpace }.getOrDefault(0L)

    val usedMb: Long get() = usedBytes / (1024 * 1024)

    val maxMb: Long get() = effectiveMaxBytes / (1024 * 1024)

    fun clear() {
        runCatching {
            cache.keys.toList().forEach(cache::removeResource)
        }.onFailure { exc ->
            Log.w(TAG, "cache clear failed: ${exc.message}")
        }
    }

    /** Remove all cached quality representations of [remoteId] after permanent download. */
    fun evictTrack(remoteId: String) {
        if (remoteId.isBlank()) return
        val prefixes = listOf("v3:track:$remoteId:", "v2:track:$remoteId")
        runCatching {
            cache.keys.toList()
                .filter { key -> prefixes.any { key == it || key.startsWith(it) } }
                .forEach { key ->
                    cache.removeResource(key)
                    Log.i(TAG, "evicted cached entry $key after permanent download")
                }
        }.onFailure { exc ->
            Log.w(TAG, "evictTrack($remoteId) failed: ${exc.message}")
        }
    }

    /** Return best cached key for [remoteId] in [preferredOrder] (returns null if none cached). */
    fun findBestCachedKey(remoteId: String, preferredOrder: List<String>, requireNonEmpty: Boolean = true): String? {
        if (remoteId.isBlank()) return null
        return runCatching {
            val keys = cache.keys
            for (q in preferredOrder) {
                val k = cacheKey(remoteId, q)
                if (k in keys && (!requireNonEmpty || cache.getCachedBytes(k, 0L, Long.MAX_VALUE) > 0L)) {
                    return@runCatching k
                }
            }
            null
        }.getOrNull()
    }

    fun removeKey(key: String) {
        if (key.isBlank()) return
        runCatching {
            cache.removeResource(key)
            Log.i(TAG, "removed cache entry $key")
        }.onFailure { exc ->
            Log.w(TAG, "removeKey($key) failed: ${exc.message}")
        }
    }

    fun isFullyCached(key: String): Boolean = runCatching {
        val len = cache.getContentMetadata(key).get("exo_len", -1L)
        len > 0L && cache.isCached(key, 0L, len)
    }.getOrDefault(false)

    companion object {
        private const val TAG = "KWhaleCache"
        const val MIN_FLOOR_BYTES: Long = 128L * 1024 * 1024
        const val DEFAULT_MAX_BYTES: Long = 1024L * 1024 * 1024

        fun cacheKey(remoteId: String, quality: String): String =
            "v3:track:$remoteId:${quality.lowercase()}"

        fun computeEffectiveCapBytes(context: Context, userCapMb: Int): Long {
            if (userCapMb <= 0) return 0L
            val userBytes = userCapMb.toLong() * 1024L * 1024L
            val freeBytes = runCatching {
                val stat = StatFs(context.cacheDir.absolutePath)
                stat.availableBytes
            }.getOrDefault(userBytes)
            val dynamicLimit = maxOf(MIN_FLOOR_BYTES, (freeBytes * 0.15).toLong())
            return minOf(userBytes, dynamicLimit)
        }

        @Volatile
        private var instance: PlaybackCache? = null

        fun get(context: Context, userCapMb: Int = 1024): PlaybackCache =
            instance ?: synchronized(this) {
                val cap = computeEffectiveCapBytes(context.applicationContext, userCapMb)
                    .takeIf { it > 0L } ?: MIN_FLOOR_BYTES
                instance ?: PlaybackCache(context.applicationContext, cap).also { instance = it }
            }
    }
}
