package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardImagePolicyTest {
    @Test
    fun mimeTypesMapToCorrectExtensions() {
        assertEquals(".jpg", ClipboardImagePolicy.extensionForMime("image/jpeg"))
        assertEquals(".jpg", ClipboardImagePolicy.extensionForMime("IMAGE/JPG"))
        assertEquals(".png", ClipboardImagePolicy.extensionForMime("image/png"))
        assertEquals(".webp", ClipboardImagePolicy.extensionForMime("image/webp"))
        assertEquals(".heic", ClipboardImagePolicy.extensionForMime("image/heic"))
        assertEquals(".img", ClipboardImagePolicy.extensionForMime("image/x-unknown"))
        assertEquals(".img", ClipboardImagePolicy.extensionForMime(null))
    }

    @Test
    fun nonImageMimeIsRejected() {
        assertTrue(ClipboardImagePolicy.isSupportedImageMime("image/png"))
        assertFalse(ClipboardImagePolicy.isSupportedImageMime("text/plain"))
        assertFalse(ClipboardImagePolicy.isSupportedImageMime("application/pdf"))
        assertFalse(ClipboardImagePolicy.isSupportedImageMime("image/tiff"))
        assertFalse(ClipboardImagePolicy.isSupportedImageMime("image/*"))
        assertFalse(ClipboardImagePolicy.isSupportedImageMime(null))
    }

    @Test
    fun sizeLimitRejectsEmptyAndOversizeFiles() {
        assertTrue(ClipboardImagePolicy.isWithinSizeLimit(1024))
        assertTrue(ClipboardImagePolicy.isWithinSizeLimit(ClipboardImagePolicy.MAX_IMAGE_BYTES))
        assertFalse(ClipboardImagePolicy.isWithinSizeLimit(0))
        assertFalse(ClipboardImagePolicy.isWithinSizeLimit(ClipboardImagePolicy.MAX_IMAGE_BYTES + 1))
    }

    @Test
    fun duplicateDetectionUsesSizeAndDigest() {
        val a = ClipboardImagePolicy.dedupeKey(100, "ABC")
        val b = ClipboardImagePolicy.dedupeKey(100, "abc")
        assertEquals(a, b)
        assertFalse(a == ClipboardImagePolicy.dedupeKey(100, "abd"))
    }

    @Test
    fun evictionNeverRemovesPinnedImages() {
        assertEquals(0, ClipboardImagePolicy.evictionCount(10, 0))
        assertEquals(5, ClipboardImagePolicy.evictionCount(55, 0))
        assertEquals(10, ClipboardImagePolicy.evictionCount(60, 5))
        assertEquals(4, ClipboardImagePolicy.evictionCount(54, 50))
        assertEquals(0, ClipboardImagePolicy.evictionCount(60, 60))
    }

    @Test
    fun screenshotImportNeedsExplicitPermission() {
        assertTrue(ClipboardImagePolicy.isMissingPermission(hasPermission = false, needsPermission = true))
        assertFalse(ClipboardImagePolicy.isMissingPermission(hasPermission = true, needsPermission = true))
        assertFalse(ClipboardImagePolicy.isMissingPermission(hasPermission = false, needsPermission = false))
    }
}
