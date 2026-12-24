package com.liquidglass.keyboard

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
}
