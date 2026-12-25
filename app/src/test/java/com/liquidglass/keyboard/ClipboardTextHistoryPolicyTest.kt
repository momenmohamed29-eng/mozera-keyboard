package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardTextHistoryPolicyTest {
    private val hour = ClipboardRetentionPolicy.MILLIS_PER_HOUR

    @Test
    fun v3IsPreferredOverV2AndLegacy() {
        val entries = listOf(ClipboardEntry("from-v3", 10L))
        val v3 = ClipboardHistoryCodec.encodeEntries(entries)
        val v2 = ClipboardHistoryCodec.encodeEntries(listOf(ClipboardEntry("from-v2", 20L)))
        val raw = ClipboardTextHistoryPolicy.rawEntries(v3, v2, "from-legacy")
        assertEquals(listOf("from-v3"), raw.map { it.text })
    }

    @Test
    fun v2IsPreferredOverLegacy() {
        val v2 = ClipboardHistoryCodec.encodeEntries(listOf(ClipboardEntry("from-v2", 20L)))
        val raw = ClipboardTextHistoryPolicy.rawEntries(null, v2, "from-legacy")
        assertEquals(listOf("from-v2"), raw.map { it.text })
    }

    @Test
    fun legacyPipeFormatMigratesWithCurrentTimestamp() {
        val now = 100 * hour
        val raw = ClipboardTextHistoryPolicy.rawEntries(null, null, "hello|world")
        assertEquals(listOf("hello", "world"), raw.map { it.text })
        assertEquals(listOf(0L, 0L), raw.map { it.copiedAtMs })
        val retained = ClipboardTextHistoryPolicy.retain(raw, now, 72)
        assertEquals(listOf(now, now), retained.map { it.copiedAtMs })
        assertTrue(ClipboardTextHistoryPolicy.requiresRewrite(raw, retained))

        val v3 = ClipboardTextHistoryPolicy.v3Value(retained)
        val v2 = ClipboardTextHistoryPolicy.v2Value(retained)
        val reloaded = ClipboardTextHistoryPolicy.rawEntries(v3, v2, "hello|world")
        assertEquals(listOf("hello", "world"), reloaded.map { it.text })
        assertEquals(listOf(now, now), reloaded.map { it.copiedAtMs })
        // Legacy entries expire normally from the migration time.
        assertEquals(
            0,
            ClipboardTextHistoryPolicy.retain(reloaded, now + 73 * hour, 72).size
        )
    }

    @Test
    fun expiryRemovesEntriesFromAllPersistedFormatsConsistently() {
        val now = 1000 * hour
        val stored = listOf(
            ClipboardEntry("old", now - 100 * hour),
            ClipboardEntry("fresh", now - 1 * hour)
        )
        val raw = ClipboardTextHistoryPolicy.rawEntries(
            ClipboardTextHistoryPolicy.v3Value(stored),
            null,
            "legacy-old|fresh"
        )
        val retained = ClipboardTextHistoryPolicy.retain(raw, now, 72)
        assertEquals(listOf("fresh"), retained.map { it.text })
        assertTrue(ClipboardTextHistoryPolicy.requiresRewrite(raw, retained))

        val newV3 = ClipboardTextHistoryPolicy.v3Value(retained)
        val newV2 = ClipboardTextHistoryPolicy.v2Value(retained)
        assertEquals(
            listOf("fresh"),
            ClipboardTextHistoryPolicy.rawEntries(newV3, newV2, "legacy-old|fresh").map { it.text }
        )
        // Even if the newer key disappeared, v2 holds the cleaned history.
        assertEquals(
            listOf("fresh"),
            ClipboardTextHistoryPolicy.rawEntries(null, newV2, "legacy-old|fresh").map { it.text }
        )
        // The cleaned v2 also does not carry the expired timestamped entry.
        assertEquals(
            listOf("fresh"),
            ClipboardTextHistoryPolicy.rawEntries(null, newV2, null).map { it.text }
        )
    }

    @Test
    fun changingRetentionAffectsExistingStoredEntries() {
        val now = 500 * hour
        val stored = listOf(
            ClipboardEntry("fifty-hours-old", now - 50 * hour),
            ClipboardEntry("five-hours-old", now - 5 * hour)
        )
        val v3 = ClipboardTextHistoryPolicy.v3Value(stored)
        val raw72 = ClipboardTextHistoryPolicy.rawEntries(v3, null, null)
        assertEquals(2, ClipboardTextHistoryPolicy.retain(raw72, now, 72).size)

        val raw24 = ClipboardTextHistoryPolicy.rawEntries(v3, null, null)
        assertEquals(
            listOf("five-hours-old"),
            ClipboardTextHistoryPolicy.retain(raw24, now, 24).map { it.text }
        )
    }

    @Test
    fun deleteRemovesExactTextAndPreservesSimilarText() {
        val now = 100 * hour
        val stored = listOf(
            ClipboardEntry("hello", now - 1 * hour),
            ClipboardEntry("hello!", now - 2 * hour),
            ClipboardEntry("Hello", now - 3 * hour),
            ClipboardEntry("say hello", now - 4 * hour)
        )
        val deleted = ClipboardTextHistoryPolicy.delete(stored, "hello")
        assertEquals(listOf("hello!", "Hello", "say hello"), deleted.map { it.text })
        val v3 = ClipboardTextHistoryPolicy.v3Value(deleted)
        val v2 = ClipboardTextHistoryPolicy.v2Value(deleted)
        val reloaded = ClipboardTextHistoryPolicy.rawEntries(v3, v2, "hello|hello!|Hello|say hello")
        assertEquals(listOf("hello!", "Hello", "say hello"), reloaded.map { it.text })
        assertFalse(reloaded.any { it.text == "hello" })
        // v2 alone also does not restore the deleted entry.
        assertFalse(
            ClipboardTextHistoryPolicy.rawEntries(null, v2, "hello").any { it.text == "hello" }
        )
    }

    @Test
    fun corruptStoredTokensAreDroppedSafely() {
        val raw = ClipboardTextHistoryPolicy.rawEntries(
            "!!!.notbase64~abc.${'$'}{bad",
            null,
            null
        )
        assertTrue(raw.isEmpty())
        val now = 100 * hour
        val retained = ClipboardTextHistoryPolicy.retain(raw, now, 72)
        assertTrue(retained.isEmpty())
        assertFalse(ClipboardTextHistoryPolicy.requiresRewrite(raw, retained))
        assertEquals("", ClipboardTextHistoryPolicy.v3Value(retained))
    }
}
