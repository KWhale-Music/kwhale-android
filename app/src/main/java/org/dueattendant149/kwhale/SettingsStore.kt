package org.dueattendant149.kwhale

import android.content.Context
import org.dueattendant149.kwhale.design.ThemeMode
import org.dueattendant149.kwhale.player.RepeatMode

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("kwhale_settings", Context.MODE_PRIVATE)

    var apiBaseUrl: String
        get() = normalizeBaseUrl(prefs.getString("api_base_url", BuildConfig.API_BASE_URL) ?: BuildConfig.API_BASE_URL)
        set(value) {
            prefs.edit().putString("api_base_url", normalizeBaseUrl(value)).apply()
        }

    var loggedIn: Boolean
        get() = prefs.getBoolean("logged_in", false)
        set(value) { prefs.edit().putBoolean("logged_in", value).apply() }

    /** Non-secret cached user ID for instant cache scoping without main-thread Keystore IPC. */
    var lastUserId: String?
        get() = prefs.getString("last_user_id", null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().apply {
                if (value.isNullOrBlank()) remove("last_user_id") else putString("last_user_id", value)
            }.apply()
        }

    var themeMode: ThemeMode
        get() {
            val raw = prefs.getString("theme_mode", ThemeMode.DARK.name).orEmpty()
            return if (raw == "MONET") ThemeMode.SYSTEM
            else runCatching { ThemeMode.valueOf(raw) }.getOrDefault(ThemeMode.DARK)
        }
        set(value) { prefs.edit().putString("theme_mode", value.name).apply() }

    var accentId: Int
        get() = prefs.getInt("accent_id", 2)
        set(value) { prefs.edit().putInt("accent_id", value).apply() }

    var monet: Boolean
        get() = prefs.getBoolean(
            "monet",
            prefs.getString("theme_mode", "") == "MONET",
        )
        set(value) { prefs.edit().putBoolean("monet", value).apply() }

    var onboardingDone: Boolean
        get() = prefs.getBoolean("onboarding_done", false)
        set(value) { prefs.edit().putBoolean("onboarding_done", value).apply() }

    // ── Audio quality & smart cache ─────────────────────────────────────
    var streamQuality: String
        get() = prefs.getString("stream_quality", "AUTO")?.uppercase()
            ?.takeIf { it in STREAM_QUALITIES } ?: "AUTO"
        set(value) { prefs.edit().putString("stream_quality", value.uppercase()).apply() }

    var downloadQuality: String
        get() = prefs.getString("download_quality", "HIGH")?.uppercase()
            ?.takeIf { it in DOWNLOAD_QUALITIES } ?: "HIGH"
        set(value) { prefs.edit().putString("download_quality", value.uppercase()).apply() }

    var cacheLimitMb: Int
        get() = prefs.getInt("cache_limit_mb", 1024)
            .takeIf { it in CACHE_LIMIT_OPTIONS_MB } ?: 1024
        set(value) { prefs.edit().putInt("cache_limit_mb", value).apply() }

    var smartShuffleLevel: Int
        get() {
            if (prefs.contains("smart_shuffle_level")) {
                return prefs.getInt("smart_shuffle_level", 10).coerceIn(0, 10)
            }
            return if (prefs.getBoolean("smart_shuffle_enabled", true)) 10 else 0
        }
        set(value) {
            val clamped = value.coerceIn(0, 10)
            prefs.edit()
                .putInt("smart_shuffle_level", clamped)
                .putBoolean("smart_shuffle_enabled", clamped > 0)
                .apply()
        }

    var smartShuffleEnabled: Boolean
        get() = smartShuffleLevel > 0
        set(value) {
            smartShuffleLevel = if (value) {
                smartShuffleLevel.takeIf { it > 0 } ?: 10
            } else {
                0
            }
        }

    // ── Playback queue prefetch (Spotify-style 10-15s head) ─────────────
    var prefetchEnabled: Boolean
        get() = prefs.getBoolean("prefetch_enabled", true)
        set(value) { prefs.edit().putBoolean("prefetch_enabled", value).apply() }

    // ── Persisted playback modes ─────────────────────────────────────────
    var shuffleEnabled: Boolean
        get() = prefs.getBoolean("shuffle_enabled", false)
        set(value) { prefs.edit().putBoolean("shuffle_enabled", value).apply() }

    var repeatMode: RepeatMode
        get() {
            val raw = prefs.getString("repeat_mode", RepeatMode.OFF.name).orEmpty()
            return runCatching { RepeatMode.valueOf(raw) }.getOrDefault(RepeatMode.OFF)
        }
        set(value) { prefs.edit().putString("repeat_mode", value.name).apply() }

    // ── Playback & UX preferences ───────────────────────────────────────
    var persistShuffleRepeat: Boolean
        get() = prefs.getBoolean("persist_shuffle_repeat", true)
        set(value) { prefs.edit().putBoolean("persist_shuffle_repeat", value).apply() }

    var preserveUpNextOnQueueReplace: Boolean
        get() = prefs.getBoolean("preserve_up_next_on_queue_replace", false)
        set(value) { prefs.edit().putBoolean("preserve_up_next_on_queue_replace", value).apply() }

    var previousRestartsTrack: Boolean
        get() = prefs.getBoolean("previous_restarts_track", true)
        set(value) { prefs.edit().putBoolean("previous_restarts_track", value).apply() }

    var artworkSwipeEnabled: Boolean
        get() = prefs.getBoolean("artwork_swipe_enabled", true)
        set(value) { prefs.edit().putBoolean("artwork_swipe_enabled", value).apply() }

    var skipOnDislike: Boolean
        get() = prefs.getBoolean("skip_on_dislike", true)
        set(value) { prefs.edit().putBoolean("skip_on_dislike", value).apply() }

    var autoOpenPlayerOnPlay: Boolean
        get() = prefs.getBoolean("auto_open_player_on_play", false)
        set(value) { prefs.edit().putBoolean("auto_open_player_on_play", value).apply() }

    // ── Offline downloads ────────────────────────────────────────────────
    var autoDownloadLikes: Boolean
        get() = prefs.getBoolean("auto_download_likes", false)
        set(value) { prefs.edit().putBoolean("auto_download_likes", value).apply() }

    var downloadWifiOnly: Boolean
        get() = prefs.getBoolean("download_wifi_only", false)
        set(value) { prefs.edit().putBoolean("download_wifi_only", value).apply() }

    companion object {
        val STREAM_QUALITIES = setOf("AUTO", "ORIGINAL", "HIGH", "NORMAL", "LOW")
        val DOWNLOAD_QUALITIES = setOf("HIGH", "NORMAL", "LOW", "ORIGINAL")
        val CACHE_LIMIT_OPTIONS_MB = setOf(512, 1024, 2048, 4096, 8192, 0)

        fun normalizeBaseUrl(raw: String): String =
            org.dueattendant149.kwhale.network.ServerUrl.normalize(raw, BuildConfig.API_BASE_URL)
                ?: BuildConfig.API_BASE_URL
    }
}
