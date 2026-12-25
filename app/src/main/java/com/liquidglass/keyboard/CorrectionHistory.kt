package com.liquidglass.keyboard

/**
 * Reversible autocorrect/hamza edits (requirements §3 / user bug B).
 *
 * Every automatic replacement stores the original typed word. Pressing
 * Backspace immediately after the replacement restores the original word and
 * reports the edit as rejected so the keyboard can stop overriding it.
 */
internal data class CorrectionEdit(
    val typedWord: String,
    val correctedWord: String,
    val boundary: String
)

internal data class CorrectionUndo(
    /** Characters to delete before the cursor to remove the correction. */
    val deleteChars: Int,
    /** Original typed word to restore at the cursor. */
    val restoreText: String,
    /** The edit that was reverted (for rejection learning). */
    val edit: CorrectionEdit
)

internal class CorrectionHistory(private val limit: Int = 8) {
    private val edits = ArrayDeque<CorrectionEdit>()

    fun record(edit: CorrectionEdit) {
        if (edit.typedWord == edit.correctedWord) return
        edits.addLast(edit)
        while (edits.size > limit) edits.removeFirst()
    }

    fun peek(): CorrectionEdit? = edits.lastOrNull()

    fun clear() = edits.clear()

    /** True when Backspace can undo the last correction at [beforeCursor]. */
    fun undo(beforeCursor: String): CorrectionUndo? {
        val edit = edits.lastOrNull() ?: return null
        val replaced = edit.correctedWord + edit.boundary
        if (replaced.isEmpty() || !beforeCursor.endsWith(replaced)) {
            // Cursor moved or text changed: the edit is no longer undoable.
            edits.clear()
            return null
        }
        edits.removeLast()
        // Delete only the corrected word (not the boundary), and restore the
        // original typed word WITH its original boundary so trailing punctuation
        // (space, comma, etc.) is preserved. The previous implementation deleted
        // both the corrected word and the boundary, which caused the original
        // trailing space/punctuation to be lost.
        return CorrectionUndo(
            deleteChars = edit.correctedWord.length,
            restoreText = edit.typedWord + edit.boundary,
            edit = edit
        )
    }
}
