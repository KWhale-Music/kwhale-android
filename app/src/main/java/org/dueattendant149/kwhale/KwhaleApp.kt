package org.dueattendant149.kwhale

import android.app.Application
import android.provider.Settings
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.dueattendant149.kwhale.analytics.EventTracker
import org.dueattendant149.kwhale.data.ApiReactionGateway
import org.dueattendant149.kwhale.data.ContentCache
import org.dueattendant149.kwhale.data.LibraryRepository
import org.dueattendant149.kwhale.data.ReplacedTrackStore
import org.dueattendant149.kwhale.data.SearchSession
import org.dueattendant149.kwhale.data.toApiStub
import org.dueattendant149.kwhale.update.AppUpdater
import org.dueattendant149.kwhale.data.TrackReactionStore
import org.dueattendant149.kwhale.download.DownloadObserver
import org.dueattendant149.kwhale.download.DownloadQueueStore
import org.dueattendant149.kwhale.download.DownloadStore
import org.dueattendant149.kwhale.download.Downloads
import org.dueattendant149.kwhale.download.normalizeServerOrigin
import org.dueattendant149.kwhale.model.Track
import java.io.File
import org.dueattendant149.kwhale.network.ApiConfig
import org.dueattendant149.kwhale.network.ApiFactory
import org.dueattendant149.kwhale.network.HostPolicyInterceptor
import org.dueattendant149.kwhale.network.KwhaleApi
import org.dueattendant149.kwhale.network.model.Config
import org.dueattendant149.kwhale.network.model.ReplacedTrackEntry
import org.dueattendant149.kwhale.network.model.Session
import org.dueattendant149.kwhale.player.Media3Player
import org.dueattendant149.kwhale.player.PlaybackCache
import org.dueattendant149.kwhale.util.suspendRunCatching
import org.dueattendant149.kwhale.widget.PlayerSnapshotStore
import java.util.Collections
import java.util.UUID

class KwhaleApp : Application() {

    lateinit var settings: SettingsStore
        private set

    lateinit var player: Media3Player
        private set

    lateinit var downloads: DownloadStore
        private set

    lateinit var downloadQueue: DownloadQueueStore
        private set

    lateinit var downloadObserver: DownloadObserver
        private set

    lateinit var library: LibraryRepository
        private set

    lateinit var reactions: TrackReactionStore
        private set

    lateinit var events: EventTracker
        private set

    lateinit var api: KwhaleApi
        private set

    lateinit var cache: ContentCache
        private set

    private val _serverConfig = MutableStateFlow<Config?>(null)
    val serverConfigFlow: StateFlow<Config?> = _serverConfig.asStateFlow()

    val serverConfig: Config?
        get() = _serverConfig.value

    val maxUploadBytes: Long
        get() = serverConfig?.limits?.maxUploadBytes?.takeIf { it > 0L } ?: (100L * 1024 * 1024)

    val eventBatchSize: Int
        get() = serverConfig?.limits?.eventBatchSize?.takeIf { it in 1..200 } ?: 50

    val searchSession: SearchSession = SearchSession()

    /** Session-scoped dedup set so Home carousel impressions emit once per app session. */
    val seenMixImpressions: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    val updater: AppUpdater by lazy {
        AppUpdater(
            fetchLatest = { api.appReleaseLatest() },
            downloadApk = { target, onProgress -> api.downloadAppRelease(target, onProgress) },
            scope = appScope,
            currentVersionCode = { BuildConfig.VERSION_CODE },
        )
    }

    lateinit var widgetSnapshot: PlayerSnapshotStore
        private set

    lateinit var replacedTracks: ReplacedTrackStore
        private set

    @Volatile
    var mediaConfigEpoch: Long = 0L
        private set

    @Volatile
    var onCacheLimitChanged: (() -> Unit)? = null

    private val _collectionMutations = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val collectionMutations: SharedFlow<String> = _collectionMutations.asSharedFlow()

    fun notifyPlaylistMutated(playlistId: String) {
        if (::cache.isInitialized) {
            cache.invalidateCollection("playlist", playlistId)
            cache.invalidateCollections()
        }
        _collectionMutations.tryEmit(playlistId)
    }

    fun applyPrefetchEnabled(enabled: Boolean) {
        settings.prefetchEnabled = enabled
        onCacheLimitChanged?.invoke()
    }

    private val scopeEpoch = java.util.concurrent.atomic.AtomicLong(0L)

    internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN && ::events.isInitialized) {
            events.flushNow()
        }
    }

    override fun onCreate() {
        super.onCreate()
        cache = ContentCache(this)
        settings = SettingsStore(this)
        downloads = DownloadStore(this)
        downloads.setActiveOrigin(settings.apiBaseUrl)
        downloadQueue = DownloadQueueStore(
            queueFile = File(filesDir, "download-queue-v1.json"),
            deferLoad = true,
            initialOrigin = settings.apiBaseUrl,
        )
        downloadQueue.hydrateAsync(appScope) {
            if (downloadQueue.pendingCount() > 0) {
                Downloads.ensureWorkerRunning(this)
            }
        }
        widgetSnapshot = PlayerSnapshotStore(this)
        replacedTracks = ReplacedTrackStore(this)
        initApiAndEvents(settings.apiBaseUrl)
        library = LibraryRepository(
            apiProvider = { api },
            cache = cache,
            scope = appScope,
            onTracksReplaced = { entries -> handleReplacedTracks(entries) },
        )
        cache.onLibraryInvalidated = { library.markStale() }
        cache.onCollectionsInvalidated = { library.markCollectionsStale() }
        player = Media3Player(
            context = this,
            scope = appScope,
            downloads = downloads,
            eventsProvider = { events },
            settings = settings,
            apiProvider = { api },
        )
        downloadObserver = DownloadObserver(downloads, downloadQueue, appScope)
        reactions = TrackReactionStore(
            gateway = ApiReactionGateway(apiProvider = { api }, eventsProvider = { events }),
            scope = appScope,
            onPlayerTrackLiked = { id, liked -> player.updateTrackLiked(id, liked) },
            onTrackLikedChanged = { track, liked ->
                val rid = track.remoteId
                if (!rid.isNullOrBlank()) {
                    library.onTrackLiked(track.toApiStub(), rid, liked)
                    if (settings.autoDownloadLikes) {
                        if (liked) {
                            Downloads.enqueue(this, track)
                        } else {
                            Downloads.cancel(this, rid)
                            downloads.remove(rid)
                        }
                    }
                }
            },
        )

        // Widget snapshot & updates are owned solely by PlaybackService's ExoPlayer listener
        // (running in serviceScope) — no duplicate writer from Application/UI player state.
    }

    /**
     * Handle `replacedTracks` from `/library/revision`:
     *  1) persist 14-day X-Bypass-Edge TTL + pending-local markers first;
     *  2) evict streaming PlaybackCache entries (`evictTrack`);
     *  3) quietly re-enqueue offline downloads with `replaceExisting=true` and Edge bypass;
     *  4) advance `lastHandledReplaceAt` watermark last (crash-safe & idempotent).
     */
    private suspend fun handleReplacedTracks(entries: List<ReplacedTrackEntry>) {
        val fresh = replacedTracks.filterUnseen(entries)
        if (fresh.isEmpty()) return

        val offlineTracks = withContext(Dispatchers.IO) {
            fresh.mapNotNull { e ->
                val d = downloads.get(e.trackId)?.takeIf { it.file().exists() } ?: return@mapNotNull null
                e.trackId to Track(
                    id = d.remoteId.toLongOrNull() ?: d.remoteId.hashCode().toLong(),
                    title = d.title,
                    artist = d.artist,
                    // Intentional version replacement may change duration (e.g. slowed -> original).
                    durationSec = 0,
                    streamUrl = d.streamUrl,
                    coverUrl = d.coverUrl,
                    remoteId = d.remoteId,
                )
            }
        }
        val offlineIds = offlineTracks.map { it.first }.toSet()
        replacedTracks.prepareReplacements(fresh, offlineRemoteIds = offlineIds)

        val origin = normalizeServerOrigin(api.config.baseUrl)
        val cacheRequired = settings.cacheLimitMb > 0
        val pc = if (cacheRequired) {
            withContext(Dispatchers.IO) {
                runCatching { PlaybackCache.get(this@KwhaleApp, settings.cacheLimitMb) }.getOrNull()
            }
        } else {
            PlaybackCache.getOrNull()
        }
        val offlineById = offlineTracks.toMap()
        val contiguousHandled = mutableListOf<ReplacedTrackEntry>()
        for (e in fresh) {
            val evictOk = when {
                cacheRequired && pc == null -> false
                pc != null -> withContext(Dispatchers.IO) { pc.evictTrack(e.trackId, origin) }
                else -> true
            }
            val offlineTrack = offlineById[e.trackId]
            val enqueueOk = if (offlineTrack != null) {
                runCatching { Downloads.enqueue(this@KwhaleApp, offlineTrack, replaceExisting = true) }.isSuccess
            } else {
                true
            }
            if (evictOk && enqueueOk) {
                contiguousHandled.add(e)
            } else {
                break
            }
        }

        replacedTracks.markHandled(contiguousHandled)
    }

    fun applyCacheLimit(mb: Int) {
        settings.cacheLimitMb = mb
        if (mb > 0) {
            appScope.launch(Dispatchers.IO) {
                PlaybackCache.applyLimit(this@KwhaleApp, mb)
            }
        }
        onCacheLimitChanged?.invoke()
    }

    fun clearSessionData() {
        if (::reactions.isInitialized) reactions.clear()
        searchSession.clear()
        if (::events.isInitialized) events.clearPendingAndReset()
        if (::library.isInitialized) library.clear()
        if (::cache.isInitialized) cache.clearAll()
        seenMixImpressions.clear()
        if (::replacedTracks.isInitialized) replacedTracks.clear()
        if (::widgetSnapshot.isInitialized) widgetSnapshot.clear()
    }

    fun reconfigureApi(newBaseUrl: String) {
        val prevOrigin = normalizeServerOrigin(settings.apiBaseUrl)
        val nextOrigin = normalizeServerOrigin(newBaseUrl)
        if (::events.isInitialized) {
            events.clearPendingAndReset()
            events.close()
        }
        if (::api.isInitialized) {
            api.close()
        }
        _serverConfig.value = null
        settings.apiBaseUrl = newBaseUrl
        if (prevOrigin != nextOrigin) {
            downloads.setActiveOrigin(newBaseUrl)
            downloadQueue.setActiveOrigin(newBaseUrl)
        }
        clearSessionData()
        mediaConfigEpoch++
        initApiAndEvents(settings.apiBaseUrl)
    }

    fun syncCacheUserScopeFromSession(session: Session?) {
        scopeEpoch.incrementAndGet()
        val uid = session?.user?.id?.takeIf { it.isNotBlank() }
        val nextScope = if (uid != null) "u$uid" else "anon"
        val changed = cache.userScope != nextScope
        settings.lastUserId = uid
        cache.userScope = nextScope
        if (changed && ::library.isInitialized) {
            appScope.launch { library.preloadFromDisk() }
        }
    }

    fun syncCacheUserScope() {
        // Use the non-secret cached user id immediately so Application.onCreate() never
        // blocks the main thread on Android Keystore IPC; reconcile asynchronously on IO.
        val epoch = scopeEpoch.incrementAndGet()
        val cachedUid = settings.lastUserId
        cache.userScope = if (cachedUid != null) "u$cachedUid" else "anon"
        val currentApi = api
        appScope.launch(Dispatchers.IO) {
            val uid = runCatching { currentApi.tokenStore.load()?.user?.id?.takeIf { it.isNotBlank() } }.getOrNull()
            if (scopeEpoch.get() != epoch || api !== currentApi) return@launch
            val nextScope = if (uid != null) "u$uid" else "anon"
            val changed = cache.userScope != nextScope
            if (uid != settings.lastUserId || changed) {
                settings.lastUserId = uid
                cache.userScope = nextScope
                if (changed && ::library.isInitialized) {
                    library.preloadFromDisk()
                }
            }
        }
    }

    private fun initApiAndEvents(baseUrl: String) {
        api = ApiFactory.create(
            context = this,
            config = ApiConfig(
                baseUrl = baseUrl,
                clientVersion = BuildConfig.VERSION_NAME,
                deviceId = deviceId(),
            ),
        )
        syncCacheUserScope()
        appScope.launch {
            suspendRunCatching { api.config() }.onSuccess { cfg -> _serverConfig.value = cfg }
        }
        Coil.setImageLoader(
            ImageLoader.Builder(this)
                .okHttpClient {
                    val negCooldown = java.util.Collections.synchronizedMap(
                        object : LinkedHashMap<String, Long>(128, 0.75f, true) {
                            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
                                size > 512
                        },
                    )
                    api.newImageHttpClientBuilder()
                        .addInterceptor { chain ->
                            val req = chain.request()
                            val urlKey = req.url.toString()
                            val now = System.currentTimeMillis()
                            val blockedUntil = negCooldown[urlKey]
                            if (blockedUntil != null && blockedUntil > now) {
                                return@addInterceptor okhttp3.Response.Builder()
                                    .request(req)
                                    .protocol(okhttp3.Protocol.HTTP_1_1)
                                    .code(502)
                                    .message("Cover negative cooldown")
                                    .body(okhttp3.ResponseBody.create(null, ByteArray(0)))
                                    .build()
                            }
                            val resp = chain.proceed(req)
                            if (resp.code == 404 || resp.code == 502) {
                                negCooldown[urlKey] = now + 120_000L
                            } else if (resp.isSuccessful) {
                                negCooldown.remove(urlKey)
                            }
                            resp
                        }
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("image_cache"))
                        .maxSizeBytes(256L * 1024 * 1024)
                        .build()
                }
                .build(),
        )
        events = EventTracker(
            api = api,
            scope = appScope,
            storageDir = filesDir,
            batchSizeProvider = { eventBatchSize },
        )
    }

    private fun deviceId(): String {
        val androidId = runCatching {
            Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()
        return androidId
            ?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }
            ?: UUID.randomUUID().toString()
    }
}
