package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardTypePolicyTest {
    @Test
    fun imageDetection() {
        assertTrue(ClipboardTypePolicy.isImage("image/png"))
        assertFalse(ClipboardTypePolicy.isImage("text/plain"))
    }

    @Test
    fun textDetection() {
        assertTrue(ClipboardTypePolicy.isText("text/plain"))
        assertTrue(ClipboardTypePolicy.isText(null))
        assertFalse(ClipboardTypePolicy.isText("image/png"))
    }

    @Test
    fun typeLabels() {
        assertEquals("text", ClipboardTypePolicy.typeLabel(ClipboardRetentionPolicy.Type.TEXT))
        assertEquals("image", ClipboardTypePolicy.typeLabel(ClipboardRetentionPolicy.Type.IMAGE))
        assertEquals("other", ClipboardTypePolicy.typeLabel(ClipboardRetentionPolicy.Type.OTHER))
    }

    @Test
    fun canDeleteAll() {
        assertTrue(ClipboardTypePolicy.canDelete(ClipboardRetentionPolicy.Type.TEXT))
        assertTrue(ClipboardTypePolicy.canDelete(ClipboardRetentionPolicy.Type.IMAGE))
    }

    @Test
    fun deleteKeyIncludesType() {
        assertEquals("image:foo.png", ClipboardTypePolicy.deleteKey("foo.png", ClipboardRetentionPolicy.Type.IMAGE))
    }
}
