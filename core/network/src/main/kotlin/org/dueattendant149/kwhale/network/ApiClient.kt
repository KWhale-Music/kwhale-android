package org.dueattendant149.kwhale.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.dueattendant149.kwhale.network.model.AuthResponse
import org.dueattendant149.kwhale.network.model.Problem
import org.dueattendant149.kwhale.network.model.RefreshRequest
import org.dueattendant149.kwhale.network.model.Session
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

class ApiClient(
    val config: ApiConfig,
    val tokenStore: TokenStore,
    val json: Json,
) {

    private val sharedConnectionPool = ConnectionPool(10, 5, TimeUnit.MINUTES)

    private val apiDispatcher = Dispatcher().apply {
        maxRequests = 32
        maxRequestsPerHost = 12
    }

    private val imageDispatcher = Dispatcher().apply {
        maxRequests = 24
        maxRequestsPerHost = 8
    }

    private val mediaDispatcher = Dispatcher().apply {
        maxRequests = 16
        maxRequestsPerHost = 6
    }

    private val plainClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(sharedConnectionPool)
        .dispatcher(apiDispatcher)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(HostPolicyInterceptor(config.baseHost))
        .build()

    private val authenticatedClient: OkHttpClient = plainClient.newBuilder()
        .addInterceptor(
            AuthInterceptor(
                tokenStore = tokenStore,
                refresh = { stale -> refreshSession(stale) },
                apiHost = config.baseHost,
            ),
        )
        .build()

    private val uploadClient: OkHttpClient = authenticatedClient.newBuilder()
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val refreshLock = Any()
    private val sessionLock = Any()

    @Volatile
    private var sessionEpoch = 0L

    fun saveSession(session: Session) {
        synchronized(sessionLock) {
            sessionEpoch++
            tokenStore.save(session)
        }
    }

    fun clearSession() {
        synchronized(sessionLock) {
            sessionEpoch++
            tokenStore.clear()
        }
    }

    /** Separate dispatcher so cold covers never starve API/search requests. */
    fun imageClientBuilder(): OkHttpClient.Builder = plainClient.newBuilder()
        .dispatcher(imageDispatcher)

    /** Separate dispatcher and longer read timeouts for audio streaming. */
    fun mediaClientBuilder(): OkHttpClient.Builder = plainClient.newBuilder()
        .dispatcher(mediaDispatcher)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)

    /** Release connection pool and dispatcher executors when reconfiguring the API client. */
    fun close() {
        runCatching { apiDispatcher.cancelAll() }
        runCatching { imageDispatcher.cancelAll() }
        runCatching { mediaDispatcher.cancelAll() }
        runCatching { sharedConnectionPool.evictAll() }
        runCatching { apiDispatcher.executorService.shutdown() }
        runCatching { imageDispatcher.executorService.shutdown() }
        runCatching { mediaDispatcher.executorService.shutdown() }
    }

    suspend fun <T> get(
        path: String,
        serializer: KSerializer<T>,
        query: Map<String, String?> = emptyMap(),
    ): T = executeWithRetry(authenticatedClient, buildRequest("GET", path, null, query), serializer)

    suspend fun <T> post(
        path: String,
        body: String?,
        serializer: KSerializer<T>,
        query: Map<String, String?> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ): T = execute(authenticatedClient, buildRequest("POST", path, body, query, headers), serializer)

    suspend fun <T> put(
        path: String,
        body: String?,
        serializer: KSerializer<T>,
        query: Map<String, String?> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ): T = execute(authenticatedClient, buildRequest("PUT", path, body, query, headers), serializer)

    suspend fun <T> patch(
        path: String,
        body: String?,
        serializer: KSerializer<T>,
        query: Map<String, String?> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ): T = execute(authenticatedClient, buildRequest("PATCH", path, body, query, headers), serializer)

    suspend fun <T> postMultipart(
        path: String,
        file: File,
        mimeType: String,
        formFields: Map<String, String?>,
        serializer: KSerializer<T>,
        headers: Map<String, String> = emptyMap(),
    ): T {
        val url = config.normalizedBaseUrl.toHttpUrl().newBuilder()
            .addPathSegments(path.trimStart('/'))
            .build()
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                file.name,
                file.asRequestBody(mimeType.toMediaType()),
            )
            .apply {
                formFields.forEach { (k, v) ->
                    if (!v.isNullOrBlank()) addFormDataPart(k, v)
                }
            }
            .build()
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("X-Client-Version", config.clientVersion)
            .header("X-Device-Id", config.deviceId)
            .header("X-Request-Id", UUID.randomUUID().toString())
        headers.forEach { (k, v) -> builder.header(k, v) }
        val request = builder.post(multipart).build()
        return execute(uploadClient, request, serializer)
    }

    /**
     * Download a binary payload (APK) to [target] with progress callbacks.
     * Authenticated, single-origin, streamed to disk — never held in memory.
     */
    suspend fun downloadTo(
        path: String,
        target: File,
        onProgress: ((bytesRead: Long, total: Long) -> Unit)? = null,
    ): File = withContext(Dispatchers.IO) {
        val request = buildRequest("GET", path, null, emptyMap())
        authenticatedClient.newCall(request).awaitResponse().use { response ->
            if (!response.isSuccessful) {
                throw problem(response.code, response.body?.string().orEmpty(), response.header(HEADER_RESPONSE_TIME))
            }
            val body = response.body ?: throw ApiException(502, null, "пустой ответ")
            val total = body.contentLength()
            val tmp = File(target.parentFile, "${target.name}.part")
            tmp.outputStream().use { out ->
                var read = 0L
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        read += n
                        onProgress?.invoke(read, total)
                    }
                }
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    try {
                        tmp.copyTo(target, overwrite = true)
                    } finally {
                        tmp.delete()
                    }
                }
            }
            if (!target.isFile || target.length() == 0L) {
                throw IOException("Не удалось сохранить загруженный файл: ${target.name}")
            }
            target
        }
    }

    suspend fun postUnit(
        path: String,
        body: String? = null,
        query: Map<String, String?> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ) = executeUnit(authenticatedClient, buildRequest("POST", path, body, query, headers))

    suspend fun putUnit(
        path: String,
        body: String? = null,
        query: Map<String, String?> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ) = executeUnit(authenticatedClient, buildRequest("PUT", path, body, query, headers))

    suspend fun deleteUnit(
        path: String,
        query: Map<String, String?> = emptyMap(),
    ) = executeUnit(authenticatedClient, buildRequest("DELETE", path, null, query))

    suspend fun download(
        path: String,
        destination: File,
        onProgress: (downloaded: Long, total: Long?) -> Unit = { _, _ -> },
        query: Map<String, String?> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ): String? = withContext(Dispatchers.IO) {
        val request = buildRequest("GET", path, null, query, headers)
        authenticatedClient.newCall(request).awaitResponse().use { response ->
            if (!response.isSuccessful) {
                throw problem(response.code, response.body?.string().orEmpty(), response.header(HEADER_RESPONSE_TIME))
            }
            val body = response.body ?: throw IOException("Empty download body")
            val contentType = response.header("Content-Type")
            val total = body.contentLength().takeIf { it > 0L }
            destination.parentFile?.mkdirs()
            body.byteStream().use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        onProgress(copied, total)
                    }
                }
            }
            contentType
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun <T> executeWithRetry(
        client: OkHttpClient,
        request: Request,
        serializer: KSerializer<T>,
    ): T = withContext(Dispatchers.IO) {
        var attempt = 0
        var ioAttempts = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val response = try {
                client.newCall(request).awaitResponse()
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (ioAttempts < MAX_IO_RETRIES) {
                    val waitMs = IO_RETRY_DELAYS_MS[ioAttempts]
                    ioAttempts += 1
                    delay(waitMs)
                    continue
                }
                throw e
            }
            response.use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body ?: throw ApiException(502, null, "пустой ответ", resp.header(HEADER_RESPONSE_TIME))
                    return@withContext json.decodeFromStream(serializer, body.byteStream())
                }
                val retryableStatus = resp.code == 429 || resp.code == 503
                if (retryableStatus && attempt < MAX_GET_RETRIES) {
                    val waitMs = parseRetryAfterMs(resp.header("Retry-After"))
                        ?: ((BASE_RETRY_DELAY_MS shl attempt) + Random.nextLong(0L, RETRY_JITTER_MS))
                    attempt += 1
                    resp.close()
                    delay(waitMs)
                } else {
                    val text = resp.body?.string().orEmpty()
                    throw problem(resp.code, text, resp.header(HEADER_RESPONSE_TIME))
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun <T> execute(
        client: OkHttpClient,
        request: Request,
        serializer: KSerializer<T>,
    ): T = withContext(Dispatchers.IO) {
        client.newCall(request).awaitResponse().use { response ->
            if (!response.isSuccessful) {
                val text = response.body?.string().orEmpty()
                throw problem(response.code, text, response.header(HEADER_RESPONSE_TIME))
            }
            val body = response.body ?: throw ApiException(502, null, "пустой ответ", response.header(HEADER_RESPONSE_TIME))
            json.decodeFromStream(serializer, body.byteStream())
        }
    }

    private suspend fun executeUnit(
        client: OkHttpClient,
        request: Request,
    ): Unit = withContext(Dispatchers.IO) {
        client.newCall(request).awaitResponse().use { response ->
            if (!response.isSuccessful) {
                val text = response.body?.string().orEmpty()
                throw problem(response.code, text, response.header(HEADER_RESPONSE_TIME))
            }
        }
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response)
                    } else {
                        response.close()
                    }
                }
            },
        )
    }

    private fun parseRetryAfterMs(header: String?): Long? {
        val seconds = header?.trim()?.toLongOrNull() ?: return null
        return (seconds * 1_000L).coerceIn(MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS)
    }

    private fun problem(statusCode: Int, text: String, responseTime: String? = null): ApiException {
        val problem = runCatching { json.decodeFromString(Problem.serializer(), text) }.getOrNull()
        val message = problem?.detail
            ?: problem?.title
            ?: if (statusCode == 413) {
                "Файл слишком большой для загрузки на сервер (HTTP 413)"
            } else {
                "HTTP $statusCode"
            }
        return ApiException(statusCode, problem, message, responseTime)
    }

    private fun buildRequest(
        method: String,
        path: String,
        body: String?,
        query: Map<String, String?>,
        headers: Map<String, String> = emptyMap(),
    ): Request {
        val url = config.normalizedBaseUrl.toHttpUrl().newBuilder()
            .addPathSegments(path.trimStart('/'))
            .apply {
                query.forEach { (key, value) ->
                    if (value != null) addQueryParameter(key, value)
                }
            }
            .build()

        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("X-Client-Version", config.clientVersion)
            .header("X-Device-Id", config.deviceId)
            .header("X-Request-Id", UUID.randomUUID().toString())
        headers.forEach { (k, v) -> builder.header(k, v) }

        return when (method) {
            "GET", "DELETE" -> builder.method(method, null).build()
            else -> builder.method(
                method,
                (body ?: "").toRequestBody(JSON_MEDIA_TYPE),
            ).build()
        }
    }

    /**
     * Single-flight refresh shared by the OkHttp [AuthInterceptor] and the
     * ExoPlayer data source. [staleAccessToken] is the token whose request just
     * got a 401: if another caller has already rotated the session, return the
     * new one instead of burning the (now revoked) refresh token again. The
     * server revokes the old refresh token on every rotation, so two blind
     * refreshes would log the user out.
     */
    fun refreshSession(staleAccessToken: String? = null): Session? = synchronized(refreshLock) {
        val current = tokenStore.load()
        if (current != null && staleAccessToken != null && current.accessToken != staleAccessToken) {
            current
        } else {
            refreshBlocking()
        }
    }

    /** Proactively refresh the JWT when close to expiry so media requests avoid 401 stalls. */
    fun ensureFreshSession(minTtlSec: Long = 60L): Session? = synchronized(refreshLock) {
        val current = tokenStore.load() ?: return null
        val nowEpochSec = System.currentTimeMillis() / 1000L
        if (current.expiresAtEpochSec - nowEpochSec > minTtlSec) {
            return current
        }
        refreshBlocking() ?: current
    }

    private fun refreshBlocking(): Session? {
        val (current, expectedEpoch) = synchronized(sessionLock) {
            tokenStore.load() to sessionEpoch
        }
        if (current == null) return null
        val body = json.encodeToString(RefreshRequest.serializer(), RefreshRequest(current.refreshToken))
        val request = buildRequest("POST", "/auth/refresh", body, emptyMap())
        return try {
            plainClient.newCall(request).execute().use { response ->
                when {
                    // Refresh token invalid/revoked: the session is genuinely over.
                    response.code == 401 || response.code == 403 -> {
                        synchronized(sessionLock) {
                            if (sessionEpoch == expectedEpoch) {
                                tokenStore.clear()
                            }
                        }
                        null
                    }
                    // Transient server failure (5xx/429/...): keep the stored session.
                    !response.isSuccessful -> null
                    else -> {
                        val text = response.body?.string().orEmpty()
                        val auth = json.decodeFromString(AuthResponse.serializer(), text)
                        val session = auth.toSession()
                        synchronized(sessionLock) {
                            if (sessionEpoch != expectedEpoch) return null
                            tokenStore.save(session)
                        }
                        session
                    }
                }
            }
        } catch (_: IOException) {
            // Network failure during refresh: never log the user out over a blip.
            null
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val HEADER_RESPONSE_TIME = "X-Response-Time"
        const val MAX_GET_RETRIES = 2
        const val MAX_IO_RETRIES = 2
        val IO_RETRY_DELAYS_MS = longArrayOf(300L, 800L)
        const val BASE_RETRY_DELAY_MS = 300L
        const val RETRY_JITTER_MS = 120L
        const val MIN_RETRY_AFTER_MS = 250L
        const val MAX_RETRY_AFTER_MS = 5_000L
    }
}
