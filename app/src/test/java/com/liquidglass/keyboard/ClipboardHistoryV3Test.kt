package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ClipboardHistoryV3Test {
    @Test
    fun entriesRoundTripTextAndTimestamp() {
        val entries = listOf(
            ClipboardEntry("first\nline two", 1_700_000_000_000L),
            ClipboardEntry("نص عربي طويل ".repeat(500), 1_700_000_500_000L),
            ClipboardEntry("old without time", 0L)
        )
        assertEquals(entries, ClipboardHistoryCodec.decodeEntries(ClipboardHistoryCodec.encodeEntries(entries)))
    }

    @Test
    fun legacyTokensDecodeWithUnknownTime() {
        val legacy = ClipboardHistoryCodec.encode(listOf("old one", "old two"))
        val decoded = ClipboardHistoryCodec.decodeEntries(legacy)
        assertEquals(listOf("old one", "old two"), decoded.map { it.text })
        assertTrue(decoded.all { it.copiedAtMs == 0L })
    }

    @Test
    fun newCopyRefreshesTimestampAndMovesToFront() {
        val previous = listOf(
            ClipboardEntry("shared", 100L),
            ClipboardEntry("old", 50L)
        )
        val merged = ClipboardHistoryCodec.mergeLatestEntries(
            captured = listOf("new", "shared", "new", " "),
            previous = previous,
            nowMs = 500L,
            isNewCopy = true,
            limit = 3
        )
        assertEquals(listOf("new", "shared", "old"), merged.map { it.text })
        assertEquals(500L, merged[0].copiedAtMs)
        assertEquals(500L, merged[1].copiedAtMs)
        assertEquals(50L, merged[2].copiedAtMs)
    }

    @Test
    fun snapshotKeepsExistingTimestampAndRecordsUnseenText() {
        val previous = listOf(ClipboardEntry("already", 100L), ClipboardEntry("legacy", 0L))
        val merged = ClipboardHistoryCodec.mergeLatestEntries(
            captured = listOf("already", "copiedWhileClosed"),
            previous = previous,
            nowMs = 900L,
            isNewCopy = false
        )
        assertEquals(listOf("already", "copiedWhileClosed", "legacy"), merged.map { it.text })
        assertEquals(100L, merged[0].copiedAtMs)
        assertEquals(900L, merged[1].copiedAtMs)
        assertEquals(0L, merged[2].copiedAtMs)
    }

    @Test
    fun veryLongTextIsStoredWithoutTruncation() {
        val prompt = buildString {
            repeat(1200) { append("سطر رقم $it مع English words and symbols !@#\n") }
        }
        val merged = ClipboardHistoryCodec.mergeLatestEntries(
            captured = listOf(prompt),
            previous = emptyList(),
            nowMs = 1234L,
            isNewCopy = true
        )
        assertEquals(prompt, merged.single().text)
        assertEquals(prompt, ClipboardHistoryCodec.decodeEntries(ClipboardHistoryCodec.encodeEntries(merged)).single().text)
    }

    @Test
    fun totalCharCapKeepsNewestEntriesOnly() {
        val merged = ClipboardHistoryCodec.mergeLatestEntries(
            captured = listOf("aaaa", "bbbb", "cccc"),
            previous = emptyList(),
            nowMs = 10L,
            isNewCopy = true,
            limit = 10,
            maxTotalChars = 8
        )
        assertEquals(listOf("aaaa", "bbbb"), merged.map { it.text })
    }

    @Test
    fun longPromptGetsShortStripPreviewButKeepsFullPayload() {
        val prompt = "مراجعة شاملة لمشروع MOZERA: " + "تفاصيل طويلة جدا ".repeat(400)
        val chip = KeyboardSuggestion(
            text = ClipboardSuggestionPolicy.previewText(prompt),
            replaceLength = 0,
            clipboardKey = ClipboardSuggestionPolicy.textKey(prompt),
            clipboardPayload = prompt
        )
        val strip = ClipboardSuggestionPolicy.mergeIntoStrip(
            clipboardChip = chip,
            suggestions = listOf(KeyboardSuggestion("word", 4)),
            limit = 4
        )
        assertTrue(strip.first().isClipboard())
        assertTrue(strip.first().text.length <= ClipboardSuggestionPolicy.PREVIEW_MAX_CHARS)
        assertEquals(prompt, strip.first().clipboardPayload)
    }

    @Test
    fun preservesLeadingAndTrailingWhitespace() {
        val text = "  leading and trailing spaces  \n"
        val merged = ClipboardHistoryCodec.mergeLatestEntries(
            captured = listOf(text),
            previous = emptyList(),
            nowMs = 1L,
            isNewCopy = true
        )
        assertEquals(text, merged.single().text)
        assertEquals(text, ClipboardHistoryCodec.decodeEntries(ClipboardHistoryCodec.encodeEntries(merged)).single().text)
    }

    @Test
    fun oversizedEntryDoesNotCorruptRemainingHistory() {
        val huge = "x".repeat(700_000)
        val merged = ClipboardHistoryCodec.mergeLatestEntries(
            captured = listOf(huge, "small"),
            previous = emptyList(),
            nowMs = 1L,
            isNewCopy = true,
            maxTotalChars = 600_000
        )
        assertEquals(listOf("small"), merged.map { it.text })
    }

    @Test
    fun timeFormatterHidesMissingTimestampAndShowsDateForOlderItems() {
        assertEquals("", ClipboardTimeFormatter.format(0L, 1_700_000_000_000L, Locale.US))
        val now = 1_700_000_000_000L
        val sameDay = ClipboardTimeFormatter.format(now, now, Locale.US)
        assertTrue(sameDay.isNotBlank())
        val older = ClipboardTimeFormatter.format(now - 3L * 24 * 3600 * 1000, now, Locale.US)
        assertTrue(older.contains("•"))
        assertTrue(older.isNotBlank())
    }
}
