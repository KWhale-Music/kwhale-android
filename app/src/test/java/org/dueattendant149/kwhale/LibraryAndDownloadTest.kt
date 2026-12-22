package org.dueattendant149.kwhale

import kotlinx.serialization.builtins.serializer
import org.dueattendant149.kwhale.data.ContentCache
import org.dueattendant149.kwhale.data.filterAndSortLibraryTracks
import org.dueattendant149.kwhale.data.validateUploadSize
import org.dueattendant149.kwhale.download.DownloadQueueStatus
import org.dueattendant149.kwhale.download.DownloadQueueStore
import org.dueattendant149.kwhale.model.Track as UiTrack
import org.dueattendant149.kwhale.network.model.AlbumRef
import org.dueattendant149.kwhale.network.model.ArtistRef
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class LibraryAndDownloadTest {

    private fun apiTrack(id: String, title: String, artist: String, album: String? = null) = ApiTrack(
        id = id,
        title = title,
        artists = listOf(ArtistRef(id = "art-$artist", name = artist)),
        album = album?.let { AlbumRef(id = "alb-$id", title = it) },
        durationMs = 200_000L,
        isLiked = true,
    )

    private fun uiTrack(rid: String, title: String = "Track $rid") = UiTrack(
        id = rid.hashCode().toLong(),
        title = title,
        artist = "Artist",
        durationSec = 200,
        streamUrl = "https://music.example.com/v1/tracks/$rid/stream",
        remoteId = rid,
    )

    @Test
    fun `filterAndSortLibraryTracks filters by title artist and album locally`() {
        val tracks = listOf(
            apiTrack("1", "Zebra Song", "Beta Band", "Night Album"),
            apiTrack("2", "Alpha Song", "Gamma Band", "Daylight"),
            apiTrack("3", "Jazz Waltz", "Miles Quartet", "Blue Mood"),
        )

        assertEquals(
            listOf("3"),
            filterAndSortLibraryTracks(tracks, query = "miles").map { it.id },
        )
        assertEquals(
            listOf("1"),
            filterAndSortLibraryTracks(tracks, query = "night").map { it.id },
        )
        assertEquals(
            listOf("2", "3", "1"),
            filterAndSortLibraryTracks(tracks, sort = "title").map { it.id },
        )
        assertEquals(
            listOf("1", "2", "3"),
            filterAndSortLibraryTracks(tracks, sort = "artist").map { it.id },
        )
        assertEquals(
            listOf("1", "2", "3"),
            filterAndSortLibraryTracks(tracks, sort = "default").map { it.id },
        )
    }

    @Test
    fun `DownloadQueueStore batch enqueues thousands without duplicates and persists across reload`() {
        val dir = createTempDirectory("kwhale-dlq-test").toFile()
        try {
            val file = File(dir, "queue.json")
            val store = DownloadQueueStore(file)
            val batch = (1..350).map { uiTrack("trk_$it") }

            val added = store.enqueueBatch(batch, alreadyDownloadedIds = setOf("trk_1", "trk_2"))
            assertEquals(348, added)
            assertEquals(348, store.pendingCount())

            // Re-enqueueing same tracks is a no-op
            assertEquals(0, store.enqueueBatch(batch, alreadyDownloadedIds = setOf("trk_1", "trk_2")))

            // Simulate crash mid-download on trk_3 and reload from disk
            store.markDownloading("trk_3")
            val reloaded = DownloadQueueStore(file)
            assertEquals(DownloadQueueStatus.DOWNLOADING, reloaded.find("trk_3")?.status)
            reloaded.recoverInterrupted()
            assertEquals(DownloadQueueStatus.QUEUED, reloaded.find("trk_3")?.status)

            // Retry & failure transitions
            assertTrue(reloaded.requeueAfterError("trk_3", "timeout", maxAttempts = 2))
            assertEquals(DownloadQueueStatus.QUEUED, reloaded.find("trk_3")?.status)
            assertFalse(reloaded.requeueAfterError("trk_3", "timeout", maxAttempts = 2))
            assertEquals(DownloadQueueStatus.FAILED, reloaded.find("trk_3")?.status)

            // Completing removes entry cleanly
            reloaded.markCompleted("trk_4")
            assertNull(reloaded.find("trk_4"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `DownloadQueueStore replaceExisting re-enqueues downloaded tracks and persists flag`() {
        val dir = createTempDirectory("kwhale-dlq-replace").toFile()
        try {
            val file = File(dir, "queue.json")
            val store = DownloadQueueStore(file)
            val batch = listOf(uiTrack("111"), uiTrack("222"))

            // Without replaceExisting already-downloaded tracks are skipped
            assertEquals(0, store.enqueueBatch(batch, alreadyDownloadedIds = setOf("111", "222")))

            // With replaceExisting=true they are queued with replaceExisting flag set
            val added = store.enqueueBatch(batch, alreadyDownloadedIds = setOf("111", "222"), replaceExisting = true)
            assertEquals(2, added)
            assertEquals(true, store.find("111")?.replaceExisting)
            assertEquals(true, store.find("222")?.replaceExisting)

            // Survives JSON reload
            val reloaded = DownloadQueueStore(file)
            assertEquals(true, reloaded.find("111")?.replaceExisting)

            // Re-enqueueing without replaceExisting while queued must NOT clear an existing replace request
            store.enqueueBatch(listOf(uiTrack("111")), alreadyDownloadedIds = emptySet(), replaceExisting = false)
            assertEquals(true, store.find("111")?.replaceExisting)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `validateUploadSize enforces limit cleanly`() {
        validateUploadSize(1024L * 1024L, 100L * 1024L * 1024L)
        val tooBig = runCatching { validateUploadSize(120L * 1024L * 1024L, 100L * 1024L * 1024L) }.exceptionOrNull()
        assertTrue(tooBig is IllegalStateException)
        assertTrue(tooBig?.message?.contains("100") == true)
        assertTrue(runCatching { validateUploadSize(0L, 100L) }.isFailure)
    }

    @Test
    fun `ContentCache isolates entries across user scopes`() {
        val dir = createTempDirectory("kwhale-cache-test").toFile()
        try {
            val cache = ContentCache(dir)
            cache.userScope = "u1"
            cache.write("sample", String.serializer(), "user-one-payload")
            assertEquals("user-one-payload", cache.read("sample", String.serializer()))

            cache.userScope = "u2"
            assertNull(cache.read("sample", String.serializer()))
            cache.write("sample", String.serializer(), "user-two-payload")
            assertEquals("user-two-payload", cache.read("sample", String.serializer()))

            cache.userScope = "u1"
            assertEquals("user-one-payload", cache.read("sample", String.serializer()))
        } finally {
            dir.deleteRecursively()
        }
    }
}
