package com.liquidglass.keyboard

import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Repair group 1 — Arabic/English layout correctness.
 *
 * Locks the requirements §2 layout rules (number-row order, labels, Enter
 * mapping, Backspace geometry) so live-IME rendering cannot silently drift
 * from the agreed physical layout.
 */
class KeyboardLayoutPolicyTest {

    // --- Number row: requirements §2 exact orders ---

    @Test
    fun arabicNumberRowUsesAgreedReversedWesternOrder() {
        assertEquals(
            listOf("0", "9", "8", "7", "6", "5", "4", "3", "2", "1"),
            KeyboardLayoutPolicy.numberRowDigits(isArabic = true, useArabicIndic = false)
        )
    }

    @Test
    fun arabicNumberRowUsesAgreedReversedArabicIndicOrder() {
        assertEquals(
            listOf("٠", "٩", "٨", "٧", "٦", "٥", "٤", "٣", "٢", "١"),
            KeyboardLayoutPolicy.numberRowDigits(isArabic = true, useArabicIndic = true)
        )
    }

    @Test
    fun englishNumberRowUsesAscendingWesternOrder() {
        assertEquals(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
            KeyboardLayoutPolicy.numberRowDigits(isArabic = false, useArabicIndic = false)
        )
    }

    @Test
    fun nonArabicLayoutIgnoresArabicIndicPreference() {
        // The digit preference only applies to Arabic layouts; English must
        // never render Arabic-Indic digits even if the flag is set.
        assertEquals(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
            KeyboardLayoutPolicy.numberRowDigits(isArabic = false, useArabicIndic = true)
        )
    }

    @Test
    fun numberRowHasTenDigitsInEveryMode() {
        val modes = listOf(
            KeyboardLayoutPolicy.numberRowDigits(true, false),
            KeyboardLayoutPolicy.numberRowDigits(true, true),
            KeyboardLayoutPolicy.numberRowDigits(false, false),
            KeyboardLayoutPolicy.numberRowDigits(false, true)
        )
        modes.forEach { row -> assertEquals(10, row.size) }
    }

    // --- Symbols key label: Western digits for English, shipped label for Arabic ---

    @Test
    fun symbolsKeyLabelShowsWesternDigitsForEnglish() {
        assertEquals("?123", KeyboardLayoutPolicy.symbolsKeyLabel(isArabic = false))
    }

    @Test
    fun symbolsKeyLabelKeepsArabicDigitsForArabic() {
        assertEquals("?١٢٣", KeyboardLayoutPolicy.symbolsKeyLabel(isArabic = true))
    }

    // --- Comma key: label and committed output must agree per language ---

    @Test
    fun englishCommaKeyShowsAndCommitsWesternComma() {
        val label = KeyboardLayoutPolicy.commaKeyLabel(isArabic = false)
        val output = KeyboardLayoutPolicy.commaKeyOutput(isArabic = false)
        assertEquals(",", label)
        assertEquals(label, output)
    }

    @Test
    fun arabicCommaKeyShowsAndCommitsArabicComma() {
        val label = KeyboardLayoutPolicy.commaKeyLabel(isArabic = true)
        val output = KeyboardLayoutPolicy.commaKeyOutput(isArabic = true)
        assertEquals("،", label)
        assertEquals(label, output)
    }

    @Test
    fun commaKeyDiffersBetweenLanguages() {
        assertNotEquals(
            KeyboardLayoutPolicy.commaKeyLabel(isArabic = true),
            KeyboardLayoutPolicy.commaKeyLabel(isArabic = false)
        )
    }

    // --- Spacebar label ---

    @Test
    fun spaceKeyLabelPerLanguage() {
        assertEquals("مسافة", KeyboardLayoutPolicy.spaceKeyLabel(isArabic = true))
        assertEquals("Space", KeyboardLayoutPolicy.spaceKeyLabel(isArabic = false))
    }

    // --- Enter target: glyph must reflect the editor action ---

    @Test
    fun enterLabelMapsEachEditorAction() {
        assertEquals("⌕", KeyboardLayoutPolicy.enterKeyLabel(EditorInfo.IME_ACTION_SEARCH))
        assertEquals("➤", KeyboardLayoutPolicy.enterKeyLabel(EditorInfo.IME_ACTION_SEND))
        assertEquals("↗", KeyboardLayoutPolicy.enterKeyLabel(EditorInfo.IME_ACTION_GO))
        assertEquals("↓", KeyboardLayoutPolicy.enterKeyLabel(EditorInfo.IME_ACTION_NEXT))
    }

    @Test
    fun enterLabelFallsBackToReturnGlyph() {
        assertEquals("↵", KeyboardLayoutPolicy.enterKeyLabel(EditorInfo.IME_ACTION_NONE))
        assertEquals("↵", KeyboardLayoutPolicy.enterKeyLabel(EditorInfo.IME_ACTION_UNSPECIFIED))
        assertEquals("↵", KeyboardLayoutPolicy.enterKeyLabel(EditorInfo.IME_ACTION_DONE))
        assertEquals("↵", KeyboardLayoutPolicy.enterKeyLabel(EditorInfo.IME_ACTION_PREVIOUS))
    }

    // --- Backspace / Enter geometry: stable, language-independent ---

    @Test
    fun backspaceGeometryIsLanguageIndependent() {
        // Same weight, gap and side for Arabic and English — the values are
        // constants by construction; assert the contract so a future
        // per-language override fails loudly here first.
        assertTrue(KeyboardLayoutPolicy.BACKSPACE_WEIGHT > 1f)
        assertTrue(KeyboardLayoutPolicy.BACKSPACE_GAP_DP >= 0)
        assertEquals(KeyboardLayoutPolicy.SHIFT_WEIGHT, KeyboardLayoutPolicy.BACKSPACE_WEIGHT, 0f)
    }

    @Test
    fun enterGeometryIsWideEnoughAndSeparated() {
        assertTrue(KeyboardLayoutPolicy.ENTER_WIDTH_DP >= 48)
        assertTrue(KeyboardLayoutPolicy.ENTER_GAP_DP >= 4)
    }
}
