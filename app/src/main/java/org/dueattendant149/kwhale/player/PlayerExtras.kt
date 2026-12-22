@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package org.dueattendant149.kwhale.player

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import org.dueattendant149.kwhale.data.ReplacedTrackStore
import org.dueattendant149.kwhale.model.Track

/**
 * Shared MediaItem extras + metadata helpers so PlaybackService (the source of truth)
 * and Media3Player / widget fallbacks extract identical fields.
 */
internal object PlayerExtras {
    const val CACHE_KEY = "kwhale_cache_key"
    const val REMOTE_ID = "kwhale_remote_id"
}

internal fun remoteIdFromMediaItem(item: MediaItem?): String? {
    if (item == null) return null
    val extras = item.mediaMetadata.extras
    val direct = extras?.getString(PlayerExtras.REMOTE_ID)?.takeIf { it.isNotBlank() }
    if (direct != null) return direct
    val ck = extras?.getString(PlayerExtras.CACHE_KEY).orEmpty()
    if (ck.startsWith("v3:track:")) {
        val body = ck.removePrefix("v3:track:")
        val rid = body.substringBeforeLast(':', missingDelimiterValue = "")
        if (rid.isNotBlank()) return rid
    }
    val uriStr = item.localConfiguration?.uri?.toString()
    return ReplacedTrackStore.extractStreamTrackId(uriStr)
}

internal fun mediaItemWithExtras(
    mediaId: String,
    uri: String,
    cacheKey: String,
    remoteId: String?,
    title: String,
    artist: String,
    coverUrl: String?,
    albumTitle: String? = null,
): MediaItem {
    val extras = Bundle().apply {
        putString(PlayerExtras.CACHE_KEY, cacheKey)
        if (!remoteId.isNullOrBlank()) putString(PlayerExtras.REMOTE_ID, remoteId)
    }
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setAlbumTitle(albumTitle ?: title)
        .setExtras(extras)
        .apply {
            if (!coverUrl.isNullOrBlank()) setArtworkUri(android.net.Uri.parse(coverUrl))
        }
        .build()
    return MediaItem.Builder()
        .setMediaId(mediaId)
        .setCustomCacheKey(cacheKey)
        .setUri(android.net.Uri.parse(uri))
        .setMediaMetadata(metadata)
        .build()
}

internal fun fallbackTrackFromMediaItem(item: MediaItem?, durationMs: Long, isLiked: Boolean = false): Track? {
    if (item == null) return null
    val md = item.mediaMetadata
    val rid = remoteIdFromMediaItem(item)
    val title = md.title?.toString()?.takeIf { it.isNotBlank() } ?: return null
    return Track(
        id = item.mediaId.toLongOrNull() ?: rid?.toLongOrNull() ?: (title.hashCode().toLong()),
        title = title,
        artist = md.artist?.toString().orEmpty(),
        durationSec = ((if (durationMs > 0L) durationMs else 0L) / 1000L).toInt(),
        streamUrl = item.localConfiguration?.uri?.toString(),
        coverUrl = md.artworkUri?.toString(),
        remoteId = rid,
        isLiked = isLiked,
    )
}
