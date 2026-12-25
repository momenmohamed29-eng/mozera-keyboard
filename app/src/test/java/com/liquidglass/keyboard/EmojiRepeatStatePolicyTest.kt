package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiRepeatStatePolicyTest {
    /** Mirrors the service lifecycle fields used by the production emoji panel. */
    private class Session {
        var panelVisible = false
        var inputSessionActive = true
        var lastEmoji: String? = null

        fun open() {
            panelVisible = true
            lastEmoji = EmojiRepeatStatePolicy.onPanelOpened()
        }

        fun close() {
            panelVisible = false
            lastEmoji = EmojiRepeatStatePolicy.onPanelClosed()
        }

        fun select(emoji: String) {
            lastEmoji = EmojiRepeatStatePolicy.onEmojiSelected(emoji)
        }

        fun rebuild() {
            lastEmoji = EmojiRepeatStatePolicy.onPanelRebuilt(lastEmoji)
        }

        fun switchLanguage() {
            lastEmoji = EmojiRepeatStatePolicy.onLanguageSwitched()
        }

        fun finishInput() {
            inputSessionActive = false
            lastEmoji = EmojiRepeatStatePolicy.onPanelClosed()
        }

        fun repeat(count: Int): String? = EmojiRepeatStatePolicy.repeatPayload(
            lastEmoji,
            panelVisible,
            inputSessionActive,
            count
        )
    }

    @Test
    fun openingPanelStartsWithoutRepeatEmoji() {
        val session = Session()
        session.open()
        assertNull(session.lastEmoji)
        assertNull(session.repeat(3))
        assertNull(session.repeat(5))
        assertNull(session.repeat(10))
    }

    @Test
    fun selectingEmojiEnablesAllRepeatCounts() {
        val session = Session()
        session.open()
        session.select("😀")
        assertEquals("😀😀😀", session.repeat(3))
        assertEquals("😀".repeat(5), session.repeat(5))
        assertEquals("😀".repeat(10), session.repeat(10))
        assertTrue(EmojiRepeatStatePolicy.canRepeat(session.lastEmoji, true, true))
    }

    @Test
    fun repeatWithoutSelectionIsUnavailable() {
        assertFalse(EmojiRepeatStatePolicy.canRepeat(null, true, true))
        assertFalse(EmojiRepeatStatePolicy.canRepeat("", true, true))
        assertFalse(EmojiRepeatStatePolicy.canRepeat("   ", true, true))
        assertNull(EmojiRepeatStatePolicy.repeatPayload(null, true, true, 3))
    }

    @Test
    fun closingPanelClearsRepeatState() {
        val session = Session()
        session.open()
        session.select("❤️")
        assertFalse(session.repeat(3).isNullOrEmpty())
        session.close()
        assertNull(session.lastEmoji)
        assertNull(session.repeat(3))
        assertNull(session.repeat(5))
        assertNull(session.repeat(10))
    }

    @Test
    fun reopeningPanelCannotReusePreviousSessionEmoji() {
        val session = Session()
        session.open()
        session.select("😂")
        session.close()
        session.open()
        assertNull(session.lastEmoji)
        assertNull(session.repeat(3))
        session.select("🔥")
        assertEquals("🔥🔥🔥", session.repeat(3))
    }

    @Test
    fun ordinaryPanelRebuildKeepsCurrentEmoji() {
        val session = Session()
        session.open()
        session.select("😍")
        session.rebuild()
        assertEquals("😍", session.lastEmoji)
        assertEquals("😍😍😍", session.repeat(3))
    }

    @Test
    fun switchingLanguageClearsRepeatState() {
        val session = Session()
        session.open()
        session.select("😀")
        session.switchLanguage()
        assertNull(session.lastEmoji)
        assertNull(session.repeat(3))
        // A rebuild after the language switch must not bring the emoji back.
        session.rebuild()
        assertNull(session.repeat(3))
    }

    @Test
    fun endingInputSessionInvalidatesRepeatState() {
        val session = Session()
        session.open()
        session.select("😀")
        session.finishInput()
        assertNull(session.repeat(3))
        // Even if a stale panel visibility flag remained true, no repeat runs.
        assertNull(EmojiRepeatStatePolicy.repeatPayload("😀", true, false, 3))
        assertFalse(EmojiRepeatStatePolicy.canRepeat("😀", false, true))
    }

    @Test
    fun repeatCountsOneFrequencyEventPerOperation() {
        assertEquals(1, EmojiRepeatStatePolicy.repeatFrequencyIncrement())
        var counts = emptyMap<String, Int>()
        // One selection.
        counts = EmojiFrequencyPolicy.increment(counts, "😀")
        // One ×10 repeat operation counts as one event, not ten.
        counts = EmojiFrequencyPolicy.increment(counts, "😀")
        assertEquals(2, counts["😀"])
        assertNull(EmojiRepeatStatePolicy.repeatPayload(null, true, true, 10))
    }
}
