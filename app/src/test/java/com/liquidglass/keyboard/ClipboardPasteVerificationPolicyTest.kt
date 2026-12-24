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

    @Test
    fun unchangedEditorMeansNothingWasInsertedAndRetryIsAllowed() {
        val state = ClipboardPasteVerificationPolicy.insertionState("say ", "hello world", "say ")
        assertEquals(PasteInsertionState.NOTHING_INSERTED, state)
        assertTrue(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(state))
    }

    @Test
    fun someInsertedCharactersMeanPartialStateAndBlockFullRetry() {
        // commitText returned false after inserting only part of the payload.
        val state = ClipboardPasteVerificationPolicy.insertionState("say ", "hello world", "say hello ")
        assertEquals(PasteInsertionState.PARTIAL_INSERTED, state)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(state))
        // Deleting or re-pasting here would duplicate or remove user text.
    }

    @Test
    fun fullTextWithoutSpaceMeansFullInsertedAndBlocksSpaceRetry() {
        // Word inserted, trailing space failed: retrying the chip would
        // re-insert or delete the word, so the retry is blocked.
        val state = ClipboardPasteVerificationPolicy.insertionState("say ", "hello", "say hello")
        assertEquals(PasteInsertionState.FULL_INSERTED, state)
        assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(state))
        // Space already present is also FULL, not a partial state.
        assertEquals(
            PasteInsertionState.FULL_INSERTED,
            ClipboardPasteVerificationPolicy.insertionState("say ", "hello", "say hello ")
        )
    }

    @Test
    fun unreadableOrUnexpectedEditorStateIsUnknownAndBlocksFullRetry() {
        listOf(null, "", "different text").forEach { observed ->
            val state = ClipboardPasteVerificationPolicy.insertionState("say ", "hello", observed)
            assertEquals(PasteInsertionState.UNKNOWN, state)
            assertFalse(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(state))
        }
        // Editor changed in a way not caused by this paste (user typed).
        assertEquals(
            PasteInsertionState.UNKNOWN,
            ClipboardPasteVerificationPolicy.insertionState("say ", "hello", "say hello there")
        )
    }

    @Test
    fun deleteSucceededThenCommitFailedShowsNothingInsertedForRawPaste() {
        // Raw clipboard chip has deleteBeforeCursor = 0, so a true delete
        // result followed by commit false leaves the field unchanged.
        val state = ClipboardPasteVerificationPolicy.insertionState("abc", "payload", "abc")
        assertEquals(PasteInsertionState.NOTHING_INSERTED, state)
        assertTrue(ClipboardPasteVerificationPolicy.retryFullPasteAllowed(state))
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
}
