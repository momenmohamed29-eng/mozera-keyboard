package com.liquidglass.keyboard

/**
 * Pure decision helpers for the non-atomic autocorrect commit path.
 *
 * deleteSurroundingText() + commitText() are two separate InputConnection
 * calls: they are NOT atomic. These helpers encode the safety rules:
 *  - never modify text when the word at the cursor no longer matches
 *    (fast typing / user moved on);
 *  - never cache a prefetch result when the dictionary is not ready, so a
 *    transient not-ready state cannot permanently disable autocorrect;
 *  - a correction is applied only when a non-empty, different cached value
 *    exists.
 */
object AutocorrectCommitPolicy {
    fun shouldApplyCorrection(cached: String?, typed: String, wordStillMatches: Boolean): Boolean =
        wordStillMatches && !cached.isNullOrEmpty() && cached != typed

    fun shouldCachePrefetch(dictionaryReady: Boolean): Boolean = dictionaryReady

    /** On a failed commit, restore the original typed word + boundary. */
    fun restoreTextOnCommitFailure(typed: String, boundary: String): String =
        typed + boundary
}
