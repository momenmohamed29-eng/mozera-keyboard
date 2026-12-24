package com.liquidglass.keyboard

import com.liquidglass.keyboard.ClipboardPasteVerificationPolicy.PasteInsertionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardPasteVerificationPolicyTest {
    private fun evaluate(before: String, inserted: String, appendSpace: Boolean, observed: String?): PasteVerificationResult {
        val expected = ClipboardPasteVerificationPolicy.expectedBeforeCursor(
            beforeCursor = before,
            deleteBeforeCursor = 0,
            insertedText = inserted,
            appendSpace = appendSpace
        )
        return ClipboardPasteVerificationPolicy.evaluate(
            ClipboardPasteVerificationPolicy.expectedSuffix(expected),
            observed
        )
    }

    @Test
    fun exactPostPasteStateIsVerified() {
        assertEquals(
            PasteVerificationResult.VERIFIED,
            evaluate("hello ", "copied text", false, "hello copied text")
        )
    }

    @Test
    fun wordSuggestionWithTrailingSpaceIsVerified() {
        val expected = ClipboardPasteVerificationPolicy.expectedBeforeCursor(
            beforeCursor = "say hel",
            deleteBeforeCursor = 3,
            insertedText = "hello",
            appendSpace = true
        )
        assertEquals(
            PasteVerificationResult.VERIFIED,
            ClipboardPasteVerificationPolicy.evaluate(
                ClipboardPasteVerificationPolicy.expectedSuffix(expected),
                "say hello "
            )
        )
    }

    @Test
    fun textAlreadyPresentEarlierDoesNotFakeSuccess() {
        // Same text existed earlier, but the cursor is not after a paste.
        val result = evaluate("copied text and more", "copied text", false, "copied text and more")
        assertEquals(PasteVerificationResult.FAILED, result)
        assertFalse(ClipboardPasteVerificationPolicy.countsAsPasted(result))
    }

    @Test
    fun partialPasteIsFailed() {
        assertEquals(
            PasteVerificationResult.FAILED,
            evaluate("hello ", "copied text", false, "hello copied")
        )
    }

    @Test
    fun unreadableSurroundingTextIsUnverifiableNotFalseSuccess() {
        assertEquals(PasteVerificationResult.UNVERIFIABLE, evaluate("hello ", "abc", false, null))
        assertEquals(PasteVerificationResult.UNVERIFIABLE, evaluate("hello ", "abc", false, ""))
        assertTrue(ClipboardPasteVerificationPolicy.countsAsPasted(PasteVerificationResult.UNVERIFIABLE))
    }

    @Test
    fun shortEditorReadWindowIsUnverifiableNotFailed() {
        val expected = "prefix " + "x".repeat(150) + " tail"
        val suffix = ClipboardPasteVerificationPolicy.expectedSuffix(expected)
        val shortObserved = suffix.takeLast(40)
        assertEquals(
            PasteVerificationResult.UNVERIFIABLE,
            ClipboardPasteVerificationPolicy.evaluate(suffix, shortObserved)
        )
        // Arbitrary short text that is not the cursor tail is a failure.
        assertEquals(
            PasteVerificationResult.FAILED,
            ClipboardPasteVerificationPolicy.evaluate(suffix, "something else")
        )
    }

    @Test
    fun expectedSuffixIsBounded() {
        val expected = "a".repeat(300)
        val suffix = ClipboardPasteVerificationPolicy.expectedSuffix(expected)
        assertEquals(ClipboardPasteVerificationPolicy.COMPARE_WINDOW, suffix.length)
    }

    @Test
    fun deletionBeforeCursorIsAppliedBeforeExpectedText() {
        val expected = ClipboardPasteVerificationPolicy.expectedBeforeCursor(
            beforeCursor = "say hel",
            deleteBeforeCursor = 3,
            insertedText = "hello",
            appendSpace = true
        )
        assertEquals("say hello ", expected)
    }

    @Test
    fun emptyInsertedTextIsUnverifiable() {
        val result = ClipboardPasteVerificationPolicy.evaluate("", "anything")
        assertEquals(PasteVerificationResult.UNVERIFIABLE, result)
    }

    @Test
    fun refusedCommitOperationFailsThePasteEvenWhenVerified() {
        assertFalse(
            ClipboardPasteVerificationPolicy.pasteSucceeded(
                listOf(false), PasteVerificationResult.VERIFIED
            )
        )
    }

    @Test
    fun refusedCommitCannotBeOverriddenByUnverifiableState() {
        // Editor hides surrounding text AND commitText returned false: fail.
        assertFalse(
            ClipboardPasteVerificationPolicy.pasteSucceeded(
                listOf(false), PasteVerificationResult.UNVERIFIABLE
            )
        )
    }

    @Test
    fun refusedDeleteFailsEvenWhenFollowingCommitReturnedTrue() {
        assertFalse(
            ClipboardPasteVerificationPolicy.pasteSucceeded(
                listOf(false, true), PasteVerificationResult.UNVERIFIABLE
            )
        )
    }

    @Test
    fun successfulCommitWithUnverifiableEditorCountsAsPasted() {
        assertTrue(
            ClipboardPasteVerificationPolicy.pasteSucceeded(
                listOf(true), PasteVerificationResult.UNVERIFIABLE
            )
        )
    }

    @Test
    fun failedCursorVerificationRejectsSuccessfulOperations() {
        assertFalse(
            ClipboardPasteVerificationPolicy.pasteSucceeded(
                listOf(true), PasteVerificationResult.FAILED
            )
        )
    }

    @Test
    fun everyExecutedOperationMustReturnTrue() {
        assertTrue(ClipboardPasteVerificationPolicy.operationsSucceeded(listOf(true, true)))
        assertTrue(ClipboardPasteVerificationPolicy.operationsSucceeded(listOf(true)))
        assertTrue(ClipboardPasteVerificationPolicy.operationsSucceeded(emptyList()))
        assertFalse(ClipboardPasteVerificationPolicy.operationsSucceeded(listOf(true, false)))
        assertFalse(ClipboardPasteVerificationPolicy.operationsSucceeded(listOf(false, true)))
        assertFalse(ClipboardPasteVerificationPolicy.operationsSucceeded(listOf(false)))
    }

    @Test
    fun skippedOperationsAreIgnoredButNeverHideAFailure() {
        // null = operation not needed (for example no delete for a raw paste).
        assertTrue(ClipboardPasteVerificationPolicy.operationsSucceeded(listOf(null, true)))
        assertFalse(ClipboardPasteVerificationPolicy.operationsSucceeded(listOf(null, false)))
    }

    // ---- Partial failure states (review fix: no rollback in InputConnection) ----

    private fun state(
        before: String?,
        windowFull: Boolean = false,
        inserted: String,
        observed: String?
    ) = ClipboardPasteVerificationPolicy.insertionState(
        beforeCursor = before,
        beforeWindowFull = windowFull,
        insertedText = inserted,
        observedBeforeCursor = observed
    )

    @Test
    fun unchangedEditorMeansNothingWasInsertedAndRetryIsAllowed() {
        val result = state("say ", inserted = "hello world", observed = "say ")
        assertEquals(PasteInsertionState.NOTHING_INSERTED, result)
        assertTrue(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(result))
    }

    @Test
    fun someInsertedCharactersMeanPartialStateAndBlockFullRetry() {
        // commitText returned false after inserting only part of the payload.
        val result = state("say ", inserted = "hello world", observed = "say hello ")
        assertEquals(PasteInsertionState.PARTIAL_INSERTED, result)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(result))
        // Deleting or re-pasting here would duplicate or remove user text.
    }

    @Test
    fun fullTextWithoutSpaceMeansFullInsertedAndBlocksSpaceRetry() {
        // Word inserted, trailing space failed: retrying the chip would
        // re-insert or delete the word, so the retry is blocked.
        val result = state("say ", inserted = "hello", observed = "say hello")
        assertEquals(PasteInsertionState.FULL_INSERTED, result)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(result))
        // Space already present is also FULL, not a partial state.
        assertEquals(
            PasteInsertionState.FULL_INSERTED,
            state("say ", inserted = "hello", observed = "say hello ")
        )
    }

    @Test
    fun unreadableOrUnexpectedEditorStateIsUnknownAndBlocksFullRetry() {
        listOf(null, "different text").forEach { observed ->
            val result = state("say ", inserted = "hello", observed = observed)
            assertEquals(PasteInsertionState.UNKNOWN, result)
            assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(result))
        }
        // Editor changed in a way not caused by this paste (user typed).
        assertEquals(
            PasteInsertionState.UNKNOWN,
            state("say ", inserted = "hello", observed = "say hello there")
        )
    }

    @Test
    fun deleteSucceededThenCommitFailedShowsNothingInsertedForRawPaste() {
        // Raw clipboard chip has deleteBeforeCursor = 0, so a true delete
        // result followed by commit false leaves the field unchanged.
        val result = state("abc", inserted = "payload", observed = "abc")
        assertEquals(PasteInsertionState.NOTHING_INSERTED, result)
        assertTrue(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(result))
    }

    @Test
    fun partialStateNeverCountsAsPasted() {
        assertFalse(
            ClipboardPasteVerificationPolicy.pasteSucceeded(
                listOf(true, false), PasteVerificationResult.FAILED
            )
        )
        // Even if the cursor looked unverifiable, a false edit still fails.
        assertFalse(
            ClipboardPasteVerificationPolicy.pasteSucceeded(
                listOf(true, false), PasteVerificationResult.UNVERIFIABLE
            )
        )
    }

    // ---- Empty field vs failed read (review fix 2) ----

    @Test
    fun emptyFieldWithSuccessfulReadAndUnchangedTextAllowsRetry() {
        // A successful read of an empty field is "" (not null): when the
        // second read is also "" nothing was inserted.
        val result = state("", inserted = "hello", observed = "")
        assertEquals(PasteInsertionState.NOTHING_INSERTED, result)
        assertTrue(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(result))
    }

    @Test
    fun emptyFieldWithFailedReadIsUnknownAndBlocksRetry() {
        // First read unavailable (null) — even if second read returns "".
        val firstFailed = state(null, inserted = "hello", observed = "")
        assertEquals(PasteInsertionState.UNKNOWN, firstFailed)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(firstFailed))
        // Second read unavailable.
        val secondFailed = state("", inserted = "hello", observed = null)
        assertEquals(PasteInsertionState.UNKNOWN, secondFailed)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(secondFailed))
        // Both reads unavailable.
        assertEquals(
            PasteInsertionState.UNKNOWN,
            state(null, inserted = "hello", observed = null)
        )
    }

    @Test
    fun emptyFieldPartialOrFullInsertIsDetected() {
        assertEquals(
            PasteInsertionState.PARTIAL_INSERTED,
            state("", inserted = "hello", observed = "hel")
        )
        assertEquals(
            PasteInsertionState.FULL_INSERTED,
            state("", inserted = "hello", observed = "hello")
        )
        assertEquals(
            PasteInsertionState.UNKNOWN,
            state("", inserted = "hello", observed = "something else")
        )
    }

    // ---- Text before cursor longer than 200 characters (review fix 1) ----

    private val oldWindow = "b".repeat(200)
    private val olderPrefix = "older-text-that-came-before-the-window-".repeat(10)

    @Test
    fun longFieldUnchangedTextIsNothingInsertedDespiteOlderPrefix() {
        // First read returned only the last 200 chars; the second read returns
        // extra older text before that window. Suffix comparison must classify
        // this as NOTHING_INSERTED, not UNKNOWN.
        val observed = olderPrefix + oldWindow
        val result = state(oldWindow, windowFull = true, inserted = "copied payload", observed = observed)
        assertEquals(PasteInsertionState.NOTHING_INSERTED, result)
        assertTrue(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(result))
    }

    @Test
    fun longFieldPartialInsertionAfter200CharsIsDetectedAndBlocksRetry() {
        // Part of the payload landed after the 200-char window.
        val observed = olderPrefix + oldWindow + "copied pa"
        val result = state(oldWindow, windowFull = true, inserted = "copied payload", observed = observed)
        assertEquals(PasteInsertionState.PARTIAL_INSERTED, result)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(result))
    }

    @Test
    fun longFieldFullInsertionWithFailedSpaceIsDetected() {
        val withoutSpace = olderPrefix + oldWindow + "copied payload"
        val result = state(oldWindow, windowFull = true, inserted = "copied payload", observed = withoutSpace)
        assertEquals(PasteInsertionState.FULL_INSERTED, result)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(result))
        // Space succeeded: also FULL.
        assertEquals(
            PasteInsertionState.FULL_INSERTED,
            state(oldWindow, windowFull = true, inserted = "copied payload", observed = withoutSpace + " ")
        )
    }

    @Test
    fun longFieldUnknownStateBlocksRetry() {
        // Post-failure read missing or unrelated to the pre-paste window.
        val missing = state(oldWindow, windowFull = true, inserted = "copied payload", observed = null)
        assertEquals(PasteInsertionState.UNKNOWN, missing)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(missing))
        val unrelated = state(oldWindow, windowFull = true, inserted = "copied payload", observed = "b".repeat(100))
        assertEquals(PasteInsertionState.UNKNOWN, unrelated)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(unrelated))
        // A payload that ends with the window text must still be FULL, not NOTHING.
        val overlapping = state("abc", inserted = "xabc", observed = "abcxabc")
        assertEquals(PasteInsertionState.FULL_INSERTED, overlapping)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(overlapping))
    }
}
