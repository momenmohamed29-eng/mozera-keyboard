package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardImageFormatPolicyTest {
    private fun pad(bytes: ByteArray, size: Int = 32): ByteArray =
        bytes.copyOf(size)

    private val png = pad(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
    private val jpeg = pad(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
    private val gif = pad("GIF89a".toByteArray())
    private val webp = pad("RIFF".toByteArray() + byteArrayOf(0, 0, 0, 0) + "WEBP".toByteArray())
    private val bmp = pad("BM".toByteArray() + ByteArray(12))
    private val heic = pad(byteArrayOf(0, 0, 0, 24) + "ftypheic".toByteArray())
    private val tiff = pad(byteArrayOf(0x49, 0x49, 0x2A, 0x00))

    @Test
    fun pngContentWithMisleadingJpgFilenameIsDetectedAsPng() {
        // The name "photo.jpg" never reaches the detector; content decides.
        val misleadingFileName = "photo.jpg"
        val detected = ClipboardImageFormatPolicy.detect(png)
        assertEquals("image/png", detected)
        assertEquals(".png", ClipboardImagePolicy.extensionForMime(detected))
        assertFalse(misleadingFileName.endsWith(ClipboardImagePolicy.extensionForMime(detected)))
        assertTrue(ClipboardImagePolicy.isSupportedImageMime(detected))
    }

    @Test
    fun jpegContentWithMisleadingPngFilenameIsDetectedAsJpeg() {
        val detected = ClipboardImageFormatPolicy.detect(jpeg)
        assertEquals("image/jpeg", detected)
        assertEquals(".jpg", ClipboardImagePolicy.extensionForMime(detected))
        assertTrue(ClipboardImagePolicy.isSupportedImageMime(detected))
    }

    @Test
    fun unknownOrMalformedContentIsRejected() {
        assertNull(ClipboardImageFormatPolicy.detect(null))
        assertNull(ClipboardImageFormatPolicy.detect(ByteArray(0)))
        assertNull(ClipboardImageFormatPolicy.detect("not an image".toByteArray()))
        assertNull(ClipboardImageFormatPolicy.detect("BM".toByteArray()))
        assertNull(ClipboardImageFormatPolicy.detect(byteArrayOf(0x89.toByte(), 0x50, 0x4E)))
        assertFalse(ClipboardImagePolicy.isSupportedImageMime(null))
        assertFalse(ClipboardImagePolicy.isSupportedImageMime("image/*"))
    }

    @Test
    fun unsupportedActualImageFormatIsRejectedSafely() {
        val detected = ClipboardImageFormatPolicy.detect(tiff)
        assertEquals("image/tiff", detected)
        assertFalse(ClipboardImagePolicy.isSupportedImageMime(detected))
        // Even an image/* editor declaration cannot make an unsupported format pass.
        val accepted = detected != null &&
            ClipboardImagePolicy.isSupportedImageMime(detected) &&
            ClipboardImageMimePolicy.isCompatible(detected, arrayOf("image/*"))
        assertFalse(accepted)
    }

    @Test
    fun otherConcreteFormatsAreDetected() {
        assertEquals("image/gif", ClipboardImageFormatPolicy.detect(gif))
        assertEquals("image/webp", ClipboardImageFormatPolicy.detect(webp))
        assertEquals("image/bmp", ClipboardImageFormatPolicy.detect(bmp))
        assertEquals("image/heic", ClipboardImageFormatPolicy.detect(heic))
        assertTrue(ClipboardImagePolicy.isSupportedImageMime("image/webp"))
    }

    @Test
    fun detectedMimeMatchesExactEditorDeclaration() {
        val detected = ClipboardImageFormatPolicy.detect(png)
        assertTrue(ClipboardImageMimePolicy.isCompatible(detected, arrayOf("image/png")))
        assertFalse(ClipboardImageMimePolicy.isCompatible(detected, arrayOf("image/jpeg")))
    }

    @Test
    fun detectedMimeMatchesValidWildcardDeclaration() {
        val detected = ClipboardImageFormatPolicy.detect(jpeg)
        assertTrue(ClipboardImageMimePolicy.isCompatible(detected, arrayOf("image/*")))
    }

    @Test
    fun unsupportedEditorDeclarationsAreRejected() {
        val detected = ClipboardImageFormatPolicy.detect(png)
        assertFalse(ClipboardImageMimePolicy.isCompatible(detected, null))
        assertFalse(ClipboardImageMimePolicy.isCompatible(detected, emptyArray()))
        assertFalse(ClipboardImageMimePolicy.isCompatible(detected, arrayOf("")))
        assertFalse(ClipboardImageMimePolicy.isCompatible(detected, arrayOf("*/*")))
        assertFalse(ClipboardImageMimePolicy.isCompatible(detected, arrayOf("image")))
        assertFalse(ClipboardImageMimePolicy.isCompatible(detected, arrayOf("image/")))
        assertFalse(ClipboardImageMimePolicy.isCompatible(detected, arrayOf("image/png; charset=utf-8")))
        assertFalse(ClipboardImageMimePolicy.isCompatible(detected, arrayOf("text/plain")))
    }

    @Test
    fun missingOrUnreliableMetadataDoesNotAffectDetection() {
        // Detection takes no filename or metadata input, so a wrong or missing
        // resolver type cannot change the actual format.
        assertEquals("image/png", ClipboardImageFormatPolicy.detect(png))
        assertFalse(ClipboardImageMimePolicy.isCompatible("image/*", arrayOf("image/*")))
    }
}
