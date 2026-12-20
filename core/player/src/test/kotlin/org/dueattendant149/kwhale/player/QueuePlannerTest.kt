package org.dueattendant149.kwhale.player

import org.dueattendant149.kwhale.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueuePlannerTest {

    private fun track(id: Long, artist: String, album: String = "Alb-$id"): Track = Track(
        id = id,
        title = "Track $id",
        artist = artist,
        artists = listOf(artist),
        album = album,
        durationSec = 180,
        remoteId = "r$id",
    )

    @Test
    fun smartLocalShuffleSpacesSameArtistAndPreservesMultiset() {
        val items = buildList {
            for (i in 1..6) add(track(i.toLong(), "Artist A", "Alb A"))
            for (i in 7..12) add(track(i.toLong(), "Artist B", "Alb B"))
            for (i in 13..18) add(track(i.toLong(), "Artist C", "Alb C"))
        }
        val planner = QueuePlanner(random = Random(7))
        planner.playQueue(items, startIndex = 0, shuffleOverride = true)
        val out = planner.tracks
        assertEquals(items.mapNotNull { it.remoteId }.sorted(), out.mapNotNull { it.remoteId }.sorted())
        var adjacentSameArtist = 0
        for (i in 1 until out.size) {
            if (out[i].artist == out[i - 1].artist) adjacentSameArtist++
        }
        assertTrue("expected minimal adjacent repeats, got $adjacentSameArtist", adjacentSameArtist <= 1)
    }

    @Test
    fun applySmartOrderKeepsCurrentAndUpNextAndPreservesMultiset() {
        val items = (1..8).map { track(it.toLong(), "Art ${it % 4}") }
        val planner = QueuePlanner(random = Random(3))
        planner.playQueue(items, startIndex = 0, shuffleOverride = true)
        val upNextTrack = track(99L, "Pinned")
        planner.playNext(upNextTrack)
        val curRid = planner.currentTrack?.remoteId
        val beforeTail = planner.tracks.drop(planner.currentIndex + 2).mapNotNull { it.remoteId }
        val reversedOrder = beforeTail.reversed()
        val patch = planner.applySmartOrder(reversedOrder)
        assertNotNull(patch)
        assertEquals(curRid, planner.currentTrack?.remoteId)
        assertEquals("r99", planner.tracks[planner.currentIndex + 1].remoteId)
        val afterTail = planner.tracks.drop(planner.currentIndex + 2).mapNotNull { it.remoteId }
        assertEquals(reversedOrder, afterTail)
    }
}
