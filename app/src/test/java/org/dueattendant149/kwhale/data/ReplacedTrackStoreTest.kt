package org.dueattendant149.kwhale.data

import android.content.SharedPreferences
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.dueattendant149.kwhale.network.model.LibraryRevision
import org.dueattendant149.kwhale.network.model.ReplacedTrackEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplacedTrackStoreTest {

    private class InMemoryPrefs : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            (data[key] as? String) ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? MutableSet<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val updates = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { updates[key ?: ""] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) =
                apply { updates[key ?: ""] = values?.toMutableSet() }

            override fun putInt(key: String?, value: Int) = apply { updates[key ?: ""] = value }
            override fun putLong(key: String?, value: Long) = apply { updates[key ?: ""] = value }
            override fun putFloat(key: String?, value: Float) = apply { updates[key ?: ""] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { updates[key ?: ""] = value }
            override fun remove(key: String?) = apply { updates[key ?: ""] = REMOVED }
            override fun clear() = apply { clearAll = true }

            override fun commit(): Boolean {
                applyChanges()
                return true
            }

            override fun apply() {
                applyChanges()
            }

            private fun applyChanges() {
                if (clearAll) data.clear()
                for ((k, v) in updates) {
                    if (v === REMOVED) data.remove(k) else data[k] = v
                }
            }
        }

        private object REMOVED
    }

    @Test
    fun `extractStreamTrackId parses stream URIs only`() {
        assertEquals("5942", ReplacedTrackStore.extractStreamTrackId("https://music.example.org/v1/tracks/5942/stream"))
        assertEquals("5942", ReplacedTrackStore.extractStreamTrackId("https://music.example.org/v1/tracks/5942/stream/high?token=abc"))
        assertEquals("abc_1", ReplacedTrackStore.extractStreamTrackId("/v1/tracks/abc_1/stream/low"))
        assertNull(ReplacedTrackStore.extractStreamTrackId("https://music.example.org/v1/tracks/5942/download"))
        assertNull(ReplacedTrackStore.extractStreamTrackId(null))
    }

    @Test
    fun `LibraryRevision deserializes with and without replacedTracks`() {
        val json = Json { ignoreUnknownKeys = true }
        val legacy = json.decodeFromString(
            LibraryRevision.serializer(),
            """{"revision":"r","tracksRevision":"t","collectionsRevision":"c","totalTracks":10,"playlistCount":1,"albumCount":2}""",
        )
        assertTrue(legacy.replacedTracks.isEmpty())

        val withRepl = json.decodeFromString(
            LibraryRevision.serializer(),
            """{"revision":"r","tracksRevision":"t","collectionsRevision":"c","replacedTracks":[{"trackId":"5942","replacedAt":"2026-12-22T21:00:00Z"}]}""",
        )
        assertEquals(1, withRepl.replacedTracks.size)
        assertEquals("5942", withRepl.replacedTracks[0].trackId)
        assertEquals("2026-12-22T21:00:00Z", withRepl.replacedTracks[0].replacedAt)
    }

    @Test
    fun `watermark bypass TTL and pendingLocal lifecycle work together`() = runBlocking {
        val prefs = InMemoryPrefs()
        val store = ReplacedTrackStore(prefs)
        val t0 = ReplacedTrackStore.parseIsoEpochMs("2026-12-22T21:00:00Z")!!
        val entries = listOf(
            ReplacedTrackEntry("5942", "2026-12-22T21:00:00Z"),
            ReplacedTrackEntry("174", "2026-12-22T21:05:00Z"),
        )

        val unseen = store.filterUnseen(entries)
        assertEquals(2, unseen.size)

        val nowMs = t0 + 60_000L
        store.prepareReplacements(unseen, nowMs = nowMs, offlineRemoteIds = setOf("5942"))
        // Watermark NOT advanced before markHandled -> crash-safe retry sees them again
        assertEquals(2, store.filterUnseen(entries).size)
        assertTrue(store.isLocalRefreshPending("5942", nowMs))
        assertFalse(store.isLocalRefreshPending("174", nowMs))

        store.markHandled(unseen)
        assertTrue(store.filterUnseen(entries).isEmpty())
        assertTrue(store.lastHandledReplaceAtMs() >= ReplacedTrackStore.parseIsoEpochMs("2026-12-22T21:05:00Z")!!)

        // Out-of-order older batch never moves watermark backwards
        store.markHandled(listOf(ReplacedTrackEntry("999", "2026-12-22T20:00:00Z")))
        assertEquals(ReplacedTrackStore.parseIsoEpochMs("2026-12-22T21:05:00Z"), store.lastHandledReplaceAtMs())

        // X-Bypass-Edge active for replaced tracks for 14 days, not for other tracks
        assertTrue(store.shouldBypassStreamUri("https://music.example.org/v1/tracks/5942/stream/high", nowMs + 1000L))
        assertFalse(store.shouldBypassStreamUri("https://music.example.org/v1/tracks/999/stream", nowMs + 1000L))
        val fourteenDays = ReplacedTrackStore.BYPASS_TTL_MS
        assertTrue(store.shouldBypassEdge("5942", t0 + fourteenDays - 1L))
        assertFalse(store.shouldBypassEdge("5942", t0 + fourteenDays + 1L))

        // markLocalRefreshed clears pending marker immediately; TTL also expires after 2h
        store.markLocalRefreshed("5942")
        assertFalse(store.isLocalRefreshPending("5942", nowMs + 1000L))
        store.prepareReplacements(listOf(ReplacedTrackEntry("174", "2026-12-22T22:00:00Z")), nowMs = nowMs, offlineRemoteIds = setOf("174"))
        assertFalse(store.isLocalRefreshPending("174", nowMs + ReplacedTrackStore.PENDING_LOCAL_TTL_MS + 1L))
    }
}
