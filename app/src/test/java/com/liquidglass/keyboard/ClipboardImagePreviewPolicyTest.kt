package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardImagePreviewPolicyTest {
    private val current = ClipboardImagePreviewPolicy.fingerprint(2048L, 1700000000000L)

    @Test
    fun fingerprintChangesWithSizeOrTimestamp() {
        assertNotEquals(
            ClipboardImagePreviewPolicy.fingerprint(2048L, 1700000000000L),
            ClipboardImagePreviewPolicy.fingerprint(2049L, 1700000000000L)
        )
        assertNotEquals(
            ClipboardImagePreviewPolicy.fingerprint(2048L, 1700000000000L),
            ClipboardImagePreviewPolicy.fingerprint(2048L, 1700000000001L)
        )
    }

    @Test
    fun missingOrEmptyFileIsNeverReady() {
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.MISSING,
            ClipboardImagePreviewPolicy.state(false, 0L, null, current, null)
        )
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.MISSING,
            ClipboardImagePreviewPolicy.state(true, 0L, current, current, null)
        )
    }

    @Test
    fun validatedFingerprintForSameFileIsReady() {
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            ClipboardImagePreviewPolicy.state(true, 2048L, current, current, null)
        )
        assertTrue(ClipboardImagePreviewPolicy.canInsert(ClipboardImagePreviewPolicy.PreviewState.READY))
    }

    @Test
    fun changedFileInvalidatesOldPreviewAndRequiresNewDecode() {
        val old = ClipboardImagePreviewPolicy.fingerprint(2048L, 1700000000000L)
        val changed = ClipboardImagePreviewPolicy.fingerprint(4096L, 1700000005000L)
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.LOADING,
            ClipboardImagePreviewPolicy.state(true, 4096L, old, changed, null)
        )
        assertFalse(ClipboardImagePreviewPolicy.canInsert(ClipboardImagePreviewPolicy.PreviewState.LOADING))
        assertTrue(ClipboardImagePreviewPolicy.canRequestPreview(ClipboardImagePreviewPolicy.PreviewState.LOADING))
    }

    @Test
    fun failedFingerprintStopsRepeatedDecodeButNewFileCanRetry() {
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.FAILED,
            ClipboardImagePreviewPolicy.state(true, 2048L, null, current, current)
        )
        assertFalse(ClipboardImagePreviewPolicy.canRequestPreview(ClipboardImagePreviewPolicy.PreviewState.FAILED))
        assertFalse(ClipboardImagePreviewPolicy.canInsert(ClipboardImagePreviewPolicy.PreviewState.FAILED))

        val rewritten = ClipboardImagePreviewPolicy.fingerprint(2048L, 1700000099000L)
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.LOADING,
            ClipboardImagePreviewPolicy.state(true, 2048L, null, rewritten, current)
        )
        assertTrue(ClipboardImagePreviewPolicy.canRequestPreview(ClipboardImagePreviewPolicy.PreviewState.LOADING))
    }

    @Test
    fun failedPreviewCannotBeInsertedEvenIfBytesExist() {
        val state = ClipboardImagePreviewPolicy.state(true, 500L, null, current, current)
        assertFalse(ClipboardImagePreviewPolicy.canInsert(state))
    }
}
