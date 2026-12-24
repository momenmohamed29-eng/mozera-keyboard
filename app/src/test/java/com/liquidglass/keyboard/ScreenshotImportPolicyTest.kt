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
        assertFalse(ScreenshotImportPolicy.shouldRun(false, false))
    }

    @Test
    fun compareCursorOrdersByDateThenId() {
        assertTrue(ScreenshotImportPolicy.compareCursor(1000L, 5L, 500L, 1L) > 0)
        assertTrue(ScreenshotImportPolicy.compareCursor(500L, 1L, 1000L, 5L) < 0)
        // same timestamp distinguished by id
        assertTrue(ScreenshotImportPolicy.compareCursor(1000L, 5L, 1000L, 3L) > 0)
        assertEquals(0, ScreenshotImportPolicy.compareCursor(1000L, 5L, 1000L, 5L))
    }

    @Test
    fun shouldProcessNewerOrFailed() {
        assertTrue(ScreenshotImportPolicy.shouldProcess(1000L, 5L, 500L, 1L, false))
        assertFalse(ScreenshotImportPolicy.shouldProcess(500L, 1L, 1000L, 5L, false))
        // failed item retries even if older than cursor
        assertTrue(ScreenshotImportPolicy.shouldProcess(500L, 1L, 1000L, 5L, true))
    }

    @Test
    fun budgets() {
        assertTrue(ScreenshotImportPolicy.withinImportBudget(0))
        assertTrue(ScreenshotImportPolicy.withinImportBudget(9))
        assertFalse(ScreenshotImportPolicy.withinImportBudget(10))
        assertTrue(ScreenshotImportPolicy.withinScanBudget(0))
        assertTrue(ScreenshotImportPolicy.withinScanBudget(39))
        assertFalse(ScreenshotImportPolicy.withinScanBudget(40))
    }

    @Test
    fun constants() {
        assertEquals(10, ScreenshotImportPolicy.MAX_IMPORTS_PER_RUN)
        assertEquals(40, ScreenshotImportPolicy.MAX_SCANNED_PER_RUN)
        assertEquals(50, ScreenshotImportPolicy.MAX_FAILED_SET_SIZE)
    }
}