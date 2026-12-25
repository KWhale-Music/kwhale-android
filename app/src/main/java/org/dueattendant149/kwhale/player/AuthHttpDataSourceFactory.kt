package org.dueattendant149.kwhale.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource

/**
 * Adds the current Bearer token to every ExoPlayer HTTP request.
 *
 * The API is single-origin; stream/download URLs are built from the same base URL.
 * Auth is read lazily so a refreshed token is used for the next request.
 */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class AuthHttpDataSourceFactory(
    private val tokenProvider: () -> String?,
    private val allowedHost: () -> String? = { null },
    /** Called once on HTTP 401 with the stale token, then the open is retried. */
    private val refreshToken: ((String?) -> Unit)? = null,
    /** Called before each open to proactively refresh an almost-expired JWT. */
    private val refreshIfExpiring: (() -> Unit)? = null,
    private val consumeBypassEdge: () -> Boolean = { false },
    /** Persistent per-track Edge bypass (e.g. replacedTracks -> 14-day X-Bypass-Edge window). */
    private val shouldBypassEdgeForUri: (Uri) -> Boolean = { false },
    private val delegate: HttpDataSource.Factory = DefaultHttpDataSource.Factory(),
) : HttpDataSource.Factory {

    override fun createDataSource(): HttpDataSource {
        val source = delegate.createDataSource()
        return object : HttpDataSource by source {
            override fun open(dataSpec: DataSpec): Long {
                val host = allowedHost()
                val isSignedMedia = dataSpec.uri.getQueryParameter("sig") != null &&
                    dataSpec.uri.getQueryParameter("exp") != null
                if (!isSignedMedia && host != null &&
                    !dataSpec.uri.host.equals(host, ignoreCase = true)
                ) {
                    throw java.io.IOException(
                        "Blocked non-API media host: ${dataSpec.uri.host}",
                    )
                }
                if (!isSignedMedia) {
                    refreshIfExpiring?.invoke()
                }
                val oneShotBypass = consumeBypassEdge()
                val uriBypass = runCatching { shouldBypassEdgeForUri(dataSpec.uri) }.getOrDefault(false)
                val bypassEdge = oneShotBypass || uriBypass

                fun authorized(spec: DataSpec, forceFreshEdge: Boolean = bypassEdge): DataSpec {
                    val token = if (isSignedMedia) null else tokenProvider()
                    val headers = buildMap {
                        if (!token.isNullOrBlank()) put("Authorization", "Bearer $token")
                        if (forceFreshEdge) put("X-Bypass-Edge", "1")
                    }
                    return if (headers.isEmpty()) spec else spec.withAdditionalHeaders(headers)
                }

                val staleToken = if (isSignedMedia) null else tokenProvider()
                return try {
                    source.open(authorized(dataSpec))
                } catch (e: HttpDataSource.InvalidResponseCodeException) {
                    if (!isSignedMedia && e.responseCode == 401 && refreshToken != null) {
                        refreshToken(staleToken)
                        source.open(authorized(dataSpec))
                    } else if (!bypassEdge && e.responseCode in setOf(416, 500, 502, 503, 504)) {
                        source.open(authorized(dataSpec, forceFreshEdge = true))
                    } else {
                        throw e
                    }
                }
            }
        }
    }

    override fun setDefaultRequestProperties(
        defaultRequestProperties: Map<String, String>,
    ): HttpDataSource.Factory {
        delegate.setDefaultRequestProperties(defaultRequestProperties)
        return this
    }
}
