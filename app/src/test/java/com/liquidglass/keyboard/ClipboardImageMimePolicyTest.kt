package com.liquidglass.keyboard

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
    }

    @Test
    fun unsupportedEditor() {
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", emptyArray()))
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/png", null))
    }

    @Test
    fun compatibleWildcardPrefix() {
        assertTrue(ClipboardImageMimePolicy.isCompatible("image/png", arrayOf("image/*")))
    }
}