package org.dueattendant149.kwhale.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LazyKeysTest {

    @Test
    fun uniqueItemsKeepExactRawKeys() {
        val keys = stableUniqueKeys(listOf("a", "b", "c")) { "hist:$it" }
        assertEquals(listOf<Any>("hist:a", "hist:b", "hist:c"), keys)
    }

    @Test
    fun duplicateStringsAndIdsAreDisambiguatedWithoutCollision() {
        val raw = listOf("насвай чипинкос", "насвай чипинкос", "other", "насвай чипинкос")
        val keys = stableUniqueKeys(raw) { "hist:$it" }
        assertEquals(
            listOf<Any>(
                "hist:насвай чипинкос",
                "hist:насвай чипинкос#1",
                "hist:other",
                "hist:насвай чипинкос#2",
            ),
            keys,
        )
        assertEquals(raw.size, keys.toSet().size)
    }

    @Test
    fun collisionWithExistingSuffixedKeyIsStillUnique() {
        val keys = stableUniqueKeys(listOf("x", "x#1", "x", "x#1")) { it }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.isNotEmpty())
    }

    @Test
    fun emptyListReturnsEmptyKeys() {
        assertTrue(stableUniqueKeys(emptyList<String>()) { it }.isEmpty())
    }
}
