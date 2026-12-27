package org.dueattendant149.kwhale.download

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.security.MessageDigest

@Serializable
data class DownloadedTrack(
    val remoteId: String,
    val streamUrl: String,
    val title: String,
    val artist: String,
    val filePath: String,
    val coverUrl: String? = null,
    val durationSec: Int = 0,
    val mimeType: String = "audio/mpeg",
    val bytes: Long = 0L,
    val downloadedAt: Long = System.currentTimeMillis(),
    val serverOrigin: String? = null,
) {
    fun file(): File = File(filePath)
    fun uri(): Uri = Uri.fromFile(file())
}

/**
 * Normalizes a server base URL to its canonical lowercase origin (`scheme://host[:port]`),
 * omitting default ports (`80` for http, `443` for https).
 */
fun normalizeServerOrigin(baseUrl: String?): String? {
    val raw = baseUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return runCatching {
        val uri = URI(raw)
        val scheme = uri.scheme?.lowercase() ?: return@runCatching null
        val host = uri.host?.lowercase() ?: return@runCatching null
        val defaultPort = when (scheme) {
            "https" -> 443
            "http" -> 80
            else -> -1
        }
        val portPart = if (uri.port != -1 && uri.port != defaultPort) ":${uri.port}" else ""
        "$scheme://$host$portPart"
    }.getOrNull()
}

fun originDirectorySlug(origin: String?): String? {
    val normalized = normalizeServerOrigin(origin) ?: return null
    val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
    return digest.take(8).joinToString("") { "%02x".format(it) }
}

class DownloadStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("kwhale_downloads", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    @Volatile
    private var activeOrigin: String? = null

    private val _tracks = MutableStateFlow<List<DownloadedTrack>>(emptyList())
    val tracks: StateFlow<List<DownloadedTrack>> = _tracks.asStateFlow()

    init {
        _tracks.value = readActiveLocked().filter { it.file().exists() }
    }

    /**
     * Binds this store to [originOrBaseUrl] and losslessly migrates legacy entries
     * without `serverOrigin` to the active origin without deleting any audio files.
     */
    fun setActiveOrigin(originOrBaseUrl: String?) {
        val normalized = normalizeServerOrigin(originOrBaseUrl)
        synchronized(lock) {
            activeOrigin = normalized
            if (normalized != null) {
                migrateLegacyEntriesLocked(normalized)
            }
            _tracks.value = readActiveLocked().filter { it.file().exists() }
        }
    }

    fun currentOrigin(): String? = activeOrigin

    private fun migrateLegacyEntriesLocked(origin: String) {
        val editor = prefs.edit()
        var changed = false
        for ((key, raw) in prefs.all) {
            if (key.contains(KEY_SEPARATOR)) continue
            val text = raw as? String ?: continue
            val parsed = runCatching { json.decodeFromString(DownloadedTrack.serializer(), text) }.getOrNull() ?: continue
            val stamped = if (parsed.serverOrigin.isNullOrBlank()) parsed.copy(serverOrigin = origin) else parsed
            val newKey = storageKey(stamped.remoteId, stamped.serverOrigin)
            if (newKey != key) {
                editor.putString(newKey, json.encodeToString(DownloadedTrack.serializer(), stamped))
                editor.remove(key)
                changed = true
            }
        }
        if (changed) editor.apply()
    }

    private fun readAllRawLocked(): List<DownloadedTrack> =
        prefs.all.values.mapNotNull { raw ->
            (raw as? String)?.let {
                runCatching { json.decodeFromString(DownloadedTrack.serializer(), it) }.getOrNull()
            }
        }

    private fun readActiveLocked(): List<DownloadedTrack> {
        val origin = activeOrigin
        val all = readAllRawLocked()
        return if (origin == null) all else all.filter { it.serverOrigin == origin }
    }

    fun all(): List<DownloadedTrack> = synchronized(lock) { readActiveLocked() }

    fun get(remoteId: String): DownloadedTrack? = synchronized(lock) {
        val key = storageKey(remoteId, activeOrigin)
        prefs.getString(key, null)?.let { raw ->
            runCatching { json.decodeFromString(DownloadedTrack.serializer(), raw) }.getOrNull()
        }
    }

    fun findByStreamUrl(streamUrl: String?): DownloadedTrack? {
        if (streamUrl.isNullOrBlank()) return null
        return all().firstOrNull { it.streamUrl == streamUrl && it.file().exists() }
    }

    fun localUriFor(streamUrl: String?): Uri? = findByStreamUrl(streamUrl)?.uri()

    fun save(track: DownloadedTrack) = synchronized(lock) {
        val origin = normalizeServerOrigin(track.serverOrigin) ?: activeOrigin
        val stamped = track.copy(serverOrigin = origin)
        prefs.edit()
            .putString(storageKey(stamped.remoteId, origin), json.encodeToString(DownloadedTrack.serializer(), stamped))
            .apply()
        _tracks.value = readActiveLocked().filter { it.file().exists() }
    }

    fun remove(remoteId: String) = synchronized(lock) {
        val key = storageKey(remoteId, activeOrigin)
        val removed = prefs.getString(key, null)?.let { raw ->
            runCatching { json.decodeFromString(DownloadedTrack.serializer(), raw) }.getOrNull()
        }
        prefs.edit().remove(key).apply()
        if (removed != null) {
            val sharedByOther = readAllRawLocked().any { it.filePath == removed.filePath }
            if (!sharedByOther) {
                removed.file().delete()
            }
        }
        _tracks.value = readActiveLocked().filter { it.file().exists() }
    }

    fun downloadsDir(context: Context): File =
        File(context.filesDir, "downloads").apply { mkdirs() }

    fun downloadsDirFor(context: Context, originOrBaseUrl: String? = activeOrigin): File {
        val slug = originDirectorySlug(originOrBaseUrl)
        val base = downloadsDir(context)
        return if (slug != null) File(base, slug).apply { mkdirs() } else base
    }

    private companion object {
        const val KEY_SEPARATOR = "::"

        fun storageKey(remoteId: String, origin: String?): String =
            if (!origin.isNullOrBlank()) "$origin$KEY_SEPARATOR$remoteId" else remoteId
    }
}
