package com.liquidglass.keyboard

/**
 * Immutable symbol-page definitions used by the IME.
 *
 * Keeping layout data outside the service makes it independently reviewable
 * and prevents UI/service lifecycle changes from accidentally altering symbols.
 */
internal object KeyboardSymbolLayouts {
    /** English ?123 page: digits, @#$_&-+()/, then *"' : ; ! ? + Backspace. */
    val primary: List<List<String>> = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/"),
        listOf("*", "\"", "'", ":", ";", "!", "?")
    )

    /** Gboard =\< page: currencies, math row, marks + Backspace. */
    val secondary: List<List<String>> = listOf(
        listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\"),
        listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "∆"),
        listOf("%", "©", "®", "™", "✓", "[", "]")
    )

    /**
     * Arabic ?١٢٣ page uses the Arabic question mark U+061F "؟" as the key
     * label AND output, so the glyph and the inserted character agree. The
     * English "?" stays unchanged in every non-Arabic layout.
     */
    fun primaryFor(isArabic: Boolean): List<List<String>> {
        if (!isArabic) return primary
        return primary.map { row -> row.map { key -> if (key == "?") "؟" else key } }
    }
}
