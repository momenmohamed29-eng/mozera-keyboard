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
    fun shouldImportOnlyNewerThanCursor() {
        assertTrue(ScreenshotImportPolicy.shouldImport(1000L, 500L))
        assertFalse(ScreenshotImportPolicy.shouldImport(500L, 500L))
        assertFalse(ScreenshotImportPolicy.shouldImport(400L, 500L))
    }

    @Test
    fun nextCursorAdvancesOnImport() {
        assertEquals(1000L, ScreenshotImportPolicy.nextCursor(500L, 1000L, true))
    }

    @Test
    fun nextCursorStaysOnFailure() {
        assertEquals(500L, ScreenshotImportPolicy.nextCursor(500L, 1000L, false))
    }

    @Test
    fun nextCursorNeverMovesBackwards() {
        assertEquals(1000L, ScreenshotImportPolicy.nextCursor(1000L, 500L, true))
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
    }
}