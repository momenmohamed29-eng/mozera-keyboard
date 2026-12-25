package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectionHistoryTest {
    @Test
    fun backspaceImmediatelyAfterCorrectionRestoresTypedWord() {
        val history = CorrectionHistory()
        history.record(CorrectionEdit("اطتر", "اكتر", " "))
        val undo = history.undo("انا اطتر اكتر ")
        // The editor text is "انا اطتر اكتر " after autocorrect — only the
        // corrected word is removed (preserving the boundary), the original
        // word plus its boundary is restored.
        assertNotNull(undo)
        assertEquals("اكتر ".length, undo!!.deleteChars)
        assertEquals("اطتر ", undo.restoreText)
        assertEquals("اكتر", undo.edit.correctedWord)
    }

    @Test
    fun undoRestoresWordBeforePunctuationBoundary() {
        val history = CorrectionHistory()
        history.record(CorrectionEdit("احمد", "أحمد", "،"))
        val undo = history.undo("مرحبا أحمد،")
        assertNotNull(undo)
        assertEquals("أحمد،".length, undo!!.deleteChars)
        assertEquals("احمد،", undo.restoreText)
    }

    @Test
    fun undoOnlyWorksOnce() {
        val history = CorrectionHistory()
        history.record(CorrectionEdit("teh", "the", " "))
        assertNotNull(history.undo("teh the "))
        assertNull(history.undo("teh "))
    }

    @Test
    fun unrelatedTextClearsTheUndoEntry() {
        val history = CorrectionHistory()
        history.record(CorrectionEdit("teh", "the", " "))
        assertNull(history.undo("something else"))
        assertNull(history.peek())
    }

    @Test
    fun identicalWordIsNotRecorded() {
        val history = CorrectionHistory()
        history.record(CorrectionEdit("word", "word", " "))
        assertNull(history.peek())
    }

    @Test
    fun mostRecentCorrectionIsUndoneFirst() {
        val history = CorrectionHistory()
        history.record(CorrectionEdit("اول", "أول", " "))
        history.record(CorrectionEdit("تاني", "ثاني", " "))
        val firstUndo = history.undo("اول أول ثاني ")
        assertEquals("تاني ", firstUndo!!.restoreText)
        assertTrue(history.peek()?.correctedWord == "أول")
    }

    // Genuine regression tests: each verifies that applying the undo plan to
    // beforeCursor yields exactly typedWord + boundary in place of
    // correctedWord + boundary, for a range of single-char boundaries, with no
    // dropped or duplicated boundary.
    private fun assertUndoRoundTrip(
        typed: String,
        corrected: String,
        boundary: String,
        prefix: String
    ) {
        val history = CorrectionHistory()
        history.record(CorrectionEdit(typed, corrected, boundary))
        val beforeCursor = prefix + corrected + boundary
        val undo = history.undo(beforeCursor)
        assertNotNull(undo)
        val expectedDelete = (corrected + boundary).length
        assertEquals(expectedDelete, undo!!.deleteChars)
        assertEquals(typed + boundary, undo.restoreText)
        val after = beforeCursor.dropLast(undo.deleteChars) + undo.restoreText
        assertEquals(prefix + typed + boundary, after)
    }

    @Test
    fun undoPreservesSpaceBoundaryRoundTrip() {
        assertUndoRoundTrip("teh", "the", " ", "hello ")
    }

    @Test
    fun undoPreservesCommaBoundaryRoundTrip() {
        assertUndoRoundTrip("hello", "helo", ",", "say ")
    }

    @Test
    fun undoPreservesPeriodBoundaryRoundTrip() {
        assertUndoRoundTrip("done", "don", ".", "all ")
    }

    @Test
    fun undoPreservesExclamationBoundaryRoundTrip() {
        assertUndoRoundTrip("wow", "wo", "!", "oh ")
    }

    @Test
    fun undoPreservesQuestionMarkBoundaryRoundTrip() {
        assertUndoRoundTrip("what", "wat", "?", "")
    }

    @Test
    fun undoPreservesArabicCommaBoundaryRoundTrip() {
        assertUndoRoundTrip("احمد", "أحمد", "،", "مرحبا ")
    }

    @Test
    fun undoPreservesSemicolonBoundaryRoundTrip() {
        assertUndoRoundTrip("a", "b", ";", "x ")
    }

    @Test
    fun undoPreservesColonBoundaryRoundTrip() {
        assertUndoRoundTrip("key", "ky", ":", "map ")
    }

    @Test
    fun undoPreservesArabicQuestionMarkBoundaryRoundTrip() {
        assertUndoRoundTrip("لماذا", "لما", "؟", "")
    }

    @Test
    fun undoNoDuplicationWhenBoundaryPresent() {
        val history = CorrectionHistory()
        history.record(CorrectionEdit("teh", "the", " "))
        val before = "hello the "
        val undo = history.undo(before)!!
        val after = before.dropLast(undo.deleteChars) + undo.restoreText
        assertEquals("hello teh ", after)
        assertTrue(after.endsWith("teh "))
        assertTrue(!after.endsWith("teh  "))
    }

    @Test
    fun undoReturnsNullWhenCursorMoved() {
        val history = CorrectionHistory()
        history.record(CorrectionEdit("teh", "the", " "))
        assertNull(history.undo("hello the  extra"))
        assertNull(history.peek())
    }

    @Test
    fun undoReturnsNullOnBoundaryMismatch() {
        val history = CorrectionHistory()
        history.record(CorrectionEdit("teh", "the", " "))
        assertNull(history.undo("hello the,"))
    }

    @Test
    fun undoHandlesEmptyBoundary() {
        val history = CorrectionHistory()
        history.record(CorrectionEdit("teh", "the", ""))
        val before = "hello the"
        val undo = history.undo(before)
        assertNotNull(undo)
        assertEquals("the".length, undo!!.deleteChars)
        assertEquals("teh", undo.restoreText)
        val after = before.dropLast(undo.deleteChars) + undo.restoreText
        assertEquals("hello teh", after)
    }

    @Test
    fun undoPreservesMultiplePunctuationBoundaries() {
        for (b in listOf(".", ",", "!", "?", "،", "؟", ";", ":")) {
            val history = CorrectionHistory()
            history.record(CorrectionEdit("w", "x", b))
            val before = "pre x" + b
            val undo = history.undo(before)!!
            val after = before.dropLast(undo.deleteChars) + undo.restoreText
            assertEquals("pre w" + b, after)
        }
    }
}
