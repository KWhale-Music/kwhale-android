package org.dueattendant149.kwhale.widget

import android.content.Context
import kotlinx.serialization.json.Json
import org.dueattendant149.kwhale.model.Track

/**
 * Persistent last-track record used only by PlaybackService to restore playback when
 * the service restarts with an empty ExoPlayer queue (widget Play press / resume).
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
        const val KEY_PLAYING = "is_playing"
        const val KEY_UPDATED = "updated_at"
    }
}
