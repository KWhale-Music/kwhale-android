package org.dueattendant149.kwhale.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.dueattendant149.kwhale.network.KwhaleApi
import org.dueattendant149.kwhale.network.model.Album as ApiAlbum
import org.dueattendant149.kwhale.network.model.Playlist as ApiPlaylist
import org.dueattendant149.kwhale.network.model.Track as ApiTrack

data class LibraryState(
    val tracks: List<ApiTrack> = emptyList(),
    val playlists: List<ApiPlaylist> = emptyList(),
    val albums: List<ApiAlbum> = emptyList(),
    val totalTracks: Int = 0,
    val syncedAtMs: Long = 0L,
    val isInitialLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val syncError: String? = null,
)

/**
 * Pure filtering & sorting over cached library tracks so LibraryScreen stays
 * responsive (0 ms, works offline across the full library) regardless of size.
 */
fun filterAndSortLibraryTracks(
    tracks: List<ApiTrack>,
    query: String = "",
    sort: String = "default",
): List<ApiTrack> {
    val needle = query.trim().lowercase()
    val filtered = if (needle.isEmpty()) {
        tracks
    } else {
        tracks.filter { track ->
            track.title.lowercase().contains(needle) ||
                track.artists.any { it.name.lowercase().contains(needle) } ||
                (track.album?.title?.lowercase()?.contains(needle) == true)
        }
    }
    return when (sort) {
        "title" -> filtered.sortedBy { it.title.lowercase() }
        "artist" -> filtered.sortedWith(
            compareBy<ApiTrack> { it.artists.firstOrNull()?.name?.lowercase().orEmpty() }
                .thenBy { it.title.lowercase() },
        )
        // Both "default" and "added" preserve canonical server order (`created_at DESC`).
        else -> filtered
    }
}

/**
 * App-scoped repository holding the COMPLETE cached user library in memory
 * and persisting full cursor-paginated snapshots into [ContentCache.LIBRARY].
 *
 * Unlike screen-local state, tab switches never truncate the track list back
 * to 100 items or repeat cold-start loading skeletons.
 */
