package com.liquidglass.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardThumbnailDecodePolicyTest {
    @Test
    fun invalidWhenRecycled() {
        assertFalse(ClipboardThumbnailDecodePolicy.isValid(10, 10, true))
    }

    @Test
    fun invalidWhenZeroDimensions() {
        assertFalse(ClipboardThumbnailDecodePolicy.isValid(0, 10, false))
        assertFalse(ClipboardThumbnailDecodePolicy.isValid(10, 0, false))
    }

    @Test
    fun validWhenDecoded() {
        assertTrue(ClipboardThumbnailDecodePolicy.isValid(10, 10, false))
    }

    @Test
    fun validLowVariationPreserved() {
        // A valid low-variation (e.g. all-white) image is still valid.
        assertTrue(ClipboardThumbnailDecodePolicy.isValid(64, 64, false))
    }

    @Test
    fun staleBindingDetected() {
        assertTrue(ClipboardThumbnailDecodePolicy.isStaleBinding("old.png", "new.png"))
        assertFalse(ClipboardThumbnailDecodePolicy.isStaleBinding("a.png", "a.png"))
    }
}