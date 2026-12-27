package org.dueattendant149.kwhale.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.dueattendant149.kwhale.network.model.ReplacedTrackEntry
import java.time.Instant

/**
 * Tracks replacements reported by `GET /v1/library/revision` (`replacedTracks`).
 *
 * Owns four pieces of state in SharedPreferences (safe for cross-thread reads from
 * ExoPlayer/OkHttp threads and WorkManager):
 *  - `lastHandledReplaceAt` watermark (epoch ms, strictly `>` filter on `replacedAt`);
 *  - per-track `bypassUntil` expiry (`replacedAt + 14 days`) for `X-Bypass-Edge: 1`;
 *  - per-track server `replacedAt` timestamp;
 *  - per-track `pendingLocal` marker while an offline re-download has not yet landed
 *    (so playback prefers fresh streaming over the stale local file until replaced).
 */
class ReplacedTrackStore(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    fun lastHandledReplaceAtMs(): Long = prefs.getLong(KEY_LAST_HANDLED_MS, 0L)

    fun shouldBypassEdge(remoteId: String?, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (remoteId.isNullOrBlank()) return false
        return prefs.getLong(bypassKey(remoteId), 0L) > nowMs
    }

    fun shouldBypassStreamUri(uriString: String?, nowMs: Long = System.currentTimeMillis()): Boolean {
        val id = extractStreamTrackId(uriString) ?: return false
        return shouldBypassEdge(id, nowMs)
    }

    fun isLocalRefreshPending(remoteId: String?, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (remoteId.isNullOrBlank()) return false
        val ts = prefs.getLong(pendingLocalKey(remoteId), 0L)
        if (ts <= 0L) return false
        return nowMs - ts < PENDING_LOCAL_TTL_MS
    }

    fun markLocalRefreshed(remoteId: String) {
        synchronized(lock) {
            prefs.edit().remove(pendingLocalKey(remoteId)).apply()
        }
    }

    fun clear() {
        synchronized(lock) {
            prefs.edit().clear().commit()
        }
    }

    /** Filter entries strictly newer than the stored watermark (oldest first). */
    suspend fun filterUnseen(entries: List<ReplacedTrackEntry>): List<ReplacedTrackEntry> =
        withContext(Dispatchers.Default) {
            val lastMs = lastHandledReplaceAtMs()
            entries
                .mapNotNull { e -> parseIsoEpochMs(e.replacedAt)?.let { ms -> e to ms } }
                .filter { (_, ms) -> ms > lastMs }
                .sortedBy { (_, ms) -> ms }
                .map { it.first }
        }

    /**
     * Persist `bypassUntil` and `pendingLocal` markers BEFORE any cache eviction or
     * download enqueue, so concurrent download/stream requests immediately see them.
     * Does NOT move the watermark — call [markHandled] after side effects succeed.
     */
    suspend fun prepareReplacements(
        entries: List<ReplacedTrackEntry>,
        nowMs: Long = System.currentTimeMillis(),
        offlineRemoteIds: Set<String> = emptySet(),
    ) {
        if (entries.isEmpty()) return
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val editor = prefs.edit()
                for (e in entries) {
                    val ms = parseIsoEpochMs(e.replacedAt) ?: continue
                    val id = e.trackId.takeIf { it.isNotBlank() } ?: continue
                    val until = ms + BYPASS_TTL_MS
                    val prevUntil = prefs.getLong(bypassKey(id), 0L)
                    if (until > prevUntil) {
                        editor.putLong(bypassKey(id), until)
                    }
                    val prevRep = prefs.getLong(replacedAtKey(id), 0L)
                    if (ms >= prevRep) {
                        editor.putLong(replacedAtKey(id), ms)
                        if (id in offlineRemoteIds) {
                            editor.putLong(pendingLocalKey(id), nowMs)
                        }
                    }
                }
                editor.commit()
            }
        }
    }

    /** Advance `lastHandledReplaceAt` monotonically to max `replacedAt` among handled entries. */
    suspend fun markHandled(entries: List<ReplacedTrackEntry>) {
        if (entries.isEmpty()) return
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                var maxSeen = lastHandledReplaceAtMs()
                for (e in entries) {
                    val ms = parseIsoEpochMs(e.replacedAt) ?: continue
                    if (ms > maxSeen) maxSeen = ms
                }
                if (maxSeen != lastHandledReplaceAtMs()) {
                    prefs.edit().putLong(KEY_LAST_HANDLED_MS, maxSeen).apply()
                }
            }
        }
    }

    companion object {
        const val PREFS_NAME = "kwhale_replaced_tracks"
        const val BYPASS_TTL_MS: Long = 14L * 24L * 60L * 60L * 1000L
        const val PENDING_LOCAL_TTL_MS: Long = 2L * 60L * 60L * 1000L
        private const val KEY_LAST_HANDLED_MS = "last_handled_replace_at_ms"

        private val lock = Any()

        private fun bypassKey(remoteId: String) = "bypass_$remoteId"
        private fun replacedAtKey(remoteId: String) = "replaced_at_$remoteId"
        private fun pendingLocalKey(remoteId: String) = "pending_local_$remoteId"

        fun parseIsoEpochMs(iso: String?): Long? {
            if (iso.isNullOrBlank()) return null
            return runCatching { Instant.parse(iso.trim()).toEpochMilli() }.getOrNull()
        }

        /** Extract `{trackId}` from `.../tracks/{trackId}/stream` or `.../tracks/{trackId}/stream/{quality}`. */
        fun extractStreamTrackId(uriString: String?): String? {
            if (uriString.isNullOrBlank()) return null
            val path = uriString.substringBefore('?').substringBefore('#')
            val parts = path.trim('/').split('/')
            for (i in 0 until parts.size - 2) {
                if (parts[i] == "tracks" && parts[i + 1].isNotBlank() && parts[i + 2] == "stream") {
                    return parts[i + 1]
                }
            }
            return null
        }
    }
}
