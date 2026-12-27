package org.dueattendant149.kwhale.ui.screens

import org.dueattendant149.kwhale.design.KwhaleAccents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceAccentsTest {

    @Test
    fun accentFamiliesCoverEveryCatalogAccentExactlyOnce() {
        val allIds = KwhaleAccents.all.map { it.id }.toSet()
        val groupedIds = AccentFamilies.flatMap { it.accents }.map { it.id }

        assertEquals("Duplicate accent IDs in AccentFamilies", groupedIds.size, groupedIds.toSet().size)
        val missing = allIds - groupedIds.toSet()
        val unknown = groupedIds.toSet() - allIds
        assertTrue("Missing accent IDs in AccentFamilies: $missing", missing.isEmpty())
        assertTrue("Unknown accent IDs in AccentFamilies: $unknown", unknown.isEmpty())
    }
}
