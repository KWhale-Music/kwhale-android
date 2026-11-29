package org.dueattendant149.kwhale.player

import org.dueattendant149.kwhale.model.Track
import kotlin.random.Random

/**
 * Single slot in the playback queue.
 *
 * [uid] identifies the exact queued instance so duplicate tracks and "Play next"
 * ([upNext]) insertions remain unambiguous across shuffle toggles.
 */
data class QueueEntry(
    val uid: Long,
    val track: Track,
    val upNext: Boolean = false,
)

/**
 * Minimal diff applied to the platform player around the currently playing item
 * when toggling shuffle so playback does not restart or rebuffer.
 */
data class QueuePatch(
    val oldCurrentIndex: Int,
    val beforeCurrent: List<Track>,
    val afterCurrent: List<Track>,
    val newCurrentIndex: Int,
)

/**
 * Pure deterministic queue & shuffle state machine.
 *
 * Instead of delegating to ExoPlayer's opaque `DefaultShuffleOrder`, this planner
 * owns both the canonical [baseEntries] and the active playback order [entries],
 * keeping UI, prefetcher, lockscreen/notification controls, and `playNext` 100% aligned.
 */
class QueuePlanner(
    private val random: Random = Random.Default,
    initialShuffle: Boolean = false,
) {
    private var nextUid: Long = 1L
    private var baseEntries: List<QueueEntry> = emptyList()
    private var activeEntries: List<QueueEntry> = emptyList()

    var currentIndex: Int = -1
        private set

    var shuffleEnabled: Boolean = initialShuffle
        private set

    val entries: List<QueueEntry>
        get() = activeEntries

    val tracks: List<Track>
        get() = activeEntries.map { it.track }

    val baseTracks: List<Track>
        get() = baseEntries.map { it.track }

    val currentTrack: Track?
        get() = activeEntries.getOrNull(currentIndex)?.track

    val isEmpty: Boolean
        get() = activeEntries.isEmpty()

    /**
     * Replaces the queue with [items].
     *
     * Pass [startIndex] = `-1` when triggering an explicit shuffle-all action so
     * the starting track itself is picked uniformly across [items].
     */
    fun playQueue(
        items: List<Track>,
        startIndex: Int = 0,
        shuffleOverride: Boolean? = null,
        preserveUpNext: Boolean = false,
    ): Boolean {
        if (items.isEmpty()) return false

        val preservedUpNext = if (preserveUpNext && currentIndex >= 0 && currentIndex < activeEntries.lastIndex) {
            activeEntries.subList(currentIndex + 1, activeEntries.size)
                .filter { it.upNext }
                .map { QueueEntry(uid = nextUid++, track = it.track, upNext = true) }
        } else {
            emptyList()
        }

        if (shuffleOverride != null) {
            shuffleEnabled = shuffleOverride
        }

        val resolvedStart = when {
            startIndex in items.indices -> startIndex
            startIndex < 0 && shuffleEnabled -> random.nextInt(items.size)
            else -> startIndex.coerceIn(0, items.lastIndex)
        }

        val freshBase = items.map { track -> QueueEntry(uid = nextUid++, track = track, upNext = false) }
        val startEntry = freshBase[resolvedStart]

        baseEntries = if (preservedUpNext.isEmpty()) {
            freshBase
        } else {
            buildList(freshBase.size + preservedUpNext.size) {
                freshBase.forEachIndexed { idx, entry ->
                    add(entry)
                    if (idx == resolvedStart) addAll(preservedUpNext)
                }
            }
        }

        if (shuffleEnabled) {
            val remaining = freshBase.filterIndexed { idx, _ -> idx != resolvedStart }.shuffled(random)
            activeEntries = buildList(1 + preservedUpNext.size + remaining.size) {
                add(startEntry)
                addAll(preservedUpNext)
                addAll(remaining)
            }
            currentIndex = 0
        } else {
            activeEntries = baseEntries
            currentIndex = resolvedStart
        }
        return true
    }

    /** Inserts [track] right after [currentIndex] and mirrors the slot in [baseEntries]. */
    fun playNext(track: Track): Int {
        if (activeEntries.isEmpty() || currentIndex !in activeEntries.indices) {
            playQueue(listOf(track), startIndex = 0)
            return 0
        }
        val currentUid = activeEntries[currentIndex].uid
        val newEntry = QueueEntry(uid = nextUid++, track = track, upNext = true)
        val activeInsertIdx = (currentIndex + 1).coerceIn(0, activeEntries.size)
        activeEntries = activeEntries.toMutableList().apply { add(activeInsertIdx, newEntry) }

        val baseCurIdx = baseEntries.indexOfFirst { it.uid == currentUid }
        val baseInsertIdx = if (baseCurIdx >= 0) baseCurIdx + 1 else baseEntries.size
        baseEntries = baseEntries.toMutableList().apply { add(baseInsertIdx, newEntry) }
        return activeInsertIdx
    }

    /** Appends [items] to the queue, returning the tracks actually appended in active order. */
    fun addQueue(items: List<Track>): List<Track> {
        if (items.isEmpty()) return emptyList()
        if (activeEntries.isEmpty()) {
            playQueue(items, startIndex = 0)
            return tracks
        }
        val added = items.map { QueueEntry(uid = nextUid++, track = it, upNext = false) }
        baseEntries = baseEntries + added
        val appendedActive = if (shuffleEnabled) added.shuffled(random) else added
        activeEntries = activeEntries + appendedActive
        return appendedActive.map { it.track }
    }

    /** Switches shuffle state without losing any tracks or restarting the current item. */
    fun setShuffle(enabled: Boolean): QueuePatch? {
        if (shuffleEnabled == enabled && activeEntries.isNotEmpty()) return null
        shuffleEnabled = enabled
        if (activeEntries.isEmpty()) return null

        val oldIdx = currentIndex.coerceIn(0, activeEntries.lastIndex)
        val curEntry = activeEntries[oldIdx]

        if (enabled) {
            val upcomingUpNext = if (oldIdx + 1 < activeEntries.size) {
                activeEntries.subList(oldIdx + 1, activeEntries.size).filter { it.upNext }
            } else {
                emptyList()
            }
            val pinnedUids = buildSet {
                add(curEntry.uid)
                upcomingUpNext.forEach { add(it.uid) }
            }
            val shuffledTail = baseEntries.filter { it.uid !in pinnedUids }.shuffled(random)
            val after = upcomingUpNext + shuffledTail
            activeEntries = listOf(curEntry) + after
            currentIndex = 0
            return QueuePatch(
                oldCurrentIndex = oldIdx,
                beforeCurrent = emptyList(),
                afterCurrent = after.map { it.track },
                newCurrentIndex = 0,
            )
        } else {
            val baseIdx = baseEntries.indexOfFirst { it.uid == curEntry.uid }
            if (baseIdx < 0) {
                val after = baseEntries.map { it.track }
                activeEntries = listOf(curEntry) + baseEntries
                currentIndex = 0
                return QueuePatch(oldIdx, emptyList(), after, 0)
            }
            val beforeEntries = baseEntries.subList(0, baseIdx)
            val afterEntries = baseEntries.subList(baseIdx + 1, baseEntries.size)
            activeEntries = baseEntries
            currentIndex = baseIdx
            return QueuePatch(
                oldCurrentIndex = oldIdx,
                beforeCurrent = beforeEntries.map { it.track },
                afterCurrent = afterEntries.map { it.track },
                newCurrentIndex = baseIdx,
            )
        }
    }

    fun toggleShuffle(): QueuePatch? = setShuffle(!shuffleEnabled)

    fun onIndexChanged(newIndex: Int) {
        currentIndex = if (activeEntries.isEmpty()) -1 else newIndex.coerceIn(0, activeEntries.lastIndex)
    }

    fun removeAt(index: Int): Boolean {
        if (index !in activeEntries.indices) return false
        val removed = activeEntries[index]
        activeEntries = activeEntries.toMutableList().apply { removeAt(index) }
        baseEntries = baseEntries.filterNot { it.uid == removed.uid }
        currentIndex = when {
            activeEntries.isEmpty() -> -1
            index < currentIndex -> currentIndex - 1
            currentIndex >= activeEntries.size -> activeEntries.lastIndex
            else -> currentIndex
        }
        return true
    }

    fun move(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in activeEntries.indices || toIndex !in activeEntries.indices || fromIndex == toIndex) {
            return false
        }
        val mutable = activeEntries.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        activeEntries = mutable

        currentIndex = when {
            currentIndex == fromIndex -> toIndex
            fromIndex < currentIndex && toIndex >= currentIndex -> currentIndex - 1
            fromIndex > currentIndex && toIndex <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }
        if (!shuffleEnabled) {
            baseEntries = activeEntries
        }
        return true
    }

    fun updateTrackLiked(trackId: Long, isLiked: Boolean) {
        baseEntries = baseEntries.map {
            if (it.track.id == trackId) it.copy(track = it.track.copy(isLiked = isLiked)) else it
        }
        activeEntries = activeEntries.map {
            if (it.track.id == trackId) it.copy(track = it.track.copy(isLiked = isLiked)) else it
        }
    }

    fun clear() {
        baseEntries = emptyList()
        activeEntries = emptyList()
        currentIndex = -1
    }
}
