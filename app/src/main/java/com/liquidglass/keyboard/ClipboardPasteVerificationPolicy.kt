package com.liquidglass.keyboard

/** Result of checking whether a clipboard paste really landed in the editor. */
enum class PasteVerificationResult { VERIFIED, FAILED, UNVERIFIABLE }

/**
 * Cursor-anchored paste verification (review note 4).
 *
 * Instead of searching for the pasted text anywhere in the surrounding text
 * (which gives false positives when the same words already existed), the
 * expected text-before-cursor is computed from the pre-paste state and must
 * match at the cursor position. Editors that do not expose surrounding text
 * (null or empty read) are reported as UNVERIFIABLE instead of guessed.
 */
object ClipboardPasteVerificationPolicy {
    /** Max characters compared at the cursor tail. */
    const val COMPARE_WINDOW = 120

    /** Expected text before the cursor after a successful paste. */
    fun expectedBeforeCursor(
        beforeCursor: String,
        deleteBeforeCursor: Int,
        insertedText: String,
        appendSpace: Boolean
    ): String {
        val delete = deleteBeforeCursor.coerceIn(0, beforeCursor.length)
        val kept = beforeCursor.substring(0, beforeCursor.length - delete)
        return kept + insertedText + if (appendSpace) " " else ""
    }

    /** Tail window compared at the cursor (bounded IPC read size). */
    fun expectedSuffix(expectedBeforeCursor: String): String =
        expectedBeforeCursor.takeLast(COMPARE_WINDOW)

    /**
     * @param observedBeforeCursor text read back from the editor after the
     * commit, or null when the editor refuses to expose surrounding text.
     */
    fun evaluate(expectedSuffix: String, observedBeforeCursor: String?): PasteVerificationResult {
        if (expectedSuffix.isEmpty()) return PasteVerificationResult.UNVERIFIABLE
        if (observedBeforeCursor == null) return PasteVerificationResult.UNVERIFIABLE
        // Many editors return null/empty for surrounding text even after a
        // successful commit — never call that a failure or a verified paste.
        if (observedBeforeCursor.isEmpty()) return PasteVerificationResult.UNVERIFIABLE
        if (observedBeforeCursor.length >= expectedSuffix.length &&
            observedBeforeCursor.endsWith(expectedSuffix)
        ) return PasteVerificationResult.VERIFIED
        // Editor exposes a shorter read window than requested: when the whole
        // observed text is a proper suffix of the expected text the cursor is
        // still consistent with the paste, so it cannot be judged.
        if (observedBeforeCursor.length < expectedSuffix.length &&
            expectedSuffix.endsWith(observedBeforeCursor)
        ) return PasteVerificationResult.UNVERIFIABLE
        return PasteVerificationResult.FAILED
    }

    /** Paste counts as done for VERIFIED and for editors that cannot report. */
    fun countsAsPasted(result: PasteVerificationResult): Boolean =
        result != PasteVerificationResult.FAILED

    /**
     * Each invoked InputConnection edit returns Boolean. A `false` result is a
     * real refusal; null means the operation was not needed and is skipped.
     * Any invoked `false` fails the whole paste.
     */
    fun operationsSucceeded(operationResults: List<Boolean?>): Boolean =
        operationResults.none { it == false }

    /**
     * Final paste decision: every executed edit must return true, AND the
     * cursor verification must not be FAILED. UNVERIFIABLE (editor hides
     * surrounding text) can never override a `false` edit result.
     */
    fun pasteSucceeded(
        operationResults: List<Boolean?>,
        verification: PasteVerificationResult
    ): Boolean = operationsSucceeded(operationResults) && countsAsPasted(verification)

    /** What a failed attempt actually left in the editor (read-only check). */
    enum class PasteInsertionState {
        NOTHING_INSERTED,
        PARTIAL_INSERTED,
        FULL_INSERTED,
        UNKNOWN
    }

    /**
     * Inspects the editor text after a failed attempt. Android
     * InputConnection cannot be rolled back, so this only classifies the
     * state; it never suggests a compensating delete or re-insert.
     *
     * @param beforeCursor text before the cursor captured BEFORE any edit.
     * @param insertedText the text the paste tried to insert.
     * @param observedBeforeCursor text read back after the failure, or null.
     */
    fun insertionState(
        beforeCursor: String,
        insertedText: String,
        observedBeforeCursor: String?
    ): PasteInsertionState {
        if (insertedText.isEmpty()) return PasteInsertionState.UNKNOWN
        if (observedBeforeCursor == null || observedBeforeCursor.isEmpty()) {
            // Editor hides surrounding text: cannot prove nothing landed.
            return PasteInsertionState.UNKNOWN
        }
        if (observedBeforeCursor == beforeCursor) {
            return PasteInsertionState.NOTHING_INSERTED
        }
        if (!observedBeforeCursor.startsWith(beforeCursor)) {
            return PasteInsertionState.UNKNOWN
        }
        val remainder = observedBeforeCursor.substring(beforeCursor.length)
        return when {
            remainder == insertedText || remainder == "$insertedText " ->
                PasteInsertionState.FULL_INSERTED
            remainder.isNotEmpty() && insertedText.startsWith(remainder) ->
                PasteInsertionState.PARTIAL_INSERTED
            else -> PasteInsertionState.UNKNOWN
        }
    }

    /**
     * A full paste retry is safe ONLY when the editor proves nothing landed.
     * Partial/full/unknown states block the retry to prevent duplicate text.
     */
    fun retryFullPasteAllowed(state: PasteInsertionState): Boolean =
        state == PasteInsertionState.NOTHING_INSERTED
}
