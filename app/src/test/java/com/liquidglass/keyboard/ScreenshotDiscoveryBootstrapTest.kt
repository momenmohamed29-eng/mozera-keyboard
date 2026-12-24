package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotDiscoveryBootstrapTest {
    @Test
    fun schemaRequiresBoundedBootstrapOnce() {
        assertTrue(ScreenshotImportPolicy.isBootstrapRequired(0))
        assertFalse(ScreenshotImportPolicy.isBootstrapRequired(ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION))
        assertFalse(ScreenshotImportPolicy.isBootstrapRequired(99))
    }

    @Test
    fun bootstrapWindowSelectsNewestRowsAndReturnsThemOldestFirst() {
        // MediaStore DESC result: newest id 25 first, oldest id 1 last.
        val newestFirst = (25 downTo 1).map { id -> (id * 1000L) to id.toLong() }
        val window = ScreenshotImportPolicy.selectBootstrapWindow(newestFirst)
        assertEquals(ScreenshotImportPolicy.BOOTSTRAP_MAX_ITEMS, window.size)
        // Newest 10 are ids 16..25, ordered ascending so the cursor advances safely.
        assertEquals((16..25).map { it.toLong() }, window.map { it.second })
        assertTrue(window.first().first < window.last().first)
        // Historical older screenshots are excluded from the bootstrap flood.
        assertFalse(window.any { it.second <= 15L })
    }

    @Test
    fun bootstrapWindowNeverExceedsSmallerGallery() {
        val newestFirst = listOf(3000L to 3L, 2000L to 2L, 1000L to 1L)
        val window = ScreenshotImportPolicy.selectBootstrapWindow(newestFirst, limit = 10)
        assertEquals(listOf(1L, 2L, 3L), window.map { it.second })
    }

    @Test
    fun bootstrapCompletionBaselinesCursorAtNewestItem() {
        val window = ScreenshotImportPolicy.selectBootstrapWindow(
            listOf(5000L to 5L, 4000L to 4L, 3000L to 3L)
        )
        var cursor = 0L to 0L
        for ((ms, id) in window) {
            cursor = ScreenshotImportPolicy.advanceCursor(cursor.first, cursor.second, ms, id)
        }
        val newest = window.last()
        cursor = ScreenshotImportPolicy.advanceCursor(cursor.first, cursor.second, newest.first, newest.second)
        assertEquals(newest.first to newest.second, cursor)
        // Same screenshots are not discovered again.
        assertFalse(ScreenshotImportPolicy.shouldProcessNewer(5000L, 5L, cursor.first, cursor.second))
        // A screenshot captured later while the keyboard was closed is discovered.
        assertTrue(ScreenshotImportPolicy.shouldProcessNewer(6000L, 6L, cursor.first, cursor.second))
    }

    @Test
    fun screenshotCapturedWhileClosedAfterBaselineIsDiscoveredWithoutOldBacklog() {
        // Baseline established on an older open.
        var cursor = ScreenshotImportPolicy.advanceCursor(0L, 0L, 10_000L, 10L)
        // Keyboard closes; a newer screenshot is indexed (same-second id tie too).
        assertTrue(ScreenshotImportPolicy.shouldProcessNewer(11_000L, 11L, cursor.first, cursor.second))
        assertTrue(ScreenshotImportPolicy.shouldProcessNewer(10_000L, 11L, cursor.first, cursor.second))
        // Older backlog entries are before the cursor and cannot delay the capture.
        assertFalse(ScreenshotImportPolicy.shouldProcessNewer(9_000L, 9L, cursor.first, cursor.second))
        cursor = ScreenshotImportPolicy.advanceCursor(cursor.first, cursor.second, 11_000L, 11L)
        assertEquals(11_000L to 11L, cursor)
    }

    @Test
    fun duplicateDiscoveryIsRejectedByCursorAndQueuedFailureIsSkipped() {
        val failed = ScreenshotImportPolicy.recordFailure(emptySet(), 5000L, 5L, 1)!!
        assertTrue(ScreenshotImportPolicy.hasFailure(failed, 5000L, 5L))
        assertFalse(ScreenshotImportPolicy.shouldProcessNewer(5000L, 5L, 5000L, 5L))
        // An item already durably queued can be skipped by cursor advancement safely.
        assertTrue(ScreenshotImportPolicy.shouldAdvanceCursor(imported = false, failureRecorded = true))
    }

    @Test
    fun fullQueuePausesBootstrapWithoutAdvancingPastUnrecordedFailure() {
        val full = (1..ScreenshotImportPolicy.MAX_FAILED_SET_SIZE).map { index ->
            ScreenshotImportPolicy.failedEntry(1000L + index, index.toLong(), 1)
        }.toSet()
        // Item 19 was handled immediately before item 20; the cursor sits there.
        val cursorBefore = 19_000L to 19L
        val updated = ScreenshotImportPolicy.recordFailure(full, 20_000L, 20L, 1)
        assertNull(updated)
        // Production pauses here and does not call advanceCursor past item 20.
        assertEquals(cursorBefore, ScreenshotImportPolicy.advanceCursor(cursorBefore.first, cursorBefore.second, 19_000L, 19L))
        assertTrue(ScreenshotImportPolicy.shouldProcessNewer(20_000L, 20L, cursorBefore.first, cursorBefore.second))
        // Schema stays unversioned so the bootstrap retries after capacity frees.
        assertTrue(ScreenshotImportPolicy.isBootstrapRequired(0))
    }

    @Test
    fun emptyGalleryBaselineAllowsSameSecondCaptureByHigherId() {
        val baseline = ScreenshotImportPolicy.emptyBaselineCursor(1_700_000_000_999L)
        assertEquals(1_700_000_000_000L to 0L, baseline)
        assertTrue(ScreenshotImportPolicy.shouldProcessNewer(1_700_000_000_000L, 1L, baseline.first, baseline.second))
        assertTrue(ScreenshotImportPolicy.shouldProcessNewer(1_700_000_001_000L, 2L, baseline.first, baseline.second))
    }

    @Test
    fun cursorNeverMovesBackward() {
        val before = 20_000L to 20L
        val next = ScreenshotImportPolicy.advanceCursor(before.first, before.second, 19_000L, 99L)
        assertEquals(before, next)
        val same = ScreenshotImportPolicy.advanceCursor(before.first, before.second, 20_000L, 19L)
        assertEquals(before, same)
    }
}
