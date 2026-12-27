package org.dueattendant149.kwhale.widget

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.dueattendant149.kwhale.model.Track

/**
 * Persistent last-track and compact queue slice used by PlaybackService to restore
 * playback when the service restarts with an empty ExoPlayer queue (widget Play/Next/Prev).
 *
 * The Glance widget UI itself never reads this store: `provideContent` reads only
 * Glance `Preferences` written by `WidgetStatePublisher`.
 */
data class PlayerSnapshot(
    val trackId: Long,
    val remoteId: String?,
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val isPlaying: Boolean,
    val updatedAt: Long,
)

@Serializable
data class SavedQueueSlice(
    val tracks: List<Track>,
    val currentIndex: Int,
)

class PlayerSnapshotStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): PlayerSnapshot? {
        if (!prefs.contains(KEY_TITLE)) return null
        return PlayerSnapshot(
            trackId = prefs.getLong(KEY_TRACK_ID, -1L),
            remoteId = prefs.getString(KEY_REMOTE_ID, null),
            title = prefs.getString(KEY_TITLE, "") ?: "",
            artist = prefs.getString(KEY_ARTIST, "") ?: "",
            coverUrl = prefs.getString(KEY_COVER, null),
            isPlaying = prefs.getBoolean(KEY_PLAYING, false),
            updatedAt = prefs.getLong(KEY_UPDATED, 0L),
        )
    }

    fun loadLastTrack(): Track? {
        val raw = prefs.getString(KEY_TRACK_JSON, null) ?: return null
        return runCatching { json.decodeFromString(Track.serializer(), raw) }.getOrNull()
    }

    fun loadQueueSlice(): SavedQueueSlice? {
        val raw = prefs.getString(KEY_QUEUE_JSON, null)
        if (!raw.isNullOrBlank()) {
            val tracks = runCatching { json.decodeFromString(ListSerializer(Track.serializer()), raw) }.getOrNull()
            if (!tracks.isNullOrEmpty()) {
                val idx = prefs.getInt(KEY_QUEUE_INDEX, 0).coerceIn(0, tracks.lastIndex)
                return SavedQueueSlice(tracks = tracks, currentIndex = idx)
            }
        }
        return loadLastTrack()?.let { SavedQueueSlice(tracks = listOf(it), currentIndex = 0) }
    }

    fun save(track: Track, isPlaying: Boolean) {
        val encoded = runCatching { json.encodeToString(Track.serializer(), track) }.getOrNull()
        prefs.edit()
            .putLong(KEY_TRACK_ID, track.id)
            .putString(KEY_REMOTE_ID, track.remoteId)
            .putString(KEY_TITLE, track.title)
            .putString(KEY_ARTIST, track.artist)
            .putString(KEY_COVER, track.coverUrl)
            .putString(KEY_TRACK_JSON, encoded)
            .putBoolean(KEY_PLAYING, isPlaying)
            .putLong(KEY_UPDATED, System.currentTimeMillis())
            .apply()
    }

    fun saveQueue(tracks: List<Track>, currentIndex: Int, isPlaying: Boolean) {
        if (tracks.isEmpty()) return
        val safeIdx = currentIndex.coerceIn(0, tracks.lastIndex)
        val half = MAX_SAVED_QUEUE / 2
        val start = (safeIdx - half).coerceAtLeast(0)
        val end = (start + MAX_SAVED_QUEUE).coerceAtMost(tracks.size)
        val adjustedStart = (end - MAX_SAVED_QUEUE).coerceAtLeast(0)
        val slice = tracks.subList(adjustedStart, end)
        val sliceIndex = (safeIdx - adjustedStart).coerceIn(0, slice.lastIndex)
        val current = slice[sliceIndex]
        val encodedTrack = runCatching { json.encodeToString(Track.serializer(), current) }.getOrNull()
        val encodedQueue = runCatching { json.encodeToString(ListSerializer(Track.serializer()), slice) }.getOrNull()
        prefs.edit()
            .putLong(KEY_TRACK_ID, current.id)
            .putString(KEY_REMOTE_ID, current.remoteId)
            .putString(KEY_TITLE, current.title)
            .putString(KEY_ARTIST, current.artist)
            .putString(KEY_COVER, current.coverUrl)
            .putString(KEY_TRACK_JSON, encodedTrack)
            .putString(KEY_QUEUE_JSON, encodedQueue)
            .putInt(KEY_QUEUE_INDEX, sliceIndex)
            .putBoolean(KEY_PLAYING, isPlaying)
            .putLong(KEY_UPDATED, System.currentTimeMillis())
            .apply()
    }

    fun setPlaying(isPlaying: Boolean) {
        if (!prefs.contains(KEY_TITLE)) return
        prefs.edit().putBoolean(KEY_PLAYING, isPlaying).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val PREFS = "kwhale_player_widget"
        const val KEY_TRACK_ID = "track_id"
        const val KEY_REMOTE_ID = "remote_id"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_COVER = "cover_url"
        const val KEY_TRACK_JSON = "track_json"
        const val KEY_QUEUE_JSON = "queue_json"
        const val KEY_QUEUE_INDEX = "queue_index"
        const val KEY_PLAYING = "is_playing"
        const val KEY_UPDATED = "updated_at"
        const val MAX_SAVED_QUEUE = 100
    }
}
