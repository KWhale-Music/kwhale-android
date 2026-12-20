package org.dueattendant149.kwhale

import android.app.Application
import android.provider.Settings
import androidx.glance.appwidget.updateAll
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.dueattendant149.kwhale.analytics.EventTracker
import org.dueattendant149.kwhale.data.ApiReactionGateway
import org.dueattendant149.kwhale.data.ContentCache
import org.dueattendant149.kwhale.data.LibraryRepository
import org.dueattendant149.kwhale.data.SearchSession
import org.dueattendant149.kwhale.data.toApiStub
import org.dueattendant149.kwhale.update.AppUpdater
import org.dueattendant149.kwhale.data.TrackReactionStore
import org.dueattendant149.kwhale.download.DownloadObserver
import org.dueattendant149.kwhale.download.DownloadQueueStore
import org.dueattendant149.kwhale.download.DownloadStore
import org.dueattendant149.kwhale.download.Downloads
import java.io.File
import org.dueattendant149.kwhale.network.ApiConfig
import org.dueattendant149.kwhale.network.ApiFactory
import org.dueattendant149.kwhale.network.HostPolicyInterceptor
import org.dueattendant149.kwhale.network.KwhaleApi
import org.dueattendant149.kwhale.network.model.Config
import org.dueattendant149.kwhale.player.Media3Player
import org.dueattendant149.kwhale.widget.PlayerSnapshotStore
import org.dueattendant149.kwhale.widget.PlayerWidget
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

    @Volatile
    var serverConfig: Config? = null
        private set

    val maxUploadBytes: Long
        get() = serverConfig?.limits?.maxUploadBytes?.takeIf { it > 0L } ?: (100L * 1024 * 1024)

    val searchSession: SearchSession = SearchSession()

    /** Session-scoped dedup set so Home carousel impressions emit once per app session. */
    val seenMixImpressions: MutableSet<String> = mutableSetOf()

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

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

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
        downloadQueue = DownloadQueueStore(File(filesDir, "download-queue-v1.json"))
        widgetSnapshot = PlayerSnapshotStore(this)
        initApiAndEvents(settings.apiBaseUrl)
        library = LibraryRepository(
            apiProvider = { api },
            cache = cache,
            scope = appScope,
        )
        cache.onLibraryInvalidated = { library.markStale() }
        cache.onCollectionsInvalidated = { library.markCollectionsStale() }
        player = Media3Player(this, appScope, downloads, events, settings, apiProvider = { api })
        downloadObserver = DownloadObserver(downloads, downloadQueue, appScope)
        reactions = TrackReactionStore(
            gateway = ApiReactionGateway(apiProvider = { api }, eventsProvider = { events }),
            scope = appScope,
            onPlayerTrackLiked = { id, liked -> player.updateTrackLiked(id, liked) },
            onTrackLikedChanged = { track, liked ->
                val rid = track.remoteId
                if (!rid.isNullOrBlank()) {
                    library.onTrackLiked(track.toApiStub(), rid, liked)
                    if (liked && settings.autoDownloadLikes) {
                        Downloads.enqueue(this, track)
                    }
                }
            },
        )

        appScope.launch {
            player.state
                .map { Triple(it.current, it.isPlaying, it.current?.coverUrl) }
                .distinctUntilChanged()
                .collect { (track, isPlaying, _) ->
                    if (track != null) {
                        widgetSnapshot.save(track, isPlaying)
                    } else {
                        // Keep the last track visible on the widget, just paused.
                        widgetSnapshot.setPlaying(false)
                    }
                    runCatching { PlayerWidget.syncAll(this@KwhaleApp) }
                }
        }
    }

    fun reconfigureApi(newBaseUrl: String) {
        settings.apiBaseUrl = newBaseUrl
        library.clear()
        cache.clearAll()
        initApiAndEvents(settings.apiBaseUrl)
    }

    fun syncCacheUserScope() {
        val uid = api.tokenStore.load()?.user?.id?.takeIf { it.isNotBlank() }
        cache.userScope = if (uid != null) "u$uid" else "anon"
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
            runCatching { api.config() }.onSuccess { cfg -> serverConfig = cfg }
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
        events = EventTracker(api, appScope, filesDir)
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
