package org.dueattendant149.kwhale.player

import org.dueattendant149.kwhale.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueuePlannerTest {

    private fun track(id: Long, title: String = "Track $id") = Track(
        id = id,
        title = title,
        artist = "Artist $id",
        durationSec = 180,
    )

    @Test
    fun `playQueue with shuffle puts selected start first and includes all tracks`() {
        val items = (1L..150L).map { track(it) }
        val planner = QueuePlanner(random = Random(42), initialShuffle = true)

        assertTrue(planner.playQueue(items, startIndex = 17))
        assertTrue(planner.shuffleEnabled)
        assertEquals(0, planner.currentIndex)
        assertEquals(18L, planner.currentTrack?.id)
        assertEquals(150, planner.tracks.size)
        assertEquals(items.map { it.id }.toSet(), planner.tracks.map { it.id }.toSet())
        // Shuffled order should differ from linear order
        assertTrue(planner.tracks.map { it.id } != items.map { it.id })
    }

    @Test
    fun `explicit shuffle-all picks across whole library and toggles back to canonical order`() {
        val items = (1L..50L).map { track(it) }
        val planner = QueuePlanner(random = Random(7), initialShuffle = false)

        assertTrue(planner.playQueue(items, startIndex = -1, shuffleOverride = true))
        val startedId = planner.currentTrack?.id
        assertNotNull(startedId)
        assertTrue(planner.shuffleEnabled)
        assertEquals(0, planner.currentIndex)
        assertEquals(50, planner.tracks.size)

        // Toggle shuffle OFF: restores canonical order keeping startedId as active track
        val patch = planner.toggleShuffle()
        assertNotNull(patch)
        assertFalse(planner.shuffleEnabled)
        assertEquals(items.map { it.id }, planner.tracks.map { it.id })
        assertEquals(startedId, planner.currentTrack?.id)
        assertEquals((startedId!! - 1L).toInt(), planner.currentIndex)
        assertEquals(patch!!.beforeCurrent.size, planner.currentIndex)
    }

    @Test
    fun `playNext stays next across toggleShuffle on and off`() {
        val items = (1L..10L).map { track(it) }
        val planner = QueuePlanner(random = Random(13), initialShuffle = true)

        planner.playQueue(items, startIndex = 3)
        val playingId = planner.currentTrack!!.id
        assertEquals(4L, playingId)

        val nextTrack = track(999L, "Up Next")
        val insertIdx = planner.playNext(nextTrack)
        assertEquals(1, insertIdx)
        assertEquals(999L, planner.tracks[1].id)

        // Turning shuffle OFF keeps Up Next right after the playing track
        planner.setShuffle(false)
        val cur = planner.currentIndex
        assertEquals(playingId, planner.tracks[cur].id)
        assertEquals(999L, planner.tracks[cur + 1].id)

        // Re-enabling shuffle keeps upcoming Up Next immediately after current
        planner.setShuffle(true)
        assertEquals(playingId, planner.tracks[0].id)
        assertEquals(999L, planner.tracks[1].id)
    }

    @Test
    fun `preserveUpNext keeps queued next tracks when starting new queue`() {
        val planner = QueuePlanner(random = Random(99), initialShuffle = false)
        planner.playQueue((1L..5L).map { track(it) }, startIndex = 0)
        planner.playNext(track(101L))
        planner.playNext(track(102L))
        // Note: playNext inserts right after currentIndex (0 -> index 1), so 102 is at 1, 101 is at 2
        planner.playQueue(
            items = (20L..25L).map { track(it) },
            startIndex = 2,
            preserveUpNext = true,
        )
        assertEquals(22L, planner.currentTrack?.id)
        assertEquals(listOf(20L, 21L, 22L, 102L, 101L, 23L, 24L, 25L), planner.tracks.map { it.id })
    }

    @Test
    fun `move and remove adjust currentIndex consistently`() {
        val planner = QueuePlanner(random = Random(5), initialShuffle = false)
        planner.playQueue((1L..5L).map { track(it) }, startIndex = 2) // id 3 at idx 2

        assertTrue(planner.move(fromIndex = 4, toIndex = 1))
        assertEquals(listOf(1L, 5L, 2L, 3L, 4L), planner.tracks.map { it.id })
        assertEquals(3, planner.currentIndex)
        assertEquals(3L, planner.currentTrack?.id)

        assertTrue(planner.removeAt(0))
        assertEquals(listOf(5L, 2L, 3L, 4L), planner.tracks.map { it.id })
        assertEquals(2, planner.currentIndex)
        assertEquals(3L, planner.currentTrack?.id)
    }

    @Test
    fun `addQueue appends all tracks in shuffled or normal order`() {
        val planner = QueuePlanner(random = Random(11), initialShuffle = true)
        planner.playQueue((1L..3L).map { track(it) }, startIndex = 0)
        val appended = planner.addQueue((10L..14L).map { track(it) })
        assertEquals(5, appended.size)
        assertEquals(8, planner.tracks.size)
        assertEquals((1L..3L).toSet() + (10L..14L).toSet(), planner.tracks.map { it.id }.toSet())
    }

    @Test
    fun `restoreQueue preserves exact order and index without reshuffling`() {
        val items = (10L..15L).map { track(it) }
        val planner = QueuePlanner(random = Random(3), initialShuffle = true)

        assertTrue(planner.restoreQueue(items, startIndex = 3))
        assertTrue(planner.shuffleEnabled)
        assertEquals(items.map { it.id }, planner.tracks.map { it.id })
        assertEquals(3, planner.currentIndex)
        assertEquals(13L, planner.currentTrack?.id)
    }
}
