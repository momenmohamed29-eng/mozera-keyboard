package com.liquidglass.keyboard

/**
 * Pure decision for tapping a suggestion chip (requirements §4 / user bug C).
 *
 * Tapping a suggested word replaces the typed prefix, inserts the suggestion
 * and appends exactly ONE trailing space so typing continues immediately.
 * Clipboard chips, emoji-only chips, suggestions that already end with
 * punctuation/space, and cursors that already sit before whitespace never get
 * a duplicate or unwanted space.
 */
internal data class SuggestionCommitPlan(
    /** UTF-16 units to delete immediately before the cursor. */
    val deleteBeforeCursor: Int,
    /** Text to commit before any appended space (empty when the word is already there). */
    val textToCommit: String,
    /** Append exactly one space after the committed text. */
    val appendSpace: Boolean
)

internal object SuggestionCommitPolicy {
    private const val TERMINAL_PUNCTUATION = ".,!?؟،؛:;…"

    fun plan(
        suggestion: String,
        replaceLength: Int,
        beforeCursor: String,
        afterCursor: String,
        isClipboardChip: Boolean
    ): SuggestionCommitPlan {
        if (suggestion.isEmpty()) return SuggestionCommitPlan(0, "", false)
        val deleteCount = replaceLength.coerceAtLeast(0)
        // Clipboard snippets paste exactly as copied — never inject a space.
        if (isClipboardChip) return SuggestionCommitPlan(deleteCount, suggestion, false)

        // The typed word chip sits beside a correction: the word is already in
        // the field, so tapping it only finishes the word with a space.
        val alreadyTyped = replaceLength == 0 && beforeCursor.trimEnd().endsWith(suggestion)
        val textToCommit = if (alreadyTyped) "" else suggestion
        val effectiveDelete = if (alreadyTyped) 0 else deleteCount
        return SuggestionCommitPlan(effectiveDelete, textToCommit, shouldAppendSpace(
            suggestion = suggestion,
            textToCommit = textToCommit,
            beforeCursor = beforeCursor.dropLast(effectiveDelete.coerceAtMost(beforeCursor.length)),
            afterCursor = afterCursor
        ))
    }

    private fun shouldAppendSpace(
        suggestion: String,
        textToCommit: String,
        beforeCursor: String,
        afterCursor: String
    ): Boolean {
        // Emoji-only suggestions are not words.
        if (suggestion.none { it.isLetterOrDigit() }) return false
        // The suggestion already ends with whitespace or sentence punctuation.
        if (suggestion.last().isWhitespace()) return false
        if (suggestion.last() in TERMINAL_PUNCTUATION) return false
        // The word is already committed and the cursor is already after a space.
        if (textToCommit.isEmpty() && beforeCursor.lastOrNull()?.isWhitespace() == true) return false
        // A space already follows the cursor: never create a double space.
        if (afterCursor.isNotEmpty() && afterCursor.first().isWhitespace()) return false
        return true
    }
}
