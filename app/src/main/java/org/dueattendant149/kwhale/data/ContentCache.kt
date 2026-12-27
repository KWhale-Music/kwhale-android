package org.dueattendant149.kwhale.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Small disk cache for screen payloads.
 *
 * Tab switches dispose the composition and the old code refetched everything,
 * which looked like lag. Screens now render the last snapshot immediately and
 * refresh in the background; only a cold start shows a skeleton.
 *
 * Files live in filesDir/ui-cache and are versioned by key ("home-v1").
 * Writes use unique temp files and per-key + global epochs so stale writes
 * cannot overwrite newer values or resurrect invalidated/cleared data.
 */
class ContentCache(
    private val dir: File,
    private val writeDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) {

    constructor(context: Context) : this(File(context.filesDir, "ui-cache"))

    init {
        dir.mkdirs()
    }

    private val scope = CoroutineScope(SupervisorJob() + writeDispatcher)
    private val memory = mutableMapOf<String, Any?>()
    private val keyLocks = ConcurrentHashMap<String, Any>()
    private val keyEpochs = ConcurrentHashMap<String, AtomicLong>()
    private val globalEpoch = AtomicLong(0L)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun lockFor(scoped: String): Any = keyLocks.computeIfAbsent(scoped) { Any() }

    private fun epochFor(scoped: String): AtomicLong =
        keyEpochs.computeIfAbsent(scoped) { AtomicLong(0L) }

    @Volatile
    var userScope: String = "anon"
        set(value) {
            val clean = value.trim().ifBlank { "anon" }
            if (field != clean) {
                field = clean
            }
        }

    private fun scopedKey(key: String): String = "${userScope}__$key"

    @Suppress("UNCHECKED_CAST")
    fun <T> read(key: String, serializer: KSerializer<T>): T? {
        val scoped = scopedKey(key)
        synchronized(memory) {
            if (memory.containsKey(scoped)) return memory[scoped] as T?
        }
        return runCatching {
            val file = file(scoped)
            if (!file.isFile) return null
            json.decodeFromString(serializer, file.readText()).also {
                synchronized(memory) { memory[scoped] = it }
            }
        }.getOrNull()
    }

    fun <T> write(key: String, serializer: KSerializer<T>, value: T) {
        val scoped = scopedKey(key)
        val expectedGlobal = globalEpoch.get()
        val expectedKey = epochFor(scoped).incrementAndGet()
        val encoded = runCatching { json.encodeToString(serializer, value) }
            .onFailure { t -> runCatching { android.util.Log.w("KWhaleCache", "encode failed for $scoped: ${t.message}") } }
            .getOrNull() ?: return
        synchronized(memory) { memory[scoped] = value }
        scope.launch {
            val target = file(scoped)
            val tmp = File(dir, "${target.name}.${UUID.randomUUID()}.tmp")
            try {
                if (globalEpoch.get() != expectedGlobal || epochFor(scoped).get() != expectedKey) return@launch
                tmp.writeText(encoded)
                synchronized(lockFor(scoped)) {
                    if (globalEpoch.get() != expectedGlobal || epochFor(scoped).get() != expectedKey) {
                        tmp.delete()
                        return@launch
                    }
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                }
            } catch (t: Throwable) {
                tmp.delete()
                runCatching { android.util.Log.w("KWhaleCache", "write failed for $scoped: ${t.message}") }
            }
        }
    }

    fun isFresh(key: String, ttlMs: Long): Boolean {
        val file = file(scopedKey(key))
        return file.isFile && System.currentTimeMillis() - file.lastModified() < ttlMs
    }

    @Volatile
    var onLibraryInvalidated: (() -> Unit)? = null

    @Volatile
    var onCollectionsInvalidated: (() -> Unit)? = null

    fun invalidate(key: String) {
        val scoped = scopedKey(key)
        synchronized(lockFor(scoped)) {
            epochFor(scoped).incrementAndGet()
            synchronized(memory) { memory.remove(scoped) }
            file(scoped).delete()
        }
    }

    fun invalidateHome() = invalidate(HOME)
    fun invalidateLibrary() {
        invalidate(LIBRARY)
        onLibraryInvalidated?.invoke()
    }
    fun invalidateCollections() {
        onCollectionsInvalidated?.invoke()
    }
    fun invalidateProfile() = invalidate(PROFILE)
    fun invalidateSearchBootstrap() = invalidate(SEARCH_BOOTSTRAP)

    fun invalidateCollection(kind: String, id: String) =
        invalidate(collection(kind, id))

    fun invalidateArtist(id: String) = invalidate(artist(id))

    fun clearAll() {
        globalEpoch.incrementAndGet()
        synchronized(memory) { memory.clear() }
        dir.listFiles()?.forEach { it.delete() }
        onLibraryInvalidated?.invoke()
        onCollectionsInvalidated?.invoke()
    }

    private fun file(scoped: String) = File(dir, "$scoped.json")

    companion object {
        const val HOME = "home-v1"
        const val LIBRARY = "library-v1"
        const val PROFILE = "profile-v1"
        const val SEARCH_BOOTSTRAP = "search-bootstrap-v1"

        fun collection(kind: String, id: String) = "collection-v1-$kind-$id"
        fun artist(id: String) = "artist-v1-$id"
    }
}
