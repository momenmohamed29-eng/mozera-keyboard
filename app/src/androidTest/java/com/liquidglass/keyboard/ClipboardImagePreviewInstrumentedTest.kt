package com.liquidglass.keyboard

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android-runtime checks for the production preview decode path.
 * Compiled as instrumentation tests; execution requires a device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class ClipboardImagePreviewInstrumentedTest {
    private fun tempFile(name: String): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "preview-test").apply { mkdirs() }
        return File(dir, name).apply { delete() }
    }

    private fun writeValidPng(file: File): File {
        val bitmap = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(40, 120, 200))
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        bitmap.recycle()
        return file
    }

    @Test
    fun validSmallPngDecodesIntoPreview() {
        val file = writeValidPng(tempFile("valid-small.png"))
        assertTrue("valid PNG should be under the old 1 KB panel filter", file.length() > 0L)
        val bitmap = decodeValidatedClipboardPreview(file, 96)
        assertNotNull(bitmap)
        assertTrue(ClipboardThumbnailDecodePolicy.isValid(bitmap))
        bitmap?.recycle()
    }

    @Test
    fun missingFileReturnsNullPreview() {
        assertNull(decodeValidatedClipboardPreview(tempFile("missing.png"), 96))
    }

    @Test
    fun truncatedPngReturnsNullPreview() {
        val valid = writeValidPng(tempFile("truncated-source.png"))
        val bytes = valid.readBytes()
        val truncated = tempFile("truncated.png")
        truncated.writeBytes(bytes.copyOf(bytes.size / 2))
        assertNull(decodeValidatedClipboardPreview(truncated, 96))
    }

    @Test
    fun nonImageContentReturnsNullPreview() {
        val file = tempFile("not-an-image.png")
        file.writeText("this is not an image file")
        assertNull(decodeValidatedClipboardPreview(file, 96))
    }

    @Test
    fun fingerprintChangesWhenFileIsRewritten() {
        val file = writeValidPng(tempFile("fingerprint.png"))
        val first = ClipboardImagePreviewPolicy.fingerprint(file.length(), file.lastModified())
        assertNotNull(first)
        // A rewritten file with a different size must invalidate the old preview binding.
        file.appendBytes(byteArrayOf(0))
        val second = ClipboardImagePreviewPolicy.fingerprint(file.length(), file.lastModified())
        assertFalse(first == second)
    }
}
