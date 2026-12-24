package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardImageInsertionPolicyTest {
    @Test
    fun canStartWhenNotAlreadyInserting() {
        assertTrue(ClipboardImageInsertionPolicy.canStart(emptySet(), "a.png"))
    }

    @Test
    fun cannotStartWhenAlreadyInsertingSameFile() {
        assertFalse(ClipboardImageInsertionPolicy.canStart(setOf("a.png"), "a.png"))
    }

    @Test
    fun cannotStartForBlankFileName() {
        assertFalse(ClipboardImageInsertionPolicy.canStart(emptySet(), " "))
    }

    @Test
    fun startAddsFileNameOnlyWhenAllowed() {
        assertEquals(setOf("a.png"), ClipboardImageInsertionPolicy.start(emptySet(), "a.png"))
        assertEquals(setOf("a.png"), ClipboardImageInsertionPolicy.start(setOf("a.png"), "a.png"))
    }

    @Test
    fun finishRemovesFileName() {
        assertEquals(emptySet<String>(), ClipboardImageInsertionPolicy.finish(setOf("a.png"), "a.png"))
    }
}
