package org.dueattendant149.kwhale.network

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.dueattendant149.kwhale.network.model.Config
import org.dueattendant149.kwhale.network.model.EnrichmentListPage
import org.dueattendant149.kwhale.network.model.LibraryRevision
import org.dueattendant149.kwhale.network.model.Session
import org.dueattendant149.kwhale.network.model.Track
import org.dueattendant149.kwhale.network.model.TrackStreamLink
import org.dueattendant149.kwhale.network.model.TracksPage
import org.dueattendant149.kwhale.network.model.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class RustContractTest {

    private val json: Json = ApiFactory.defaultJson

    @Test
    fun deserializesExplicitNullCursorAndTotalFromRustServer() {
        val raw = """{"items":[],"nextCursor":null,"total":null}"""
        val page = json.decodeFromString(TracksPage.serializer(), raw)
        assertTrue(page.items.isEmpty())
        assertNull(page.nextCursor)
        assertNull(page.total)
    }

    @Test
    fun deserializesMultiArtistTrackAndStreamLinkAndEnrichmentsAndConfig() {
        val trackRaw = """
            {
              "id": "101",
              "title": "Collab",
              "artists": [{"id": "1", "name": "Artist A"}, {"id": "2", "name": "Artist B"}],
              "durationMs": 180000,
              "explicit": true,
              "isLiked": true,
              "hasLyrics": false
            }
        """.trimIndent()
        val track = json.decodeFromString(Track.serializer(), trackRaw)
        assertEquals(2, track.artists.size)
        assertEquals("2", track.artists[1].id)
        assertEquals("Artist B", track.artists[1].name)

        val linkRaw = """{"url":"https://music.example/v1/tracks/101/stream?exp=1900000000&sig=abc","path":"/v1/tracks/101/stream","exp":1900000000,"sig":"abc"}"""
        val link = json.decodeFromString(TrackStreamLink.serializer(), linkRaw)
        assertEquals("/v1/tracks/101/stream", link.path)
        assertEquals("abc", link.sig)

        val revRaw = """{"revision":"r2","tracksRevision":"t2","collectionsRevision":"c1","totalTracks":50,"playlistCount":3,"albumCount":7,"replacedTracks":[{"trackId":"101","replacedAt":"2026-12-25T10:00:00Z"}]}"""
        val rev = json.decodeFromString(LibraryRevision.serializer(), revRaw)
        assertEquals(1, rev.replacedTracks.size)
        assertEquals("101", rev.replacedTracks.first().trackId)

        val enrichRaw = """{"items":[{"id":7,"trackId":101,"title":"Demo","artists":["Artist A"],"proposed":{"isrc":"RU001","album":"LP","year":2026,"genre":"Rock"},"source":"musicbrainz","createdAt":"2026-12-25T10:00:00Z"}]}"""
        val enrich = json.decodeFromString(EnrichmentListPage.serializer(), enrichRaw)
        assertEquals(1, enrich.items.size)
        assertEquals("RU001", enrich.items.first().proposed.isrc)

        val cfgRaw = """{"apiVersion":"1.0","minClientVersion":"0.1.30","features":{"recommendations":true,"aiMix":true,"aiMixLlm":false,"lyrics":true,"downloads":true,"playlists":true,"offline":true},"limits":{"maxPlaylistTracks":5000,"maxUploadBytes":104857600,"eventBatchSize":100},"media":{"supportedFormats":["opus","mp3"]}}"""
        val cfg = json.decodeFromString(Config.serializer(), cfgRaw)
        assertEquals("0.1.30", cfg.minClientVersion)
        assertEquals(100, cfg.limits.eventBatchSize)

        val shuffleJson = json.encodeToString(
            org.dueattendant149.kwhale.network.model.ShuffleRequest.serializer(),
            org.dueattendant149.kwhale.network.model.ShuffleRequest(
                trackIds = listOf("1", "2", "3"),
                seedTrackId = "1",
                smartness = 5,
            ),
        )
        assertTrue(shuffleJson.contains("\"smartness\":5"))
    }

    @Test
    fun parsesRfc7807ProblemWithFieldsAndInstanceAndRetries429() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(429)
                    .addHeader("Retry-After", "0")
                    .setBody("rate limited"),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("X-Response-Time", "4ms")
                    .setBody("""{"status":"ok"}"""),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(422)
                    .addHeader("Content-Type", "application/problem+json")
                    .addHeader("X-Response-Time", "2ms")
                    .setBody("""{"type":"about:blank","title":"Validation Failed","status":422,"detail":"bad ttl","instance":"/v1/tracks/1/stream-link","code":"validation_failed","fields":{"ttl":"must be 60..86400"}}"""),
            )

            val api = ApiFactory.createInMemory(
                config = ApiConfig(
                    baseUrl = server.url("/v1").toString().trimEnd('/'),
                    clientVersion = "0.1.31",
                    deviceId = "test-device",
                ),
            )
            val health = api.health()
            assertEquals("ok", health.status)
            assertNotNull(server.takeRequest().getHeader("X-Request-Id"))
            assertNotNull(server.takeRequest().getHeader("X-Request-Id"))

            var caught: ApiException? = null
            try {
                api.trackStreamLink("1", ttl = 5)
            } catch (e: ApiException) {
                caught = e
            }
            assertNotNull(caught)
            assertEquals(422, caught!!.statusCode)
            assertEquals("validation_failed", caught.code)
            assertEquals("/v1/tracks/1/stream-link", caught.instance)
            assertEquals("must be 60..86400", caught.fields["ttl"])
            assertEquals("2ms", caught.responseTime)
            api.close()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun coroutineCancellationCancelsInFlightRequest() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBodyDelay(5, TimeUnit.SECONDS)
                    .setBody("""{"status":"ok"}"""),
            )
            val api = ApiFactory.createInMemory(
                config = ApiConfig(
                    baseUrl = server.url("/v1").toString().trimEnd('/'),
                    clientVersion = "0.1.31",
                    deviceId = "test-device",
                ),
            )
            val job = async { api.health() }
            delay(100)
            job.cancel()
            job.join()
            assertTrue(job.isCancelled)
            api.close()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun authInterceptorOmitsBearerForSignedMediaUrlsAndExternalHosts() {
        val store = InMemoryTokenStore(
            Session(
                accessToken = "secret-bearer",
                refreshToken = "refresh",
                expiresAtEpochSec = Long.MAX_VALUE,
                user = User(id = "1", displayName = "Demo"),
            ),
        )
        val seenAuth = AtomicReference<String?>(null)
        val mockUpstream = Interceptor { chain ->
            seenAuth.set(chain.request().header("Authorization"))
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("{}".toResponseBody("application/json".toMediaType()))
                .build()
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(store, refresh = { null }, apiHost = "api.example.test"))
            .addInterceptor(mockUpstream)
            .build()

        client.newCall(
            Request.Builder()
                .url("https://api.example.test/v1/tracks/1/stream?exp=1900000000&sig=deadbeef")
                .header("Authorization", "Bearer leaked")
                .build(),
        ).execute().close()
        assertNull(seenAuth.get())

        client.newCall(
            Request.Builder()
                .url("https://cdn.other.test/audio.opus")
                .header("Authorization", "Bearer leaked")
                .build(),
        ).execute().close()
        assertNull(seenAuth.get())

        client.newCall(
            Request.Builder()
                .url("https://api.example.test/v1/me")
                .build(),
        ).execute().close()
        assertEquals("Bearer secret-bearer", seenAuth.get())
    }

    @Test
    fun idempotentGetRetriesTransientIoFailureTwiceBeforeSucceeding() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .setBody("""{"status":"ok"}"""),
            )
            val api = ApiFactory.createInMemory(
                config = ApiConfig(
                    baseUrl = server.url("/v1").toString().trimEnd('/'),
                    clientVersion = "0.1.31",
                    deviceId = "test-device",
                ),
            )
            val health = api.health()
            assertEquals("ok", health.status)
            assertEquals(3, server.requestCount)
            api.close()
        } finally {
            server.shutdown()
        }
    }
}
