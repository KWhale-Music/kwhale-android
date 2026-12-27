package org.dueattendant149.kwhale.network

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.dueattendant149.kwhale.network.model.Session
import org.dueattendant149.kwhale.network.model.User
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ApiClientSessionRaceTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun inFlightRefreshDoesNotRestoreSessionAfterClearSession() {
        val requestEntered = CountDownLatch(1)
        val allowResponse = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/v1/auth/refresh") {
                    requestEntered.countDown()
                    allowResponse.await(5, TimeUnit.SECONDS)
                    return MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """
                            {
                              "accessToken": "resurrected-access",
                              "refreshToken": "resurrected-refresh",
                              "expiresIn": 900,
                              "tokenType": "Bearer",
                              "user": {
                                "id": "user_a",
                                "email": "a@kwhale.local",
                                "displayName": "User A"
                              }
                            }
                            """.trimIndent(),
                        )
                }
                return MockResponse().setResponseCode(404)
            }
        }

        val api = ApiFactory.createInMemory(
            ApiConfig(
                baseUrl = server.url("/v1").toString(),
                clientVersion = "test",
                deviceId = "test-device",
            ),
        )
        api.saveSession(
            Session(
                accessToken = "old-access",
                refreshToken = "old-refresh",
                expiresAtEpochSec = 1L,
                user = User(id = "user_a", displayName = "User A"),
            ),
        )

        val exec = Executors.newSingleThreadExecutor()
        try {
            val refreshFuture = exec.submit<Session?> { api.refreshSession("old-access") }
            assertTrue("Refresh request did not reach server", requestEntered.await(5, TimeUnit.SECONDS))

            // Logout clears the session while refresh is in flight.
            api.clearSession()
            allowResponse.countDown()

            val refreshed = refreshFuture.get(5, TimeUnit.SECONDS)
            assertNull("Stale refresh must not return a session after logout", refreshed)
            assertNull("Stale refresh must not restore session in TokenStore", api.session())
        } finally {
            allowResponse.countDown()
            exec.shutdownNow()
        }
    }
}
