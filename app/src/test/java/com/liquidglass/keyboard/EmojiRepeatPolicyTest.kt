package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiRepeatPolicyTest {
    @Test
    fun validCounts() {
        assertTrue(EmojiRepeatPolicy.isValid(3))
        assertTrue(EmojiRepeatPolicy.isValid(5))
        assertTrue(EmojiRepeatPolicy.isValid(10))
        assertFalse(EmojiRepeatPolicy.isValid(4))
    }

    @Test
    fun repeatOutput() {
        assertEquals("😀😀😀", EmojiRepeatPolicy.repeat("😀", 3))
        assertEquals("❤️❤️❤️❤️❤️", EmojiRepeatPolicy.repeat("❤️", 5))
    }

    @Test
    fun label() {
        assertEquals("×3", EmojiRepeatPolicy.label(3))
    }
}
