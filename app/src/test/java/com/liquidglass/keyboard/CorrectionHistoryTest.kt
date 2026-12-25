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
}
