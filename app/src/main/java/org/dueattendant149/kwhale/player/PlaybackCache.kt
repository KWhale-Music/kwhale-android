package org.dueattendant149.kwhale.player

import android.content.Context
import android.os.StatFs
import android.util.Log
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import org.dueattendant149.kwhale.download.normalizeServerOrigin
import java.io.File
import java.util.TreeSet

/**
 * LRU [CacheEvictor] whose capacity can be updated live without tearing down [SimpleCache]
 * while ExoPlayer is reading from it.
 */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
private class DynamicLruCacheEvictor(@Volatile var maxBytes: Long) : CacheEvictor {

    private val leastRecentlyUsed = TreeSet<CacheSpan>(::compareSpans)
    private var currentSize = 0L

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() {
        // No-op: spans are added via onSpanAdded during SimpleCache initialization.
    }

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != -1L) {
            evictCache(cache, length)
        }
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        leastRecentlyUsed.add(span)
        currentSize += span.length
        evictCache(cache, 0L)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        leastRecentlyUsed.remove(span)
        currentSize -= span.length
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    private fun evictCache(cache: Cache, requiredSpace: Long) {
        val cap = maxBytes.coerceAtLeast(1L)
        while (currentSize + requiredSpace > cap && leastRecentlyUsed.isNotEmpty()) {
            val oldest = leastRecentlyUsed.first() ?: break
            cache.removeSpan(oldest)
        }
    }

    private fun compareSpans(lhs: CacheSpan, rhs: CacheSpan): Int {
        val lastTouchDiff = lhs.lastTouchTimestamp - rhs.lastTouchTimestamp
        if (lastTouchDiff == 0L) {
            return lhs.compareTo(rhs)
        }
        return if (lhs.lastTouchTimestamp < rhs.lastTouchTimestamp) -1 else 1
    }
}

/**
 * Process-wide ExoPlayer cache for streamed audio (v4 origin + quality keyed entries).
 *
 * Dynamic cap: min(userCapBytes, max(128 MiB, freeBytes * 0.15)).
 * Manual downloads are stored separately in filesDir and evicted from here once saved.
 */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class PlaybackCache private constructor(context: Context, initialMaxBytes: Long) {

    val cache: SimpleCache
    private val dir = File(context.cacheDir, "playback-cache")
    private val evictor = DynamicLruCacheEvictor(initialMaxBytes.coerceAtLeast(1L))

    @Volatile
    var effectiveMaxBytes: Long = initialMaxBytes.coerceAtLeast(1L)
        private set

    init {
        val databaseProvider = StandaloneDatabaseProvider(context.applicationContext)
        cache = runCatching {
            SimpleCache(dir, evictor, databaseProvider)
        }.getOrElse { exc ->
            Log.w(TAG, "SimpleCache open failed (${exc::class.java.simpleName}: ${exc.message}); resetting cache", exc)
            SimpleCache.delete(dir, databaseProvider)
            SimpleCache(dir, evictor, databaseProvider)
        }
    }

    val usedBytes: Long get() = runCatching { cache.cacheSpace }.getOrDefault(0L)

    val usedMb: Long get() = usedBytes / (1024 * 1024)

    val maxMb: Long get() = effectiveMaxBytes / (1024 * 1024)

    /**
     * Updates the live cache ceiling without releasing [SimpleCache].
     * When shrinking below the current disk usage, evicts least-recently-used spans immediately.
     */
    fun updateMaxBytes(newMaxBytes: Long) {
        val clamped = newMaxBytes.coerceAtLeast(1L)
        effectiveMaxBytes = clamped
        evictor.maxBytes = clamped
        trimToLimit(clamped)
    }

    private fun trimToLimit(capBytes: Long) {
        runCatching {
            if (cache.cacheSpace <= capBytes) return
            val allSpans = cache.keys.flatMap { key -> cache.getCachedSpans(key) }
                .sortedBy { it.lastTouchTimestamp }
            for (span in allSpans) {
                if (cache.cacheSpace <= capBytes) break
                cache.removeSpan(span)
            }
        }.onFailure { exc ->
            Log.w(TAG, "trimToLimit($capBytes) failed: ${exc.message}")
        }
    }

    fun clear() {
        runCatching {
            cache.keys.toList().forEach(cache::removeResource)
        }.onFailure { exc ->
            Log.w(TAG, "cache clear failed: ${exc.message}")
        }
    }

    /**
     * Remove all cached quality representations of [remoteId] (scoped to [serverOrigin] when
     * provided, plus legacy un-scoped v2/v3 keys) after permanent download or replacement.
     * Returns true if no error occurred while evicting.
     */
    fun evictTrack(remoteId: String, serverOrigin: String? = null): Boolean {
        if (remoteId.isBlank()) return true
        val originTag = originKeyTag(serverOrigin)
        return runCatching {
            cache.keys.toList()
                .filter { key -> matchesTrackKey(key, remoteId, originTag) }
                .forEach { key ->
                    cache.removeResource(key)
                    Log.i(TAG, "evicted cached entry $key")
                }
            true
        }.onFailure { exc ->
            Log.w(TAG, "evictTrack($remoteId) failed: ${exc.message}")
        }.getOrDefault(false)
    }

    /** Return best cached key for [remoteId] in [preferredOrder] (returns null if none cached). */
    fun findBestCachedKey(
        remoteId: String,
        preferredOrder: List<String>,
        serverOrigin: String? = null,
        requireNonEmpty: Boolean = true,
    ): String? {
        if (remoteId.isBlank()) return null
        return runCatching {
            val keys = cache.keys
            for (q in preferredOrder) {
                val k = cacheKey(remoteId, q, serverOrigin)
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

        private fun originKeyTag(serverOrigin: String?): String? {
            val normalized = normalizeServerOrigin(serverOrigin) ?: return null
            return normalized.replace(Regex("[^a-z0-9]"), "_")
        }

        internal fun matchesTrackKey(key: String, remoteId: String, originTag: String?): Boolean {
            val v3Prefix = "v3:track:$remoteId:"
            val v2Exact = "v2:track:$remoteId"
            if (key == v2Exact || key.startsWith(v3Prefix)) return true
            if (originTag != null) {
                return key.startsWith("v4:$originTag:track:$remoteId:")
            }
            return key.startsWith("v4:") && key.contains(":track:$remoteId:")
        }

        fun cacheKey(remoteId: String, quality: String, serverOrigin: String? = null): String {
            val q = quality.lowercase()
            val tag = originKeyTag(serverOrigin)
            return if (tag != null) {
                "v4:$tag:track:$remoteId:$q"
            } else {
                "v3:track:$remoteId:$q"
            }
        }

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

        fun getOrNull(): PlaybackCache? = instance

        fun get(context: Context, userCapMb: Int = 1024): PlaybackCache =
            instance ?: synchronized(this) {
                val cap = computeEffectiveCapBytes(context.applicationContext, userCapMb)
                    .takeIf { it > 0L } ?: MIN_FLOOR_BYTES
                instance ?: PlaybackCache(context.applicationContext, cap).also { instance = it }
            }

        /** Updates the live cache limit on the existing instance (if created) without closing it. */
        fun applyLimit(context: Context, userCapMb: Int) {
            val existing = instance ?: return
            if (userCapMb > 0) {
                val cap = computeEffectiveCapBytes(context.applicationContext, userCapMb)
                    .takeIf { it > 0L } ?: MIN_FLOOR_BYTES
                existing.updateMaxBytes(cap)
            }
        }
    }
}
