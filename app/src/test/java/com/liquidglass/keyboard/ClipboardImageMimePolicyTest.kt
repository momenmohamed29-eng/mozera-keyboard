package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardImageMimePolicyTest {
    @Test
    fun exactMatch() {
        assertTrue(ClipboardImageMimePolicy.isCompatible("image/png", arrayOf("image/png")))
    }

    @Test
    fun wildcardMatch() {
        assertTrue(ClipboardImageMimePolicy.isCompatible("image/png", arrayOf("image/*")))
    }

    @Test
    fun mismatch() {
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", arrayOf("image/jpeg")))
    }

    @Test
    fun unknownMime() {
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/*", arrayOf("image/png")))
        assertFalse(ClipboardImageMimePolicy.isCompatible(null, arrayOf("image/png")))
        assertFalse(ClipboardImageMimePolicy.isCompatible("", arrayOf("image/png")))
    }

    @Test
    fun unsupportedEditor() {
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", emptyArray()))
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", null))
    }

    @Test
    fun malformedEditorDeclarationsAreIgnored() {
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", arrayOf("*/*")))
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", arrayOf("image")))
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", arrayOf("image/")))
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", arrayOf("")))
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", arrayOf("image/png; charset=utf-8")))
    }

    @Test
    fun compatibleWildcardPrefix() {
        assertTrue(ClipboardImageMimePolicy.isCompatible("image/png", arrayOf("image/*")))
        assertTrue(ClipboardImageMimePolicy.isCompatible("IMAGE/PNG", arrayOf("image/png")))
    }

    @Test
    fun undeclaredEditorMimesStillAllowInsertionAttempt() {
        assertEquals(
            ClipboardImageMimePolicy.EditorMimeDecision.UNDECLARED,
            ClipboardImageMimePolicy.editorDecision("image/png", null)
        )
        assertEquals(
            ClipboardImageMimePolicy.EditorMimeDecision.UNDECLARED,
            ClipboardImageMimePolicy.editorDecision("image/png", emptyArray())
        )
        assertEquals(
            ClipboardImageMimePolicy.EditorMimeDecision.UNDECLARED,
            ClipboardImageMimePolicy.editorDecision("image/png", arrayOf("", "*/*"))
        )
    }

    @Test
    fun declaredEditorMimesAreClassifiedWithoutChangingStrictCompatibility() {
        assertEquals(
            ClipboardImageMimePolicy.EditorMimeDecision.DECLARED_COMPATIBLE,
            ClipboardImageMimePolicy.editorDecision("image/png", arrayOf("image/png"))
        )
        assertEquals(
            ClipboardImageMimePolicy.EditorMimeDecision.DECLARED_COMPATIBLE,
            ClipboardImageMimePolicy.editorDecision("image/webp", arrayOf("image/*"))
        )
        assertEquals(
            ClipboardImageMimePolicy.EditorMimeDecision.DECLARED_INCOMPATIBLE,
            ClipboardImageMimePolicy.editorDecision("image/png", arrayOf("image/jpeg"))
        )
        assertEquals(
            ClipboardImageMimePolicy.EditorMimeDecision.DECLARED_INCOMPATIBLE,
            ClipboardImageMimePolicy.editorDecision("image/png", arrayOf("text/plain"))
        )
        // Strict policy keeps rejecting null/empty declarations for callers that need it.
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", null))
    }
}
