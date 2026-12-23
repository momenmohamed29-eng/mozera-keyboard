package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardLanguagesTest {

    // The three Arabic rows follow the standard Arabic101 / Gboard order
    // (reference diagram + Gboard screenshot verified2026-12-23 after user
    // feedback that the previous mirrored arrangement was wrong).

    @Test
    fun arabicFirstRowMatchesStandardArabic101Order() {
        val arabic = KeyboardLanguages.find("ar-EG")
        assertEquals(
            listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح", "ج"),
            KeyboardLanguages.visualKeysForDisplay(arabic, 0, arabic.rows[0])
        )
    }

    @Test
    fun arabicSecondRowMatchesStandardArabic101Order() {
        val arabic = KeyboardLanguages.find("ar-EG")
        assertEquals(
            listOf("ش", "س", "ي", "ب", "ل", "ا", "ت", "ن", "م", "ك", "ط"),
            KeyboardLanguages.visualKeysForDisplay(arabic, 1, arabic.rows[1])
        )
    }

    @Test
    fun arabicThirdRowMatchesGboardOnScreenOrder() {
        // Gboard on-screen bottom row: ذ leftmost … د rightmost (user
        // confirmed against their Gboard screenshot on 2026-12-23).
        val arabic = KeyboardLanguages.find("ar-EG")
        assertEquals(
            listOf("ذ", "ء", "ؤ", "ر", "ى", "ة", "و", "ز", "ظ", "د"),
            KeyboardLanguages.visualKeysForDisplay(arabic, 2, arabic.rows[2])
        )
    }

    @Test
    fun englishRowsAreNotMirrored() {
        val english = KeyboardLanguages.find("en-US")
        assertEquals(
            english.rows[0],
            KeyboardLanguages.visualKeysForDisplay(english, 0, english.rows[0])
        )
    }
}
