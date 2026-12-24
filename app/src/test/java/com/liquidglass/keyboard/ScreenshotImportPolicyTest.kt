package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotImportPolicyTest {
    @Test
    fun shouldRunRequiresEnabledAndPermission() {
        assertTrue(ScreenshotImportPolicy.shouldRun(true, true))
        assertFalse(ScreenshotImportPolicy.shouldRun(false, true))
        assertFalse(ScreenshotImportPolicy.shouldRun(true, false))
    }

    @Test
    fun compareCursorOrdersByDateThenId() {
        assertTrue(ScreenshotImportPolicy.compareCursor(1000L, 5L, 500L, 1L) > 0)
        assertTrue(ScreenshotImportPolicy.compareCursor(500L, 1L, 1000L, 5L) < 0)
        assertTrue(ScreenshotImportPolicy.compareCursor(1000L, 5L, 1000L, 3L) > 0)
        assertEquals(0, ScreenshotImportPolicy.compareCursor(1000L, 5L, 1000L, 5L))
    }

    @Test
    fun shouldProcessNewer() {
        assertTrue(ScreenshotImportPolicy.shouldProcessNewer(1000L, 5L, 500L, 1L))
        assertFalse(ScreenshotImportPolicy.shouldProcessNewer(500L, 1L, 1000L, 5L))
    }

    @Test
    fun budgets() {
        assertTrue(ScreenshotImportPolicy.withinImportBudget(0))
        assertFalse(ScreenshotImportPolicy.withinImportBudget(10))
        assertTrue(ScreenshotImportPolicy.withinScanBudget(39))
        assertFalse(ScreenshotImportPolicy.withinScanBudget(40))
        assertTrue(ScreenshotImportPolicy.withinRetryBudget(9))
        assertFalse(ScreenshotImportPolicy.withinRetryBudget(10))
    }

    @Test
    fun failedEntryRoundTrip() {
        val e = ScreenshotImportPolicy.failedEntry(1000L, 5L, 2)
        assertEquals("1000:5:2", e)
        val parsed = ScreenshotImportPolicy.parseFailedEntry(e)
        assertEquals(Triple(1000L, 5L, 2), parsed)
    }

    @Test
    fun constants() {
        assertEquals(500, ScreenshotImportPolicy.MAX_FAILED_SET_SIZE)
        assertEquals(10, ScreenshotImportPolicy.MAX_IMPORTS_PER_RUN)
        assertEquals(40, ScreenshotImportPolicy.MAX_SCANNED_PER_RUN)
    }
}