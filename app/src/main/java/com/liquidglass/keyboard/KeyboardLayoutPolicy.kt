package com.liquidglass.keyboard

/**
 * Pure, device-free policy for keyboard layout decisions.
 *
 * Repair group 1 (Arabic/English layout correctness) extracts every layout
 * rule that can be decided without an Android [android.content.Context] so
 * the rules are unit-testable on the JVM and cannot drift between the live
 * IME, the settings preview, and future layout surfaces.
 *
 * Source of truth: docs/engineering/MOZERA_REQUIREMENTS_MASTER.md §2
 * ("Languages and keyboard layouts").
 */
internal object KeyboardLayoutPolicy {

    /**
     * Top number-row digits, visual left-to-right order.
     *
     * Requirements §2: Arabic row order is `0 9 8 7 6 5 4 3 2 1` (so RTL
     * reading keeps 1..0 in the agreed visual order), English is `1..0`.
     * Arabic-Indic digits follow the same orders when that preference is on;
     * non-Arabic layouts always keep Western digits.
     */
    fun numberRowDigits(isArabic: Boolean, useArabicIndic: Boolean): List<String> = when {
        isArabic && useArabicIndic -> listOf("٠", "٩", "٨", "٧", "٦", "٥", "٤", "٣", "٢", "١")
        isArabic -> listOf("0", "9", "8", "7", "6", "5", "4", "3", "2", "1")
        else -> listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
    }

    /**
     * Label of the symbols key. Arabic keeps the shipped "?١٢٣" label;
     * English must show Western "?123" instead of Arabic-Indic digits.
     */
    fun symbolsKeyLabel(isArabic: Boolean): String = if (isArabic) "?١٢٣" else "?123"

    /**
     * Comma key label: the Arabic comma U+060C in Arabic layouts and the
     * Western comma in every other layout. The committed character uses the
     * same rule so the label can never disagree with the output.
     */
    fun commaKeyLabel(isArabic: Boolean): String = if (isArabic) "،" else ","

    /** Character committed by the comma key; mirrors [commaKeyLabel]. */
    fun commaKeyOutput(isArabic: Boolean): String = commaKeyLabel(isArabic)

    /** Spacebar label per language; non-Arabic keeps the English word. */
    fun spaceKeyLabel(isArabic: Boolean): String = if (isArabic) "مسافة" else "Space"

    /**
     * Enter key glyph for the editor's requested action so the key visually
     * matches what pressing it will do (search/send/go/next/enter).
     * Mirrors the mapping previously inlined in LiquidGlassImeService.
     * [imeAction] must already be masked with
     * [android.view.inputmethod.EditorInfo.IME_MASK_ACTION].
     */
    fun enterKeyLabel(imeAction: Int): String = when (imeAction) {
        android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH -> "⌕"
        android.view.inputmethod.EditorInfo.IME_ACTION_SEND -> "➤"
        android.view.inputmethod.EditorInfo.IME_ACTION_GO -> "↗"
        android.view.inputmethod.EditorInfo.IME_ACTION_NEXT -> "↓"
        else -> "↵"
    }

    /**
     * Backspace weight relative to letter keys. Identical for Arabic and
     * English so the key does not change size when the language swaps
     * (requirement: "Backspace stays on the agreed physical side in Arabic
     * and English").
     */
    const val BACKSPACE_WEIGHT = 1.35f

    /** Shift weight for English letter rows; unused for Arabic. */
    const val SHIFT_WEIGHT = 1.35f

    /** Fixed gap in dp between the last letter and Backspace. */
    const val BACKSPACE_GAP_DP = 5

    /** Enter key width in dp — wide enough to read as the primary action. */
    const val ENTER_WIDTH_DP = 58

    /** Start margin in dp that separates Enter from the adjacent key. */
    const val ENTER_GAP_DP = 5
}
