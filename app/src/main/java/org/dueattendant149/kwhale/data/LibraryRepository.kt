package org.dueattendant149.kwhale.data

import org.dueattendant149.kwhale.util.suspendRunCatching

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.dueattendant149.kwhale.network.ApiException
import org.dueattendant149.kwhale.network.KwhaleApi
import org.dueattendant149.kwhale.network.model.Album as ApiAlbum
import org.dueattendant149.kwhale.network.model.LibraryRevision
import org.dueattendant149.kwhale.network.model.Playlist as ApiPlaylist
import org.dueattendant149.kwhale.network.model.ReplacedTrackEntry
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.network.model.TracksPage

data class LibraryState(
    val tracks: List<ApiTrack> = emptyList(),
    val playlists: List<ApiPlaylist> = emptyList(),
    val albums: List<ApiAlbum> = emptyList(),
    val totalTracks: Int = 0,
    val serverTotalTracks: Int = 0,
    val syncedAtMs: Long = 0L,
    val lastCheckedAtMs: Long = 0L,
    val revision: String? = null,
    val tracksRevision: String? = null,
    val collectionsRevision: String? = null,
    val hasCompleteSync: Boolean = false,
    val tracksStale: Boolean = false,
    val collectionsStale: Boolean = false,
    val pendingAddedTrackIds: Set<String> = emptySet(),
    val pendingRemovedTrackIds: Set<String> = emptySet(),
    val isInitialLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val syncError: String? = null,
)

interface LibraryCacheStore {
    fun readSnapshot(): LibrarySnapshot?
    fun writeSnapshot(snapshot: LibrarySnapshot)
}

class ContentCacheLibraryStore(private val cache: ContentCache) : LibraryCacheStore {
    override fun readSnapshot(): LibrarySnapshot? =
        cache.read(ContentCache.LIBRARY, LibrarySnapshot.serializer())

    override fun writeSnapshot(snapshot: LibrarySnapshot) {
        cache.write(ContentCache.LIBRARY, LibrarySnapshot.serializer(), snapshot)
    }
}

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
 * Attempts a safe incremental merge when only new tracks were prepended at the
 * head of `favorites` since the last complete sync.
 *
 * Returns null if any invariant fails (unlikes, deep reorder, unknown tail),
 * signalling the caller to continue pagination to completion.
 */
internal fun tryIncrementalHeadMerge(
    existing: List<ApiTrack>,
    existingServerTotal: Int,
    page1: List<ApiTrack>,
    newServerTotal: Int,
): List<ApiTrack>? {
    if (existing.isEmpty() || page1.isEmpty()) return null
    val expectedDelta = newServerTotal - existingServerTotal
    if (expectedDelta <= 0) return null

    val overlapCount = minOf(3, page1.size, existing.size)
    if (overlapCount < 2) return null

    val anchorIds = page1.takeLast(overlapCount).map { it.id }
    val firstId = anchorIds.first()
    var startIdx = -1
    for (i in 0..(existing.size - overlapCount)) {
        if (existing[i].id != firstId) continue
        var allMatch = true
        for (k in 1 until overlapCount) {
            if (existing[i + k].id != anchorIds[k]) {
                allMatch = false
                break
            }
        }
        if (allMatch) {
            startIdx = i
            break
        }
    }
    if (startIdx < 0) return null

    val joinIdx = startIdx + overlapCount - 1
    if (page1.size - (joinIdx + 1) != expectedDelta) return null

    val tail = if (joinIdx + 1 < existing.size) existing.subList(joinIdx + 1, existing.size) else emptyList()
    val headIds = HashSet<String>(page1.size * 2)
    for (t in page1) {
        if (!headIds.add(t.id)) return null
    }
    // Any overlap between page 1 and the retained suffix means a deep track moved up (reorder).
    if (tail.any { it.id in headIds }) return null

    val merged = ArrayList<ApiTrack>(page1.size + tail.size)
    merged.addAll(page1)
    merged.addAll(tail)
    return merged
}

/**
 * App-scoped repository holding the COMPLETE cached user library in memory
 * and persisting full cursor-paginated snapshots into [ContentCache.LIBRARY].
 *
 * Uses lightweight `/library/revision` checks on screen returns so unchanged
 * libraries transfer ~150 bytes and 0 track pages, while head additions merge
 * in 1 page and deeper diffs sync cleanly in the background.
 */
