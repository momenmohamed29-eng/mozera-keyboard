package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun shouldAbandonAfterMaxRetries() {
        assertFalse(ScreenshotImportPolicy.shouldAbandon(2))
        assertTrue(ScreenshotImportPolicy.shouldAbandon(3))
    }

    @Test
    fun overflowCandidateNullWhenUnderCapacity() {
        val set = setOf(ScreenshotImportPolicy.failedEntry(1L, 1L, 1))
        assertNull(ScreenshotImportPolicy.overflowCandidate(set))
    }

    @Test
    fun overflowCandidatePicksMostAttempts() {
        val a = ScreenshotImportPolicy.failedEntry(1L, 1L, 1)
        val b = ScreenshotImportPolicy.failedEntry(2L, 2L, 3)
        val set = (0 until ScreenshotImportPolicy.MAX_FAILED_SET_SIZE).map { i ->
            ScreenshotImportPolicy.failedEntry(i.toLong(), i.toLong(), 1)
        }.toSet() + b
        // force size >= cap by using provided set size? Instead test candidate logic with cap override impossible; check selection among given
        val cand = ScreenshotImportPolicy.overflowCandidate(set)
        // b has more attempts; should be candidate if size>=cap. Size may be < cap, so null. Adjust: fill to cap.
        // Build a full cap set with one high-attempt entry.
        val full = (0 until (ScreenshotImportPolicy.MAX_FAILED_SET_SIZE - 1)).map { i ->
            ScreenshotImportPolicy.failedEntry(i.toLong() + 100, i.toLong() + 100, 1)
        }.toSet() + ScreenshotImportPolicy.failedEntry(1L, 1L, 5)
        val c2 = ScreenshotImportPolicy.overflowCandidate(full)
        assertEquals(ScreenshotImportPolicy.failedEntry(1L, 1L, 5), c2)
    }
}