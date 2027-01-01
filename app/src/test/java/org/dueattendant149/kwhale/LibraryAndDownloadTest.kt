package org.dueattendant149.kwhale

import kotlinx.serialization.builtins.serializer
import org.dueattendant149.kwhale.data.ContentCache
import org.dueattendant149.kwhale.data.filterAndSortLibraryTracks
import org.dueattendant149.kwhale.data.validateUploadSize
import org.dueattendant149.kwhale.download.DownloadQueueStatus
import org.dueattendant149.kwhale.download.DownloadQueueStore
import org.dueattendant149.kwhale.download.computeOverallProgressPercent
import org.dueattendant149.kwhale.download.normalizeServerOrigin
import org.dueattendant149.kwhale.player.PlaybackCache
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

    @Test
    fun `DownloadQueueStore deferred load never loses items on early read or enqueue`() {
        val dir = createTempDirectory("kwhale-dlq-defer").toFile()
        try {
            val file = File(dir, "queue.json")
            val seed = DownloadQueueStore(file)
            seed.enqueueBatch(listOf(uiTrack("existing_1"), uiTrack("existing_2")))
            seed.markDownloading("existing_1")

            // Race 1: worker reads & recovers before hydrateAsync runs.
            val workerView = DownloadQueueStore(file, deferLoad = true)
            workerView.recoverInterrupted()
            assertEquals(DownloadQueueStatus.QUEUED, workerView.nextPending()?.status)
            assertEquals("existing_1", workerView.nextPending()?.remoteId)
            assertEquals(2, workerView.pendingCount())

            // Race 2: enqueueBatch runs before hydrateAsync completes.
            val enqueueView = DownloadQueueStore(file, deferLoad = true)
            assertEquals(1, enqueueView.enqueueBatch(listOf(uiTrack("new_3"))))
            val reloaded = DownloadQueueStore(file)
            assertEquals(
                setOf("existing_1", "existing_2", "new_3"),
                reloaded.all().map { it.remoteId }.toSet(),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `DownloadQueueStore and PlaybackCache isolate origins and migrate legacy entries`() {
        assertEquals("https://music.example.com", normalizeServerOrigin("HTTPS://MUSIC.EXAMPLE.COM:443/v1"))
        assertEquals("http://127.0.0.1:8080", normalizeServerOrigin("http://127.0.0.1:8080/v1"))
        assertEquals("http://example.org", normalizeServerOrigin("http://example.org:80/api"))

        val keyA = PlaybackCache.cacheKey("12", "high", "https://a.example.com/v1")
        val keyB = PlaybackCache.cacheKey("12", "high", "https://b.example.com/v1")
        assertTrue(keyA != keyB)
        assertTrue(PlaybackCache.matchesTrackKey(keyA, "12", "https___a_example_com"))
        assertFalse(PlaybackCache.matchesTrackKey(keyA, "12", "https___b_example_com"))
        assertFalse(PlaybackCache.matchesTrackKey(keyA, "1", "https___a_example_com"))

        val dir = createTempDirectory("kwhale-dlq-origin").toFile()
        try {
            val file = File(dir, "queue.json")
            val legacy = DownloadQueueStore(file)
            legacy.enqueueBatch(listOf(uiTrack("123")))

            // First bind migrates legacy null-origin entry to Server A without deleting it.
            val scoped = DownloadQueueStore(file, deferLoad = true, initialOrigin = "https://a.example.com/v1")
            assertEquals(1, scoped.pendingCount())
            assertEquals("https://a.example.com", scoped.find("123")?.serverOrigin)

            // Switching to Server B hides Server A's item and allows enqueueing Server B's track 123 independently.
            scoped.setActiveOrigin("https://b.example.com/v1")
            assertEquals(0, scoped.pendingCount())
            assertEquals(1, scoped.enqueueBatch(listOf(uiTrack("123"))))
            assertEquals("https://b.example.com", scoped.find("123")?.serverOrigin)

            // Switching back to Server A still preserves Server A's entry.
            scoped.setActiveOrigin("https://a.example.com/v1")
            assertEquals(1, scoped.pendingCount())
            assertEquals("https://a.example.com", scoped.find("123")?.serverOrigin)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `DownloadQueueStore pins quality and backs up corrupt queue file`() {
        val dir = createTempDirectory("kwhale-dlq-quality").toFile()
        try {
            val file = File(dir, "queue.json")
            val store = DownloadQueueStore(file)
            assertEquals(1, store.enqueueBatch(listOf(uiTrack("q1")), quality = "original"))
            val reloaded = DownloadQueueStore(file)
            assertEquals("original", reloaded.find("q1")?.quality)

            val corruptFile = File(dir, "corrupt.json")
            corruptFile.writeText("{not valid json")
            val recovered = DownloadQueueStore(corruptFile)
            assertTrue(recovered.all().isEmpty())
            assertTrue(recovered.storageError.value != null)
            val backups = dir.listFiles()?.filter { it.name.startsWith("corrupt.json.corrupt.") }.orEmpty()
            assertEquals(1, backups.size)
            assertEquals("{not valid json", backups.first().readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `ContentCache stale async write cannot resurrect invalidated or cleared key`() = kotlinx.coroutines.test.runTest {
        val dir = createTempDirectory("kwhale-cache-race").toFile()
        try {
            val dispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
            val cache = ContentCache(dir, writeDispatcher = dispatcher)
            cache.userScope = "u1"
            cache.write("item", String.serializer(), "old-value")
            cache.invalidate("item")
            testScheduler.advanceUntilIdle()
            assertNull(cache.read("item", String.serializer()))
            assertFalse(File(dir, "u1__item.json").exists())

            cache.write("item", String.serializer(), "before-clear")
            cache.clearAll()
            testScheduler.advanceUntilIdle()
            assertNull(cache.read("item", String.serializer()))
            assertFalse(File(dir, "u1__item.json").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `DownloadQueueStore clearAll invokes onCancelAll and recoverInterrupted resets downloading`() {
        val dir = createTempDirectory("kwhale-dlq-cancel").toFile()
        try {
            val file = File(dir, "queue.json")
            val store = DownloadQueueStore(file)
            store.enqueueBatch(listOf(uiTrack("a"), uiTrack("b")))
            store.markDownloading("a")

            // Simulate process restart recovery.
            val restarted = DownloadQueueStore(file)
            restarted.recoverInterrupted()
            assertEquals(DownloadQueueStatus.QUEUED, restarted.find("a")?.status)
            assertEquals(DownloadQueueStatus.QUEUED, restarted.find("b")?.status)

            var cancelAllFired = false
            restarted.onCancelAll = { cancelAllFired = true }
            restarted.clearAll()
            assertTrue(cancelAllFired)
            assertEquals(0, restarted.pendingCount())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `computeOverallProgressPercent scales batch progress across total items`() {
        assertEquals(0, computeOverallProgressPercent(0, 0, 0))
        assertEquals(0, computeOverallProgressPercent(0, 0, 4))
        assertEquals(12, computeOverallProgressPercent(0, 50, 4))
        assertEquals(25, computeOverallProgressPercent(1, 0, 4))
        assertEquals(62, computeOverallProgressPercent(2, 50, 4))
        assertEquals(100, computeOverallProgressPercent(4, 100, 4))
        assertEquals(100, computeOverallProgressPercent(5, 150, 4))
    }
}
