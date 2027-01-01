package org.dueattendant149.kwhale.network

import kotlinx.serialization.json.Json
import org.dueattendant149.kwhale.network.model.Album
import org.dueattendant149.kwhale.network.model.AlbumsPage
import org.dueattendant149.kwhale.network.model.EnrichmentListPage
import org.dueattendant149.kwhale.network.model.Artist
import org.dueattendant149.kwhale.network.model.ArtistSyncStatus
import org.dueattendant149.kwhale.network.model.ArtistsPage
import org.dueattendant149.kwhale.network.model.AuthResponse
import org.dueattendant149.kwhale.network.model.AppRelease
import org.dueattendant149.kwhale.network.model.CensorshipReportRequest
import org.dueattendant149.kwhale.network.model.CensorshipReportResponse
import org.dueattendant149.kwhale.network.model.Config
import org.dueattendant149.kwhale.network.model.Event
import org.dueattendant149.kwhale.network.model.EventBatch
import org.dueattendant149.kwhale.network.model.GenresResponse
import org.dueattendant149.kwhale.network.model.HealthResponse
import org.dueattendant149.kwhale.network.model.HistoryPage
import org.dueattendant149.kwhale.network.model.LibraryRevision
import org.dueattendant149.kwhale.network.model.HomeResponse
import org.dueattendant149.kwhale.network.model.LikeAllResult
import org.dueattendant149.kwhale.network.model.LoginRequest
import org.dueattendant149.kwhale.network.model.LogoutRequest
import org.dueattendant149.kwhale.network.model.Lyrics
import org.dueattendant149.kwhale.network.model.Mix
import org.dueattendant149.kwhale.network.model.MixesPage
import org.dueattendant149.kwhale.network.model.Onboarding
import org.dueattendant149.kwhale.network.model.PasswordChangeRequest
import org.dueattendant149.kwhale.network.model.PromptMixRequest
import org.dueattendant149.kwhale.network.model.Playlist
import org.dueattendant149.kwhale.network.model.PlaylistCreate
import org.dueattendant149.kwhale.network.model.PlaylistReorder
import org.dueattendant149.kwhale.network.model.PlaylistTracksAdd
import org.dueattendant149.kwhale.network.model.PlaylistUpdate
import org.dueattendant149.kwhale.network.model.PlaylistsPage
import org.dueattendant149.kwhale.network.model.RegisterRequest
import org.dueattendant149.kwhale.network.model.SearchHistory
import org.dueattendant149.kwhale.network.model.SearchResponse
import org.dueattendant149.kwhale.network.model.Session
import org.dueattendant149.kwhale.network.model.ShareCreateRequest
import org.dueattendant149.kwhale.network.model.ShareKind
import org.dueattendant149.kwhale.network.model.ShareLink
import org.dueattendant149.kwhale.network.model.ShuffleRequest
import org.dueattendant149.kwhale.network.model.ShuffleResponse
import org.dueattendant149.kwhale.network.model.Suggestions
import org.dueattendant149.kwhale.network.model.Track
import org.dueattendant149.kwhale.network.model.TrackInfo
import org.dueattendant149.kwhale.network.model.TrackStreamLink
import org.dueattendant149.kwhale.network.model.TrackRecommendationsPage
import org.dueattendant149.kwhale.network.model.TracksPage
import org.dueattendant149.kwhale.network.model.User
import org.dueattendant149.kwhale.network.model.UserUpdate

