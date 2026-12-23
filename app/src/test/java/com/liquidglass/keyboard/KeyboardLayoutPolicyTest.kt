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
    fun arabicNumberRowMatchesGboardAscendingWesternOrder() {
        // Gboard: Latin digits ascend left-to-right in Arabic too (user
        // feedback 2026-12-23 — "Arabic and English are the same").
        assertEquals(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
            KeyboardLayoutPolicy.numberRowDigits(isArabic = true, useArabicIndic = false)
        )
    }

    @Test
    fun arabicNumberRowUsesAscendingArabicIndicOrder() {
        assertEquals(
            listOf("١", "٢", "٣", "٤", "٥", "٦", "٧", "٨", "٩", "٠"),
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
    fun symbolsKeyLabelUsesArabicQuestionMarkForArabic() {
        // Direction follows the language: ؟ for Arabic, ? for English
        // (user feedback 2026-12-23).
        assertEquals("؟١٢٣", KeyboardLayoutPolicy.symbolsKeyLabel(isArabic = true))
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

    // --- Long-press alternatives popup placement (repair group 2) ---

    @Test
    fun popupCentersAboveAnchorWhenThereIsRoom() {
        val (x, y) = KeyboardLayoutPolicy.popupPosition(
            anchorLeft = 100, anchorTop = 300, anchorWidth = 40, anchorHeight = 48,
            popupWidth = 200, popupHeight = 58,
            parentWidth = 1080, parentHeight = 1900
        )
        // Centered on the anchor:100 + (40-200)/2 =20; above:300-8-58 =234.
        assertEquals(20, x)
        assertEquals(234, y)
    }

    @Test
    fun popupClampsHorizontallyInsideParent() {
        val rightEdge = KeyboardLayoutPolicy.popupPosition(
            anchorLeft = 1000, anchorTop = 300, anchorWidth = 40, anchorHeight = 48,
            popupWidth = 200, popupHeight = 58,
            parentWidth = 1080, parentHeight = 1900
        )
        //1000 +20 -100 =920 exceeds parentWidth-popup-margin =876.
        assertEquals(876, rightEdge.first)

        val leftEdge = KeyboardLayoutPolicy.popupPosition(
            anchorLeft = 0, anchorTop = 300, anchorWidth = 40, anchorHeight = 48,
            popupWidth = 200, popupHeight = 58,
            parentWidth = 1080, parentHeight = 1900
        )
        assertEquals(4, leftEdge.first)
    }

    @Test
    fun popupNeverRendersAboveTopMargin() {
        val (_, y) = KeyboardLayoutPolicy.popupPosition(
            anchorLeft = 100, anchorTop = 30, anchorWidth = 40, anchorHeight = 48,
            popupWidth = 200, popupHeight = 58,
            parentWidth = 1080, parentHeight = 1900
        )
        //30-8-58 is negative — must floor at the margin instead of going off-screen.
        assertEquals(KeyboardLayoutPolicy.POPUP_MARGIN_DP, y)
    }

    @Test
    fun popupNeverRendersBelowParentBounds() {
        val (_, y) = KeyboardLayoutPolicy.popupPosition(
            anchorLeft = 100, anchorTop = 500, anchorWidth = 40, anchorHeight = 48,
            popupWidth = 200, popupHeight = 58,
            parentWidth = 1080, parentHeight = 100
        )
        // A tiny parent forces the popup up: y ≤ parentHeight-popup-margin.
        assertTrue(y <= 100 - 58 - KeyboardLayoutPolicy.POPUP_MARGIN_DP)
    }

    @Test
    fun popupGeometryMeetsAccessibilityTargets() {
        // One alternative cell must reach the48dp touch-target minimum.
        assertEquals(48, KeyboardLayoutPolicy.POPUP_OPTION_HEIGHT_DP)
        assertTrue(KeyboardLayoutPolicy.POPUP_MARGIN_DP >= 4)
        assertTrue(KeyboardLayoutPolicy.POPUP_GAP_DP in 4..16)
    }
}