class LibraryRepository(
    private val apiProvider: () -> KwhaleApi,
    private val store: LibraryCacheStore,
    private val scope: CoroutineScope,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val checkCooldownMs: Long = DEFAULT_CHECK_COOLDOWN_MS,
    private val onTracksReplaced: (suspend (List<ReplacedTrackEntry>) -> Unit)? = null,
    private val scopeKeyProvider: () -> String = { "default" },
) {
    constructor(
        apiProvider: () -> KwhaleApi,
        cache: ContentCache,
        scope: CoroutineScope,
        onTracksReplaced: (suspend (List<ReplacedTrackEntry>) -> Unit)? = null,
    ) : this(
        apiProvider = apiProvider,
        store = ContentCacheLibraryStore(cache),
        scope = scope,
        onTracksReplaced = onTracksReplaced,
        scopeKeyProvider = { cache.userScope },
    )

    private val syncMutex = Mutex()
    private val replacedDispatchMutex = Mutex()

    @Volatile
    private var lastReplacedPollMs: Long = 0L
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    @Volatile
    private var preloaded = false

    @Volatile
    private var loadedScopeKey: String? = null

    @Volatile
    private var localMutationEpoch = 0L

    @Volatile
    private var clearEpoch = 0L

    @Volatile
    private var activeSyncJob: Job? = null

    init {
        scope.launch {
            preloadFromDisk()
        }
    }

    suspend fun preloadFromDisk() {
        val activeScope = scopeKeyProvider()
        if (preloaded && loadedScopeKey == activeScope) return
        val expectedClearEpoch = clearEpoch
        val scopeChanged = loadedScopeKey != null && loadedScopeKey != activeScope
        if (scopeChanged) {
            _state.value = LibraryState(isInitialLoading = true)
        }
        val snapshot = withContext(Dispatchers.IO) {
            store.readSnapshot()
        }
        if (scopeKeyProvider() != activeScope || clearEpoch != expectedClearEpoch) return
        loadedScopeKey = activeScope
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
                    serverTotalTracks = snapshot.totalTracks.takeIf { it > 0 } ?: snapshot.tracks.size,
                    syncedAtMs = snapshot.syncedAtMs,
                    revision = snapshot.revision,
                    tracksRevision = snapshot.tracksRevision,
                    collectionsRevision = snapshot.collectionsRevision,
                    hasCompleteSync = snapshot.hasCompleteSync,
                    isInitialLoading = false,
                )
            } else {
                current.copy(isInitialLoading = false)
            }
        }
    }

    /**
     * Ensures the library is up-to-date. On screen returns after a complete sync,
     * checks `/library/revision` first and avoids re-downloading pages when no diff exists.
     */
    suspend fun ensureSynced(force: Boolean = false): Result<Unit> {
        preloadFromDisk()
        val snap = _state.value
        if (canSkipCheck(snap, force)) {
            pollReplacedTracksOnly()
            return Result.success(Unit)
        }

        return syncMutex.withLock {
            val latest = _state.value
            if (canSkipCheck(latest, force)) {
                pollReplacedTracksOnly()
                return@withLock Result.success(Unit)
            }

            val thisJob = currentCoroutineContext()[Job]
            activeSyncJob = thisJob
            try {
                val api = apiProvider()
                val epochBefore = localMutationEpoch
                val clearEpochBefore = clearEpoch

                if (!force && latest.hasCompleteSync && !latest.tracksStale) {
                    val revResult = suspendRunCatching { api.libraryRevision() }
                    val rev = revResult.getOrNull()
                    if (rev != null) {
                        return@withLock handleRevisionCheck(api, latest, rev, epochBefore, clearEpochBefore)
                    }
                    val err = revResult.exceptionOrNull()
                    if (err !is ApiException || !err.isNotFound) {
                        throw err ?: IllegalStateException("Revision check failed")
                    }
                    // Older server without /library/revision: fall back to 1-page head check.
                    return@withLock fallbackHeadOrFullSync(api, latest, epochBefore, clearEpochBefore)
                }

                val revBefore = suspendRunCatching { api.libraryRevision() }.getOrNull()
                if (revBefore != null) dispatchReplacedTracks(revBefore.replacedTracks)
                val (playlists, albums) = fetchCollections(api)
                if (clearEpoch != clearEpochBefore) return@withLock Result.success(Unit)
                if (localMutationEpoch == epochBefore) {
                    _state.update {
                        it.copy(
                            playlists = playlists,
                            albums = albums,
                            isSyncing = force || latest.tracks.isEmpty(),
                            syncError = null,
                        )
                    }
                }

                val pageResult = paginateAllTracks(api, latest.tracks.isNotEmpty())
                commitSnapshot(
                    tracks = pageResult.tracks,
                    playlists = playlists,
                    albums = albums,
                    totalTracks = maxOf(pageResult.reportedTotal, revBefore?.totalTracks ?: 0, pageResult.tracks.size),
                    revision = revBefore,
                    hasCompleteSync = true,
                    epochBefore = epochBefore,
                    clearEpochBefore = clearEpochBefore,
                )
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
            } finally {
                if (activeSyncJob === thisJob) {
                    activeSyncJob = null
                }
            }
        }
    }

    private fun canSkipCheck(state: LibraryState, force: Boolean): Boolean {
        if (force || !state.hasCompleteSync || state.tracksStale || state.collectionsStale) {
            return false
        }
        val checkedAt = state.lastCheckedAtMs
        return checkedAt > 0L && (nowMs() - checkedAt) < checkCooldownMs
    }

    /**
     * Lightweight `/library/revision` fetch (at most once per cooldown window) used when
     * `ensureSynced` skips full sync because of cooldown — ensures opening Library still
     * invalidates replaced tracks even right after another library check.
     */
    private fun pollReplacedTracksOnly() {
        if (onTracksReplaced == null) return
        val now = nowMs()
        if (lastReplacedPollMs != 0L && (now - lastReplacedPollMs) < checkCooldownMs) return
        lastReplacedPollMs = now
        scope.launch {
            val rev = suspendRunCatching { apiProvider().libraryRevision() }.getOrNull() ?: return@launch
            dispatchReplacedTracks(rev.replacedTracks)
        }
    }

    private suspend fun dispatchReplacedTracks(entries: List<ReplacedTrackEntry>) {
        val cb = onTracksReplaced ?: return
        if (entries.isEmpty()) return
        replacedDispatchMutex.withLock {
            try {
                cb(entries)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Never let cache eviction/download enqueue break library synchronization.
            }
        }
    }

    private suspend fun handleRevisionCheck(
        api: KwhaleApi,
        latest: LibraryState,
        rev: LibraryRevision,
        epochBefore: Long,
        clearEpochBefore: Long,
    ): Result<Unit> {
        // Must run BEFORE `tracksSame && collectionsSame` early returns: replacedTracks
        // intentionally does not bump tracksRevision (avoids full track pagination).
        dispatchReplacedTracks(rev.replacedTracks)

        val tracksSame = latest.tracksRevision != null && rev.tracksRevision == latest.tracksRevision
        val collectionsSame = !latest.collectionsStale &&
            latest.collectionsRevision != null &&
            rev.collectionsRevision == latest.collectionsRevision

        if (tracksSame && collectionsSame) {
            val now = nowMs()
            _state.update { it.copy(lastCheckedAtMs = now, syncedAtMs = now, syncError = null) }
            return Result.success(Unit)
        }

        if (tracksSame) {
            val (playlists, albums) = fetchCollections(api)
            commitSnapshot(
                tracks = latest.tracks,
                playlists = playlists,
                albums = albums,
                totalTracks = maxOf(latest.totalTracks, rev.totalTracks),
                revision = rev,
                hasCompleteSync = true,
                epochBefore = epochBefore,
                clearEpochBefore = clearEpochBefore,
            )
            return Result.success(Unit)
        }

        // Tracks differ: fetch page 1 once (reused even if we fall through to full pagination).
        val collectionsDeferred = if (!collectionsSame) {
            fetchCollections(api)
        } else {
            latest.playlists to latest.albums
        }
        val (playlists, albums) = collectionsDeferred

        val page1 = api.libraryTracks(cursor = null, limit = PAGE_SIZE, sort = "default")
        val reported = maxOf(page1.total ?: 0, rev.totalTracks)
        if (page1.nextCursor == null || page1.items.isEmpty()) {
            val unique = page1.items.distinctBy { it.id }
            commitSnapshot(
                tracks = unique,
                playlists = playlists,
                albums = albums,
                totalTracks = maxOf(reported, unique.size),
                revision = rev,
                hasCompleteSync = true,
                epochBefore = epochBefore,
                clearEpochBefore = clearEpochBefore,
            )
            return Result.success(Unit)
        }

        val baselineExisting = if (latest.pendingRemovedTrackIds.isEmpty() && latest.pendingAddedTrackIds.isEmpty()) {
            latest.tracks
        } else {
            latest.tracks.filterNot {
                it.id in latest.pendingRemovedTrackIds || it.id in latest.pendingAddedTrackIds
            }
        }
        val baselineTotal = latest.serverTotalTracks.takeIf { it > 0 } ?: baselineExisting.size
        val merged = tryIncrementalHeadMerge(
            existing = baselineExisting,
            existingServerTotal = baselineTotal,
            page1 = page1.items,
            newServerTotal = reported,
        )
        if (merged != null) {
            commitSnapshot(
                tracks = merged,
                playlists = playlists,
                albums = albums,
                totalTracks = maxOf(reported, merged.size),
                revision = rev,
                hasCompleteSync = true,
                epochBefore = epochBefore,
                clearEpochBefore = clearEpochBefore,
            )
            return Result.success(Unit)
        }

        if (clearEpoch != clearEpochBefore) return Result.success(Unit)
        if (localMutationEpoch == epochBefore) {
            _state.update {
                it.copy(
                    playlists = playlists,
                    albums = albums,
                    isSyncing = false,
                    syncError = null,
                )
            }
        }
        val pageResult = paginateAllTracks(api, hasCachedTracks = true, firstPage = page1)
        commitSnapshot(
            tracks = pageResult.tracks,
            playlists = playlists,
            albums = albums,
            totalTracks = maxOf(pageResult.reportedTotal, rev.totalTracks, pageResult.tracks.size),
            revision = rev,
            hasCompleteSync = true,
            epochBefore = epochBefore,
            clearEpochBefore = clearEpochBefore,
        )
        return Result.success(Unit)
    }

    private suspend fun fallbackHeadOrFullSync(
        api: KwhaleApi,
        latest: LibraryState,
        epochBefore: Long,
        clearEpochBefore: Long,
    ): Result<Unit> {
        val (playlists, albums) = fetchCollections(api)
        val page1 = api.libraryTracks(cursor = null, limit = PAGE_SIZE, sort = "default")
        val reported = page1.total ?: page1.items.size
        val singlePageComplete = page1.nextCursor == null || page1.items.isEmpty()

        val matchesHead = !latest.collectionsStale &&
            reported == latest.totalTracks &&
            page1.items.size <= latest.tracks.size &&
            page1.items.map { it.id } == latest.tracks.take(page1.items.size).map { it.id } &&
            playlists == latest.playlists &&
            albums == latest.albums

        if (matchesHead) {
            val now = nowMs()
            _state.update {
                it.copy(
                    playlists = playlists,
                    albums = albums,
                    syncedAtMs = now,
                    lastCheckedAtMs = now,
                    collectionsStale = false,
                    syncError = null,
                )
            }
            return Result.success(Unit)
        }

        if (singlePageComplete) {
            val unique = page1.items.distinctBy { it.id }
            commitSnapshot(
                tracks = unique,
                playlists = playlists,
                albums = albums,
                totalTracks = maxOf(reported, unique.size),
                revision = null,
                hasCompleteSync = true,
                epochBefore = epochBefore,
                clearEpochBefore = clearEpochBefore,
            )
            return Result.success(Unit)
        }

        val fallbackBaseline = if (latest.pendingRemovedTrackIds.isEmpty() && latest.pendingAddedTrackIds.isEmpty()) {
            latest.tracks
        } else {
            latest.tracks.filterNot {
                it.id in latest.pendingRemovedTrackIds || it.id in latest.pendingAddedTrackIds
            }
        }
        val fallbackBaselineTotal = latest.serverTotalTracks.takeIf { it > 0 } ?: fallbackBaseline.size
        val merged = tryIncrementalHeadMerge(
            existing = fallbackBaseline,
            existingServerTotal = fallbackBaselineTotal,
            page1 = page1.items,
            newServerTotal = reported,
        )
        if (merged != null && localMutationEpoch == epochBefore) {
            commitSnapshot(
                tracks = merged,
                playlists = playlists,
                albums = albums,
                totalTracks = maxOf(reported, merged.size),
                revision = null,
                hasCompleteSync = true,
                epochBefore = epochBefore,
                clearEpochBefore = clearEpochBefore,
            )
            return Result.success(Unit)
        }

        if (clearEpoch != clearEpochBefore) return Result.success(Unit)
        if (localMutationEpoch == epochBefore) {
            _state.update {
                it.copy(
                    playlists = playlists,
                    albums = albums,
                    isSyncing = latest.tracks.isEmpty(),
                    syncError = null,
                )
            }
        }
        val pageResult = paginateAllTracks(api, hasCachedTracks = latest.tracks.isNotEmpty(), firstPage = page1)
        commitSnapshot(
            tracks = pageResult.tracks,
            playlists = playlists,
            albums = albums,
            totalTracks = maxOf(pageResult.reportedTotal, pageResult.tracks.size),
            revision = null,
            hasCompleteSync = true,
            epochBefore = epochBefore,
            clearEpochBefore = clearEpochBefore,
        )
        return Result.success(Unit)
    }

    private suspend fun fetchCollections(api: KwhaleApi): Pair<List<ApiPlaylist>, List<ApiAlbum>> = coroutineScope {
        val playlistsDeferred = async {
            fetchAllPages { cursor ->
                api.libraryPlaylists(cursor = cursor, limit = PAGE_SIZE).let { it.items to it.nextCursor }
            }.distinctBy { it.id }
        }
        val albumsDeferred = async {
            fetchAllPages { cursor ->
                api.libraryAlbums(cursor = cursor, limit = PAGE_SIZE).let { it.items to it.nextCursor }
            }.distinctBy { it.id }
        }
        playlistsDeferred.await() to albumsDeferred.await()
    }

    private data class PaginatedTracksResult(
        val tracks: List<ApiTrack>,
        val reportedTotal: Int,
    )

    private suspend fun paginateAllTracks(
        api: KwhaleApi,
        hasCachedTracks: Boolean,
        firstPage: TracksPage? = null,
    ): PaginatedTracksResult {
        val collected = mutableListOf<ApiTrack>()
        val seenIds = HashSet<String>(512)
        var cursor: String? = null
        var reportedTotal = 0
        var pageNum = 0
        var current = firstPage

        while (true) {
            val page = current ?: api.libraryTracks(cursor = cursor, limit = PAGE_SIZE, sort = "default")
            current = null
            pageNum += 1
            page.total?.let { reportedTotal = maxOf(reportedTotal, it) }
            for (track in page.items) {
                if (seenIds.add(track.id)) {
                    collected.add(track)
                }
            }
            if (!hasCachedTracks && collected.isNotEmpty() && (pageNum == 1 || pageNum % 10 == 0)) {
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
        }
        return PaginatedTracksResult(tracks = collected.toList(), reportedTotal = reportedTotal)
    }

    private fun commitSnapshot(
        tracks: List<ApiTrack>,
        playlists: List<ApiPlaylist>,
        albums: List<ApiAlbum>,
        totalTracks: Int,
        revision: LibraryRevision?,
        hasCompleteSync: Boolean,
        epochBefore: Long,
        clearEpochBefore: Long,
    ): Boolean {
        if (clearEpoch != clearEpochBefore) return false
        if (localMutationEpoch != epochBefore) {
            _state.update {
                it.copy(
                    tracksStale = true,
                    collectionsStale = true,
                    lastCheckedAtMs = 0L,
                    isSyncing = false,
                    isInitialLoading = false,
                )
            }
            return false
        }
        val now = nowMs()
        val finalSnapshot = LibrarySnapshot(
            tracks = tracks,
            playlists = playlists,
            albums = albums,
            totalTracks = totalTracks,
            syncedAtMs = now,
            revision = revision?.revision,
            tracksRevision = revision?.tracksRevision,
            collectionsRevision = revision?.collectionsRevision,
            hasCompleteSync = hasCompleteSync,
        )
        store.writeSnapshot(finalSnapshot)
        _state.update {
            it.copy(
                tracks = tracks,
                playlists = playlists,
                albums = albums,
                totalTracks = totalTracks,
                serverTotalTracks = totalTracks,
                syncedAtMs = now,
                lastCheckedAtMs = now,
                revision = revision?.revision,
                tracksRevision = revision?.tracksRevision,
                collectionsRevision = revision?.collectionsRevision,
                hasCompleteSync = hasCompleteSync,
                tracksStale = false,
                collectionsStale = false,
                pendingAddedTrackIds = emptySet(),
                pendingRemovedTrackIds = emptySet(),
                isInitialLoading = false,
                isSyncing = false,
                syncError = null,
            )
        }
        return true
    }

    fun markStale() {
        localMutationEpoch++
        _state.update {
            it.copy(
                syncedAtMs = 0L,
                lastCheckedAtMs = 0L,
                revision = null,
                tracksRevision = null,
                collectionsRevision = null,
                hasCompleteSync = false,
                tracksStale = true,
                collectionsStale = true,
            )
        }
    }

    fun markCollectionsStale() {
        localMutationEpoch++
        _state.update {
            it.copy(
                lastCheckedAtMs = 0L,
                collectionsRevision = null,
                collectionsStale = true,
            )
        }
    }

    fun clear() {
        localMutationEpoch++
        clearEpoch++
        activeSyncJob?.cancel()
        activeSyncJob = null
        preloaded = false
        loadedScopeKey = null
        lastReplacedPollMs = 0L
        _state.value = LibraryState(isInitialLoading = false)
    }

    fun onTrackUploaded(track: ApiTrack) {
        localMutationEpoch++
        _state.update { current ->
            val hadTrack = current.tracks.any { it.id == track.id }
            val merged = (listOf(track) + current.tracks.filterNot { it.id == track.id })
            val nextTotal = maxOf(current.totalTracks + 1, merged.size)
            val nextPendingAdded = if (!hadTrack) current.pendingAddedTrackIds + track.id else current.pendingAddedTrackIds
            val snapshot = LibrarySnapshot(
                tracks = merged,
                playlists = current.playlists,
                albums = current.albums,
                totalTracks = nextTotal,
                syncedAtMs = current.syncedAtMs,
                revision = null,
                tracksRevision = null,
                collectionsRevision = current.collectionsRevision,
                hasCompleteSync = current.hasCompleteSync,
            )
            store.writeSnapshot(snapshot)
            current.copy(
                tracks = merged,
                totalTracks = nextTotal,
                lastCheckedAtMs = 0L,
                revision = null,
                tracksRevision = null,
                pendingAddedTrackIds = nextPendingAdded,
                isInitialLoading = false,
            )
        }
    }

    fun onTrackLiked(track: ApiTrack?, remoteId: String, liked: Boolean) {
        localMutationEpoch++
        _state.update { current ->
            val hadTrack = current.tracks.any { it.id == remoteId }
            val updatedTracks = when {
                liked && hadTrack ->
                    current.tracks.map { if (it.id == remoteId) it.copy(isLiked = true, isDisliked = false) else it }
                liked && track != null ->
                    listOf(track.copy(isLiked = true, isDisliked = false)) + current.tracks
                else ->
                    current.tracks.map { if (it.id == remoteId) it.copy(isLiked = false) else it }
            }
            val nextPendingAdded = when {
                liked && !hadTrack && track != null -> current.pendingAddedTrackIds + remoteId
                !liked -> current.pendingAddedTrackIds - remoteId
                else -> current.pendingAddedTrackIds
            }
            val nextPendingRemoved = when {
                liked -> current.pendingRemovedTrackIds - remoteId
                hadTrack && remoteId !in current.pendingAddedTrackIds -> current.pendingRemovedTrackIds + remoteId
                else -> current.pendingRemovedTrackIds
            }
            val nextTotal = when {
                liked && !hadTrack && track != null -> maxOf(current.totalTracks + 1, updatedTracks.size)
                !liked && hadTrack && remoteId !in current.pendingRemovedTrackIds ->
                    (current.totalTracks - 1).coerceAtLeast(0)
                else -> current.totalTracks
            }
            val snapshot = LibrarySnapshot(
                tracks = updatedTracks,
                playlists = current.playlists,
                albums = current.albums,
                totalTracks = nextTotal,
                syncedAtMs = current.syncedAtMs,
                revision = null,
                tracksRevision = null,
                collectionsRevision = current.collectionsRevision,
                hasCompleteSync = current.hasCompleteSync,
            )
            store.writeSnapshot(snapshot)
            current.copy(
                tracks = updatedTracks,
                totalTracks = nextTotal,
                lastCheckedAtMs = 0L,
                revision = null,
                tracksRevision = null,
                pendingAddedTrackIds = nextPendingAdded,
                pendingRemovedTrackIds = nextPendingRemoved,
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
        const val DEFAULT_CHECK_COOLDOWN_MS = 60_000L
    }
}