class LibraryRepository(
    private val apiProvider: () -> KwhaleApi,
    private val cache: ContentCache,
    private val scope: CoroutineScope,
) {
    private val syncMutex = Mutex()
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    @Volatile
    private var preloaded = false

    init {
        scope.launch {
            preloadFromDisk()
        }
    }

    suspend fun preloadFromDisk() {
        if (preloaded) return
        val snapshot = withContext(Dispatchers.IO) {
            cache.read(ContentCache.LIBRARY, LibrarySnapshot.serializer())
        }
        preloaded = true
        _state.update { current ->
            if (current.tracks.isNotEmpty() || current.playlists.isNotEmpty() || current.albums.isNotEmpty()) {
                current.copy(isInitialLoading = false)
            } else if (snapshot != null) {
                current.copy(
                    tracks = snapshot.tracks,
                    playlists = snapshot.playlists,
                    albums = snapshot.albums,
                    totalTracks = maxOf(snapshot.totalTracks, snapshot.tracks.size),
                    syncedAtMs = snapshot.syncedAtMs,
                    isInitialLoading = false,
                )
            } else {
                current.copy(isInitialLoading = false)
            }
        }
    }

    /**
     * Ensures the entire library (all playlists, albums, and every liked track page)
     * is synced cleanly into memory and persisted to disk.
     */
    suspend fun ensureSynced(force: Boolean = false): Result<Unit> {
        preloadFromDisk()
        val snap = _state.value
        val fresh = snap.syncedAtMs > 0L &&
            System.currentTimeMillis() - snap.syncedAtMs < FRESH_TTL_MS &&
            snap.tracks.size >= snap.totalTracks
        if (!force && fresh) {
            return Result.success(Unit)
        }

        return syncMutex.withLock {
            val latest = _state.value
            val latestFresh = latest.syncedAtMs > 0L &&
                System.currentTimeMillis() - latest.syncedAtMs < FRESH_TTL_MS &&
                latest.tracks.size >= latest.totalTracks
            if (!force && latestFresh) {
                return@withLock Result.success(Unit)
            }

            _state.update { it.copy(isSyncing = true, syncError = null) }
            try {
                val api = apiProvider()
                val playlists = fetchAllPages { cursor ->
                    api.libraryPlaylists(cursor = cursor, limit = PAGE_SIZE).let { it.items to it.nextCursor }
                }.distinctBy { it.id }
                val albums = fetchAllPages { cursor ->
                    api.libraryAlbums(cursor = cursor, limit = PAGE_SIZE).let { it.items to it.nextCursor }
                }.distinctBy { it.id }

                _state.update { it.copy(playlists = playlists, albums = albums) }

                val hadCachedTracks = _state.value.tracks.isNotEmpty()
                val collected = mutableListOf<ApiTrack>()
                val seenIds = HashSet<String>(512)
                var cursor: String? = null
                var reportedTotal = 0
                var pageNum = 0

                do {
                    val page = api.libraryTracks(cursor = cursor, limit = PAGE_SIZE, sort = "default")
                    pageNum += 1
                    page.total?.let { reportedTotal = maxOf(reportedTotal, it) }
                    for (track in page.items) {
                        if (seenIds.add(track.id)) {
                            collected.add(track)
                        }
                    }
                    // On cold start with no cached tracks, reveal page 1 immediately and
                    // flush periodically every 10 pages so Compose avoids 30+ full re-diffs.
                    if (!hadCachedTracks && collected.isNotEmpty() && (pageNum == 1 || pageNum % 10 == 0)) {
                        val partial = collected.toList()
                        _state.update {
                            it.copy(
                                tracks = partial,
                                totalTracks = maxOf(reportedTotal, partial.size),
                                isInitialLoading = false,
                            )
                        }
                    }
                    val next = page.nextCursor
                    if (next == null || next == cursor || page.items.isEmpty()) break
                    cursor = next
                } while (true)

                val finalTracks = collected.toList()
                val now = System.currentTimeMillis()
                val total = maxOf(reportedTotal, finalTracks.size)
                val finalSnapshot = LibrarySnapshot(
                    tracks = finalTracks,
                    playlists = playlists,
                    albums = albums,
                    totalTracks = total,
                    syncedAtMs = now,
                )
                cache.write(ContentCache.LIBRARY, LibrarySnapshot.serializer(), finalSnapshot)
                _state.update {
                    it.copy(
                        tracks = finalTracks,
                        playlists = playlists,
                        albums = albums,
                        totalTracks = total,
                        syncedAtMs = now,
                        isInitialLoading = false,
                        isSyncing = false,
                        syncError = null,
                    )
                }
                Result.success(Unit)
            } catch (ce: CancellationException) {
                _state.update { it.copy(isSyncing = false, isInitialLoading = false) }
                throw ce
            } catch (t: Throwable) {
                val msg = t.message ?: "Ошибка сети"
                _state.update {
                    it.copy(
                        isSyncing = false,
                        isInitialLoading = false,
                        syncError = msg,
                    )
                }
                Result.failure(t)
            }
        }
    }

    fun markStale() {
        _state.update { it.copy(syncedAtMs = 0L) }
    }

    fun clear() {
        _state.value = LibraryState(isInitialLoading = false)
    }

    fun onTrackUploaded(track: ApiTrack) {
        _state.update { current ->
            val merged = (listOf(track) + current.tracks.filterNot { it.id == track.id })
            val snapshot = LibrarySnapshot(
                tracks = merged,
                playlists = current.playlists,
                albums = current.albums,
                totalTracks = maxOf(current.totalTracks + 1, merged.size),
                syncedAtMs = current.syncedAtMs,
            )
            cache.write(ContentCache.LIBRARY, LibrarySnapshot.serializer(), snapshot)
            current.copy(
                tracks = merged,
                totalTracks = snapshot.totalTracks,
                isInitialLoading = false,
            )
        }
    }

    fun onTrackLiked(track: ApiTrack?, remoteId: String, liked: Boolean) {
        _state.update { current ->
            val updatedTracks = when {
                liked && current.tracks.any { it.id == remoteId } ->
                    current.tracks.map { if (it.id == remoteId) it.copy(isLiked = true, isDisliked = false) else it }
                liked && track != null ->
                    listOf(track.copy(isLiked = true, isDisliked = false)) + current.tracks
                else -> current.tracks
            }
            val nextTotal = if (liked && current.tracks.none { it.id == remoteId } && track != null) {
                maxOf(current.totalTracks + 1, updatedTracks.size)
            } else {
                current.totalTracks
            }
            val snapshot = LibrarySnapshot(
                tracks = updatedTracks,
                playlists = current.playlists,
                albums = current.albums,
                totalTracks = nextTotal,
                syncedAtMs = 0L,
            )
            cache.write(ContentCache.LIBRARY, LibrarySnapshot.serializer(), snapshot)
            current.copy(
                tracks = updatedTracks,
                totalTracks = nextTotal,
                syncedAtMs = 0L,
            )
        }
    }

    private suspend inline fun <T> fetchAllPages(
        crossinline pageCall: suspend (String?) -> Pair<List<T>, String?>,
    ): List<T> {
        val out = mutableListOf<T>()
        var cursor: String? = null
        var safety = 0
        do {
            val (items, next) = pageCall(cursor)
            out.addAll(items)
            if (next == null || next == cursor || items.isEmpty() || ++safety > 50) break
            cursor = next
        } while (true)
        return out
    }

    companion object {
        const val PAGE_SIZE = 100
        const val FRESH_TTL_MS = 60_000L
    }
}
