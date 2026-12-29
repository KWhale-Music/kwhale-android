package org.dueattendant149.kwhale.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.dueattendant149.kwhale.network.ApiConfig
import org.dueattendant149.kwhale.network.ApiFactory
import org.dueattendant149.kwhale.network.model.ArtistRef
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

class LibraryRepositoryTest {

    private data class QueuedResponse(val code: Int, val body: String)

    private lateinit var server: ServerSocket
    private lateinit var serverThread: Thread
    private lateinit var baseUrl: String
    private lateinit var repoScope: CoroutineScope
    private val responses = ConcurrentLinkedQueue<QueuedResponse>()
    private val recordedPaths = mutableListOf<String>()
    private var fakeNowMs: Long = 1_000_000L

    private class InMemoryLibraryStore(initial: LibrarySnapshot? = null) : LibraryCacheStore {
        var snapshot: LibrarySnapshot? = initial
        override fun readSnapshot(): LibrarySnapshot? = snapshot
        override fun writeSnapshot(snapshot: LibrarySnapshot) {
            this.snapshot = snapshot
        }
    }

    @Before
    fun setUp() {
        responses.clear()
        recordedPaths.clear()
        server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        baseUrl = "http://127.0.0.1:${server.localPort}/v1"
        serverThread = thread(isDaemon = true, name = "test-http") {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                runCatching {
                    sock.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                        val requestLine = reader.readLine().orEmpty()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val path = requestLine.split(' ').getOrNull(1).orEmpty()
                        synchronized(recordedPaths) {
                            recordedPaths.add(path)
                        }
                        val next = responses.poll() ?: QueuedResponse(500, """{"detail":"empty queue"}""")
                        val bodyBytes = next.body.toByteArray(Charsets.UTF_8)
                        val headers = buildString {
                            append("HTTP/1.1 ").append(next.code).append(" OK\r\n")
                            append("Content-Type: application/json\r\n")
                            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        val out = s.getOutputStream()
                        out.write(headers.toByteArray(Charsets.US_ASCII))
                        out.write(bodyBytes)
                        out.flush()
                    }
                }
            }
        }
        repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        fakeNowMs = 1_000_000L
    }

    @After
    fun tearDown() {
        repoScope.cancel()
        runCatching { server.close() }
        runCatching { serverThread.join(1_000L) }
    }

    private fun enqueue(body: String, code: Int = 200) {
        responses.add(QueuedResponse(code, body))
    }

    private fun requestPaths(): List<String> = synchronized(recordedPaths) { recordedPaths.toList() }

    private fun apiTrack(id: String, liked: Boolean = true) = ApiTrack(
        id = id,
        title = "Song $id",
        artists = listOf(ArtistRef(id = "ar_$id", name = "Artist $id")),
        durationMs = 180_000L,
        isLiked = liked,
    )

    private fun trackJson(id: String) =
        """{"id":"$id","title":"Song $id","artists":[{"id":"ar_$id","name":"Artist $id"}],"durationMs":180000,"isLiked":true}"""

    private fun createRepo(
        store: InMemoryLibraryStore,
        cooldownMs: Long = LibraryRepository.DEFAULT_CHECK_COOLDOWN_MS,
    ): LibraryRepository {
        val api = ApiFactory.createInMemory(
            ApiConfig(
                baseUrl = baseUrl,
                clientVersion = "test",
                deviceId = "test",
            ),
        )
        return LibraryRepository(
            apiProvider = { api },
            store = store,
            scope = repoScope,
            nowMs = { fakeNowMs },
            checkCooldownMs = cooldownMs,
        )
    }

    @Test
    fun `tryIncrementalHeadMerge prepends new head tracks and detects deep reorders`() {
        val existing = (1..150).map { apiTrack(it.toString()) }
        val page1Added = (listOf("901", "902") + (1..98).map { it.toString() }).map { apiTrack(it) }

        val merged = tryIncrementalHeadMerge(
            existing = existing,
            existingServerTotal = 150,
            page1 = page1Added,
            newServerTotal = 152,
        )!!
        assertEquals(152, merged.size)
        assertEquals(listOf("901", "902", "1", "2"), merged.take(4).map { it.id })
        assertEquals(listOf("99", "100", "150"), listOf(merged[100].id, merged[101].id, merged.last().id))

        val page1Reordered = (listOf("140") + (1..99).map { it.toString() }).map { apiTrack(it) }
        val rejected = tryIncrementalHeadMerge(
            existing = existing,
            existingServerTotal = 150,
            page1 = page1Reordered,
            newServerTotal = 150,
        )
        assertNull(rejected)
    }

    @Test
    fun `unchanged revision after cooldown transfers 0 track pages even when dedup shrinks items below totalTracks`() = runBlocking {
        val cachedTracks = listOf("10", "11", "12", "13").map { apiTrack(it) }
        val store = InMemoryLibraryStore(
            LibrarySnapshot(
                tracks = cachedTracks,
                totalTracks = 5,
                syncedAtMs = fakeNowMs,
                revision = "rev_1",
                tracksRevision = "trk_1",
                collectionsRevision = "col_1",
                hasCompleteSync = true,
            ),
        )
        val repo = createRepo(store, cooldownMs = 5_000L)
        fakeNowMs += 20_000L

        enqueue(
            """{"revision":"rev_1","tracksRevision":"trk_1","collectionsRevision":"col_1","totalTracks":5,"playlistCount":0,"albumCount":0}""",
        )

        val res = repo.ensureSynced(force = false)
        assertTrue(res.isSuccess)
        assertEquals(listOf("/v1/library/revision"), requestPaths())
        assertEquals(cachedTracks.map { it.id }, repo.state.value.tracks.map { it.id })
        assertFalse(repo.state.value.isSyncing)
    }

    @Test
    fun `replacedTracks triggers callback on unchanged revisions without forcing pagination`() = runBlocking {
        val cachedTracks = listOf("10", "11").map { apiTrack(it) }
        val store = InMemoryLibraryStore(
            LibrarySnapshot(
                tracks = cachedTracks,
                totalTracks = 2,
                syncedAtMs = fakeNowMs,
                revision = "rev_1",
                tracksRevision = "trk_1",
                collectionsRevision = "col_1",
                hasCompleteSync = true,
            ),
        )
        val received = mutableListOf<org.dueattendant149.kwhale.network.model.ReplacedTrackEntry>()
        val api = ApiFactory.createInMemory(
            ApiConfig(baseUrl = baseUrl, clientVersion = "test", deviceId = "test"),
        )
        val repo = LibraryRepository(
            apiProvider = { api },
            store = store,
            scope = repoScope,
            nowMs = { fakeNowMs },
            checkCooldownMs = 5_000L,
            onTracksReplaced = { entries -> received.addAll(entries) },
        )
        fakeNowMs += 20_000L

        enqueue(
            """{"revision":"rev_1","tracksRevision":"trk_1","collectionsRevision":"col_1","totalTracks":2,"playlistCount":0,"albumCount":0,"replacedTracks":[{"trackId":"10","replacedAt":"2026-12-22T21:00:00Z"}]}""",
        )
        val res = repo.ensureSynced(force = false)
        assertTrue(res.isSuccess)
        assertEquals(listOf("/v1/library/revision"), requestPaths())
        assertEquals(1, received.size)
        assertEquals("10", received[0].trackId)
        assertEquals("2026-12-22T21:00:00Z", received[0].replacedAt)
    }

    @Test
    fun `collections-only diff skips track pagination completely`() = runBlocking {
        val cachedTracks = (1..120).map { apiTrack(it.toString()) }
        val store = InMemoryLibraryStore(
            LibrarySnapshot(
                tracks = cachedTracks,
                totalTracks = 120,
                syncedAtMs = fakeNowMs,
                revision = "rev_1",
                tracksRevision = "trk_same",
                collectionsRevision = "col_1",
                hasCompleteSync = true,
            ),
        )
        val repo = createRepo(store, cooldownMs = 5_000L)
        repo.markCollectionsStale()

        enqueue(
            """{"revision":"rev_2","tracksRevision":"trk_same","collectionsRevision":"col_2","totalTracks":120,"playlistCount":1,"albumCount":0}""",
        )
        enqueue(
            """{"items":[{"id":"pl_1","title":"New PL","trackCount":0,"visibility":"private","permissions":{"canEdit":true,"canDelete":true}}],"nextCursor":null,"total":1}""",
        )
        enqueue("""{"items":[],"nextCursor":null,"total":0}""")

        val res = repo.ensureSynced(force = false)
        assertTrue(res.isSuccess)
        assertEquals(
            listOf("/v1/library/revision", "/v1/library/playlists?limit=100", "/v1/library/albums?limit=100"),
            requestPaths(),
        )
        assertEquals(120, repo.state.value.tracks.size)
        assertEquals(listOf("pl_1"), repo.state.value.playlists.map { it.id })
    }

    @Test
    fun `head track addition merges via single page1 request without full pagination`() = runBlocking {
        val cachedTracks = (1..120).map { apiTrack(it.toString()) }
        val store = InMemoryLibraryStore(
            LibrarySnapshot(
                tracks = cachedTracks,
                totalTracks = 120,
                syncedAtMs = fakeNowMs,
                revision = "rev_1",
                tracksRevision = "trk_1",
                collectionsRevision = "col_1",
                hasCompleteSync = true,
            ),
        )
        val repo = createRepo(store, cooldownMs = 5_000L)
        fakeNowMs += 20_000L

        val page1Items = (listOf("999") + (1..99).map { it.toString() }).joinToString(",") { trackJson(it) }
        enqueue(
            """{"revision":"rev_2","tracksRevision":"trk_2","collectionsRevision":"col_1","totalTracks":121,"playlistCount":0,"albumCount":0}""",
        )
        enqueue(
            """{"items":[$page1Items],"nextCursor":"eyJvZmZzZXQiOjEwMH0=","total":121}""",
        )

        val res = repo.ensureSynced(force = false)
        assertTrue(res.isSuccess)
        assertEquals(
            listOf("/v1/library/revision", "/v1/library/tracks?limit=100&sort=default"),
            requestPaths(),
        )
        assertEquals(121, repo.state.value.tracks.size)
        assertEquals("999", repo.state.value.tracks.first().id)
        assertEquals("120", repo.state.value.tracks.last().id)
        assertEquals("trk_2", repo.state.value.tracksRevision)
    }

    @Test
    fun `falls back gracefully when older server returns 404 on revision`() = runBlocking {
        val cachedTracks = listOf("10", "11").map { apiTrack(it) }
        val store = InMemoryLibraryStore(
            LibrarySnapshot(
                tracks = cachedTracks,
                totalTracks = 2,
                syncedAtMs = fakeNowMs,
                hasCompleteSync = true,
            ),
        )
        val repo = createRepo(store, cooldownMs = 5_000L)
        fakeNowMs += 20_000L

        enqueue("""{"detail":"Not Found"}""", code = 404)
        enqueue("""{"items":[],"nextCursor":null,"total":0}""")
        enqueue("""{"items":[],"nextCursor":null,"total":0}""")
        enqueue(
            """{"items":[${trackJson("10")},${trackJson("11")}],"nextCursor":null,"total":2}""",
        )

        val res = repo.ensureSynced(force = false)
        assertTrue(res.isSuccess)
        assertEquals(4, requestPaths().size)
        assertEquals(listOf("10", "11"), repo.state.value.tracks.map { it.id })
    }

    @Test
    fun `tryIncrementalHeadMerge rejects zero-delta tail reversal`() {
        val existing = (1..150).map { apiTrack(it.toString()) }
        val sameHeadPage1 = (1..100).map { apiTrack(it.toString()) }
        val rejected = tryIncrementalHeadMerge(
            existing = existing,
            existingServerTotal = 150,
            page1 = sameHeadPage1,
            newServerTotal = 150,
        )
        assertNull(rejected)
    }

    @Test
    fun `local mutation during sync prevents commitSnapshot from overwriting newer state`() = runBlocking {
        val cachedTracks = listOf("10", "11").map { apiTrack(it) }
        val store = InMemoryLibraryStore(
            LibrarySnapshot(
                tracks = cachedTracks,
                totalTracks = 2,
                syncedAtMs = fakeNowMs,
                revision = "rev_1",
                tracksRevision = "trk_1",
                collectionsRevision = "col_1",
                hasCompleteSync = true,
            ),
        )
        val api = ApiFactory.createInMemory(
            ApiConfig(baseUrl = baseUrl, clientVersion = "test", deviceId = "test"),
        )
        lateinit var repo: LibraryRepository
        repo = LibraryRepository(
            apiProvider = { api },
            store = store,
            scope = repoScope,
            nowMs = { fakeNowMs },
            checkCooldownMs = 5_000L,
            onTracksReplaced = {
                // Simulate a local like happening mid-sync before commitSnapshot runs.
                repo.onTrackLiked(apiTrack("999", liked = true), "999", liked = true)
            },
        )
        fakeNowMs += 20_000L

        enqueue(
            """{"revision":"rev_2","tracksRevision":"trk_2","collectionsRevision":"col_1","totalTracks":2,"playlistCount":0,"albumCount":0,"replacedTracks":[{"trackId":"10","replacedAt":"2026-12-22T21:00:00Z"}]}""",
        )
        enqueue("""{"items":[${trackJson("10")},${trackJson("11")}],"nextCursor":null,"total":2}""")

        val res = repo.ensureSynced(force = false)
        assertTrue(res.isSuccess)
        assertTrue(repo.state.value.tracks.any { it.id == "999" })
        assertTrue(repo.state.value.tracksStale)
        assertEquals(0L, repo.state.value.lastCheckedAtMs)
    }

    @Test
    fun `preloadFromDisk reloads when scopeKeyProvider changes`() = runBlocking {
        var activeScope = "u1"
        val snapshots = mutableMapOf<String, LibrarySnapshot>(
            "u1" to LibrarySnapshot(tracks = listOf(apiTrack("1")), totalTracks = 1, hasCompleteSync = true),
            "u2" to LibrarySnapshot(tracks = listOf(apiTrack("2")), totalTracks = 1, hasCompleteSync = true),
        )
        val store = object : LibraryCacheStore {
            override fun readSnapshot(): LibrarySnapshot? = snapshots[activeScope]
            override fun writeSnapshot(snapshot: LibrarySnapshot) {
                snapshots[activeScope] = snapshot
            }
        }
        val api = ApiFactory.createInMemory(
            ApiConfig(baseUrl = baseUrl, clientVersion = "test", deviceId = "test"),
        )
        val repo = LibraryRepository(
            apiProvider = { api },
            store = store,
            scope = repoScope,
            scopeKeyProvider = { activeScope },
        )
        repo.preloadFromDisk()
        assertEquals(listOf("1"), repo.state.value.tracks.map { it.id })

        activeScope = "u2"
        repo.preloadFromDisk()
        assertEquals(listOf("2"), repo.state.value.tracks.map { it.id })
    }

    @Test
    fun `onTrackLiked merges via single page1 request without full pagination`() = runBlocking {
        val cachedTracks = (1..120).map { apiTrack(it.toString()) }
        val store = InMemoryLibraryStore(
            LibrarySnapshot(
                tracks = cachedTracks,
                totalTracks = 120,
                syncedAtMs = fakeNowMs,
                revision = "rev_1",
                tracksRevision = "trk_1",
                collectionsRevision = "col_1",
                hasCompleteSync = true,
            ),
        )
        val repo = createRepo(store, cooldownMs = 60_000L)
        repo.preloadFromDisk()
        repo.onTrackLiked(apiTrack("999", liked = true), "999", liked = true)

        val page1Items = (listOf("999") + (1..99).map { it.toString() }).joinToString(",") { trackJson(it) }
        enqueue(
            """{"revision":"rev_2","tracksRevision":"trk_2","collectionsRevision":"col_1","totalTracks":121,"playlistCount":0,"albumCount":0}""",
        )
        enqueue(
            """{"items":[$page1Items],"nextCursor":"eyJvZmZzZXQiOjEwMH0=","total":121}""",
        )

        val res = repo.ensureSynced(force = false)
        assertTrue(res.isSuccess)
        assertEquals(
            listOf("/v1/library/revision", "/v1/library/tracks?limit=100&sort=default"),
            requestPaths(),
        )
        assertEquals(121, repo.state.value.tracks.size)
        assertEquals(121, repo.state.value.serverTotalTracks)
        assertTrue(repo.state.value.pendingAddedTrackIds.isEmpty())
    }
}
