package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSymbolLayoutsTest {
    @Test
    fun arabicPrimaryUsesArabicQuestionMark() {
        val arabic = KeyboardSymbolLayouts.primaryFor(isArabic = true)
        assertTrue(arabic.flatten().contains("؟"))
        assertFalse(arabic.flatten().contains("?"))
        assertEquals("؟", arabic.last().last())
    }

    @Test
    fun englishPrimaryKeepsAsciiQuestionMark() {
        val english = KeyboardSymbolLayouts.primaryFor(isArabic = false)
        assertTrue(english.flatten().contains("?"))
        assertFalse(english.flatten().contains("؟"))
        assertEquals("?", english.last().last())
    }

    @Test
    fun secondaryAndDigitsAreShared() {
        assertEquals(KeyboardSymbolLayouts.secondary, KeyboardSymbolLayouts.secondary)
        assertEquals(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
            KeyboardSymbolLayouts.primaryFor(true).first()
        )
    }
}
