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

    // ── LLM (OpenAI-compatible) for AI prompt-mixes ─────────────────────
    var llmApiKey: String
        get() = prefs.getString("llm_api_key", "").orEmpty()
        set(value) { prefs.edit().putString("llm_api_key", value.trim()).apply() }

    var llmEndpoint: String
        get() = prefs.getString("llm_endpoint", "").orEmpty()
        set(value) { prefs.edit().putString("llm_endpoint", value.trim().trimEnd('/')).apply() }

    var llmModel: String
        get() = prefs.getString("llm_model", "").orEmpty()
        set(value) { prefs.edit().putString("llm_model", value.trim()).apply() }

    // ── Playback queue prefetch (5 tracks ahead) ────────────────────────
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
        fun normalizeBaseUrl(raw: String): String =
            org.dueattendant149.kwhale.network.ServerUrl.normalize(raw, BuildConfig.API_BASE_URL)
                ?: BuildConfig.API_BASE_URL
    }
}
