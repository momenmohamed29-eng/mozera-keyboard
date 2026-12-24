package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentLanguagePolicyTest {
    private val all = listOf("ar", "en", "fr", "es", "de", "it", "tr")

    @Test
    fun recordMovesUsedLanguageToFrontWithoutDuplicates() {
        var recent = emptyList<String>()
        recent = RecentLanguagePolicy.record(recent, "ar")
        recent = RecentLanguagePolicy.record(recent, "en")
        recent = RecentLanguagePolicy.record(recent, "ar")
        assertEquals(listOf("ar", "en"), recent)
    }

    @Test
    fun recordKeepsOnlyFiveRecent() {
        var recent = emptyList<String>()
        listOf("ar", "en", "fr", "es", "de", "it", "tr").forEach {
            recent = RecentLanguagePolicy.record(recent, it)
        }
        assertEquals(listOf("tr", "it", "de", "es", "fr"), recent)
        assertEquals(5, recent.size)
    }

    @Test
    fun autoIsNeverStoredAsRecentLanguage() {
        assertEquals(listOf("ar"), RecentLanguagePolicy.record(listOf("ar"), "auto"))
    }

    @Test
    fun orderedPutsRecentFirstAndFiltersByCodeOrLabel() {
        val ordered = RecentLanguagePolicy.ordered(listOf("fr", "ar", "fr"), all)
        assertEquals(listOf("fr", "ar", "en", "es", "de", "it", "tr"), ordered)
        val labels = mapOf("fr" to "الفرنسية", "en" to "الإنجليزية")
        val filtered = RecentLanguagePolicy.ordered(
            listOf("fr", "ar"), all, query = "فرنس", labelFor = { labels[it] ?: it }
        )
        assertEquals(listOf("fr"), filtered)
        assertTrue(RecentLanguagePolicy.ordered(emptyList(), all, "EN").contains("en"))
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val recent = listOf("ar", "en", "fr")
        assertEquals(recent, RecentLanguagePolicy.decode(RecentLanguagePolicy.encode(recent)))
        assertEquals(emptyList<String>(), RecentLanguagePolicy.decode(null))
    }
}
