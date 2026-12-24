package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionCommitPolicyTest {
    @Test
    fun wordSuggestionInsertsExactlyOneTrailingSpace() {
        val plan = SuggestionCommitPolicy.plan(
            suggestion = "hello",
            replaceLength = 3,
            beforeCursor = "say hel",
            afterCursor = "",
            isClipboardChip = false
        )
        assertEquals(3, plan.deleteBeforeCursor)
        assertEquals("hello", plan.textToCommit)
        assertTrue(plan.appendSpace)
    }

    @Test
    fun noSpaceWhenOneAlreadyFollowsTheCursor() {
        val plan = SuggestionCommitPolicy.plan(
            suggestion = "hello",
            replaceLength = 3,
            beforeCursor = "say hel",
            afterCursor = " there",
            isClipboardChip = false
        )
        assertFalse(plan.appendSpace)
    }

    @Test
    fun nextWordAfterSpaceGetsTrailingSpaceButNoDuplicateSpace() {
        val plan = SuggestionCommitPolicy.plan(
            suggestion = "are",
            replaceLength = 0,
            beforeCursor = "how ",
            afterCursor = "",
            isClipboardChip = false
        )
        assertEquals("are", plan.textToCommit)
        assertTrue(plan.appendSpace)
    }

    @Test
    fun typedWordChipOnlyAddsTheSpace() {
        val plan = SuggestionCommitPolicy.plan(
            suggestion = "اطتر",
            replaceLength = 0,
            beforeCursor = "انا اطتر",
            afterCursor = "",
            isClipboardChip = false
        )
        assertEquals(0, plan.deleteBeforeCursor)
        assertEquals("", plan.textToCommit)
        assertTrue(plan.appendSpace)
    }

    @Test
    fun typedWordChipNeverAddsDoubleSpace() {
        val plan = SuggestionCommitPolicy.plan(
            suggestion = "اطتر",
            replaceLength = 0,
            beforeCursor = "انا اطتر ",
            afterCursor = "",
            isClipboardChip = false
        )
        assertFalse(plan.appendSpace)
    }

    @Test
    fun clipboardChipPastesExactlyAndNeverAddsSpace() {
        val plan = SuggestionCommitPolicy.plan(
            suggestion = "copied text",
            replaceLength = 0,
            beforeCursor = "",
            afterCursor = "",
            isClipboardChip = true
        )
        assertEquals("copied text", plan.textToCommit)
        assertFalse(plan.appendSpace)
    }

    @Test
    fun emojiSuggestionHasNoTrailingSpace() {
        val plan = SuggestionCommitPolicy.plan(
            suggestion = "❤️",
            replaceLength = 4,
            beforeCursor = "love",
            afterCursor = "",
            isClipboardChip = false
        )
        assertEquals("❤️", plan.textToCommit)
        assertFalse(plan.appendSpace)
    }

    @Test
    fun questionMarkEndingArabicPhraseDoesNotGetExtraSpace() {
        val plan = SuggestionCommitPolicy.plan(
            suggestion = "إيه الأخبار؟",
            replaceLength = 3,
            beforeCursor = "قول إيه",
            afterCursor = "",
            isClipboardChip = false
        )
        assertEquals("إيه الأخبار؟", plan.textToCommit)
        assertFalse(plan.appendSpace)
    }

    @Test
    fun arabicWordSuggestionGetsTrailingSpace() {
        val plan = SuggestionCommitPolicy.plan(
            suggestion = "أكثر",
            replaceLength = 4,
            beforeCursor = "هذا اطتر",
            afterCursor = "",
            isClipboardChip = false
        )
        assertEquals("أكثر", plan.textToCommit)
        assertTrue(plan.appendSpace)
    }
}