class KwhaleApi(
    val config: ApiConfig,
    private val client: ApiClient,
    val json: Json = client.json,
) {

    val tokenStore: TokenStore get() = client.tokenStore

    fun session(): Session? = tokenStore.load()
    /** Blocking single-flight refresh used by the media data source on a 401. */
    fun refreshSession(staleAccessToken: String? = null): Session? =
        client.refreshSession(staleAccessToken)
    /** Proactively refresh the session before expiry on media stream opens. */
    fun ensureFreshSession(minTtlSec: Long = 60L): Session? =
        client.ensureFreshSession(minTtlSec)
    fun saveSession(session: Session) = client.saveSession(session)
    fun clearSession() = client.clearSession()

    // ---- auth -------------------------------------------------------------

    suspend fun register(
        email: String,
        password: String,
        displayName: String,
        inviteToken: String,
        deviceId: String? = config.deviceId,
    ): Session {
        val body = json.encodeToString(
            RegisterRequest.serializer(),
            RegisterRequest(email, password, displayName, inviteToken, deviceId),
        )
        val auth = client.post("/auth/register", body, AuthResponse.serializer())
        return auth.toSession().also(client::saveSession)
    }

    suspend fun login(
        email: String,
        password: String,
        deviceId: String? = config.deviceId,
    ): Session {
        val body = json.encodeToString(
            LoginRequest.serializer(),
            LoginRequest(email, password, deviceId),
        )
        val auth = client.post("/auth/login", body, AuthResponse.serializer())
        return auth.toSession().also(client::saveSession)
    }

    suspend fun logout() {
        val current = tokenStore.load()
        try {
            if (current != null) {
                val body = json.encodeToString(
                    LogoutRequest.serializer(),
                    LogoutRequest(current.refreshToken),
                )
                client.postUnit("/auth/logout", body)
            }
        } finally {
            client.clearSession()
        }
    }

    suspend fun me(): User = client.get("/me", User.serializer())

    suspend fun updateMe(displayName: String? = null, email: String? = null): User {
        val body = json.encodeToString(UserUpdate.serializer(), UserUpdate(displayName, email))
        return client.patch("/me", body, User.serializer())
    }

    suspend fun changePassword(newPassword: String) {
        val body = json.encodeToString(
            PasswordChangeRequest.serializer(),
            PasswordChangeRequest(newPassword),
        )
        client.putUnit("/me/password", body)
    }

    // ---- home / search ----------------------------------------------------

    suspend fun home(cursor: String? = null, limit: Int? = null): HomeResponse =
        client.get(
            "/home",
            HomeResponse.serializer(),
            query(cursor, limit),
        )

    suspend fun search(
        query: String,
        type: String = "all",
        limit: Int? = null,
        wait: Boolean = false,
    ): SearchResponse = client.get(
        "/search",
        SearchResponse.serializer(),
        mapOf(
            "q" to query,
            "type" to type,
            "limit" to limit?.toString(),
            "wait" to if (wait) "true" else null,
        ),
    )

    suspend fun suggestions(query: String): Suggestions =
        client.get("/search/suggestions", Suggestions.serializer(), mapOf("q" to query))

    suspend fun searchHistory(): SearchHistory =
        client.get("/search/history", SearchHistory.serializer())

    suspend fun clearSearchHistory() = client.deleteUnit("/search/history")

    // ---- catalog ----------------------------------------------------------

    suspend fun track(id: String): Track = client.get("/tracks/$id", Track.serializer())
    suspend fun trackInfo(id: String): TrackInfo = client.get("/tracks/$id/info", TrackInfo.serializer())
    suspend fun trackStreamLink(trackId: String, ttl: Int? = null): TrackStreamLink =
        client.get("/tracks/$trackId/stream-link", TrackStreamLink.serializer(), mapOf("ttl" to ttl?.toString()))
    suspend fun similarTracks(trackId: String, limit: Int? = null): TrackRecommendationsPage =
        client.get("/tracks/$trackId/similar", TrackRecommendationsPage.serializer(), limit(limit))
    suspend fun album(id: String): Album = client.get("/albums/$id", Album.serializer())
    suspend fun albumTracks(
        id: String,
        cursor: String? = null,
        limit: Int? = null,
    ): TracksPage = client.get("/albums/$id/tracks", TracksPage.serializer(), query(cursor, limit))

    suspend fun artist(id: String): Artist = client.get("/artists/$id", Artist.serializer())
    suspend fun artistAlbums(
        id: String,
        cursor: String? = null,
        limit: Int? = null,
    ): AlbumsPage = client.get("/artists/$id/albums", AlbumsPage.serializer(), query(cursor, limit))

    suspend fun artistTopTracks(id: String, limit: Int? = null): TracksPage =
        client.get("/artists/$id/top-tracks", TracksPage.serializer(), limit(limit))

    suspend fun artistTracks(
        id: String,
        cursor: String? = null,
        limit: Int? = null,
    ): TracksPage = client.get("/artists/$id/tracks", TracksPage.serializer(), query(cursor, limit))

    suspend fun syncArtist(id: String): ArtistSyncStatus =
        client.post("/artists/$id/sync", null, ArtistSyncStatus.serializer())

    suspend fun artistSyncStatus(id: String): ArtistSyncStatus =
        client.get("/artists/$id/sync", ArtistSyncStatus.serializer())

    suspend fun playlist(id: String): Playlist = client.get("/playlists/$id", Playlist.serializer())

    suspend fun playlists(
        owner: String = "me",
        cursor: String? = null,
        limit: Int? = null,
    ): PlaylistsPage = client.get(
        "/playlists",
        PlaylistsPage.serializer(),
        mapOf("owner" to owner, "cursor" to cursor, "limit" to limit?.toString()),
    )

    suspend fun libraryTracks(
        cursor: String? = null,
        limit: Int? = null,
        sort: String = "default",
        query: String? = null,
    ): TracksPage = client.get(
        "/library/tracks",
        TracksPage.serializer(),
        mapOf(
            "cursor" to cursor,
            "limit" to limit?.toString(),
            "sort" to sort,
            "q" to query?.takeIf { it.isNotBlank() },
        ),
    )

    suspend fun libraryPlaylists(cursor: String? = null, limit: Int? = null): PlaylistsPage =
        client.get("/library/playlists", PlaylistsPage.serializer(), query(cursor, limit))

    suspend fun libraryAlbums(cursor: String? = null, limit: Int? = null): AlbumsPage =
        client.get("/library/albums", AlbumsPage.serializer(), query(cursor, limit))

    suspend fun libraryRevision(): LibraryRevision =
        client.get("/library/revision", LibraryRevision.serializer())

    suspend fun reorderLibraryTracks(trackIds: List<String>) =
        client.putUnit(
            "/library/tracks/order",
            json.encodeToString(PlaylistReorder.serializer(), PlaylistReorder(trackIds)),
        )

    suspend fun history(cursor: String? = null, limit: Int? = null): HistoryPage =
        client.get("/history", HistoryPage.serializer(), query(cursor, limit))

    suspend fun clearHistory() = client.deleteUnit("/history")

    // ---- playlists --------------------------------------------------------

    suspend fun createPlaylist(create: PlaylistCreate): Playlist {
        val body = json.encodeToString(PlaylistCreate.serializer(), create)
        return client.post(
            "/playlists",
            body,
            Playlist.serializer(),
            headers = idempotencyHeader(),
        )
    }

    suspend fun updatePlaylist(id: String, update: PlaylistUpdate): Playlist {
        val body = json.encodeToString(PlaylistUpdate.serializer(), update)
        return client.patch("/playlists/$id", body, Playlist.serializer())
    }

    suspend fun deletePlaylist(id: String) = client.deleteUnit("/playlists/$id")

    suspend fun playlistTracks(
        id: String,
        cursor: String? = null,
        limit: Int? = null,
    ): TracksPage = client.get("/playlists/$id/tracks", TracksPage.serializer(), query(cursor, limit))

    suspend fun addPlaylistTracks(
        id: String,
        trackIds: List<String>,
        position: Int? = null,
    ): Playlist {
        val body = json.encodeToString(
            PlaylistTracksAdd.serializer(),
            PlaylistTracksAdd(trackIds, position),
        )
        return client.post(
            "/playlists/$id/tracks",
            body,
            Playlist.serializer(),
            headers = idempotencyHeader(),
        )
    }

    suspend fun removePlaylistTrack(id: String, trackId: String) =
        client.deleteUnit("/playlists/$id/tracks/$trackId")

    suspend fun reorderPlaylistTracks(id: String, trackIds: List<String>): Playlist {
        val body = json.encodeToString(
            PlaylistReorder.serializer(),
            PlaylistReorder(trackIds),
        )
        return client.put("/playlists/$id/tracks/order", body, Playlist.serializer())
    }

    /** Save the album card only. Never likes or downloads its tracks. */
    suspend fun likeAlbum(id: String) = client.putUnit("/albums/$id/like")
    suspend fun unlikeAlbum(id: String) = client.deleteUnit("/albums/$id/like")

    /** Save the artist card only. */
    suspend fun likeArtist(id: String) = client.putUnit("/artists/$id/like")
    suspend fun unlikeArtist(id: String) = client.deleteUnit("/artists/$id/like")

    /** Like every track of an album: adds them to the library and downloads. */
    suspend fun likeAlbumTracks(id: String): LikeAllResult {
        return client.put(
            "/albums/$id/tracks/like",
            null,
            LikeAllResult.serializer(),
            headers = idempotencyHeader(),
        )
    }

    suspend fun likePlaylistTracks(id: String): LikeAllResult {
        return client.put(
            "/playlists/$id/tracks/like",
            null,
            LikeAllResult.serializer(),
            headers = idempotencyHeader(),
        )
    }

    suspend fun followPlaylist(id: String) = client.putUnit("/playlists/$id/follow")
    suspend fun unfollowPlaylist(id: String) = client.deleteUnit("/playlists/$id/follow")

    // ---- likes ------------------------------------------------------------

    suspend fun like(trackId: String) = client.putUnit("/tracks/$trackId/like")
    suspend fun unlike(trackId: String) = client.deleteUnit("/tracks/$trackId/like")
    suspend fun dislike(trackId: String) = client.putUnit("/tracks/$trackId/dislike")
    suspend fun undislike(trackId: String) = client.deleteUnit("/tracks/$trackId/dislike")

    /** Flag a track for admin censorship review (see server_changes.md). */
    suspend fun reportCensorship(
        trackId: String,
        reason: String = "censored",
        comment: String? = null,
        positionMs: Long? = null,
    ): CensorshipReportResponse {
        val body = json.encodeToString(
            CensorshipReportRequest.serializer(),
            CensorshipReportRequest(reason = reason, comment = comment, positionMs = positionMs),
        )
        return client.post(
            "/tracks/$trackId/censorship",
            body,
            CensorshipReportResponse.serializer(),
            headers = idempotencyHeader(),
        )
    }

    suspend fun cancelCensorshipReport(trackId: String) =
        client.deleteUnit("/tracks/$trackId/censorship")

    // ---- app updates --------------------------------------------------------

    /** Newest published client; 404 (null) when nothing is published yet. */
    suspend fun appReleaseLatest(): AppRelease? = try {
        client.get("/app-release/latest", AppRelease.serializer())
    } catch (e: ApiException) {
        if (e.statusCode == 404) null else throw e
    }

    /** Stream the APK to [target] with progress (bytesRead, totalBytes). */
    suspend fun downloadAppRelease(
        target: java.io.File,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): java.io.File = client.downloadTo("/app-release/apk", target, onProgress)

    suspend fun lyrics(trackId: String): Lyrics =
        client.get("/tracks/$trackId/lyrics", Lyrics.serializer())

    // ---- recommendations --------------------------------------------------

    suspend fun topArtists(limit: Int? = null): ArtistsPage =
        client.get("/recommendations/top-artists", ArtistsPage.serializer(), limit(limit))

    suspend fun genres(): GenresResponse =
        client.get("/recommendations/genres", GenresResponse.serializer())

    suspend fun onboarding(): Onboarding =
        client.get("/recommendations/onboarding", Onboarding.serializer())

    suspend fun updateOnboarding(onboarding: Onboarding) {
        client.putUnit(
            "/recommendations/onboarding",
            json.encodeToString(Onboarding.serializer(), onboarding),
        )
    }

    suspend fun smartShuffle(
        trackIds: List<String>,
        seedTrackId: String? = null,
        seed: Int? = null,
        smartness: Int? = null,
    ): ShuffleResponse = client.post(
        "/recommendations/shuffle",
        json.encodeToString(
            ShuffleRequest.serializer(),
            ShuffleRequest(
                trackIds = trackIds,
                seedTrackId = seedTrackId,
                seed = seed,
                smartness = smartness,
            ),
        ),
        ShuffleResponse.serializer(),
    )

    // ---- mixes ------------------------------------------------------------

    suspend fun mixes(
        kind: String? = null,
        cursor: String? = null,
        limit: Int? = null,
    ): MixesPage = client.get(
        "/mixes",
        MixesPage.serializer(),
        mapOf("kind" to kind, "cursor" to cursor, "limit" to limit?.toString()),
    )

    suspend fun mixTracks(
        id: String,
        cursor: String? = null,
        limit: Int? = null,
    ): TrackRecommendationsPage =
        client.get("/mixes/$id/tracks", TrackRecommendationsPage.serializer(), query(cursor, limit))

    suspend fun promptMix(
        prompt: String,
        size: Int = 40,
        llmApiKey: String? = null,
        llmEndpoint: String? = null,
        llmModel: String? = null,
    ): TrackRecommendationsPage =
        client.post(
            "/mixes/prompt",
            json.encodeToString(
                PromptMixRequest.serializer(),
                PromptMixRequest(prompt, size, llmApiKey, llmEndpoint, llmModel),
            ),
            TrackRecommendationsPage.serializer(),
        )

    suspend fun enrichments(): EnrichmentListPage =
        client.get("/uploads/enrichments", EnrichmentListPage.serializer())

    suspend fun confirmEnrichment(id: Long) =
        client.postUnit("/uploads/enrichments/$id/confirm", null)

    suspend fun rejectEnrichment(id: Long) =
        client.postUnit("/uploads/enrichments/$id/reject", null)

    // ---- events / config --------------------------------------------------

    suspend fun sendEvents(events: List<Event>) {
        if (events.isEmpty()) return
        client.postUnit(
            "/events",
            json.encodeToString(EventBatch.serializer(), EventBatch(events)),
        )
    }

    suspend fun config(): Config = client.get("/config", Config.serializer())

    suspend fun health(): HealthResponse = client.get("/health", HealthResponse.serializer())

    // ---- share ------------------------------------------------------------

    suspend fun createShare(kind: ShareKind, id: String): ShareLink =
        client.post(
            "/share",
            json.encodeToString(ShareCreateRequest.serializer(), ShareCreateRequest(kind = kind, id = id)),
            ShareLink.serializer(),
        )

    suspend fun shareDetails(shareId: String): ShareLink =
        client.get("/share/$shareId", ShareLink.serializer())

    suspend fun uploadPlaylistCover(id: String, file: java.io.File, mimeType: String = "image/jpeg"): Playlist =
        client.postMultipart(
            path = "/playlists/$id/cover",
            file = file,
            mimeType = mimeType,
            formFields = emptyMap(),
            serializer = Playlist.serializer(),
        )

    suspend fun deletePlaylistCover(id: String) = client.deleteUnit("/playlists/$id/cover")

    suspend fun uploadTrack(
        file: java.io.File,
        mimeType: String = "audio/mpeg",
        title: String? = null,
        artist: String? = null,
        album: String? = null,
    ): Track = client.postMultipart(
        path = "/uploads/tracks",
        file = file,
        mimeType = mimeType,
        formFields = mapOf("title" to title, "artist" to artist, "album" to album),
        serializer = Track.serializer(),
        headers = idempotencyHeader(),
    )

    // ---- media ------------------------------------------------------------

    fun streamUrl(trackId: String, quality: String = "original", compat: Boolean = false): String {
        val base = when (quality.lowercase()) {
            "high", "normal", "low" -> config.url("/tracks/$trackId/stream/${quality.lowercase()}")
            else -> config.url("/tracks/$trackId/stream")
        }
        return if (compat) "$base?compat=true" else base
    }

    fun downloadUrl(trackId: String, quality: String = "original"): String {
        val q = quality.lowercase()
        return if (q in setOf("high", "normal", "low")) {
            config.url("/tracks/$trackId/download?quality=$q")
        } else {
            config.url("/tracks/$trackId/download")
        }
    }

    fun imageUrl(imageId: String, size: String = "lg"): String =
        config.url("/images/$imageId?size=$size")

    fun newImageHttpClientBuilder(): okhttp3.OkHttpClient.Builder = client.imageClientBuilder()
    fun newMediaHttpClientBuilder(): okhttp3.OkHttpClient.Builder = client.mediaClientBuilder()

    fun close() = client.close()

    suspend fun downloadTrack(
        trackId: String,
        destination: java.io.File,
        onProgress: (downloaded: Long, total: Long?) -> Unit = { _, _ -> },
        quality: String = "original",
        bypassEdge: Boolean = false,
    ) = client.download(
        "/tracks/$trackId/download",
        destination,
        onProgress,
        query = if (quality.lowercase() in setOf("high", "normal", "low")) {
            mapOf("quality" to quality.lowercase())
        } else {
            emptyMap()
        },
        headers = if (bypassEdge) mapOf("X-Bypass-Edge" to "1") else emptyMap(),
    )

    private fun query(cursor: String?, limit: Int?): Map<String, String?> =
        mapOf("cursor" to cursor, "limit" to limit?.toString())

    private fun limit(limit: Int?): Map<String, String?> =
        mapOf("limit" to limit?.toString())

    private fun idempotencyHeader(): Map<String, String> =
        mapOf("Idempotency-Key" to java.util.UUID.randomUUID().toString())
}
