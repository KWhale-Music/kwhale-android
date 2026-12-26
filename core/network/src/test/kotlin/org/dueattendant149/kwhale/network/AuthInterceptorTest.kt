package org.dueattendant149.kwhale.network

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.dueattendant149.kwhale.network.model.Session
import org.dueattendant149.kwhale.network.model.User
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AuthInterceptorTest {

    private class FakeTokenStore(var current: Session?) : TokenStore {
        override fun load(): Session? = current
        override fun save(session: Session) {
            current = session
        }
        override fun clear() {
            current = null
        }
    }

    @Test
    fun returnsOriginal401WithoutUnauthenticatedRetryWhenRefreshReturnsNull() {
        val store = FakeTokenStore(
            Session(
                accessToken = "expired",
                refreshToken = "refresh",
                expiresAtEpochSec = Long.MAX_VALUE,
                user = User(id = "user_1", displayName = "Demo"),
            ),
        )
        val calls = AtomicInteger(0)
        val mockUpstream = Interceptor { chain ->
            calls.incrementAndGet()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(401)
                .message("Unauthorized")
                .body("{}".toResponseBody("application/json".toMediaType()))
                .build()
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(store, refresh = { null }))
            .addInterceptor(mockUpstream)
            .build()

        val resp = client.newCall(Request.Builder().url("https://example.test/v1/me").build()).execute()
        resp.use {
            assertEquals(401, it.code)
        }
        assertEquals(1, calls.get())
        // INV-7: failed refresh returning null (e.g. network error) must NOT clear session.
        assertEquals("expired", store.current?.accessToken)
    }
}
