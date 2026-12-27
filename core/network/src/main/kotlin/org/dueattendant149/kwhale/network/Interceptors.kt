package org.dueattendant149.kwhale.network

import okhttp3.Interceptor
import okhttp3.Response
import org.dueattendant149.kwhale.network.model.Session
import java.io.IOException

class HostPolicyInterceptor(private val allowedHosts: Set<String>) : Interceptor {
    constructor(allowedHost: String) : this(setOf(allowedHost))

    override fun intercept(chain: Interceptor.Chain): Response {
        val host = chain.request().url.host
        if (allowedHosts.none { host.equals(it, ignoreCase = true) }) {
            throw IOException("Blocked non-API host: $host (allowed: ${allowedHosts.joinToString()})")
        }
        return chain.proceed(chain.request())
    }
}

class AuthInterceptor(
    private val tokenStore: TokenStore,
    private val refresh: (String?) -> Session?,
    private val apiHost: String? = null,
) : Interceptor {

    private val lock = Any()

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val url = original.url
        val isSignedMedia = url.queryParameter("sig") != null && url.queryParameter("exp") != null
        val isExternalHost = apiHost != null && !url.host.equals(apiHost, ignoreCase = true)
        if (isSignedMedia || isExternalHost) {
            return chain.proceed(original.newBuilder().removeHeader("Authorization").build())
        }

        val session = tokenStore.load()
        val authenticated = if (session != null) {
            original.newBuilder()
                .header("Authorization", "Bearer ${session.accessToken}")
                .build()
        } else {
            original
        }

        val response = chain.proceed(authenticated)
        if (response.code != 401 || session == null || url.encodedPath.contains("/auth/")) {
            return response
        }

        val refreshed = synchronized(lock) {
            val latest = tokenStore.load()
            if (latest != null && latest.accessToken != session.accessToken) {
                latest
            } else {
                refresh(session.accessToken)
            }
        } ?: return response

        response.close()
        return chain.proceed(
            original.newBuilder()
                .header("Authorization", "Bearer ${refreshed.accessToken}")
                .build(),
        )
    }
}
