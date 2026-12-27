package org.dueattendant149.kwhale.analytics

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.dueattendant149.kwhale.model.Track
import org.dueattendant149.kwhale.network.ApiConfig
import org.dueattendant149.kwhale.network.ApiFactory
import org.dueattendant149.kwhale.network.model.Session
import org.dueattendant149.kwhale.network.model.User
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.io.path.createTempDirectory
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class EventTrackerTest {

    @Test
    fun dropPlaybackHistoryEventsRemovesPlaybackTypesAndKeepsReactions() = runTest {
        val dir = createTempDirectory("kwhale-events-test").toFile()
        try {
            val api = ApiFactory.createInMemory(
                ApiConfig(
                    baseUrl = "https://example.test/v1",
                    clientVersion = "test",
                    deviceId = "dev-1",
                ),
            )
            api.saveSession(
                Session(
                    accessToken = "tok",
                    refreshToken = "ref",
                    expiresAtEpochSec = Long.MAX_VALUE,
                    user = User(id = "u1", displayName = "User"),
                ),
            )
            val tracker = EventTracker(
                api = api,
                scope = TestScope(StandardTestDispatcher(testScheduler)),
                storageDir = dir,
            )
            val track = Track(id = 1L, title = "T", artist = "A", durationSec = 180, remoteId = "tr-1")
            tracker.play(track, surface = "player")
            tracker.pause(track, surface = "player", positionMs = 5_000L)
            tracker.share(track, surface = "player")
            tracker.close()

            tracker.dropPlaybackHistoryEvents()
            val saved = File(dir, "pending_events.json").readText()
            assertTrue(saved.contains("\"share\""))
            assertTrue(!saved.contains("\"play\""))
            assertTrue(!saved.contains("\"pause\""))
        } finally {
            dir.deleteRecursively()
        }
    }
}
