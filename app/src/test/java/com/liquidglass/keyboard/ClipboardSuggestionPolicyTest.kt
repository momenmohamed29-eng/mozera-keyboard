package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardSuggestionPolicyTest {
    private fun word(text: String, replace: Int = text.length) = KeyboardSuggestion(text, replace)

    @Test
    fun previewIsSingleLineAndShortened() {
        val preview = ClipboardSuggestionPolicy.previewText("  hello   world \n again ")
        assertEquals("hello world again", preview)
        val long = "a".repeat(60)
        val short = ClipboardSuggestionPolicy.previewText(long, maxChars = 10)
        assertEquals(10, short.length)
        assertTrue(short.endsWith("…"))
    }

    @Test
    fun textKeyIsStableAndContentSensitive() {
        val a = ClipboardSuggestionPolicy.textKey("same text")
        assertEquals(a, ClipboardSuggestionPolicy.textKey("same text"))
        assertFalse(a == ClipboardSuggestionPolicy.textKey("same text!"))
        assertTrue(a.startsWith("t:"))
    }

    @Test
    fun imageKeyIsStable() {
        assertEquals("i:mozera_1.jpg", ClipboardSuggestionPolicy.imageKey("mozera_1.jpg"))
    }

    @Test
    fun chipOnlyOffersInsideWindowAndWhenNotConsumed() {
        val key = ClipboardSuggestionPolicy.textKey("copied")
        assertTrue(
            ClipboardSuggestionPolicy.shouldOffer(
                key, emptySet(), smartClipboardEnabled = true, active = true, withinWindow = true
            )
        )
        assertFalse(
            ClipboardSuggestionPolicy.shouldOffer(
                key, setOf(key), smartClipboardEnabled = true, active = true, withinWindow = true
            )
        )
        assertFalse(
            ClipboardSuggestionPolicy.shouldOffer(
                key, emptySet(), smartClipboardEnabled = false, active = true, withinWindow = true
            )
        )
        assertFalse(
            ClipboardSuggestionPolicy.shouldOffer(
                key, emptySet(), smartClipboardEnabled = true, active = false, withinWindow = true
            )
        )
        assertFalse(
            ClipboardSuggestionPolicy.shouldOffer(
                key, emptySet(), smartClipboardEnabled = true, active = true, withinWindow = false
            )
        )
        assertFalse(
            ClipboardSuggestionPolicy.shouldOffer(
                null, emptySet(), smartClipboardEnabled = true, active = true, withinWindow = true
            )
        )
    }

    @Test
    fun windowIsInclusiveAndNeverNegative() {
        assertTrue(ClipboardSuggestionPolicy.withinWindow(1000L, 1000L))
        assertTrue(ClipboardSuggestionPolicy.withinWindow(1000L, 1000L + ClipboardSuggestionPolicy.WINDOW_MS))
        assertFalse(ClipboardSuggestionPolicy.withinWindow(1000L, 1000L + ClipboardSuggestionPolicy.WINDOW_MS + 1))
        assertFalse(ClipboardSuggestionPolicy.withinWindow(0L, 100L))
    }

    @Test
    fun consumedKeysStayBounded() {
        var consumed = emptySet<String>()
        repeat(5) { consumed = ClipboardSuggestionPolicy.addConsumed(consumed, "k$it", limit = 3) }
        assertTrue(consumed.isNotEmpty())
        assertTrue(consumed.size <= 3)
        assertTrue("k4" in consumed)
        // Adding an existing key changes nothing.
        val again = ClipboardSuggestionPolicy.addConsumed(consumed, "k4", limit = 3)
        assertEquals(consumed, again)
    }

    @Test
    fun clipboardChipIsNeverDroppedByAsyncWordSuggestions() {
        val chip = KeyboardSuggestion(
            text = "copied",
            replaceLength = 0,
            clipboardKey = "t:6:abc",
            clipboardPayload = "copied text"
        )
        val words = listOf(word("copied"), word("copying"), word("hello"), word("help"), word("home"))
        val strip = ClipboardSuggestionPolicy.mergeIntoStrip(chip, words, limit = 4)
        assertEquals(4, strip.size)
        assertTrue(strip.first().isClipboard())
        assertEquals(1, strip.count { it.isClipboard() })
        assertEquals("copied text", strip.first().clipboardPayload)
        assertTrue(strip.any { it.text == "hello" })
        assertTrue(strip.none { it.text == "home" })
        assertEquals(1, strip.count { it.text == "copied" })
    }

    @Test
    fun imageChipIsAlsoKeptFirst() {
        val chip = KeyboardSuggestion(
            text = ClipboardSuggestionPolicy.IMAGE_CHIP_TEXT,
            replaceLength = 0,
            clipboardKey = "i:img.jpg",
            clipboardImageName = "img.jpg"
        )
        val strip = ClipboardSuggestionPolicy.mergeIntoStrip(chip, listOf(word("hello")), limit = 4)
        assertEquals(2, strip.size)
        assertEquals("img.jpg", strip.first().clipboardImageName)
    }

    @Test
    fun withoutClipboardChipOnlyWordsRemain() {
        val words = listOf(word("hello"), word("help"))
        assertEquals(words, ClipboardSuggestionPolicy.mergeIntoStrip(null, words, limit = 4))
    }

    @Test
    fun imageChipLabelReflectsThumbnailAvailability() {
        assertEquals("صورة", ClipboardSuggestionPolicy.imageChipLabel(hasThumbnail = true))
        assertEquals(ClipboardSuggestionPolicy.IMAGE_CHIP_TEXT, ClipboardSuggestionPolicy.imageChipLabel(hasThumbnail = false))
    }

    @Test
    fun emptyFieldStillAcceptsClipboardTextChipWithPreviewAndPayload() {
        val payload = "secret copied line\nsecond line that is long for preview"
        val chip = KeyboardSuggestion(
            text = ClipboardSuggestionPolicy.previewText(payload),
            replaceLength = 0,
            clipboardKey = ClipboardSuggestionPolicy.textKey(payload),
            clipboardPayload = payload
        )
        val strip = ClipboardSuggestionPolicy.mergeIntoStrip(chip, emptyList(), limit = 4)
        assertEquals(1, strip.size)
        assertTrue(strip[0].isClipboard())
        assertEquals(payload, strip[0].clipboardPayload)
        assertFalse(strip[0].text.contains('\n'))
        assertTrue(strip[0].text.length < payload.length)
    }

    @Test
    fun wordSuggestionsAreNotMarkedAsClipboard() {
        assertFalse(word("hello").isClipboard())
        assertTrue(
            KeyboardSuggestion("x", 0, clipboardKey = "t:1:a").isClipboard()
        )
    }
}
