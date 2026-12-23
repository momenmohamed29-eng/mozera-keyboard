package com.liquidglass.keyboard

/**
 * Immutable symbol-page definitions used by the IME.
 *
 * Keeping layout data outside the service makes it independently reviewable
 * and prevents UI/service lifecycle changes from accidentally altering symbols.
 *
 * Both pages are transcribed from Gboard's real ?123 / =\< layouts (verified
 * against the Gboard APK symbol XML and the user's screenshots, 2026-12-23):
 * the renderer appends Backspace to row 3, exactly like Gboard.
 */
internal object KeyboardSymbolLayouts {
    /** Gboard ?123 page: digits, @#$_&-+()/, then *"' : ; ! ? + Backspace. */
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
}
