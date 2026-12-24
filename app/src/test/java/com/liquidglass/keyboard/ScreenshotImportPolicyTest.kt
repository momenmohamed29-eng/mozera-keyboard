package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotImportPolicyTest {
    private fun fullQueue(): Set<String> =
        (1..ScreenshotImportPolicy.MAX_FAILED_SET_SIZE).map { index ->
            ScreenshotImportPolicy.failedEntry(1000L + index, index.toLong(), 1)
        }.toSet()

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
    fun malformedEntriesAreRejected() {
        assertNull(ScreenshotImportPolicy.parseFailedEntry("bad"))
        assertNull(ScreenshotImportPolicy.parseFailedEntry("1000:5"))
        assertNull(ScreenshotImportPolicy.parseFailedEntry("1000:5:0"))
        assertNull(ScreenshotImportPolicy.parseFailedEntry("-1:5:1"))
        assertNull(ScreenshotImportPolicy.parseFailedEntry("01000:5:1"))
        assertNull(ScreenshotImportPolicy.parseFailedEntry("1000:5:1:extra"))
    }

    @Test
    fun sanitizeDropsMalformedAndCollapsesDuplicatesKeepingHighestAttempts() {
        val sanitized = ScreenshotImportPolicy.sanitizeFailedEntries(
            setOf("garbage", "1000:5:2", "1000:5:1", "2000:6:1", "")
        )
        assertEquals(setOf("1000:5:2", "2000:6:1"), sanitized)
    }

    @Test
    fun queueExactlyAtCapacityAcceptsUpdateButNotNewFailure() {
        val full = fullQueue()
        assertEquals(ScreenshotImportPolicy.MAX_FAILED_SET_SIZE, full.size)

        // Existing pending item can be updated in place at capacity.
        val updated = ScreenshotImportPolicy.recordFailure(full, 1001L, 1L, 2)
        assertNotNull(updated)
        assertEquals(ScreenshotImportPolicy.MAX_FAILED_SET_SIZE, updated!!.size)
        assertTrue("1001:1:2" in updated)
        assertFalse("1001:1:1" in updated)

        // A brand-new failure is refused, not evicted and not silently added.
        assertNull(ScreenshotImportPolicy.recordFailure(full, 9000L, 9000L, 1))
    }

    @Test
    fun newFailureWhileFullLeavesExistingPendingRecordsIntact() {
        val full = fullQueue()
        val result = ScreenshotImportPolicy.recordFailure(full, 9000L, 9000L, 1)
        assertNull(result)
        // Existing set is unchanged: first and last entries survive.
        assertEquals(ScreenshotImportPolicy.MAX_FAILED_SET_SIZE, full.size)
        assertTrue("1001:1:1" in full)
        assertTrue("1500:500:1" in full)
        assertFalse(ScreenshotImportPolicy.hasFailure(full, 9000L, 9000L))
    }

    @Test
    fun cursorNeverAdvancesPastUnrecordedFailure() {
        val full = fullQueue()
        var cursorMs = 500L
        var cursorId = 1L
        val updated = ScreenshotImportPolicy.recordFailure(full, 6000L, 60L, 1)
        if (ScreenshotImportPolicy.shouldAdvanceCursor(imported = false, failureRecorded = updated != null)) {
            cursorMs = 6000L
            cursorId = 60L
        }
        assertEquals(500L, cursorMs)
        assertEquals(1L, cursorId)

        // Success and durably recorded failures may advance the cursor.
        assertTrue(ScreenshotImportPolicy.shouldAdvanceCursor(imported = true, failureRecorded = false))
        assertTrue(ScreenshotImportPolicy.shouldAdvanceCursor(imported = false, failureRecorded = true))
        assertFalse(ScreenshotImportPolicy.shouldAdvanceCursor(imported = false, failureRecorded = false))

        // Once capacity is available the same item records and advances.
        val freed = ScreenshotImportPolicy.removeFailure(full, 1001L, 1L)
        val recorded = ScreenshotImportPolicy.recordFailure(freed, 6000L, 60L, 1)
        assertNotNull(recorded)
        if (ScreenshotImportPolicy.shouldAdvanceCursor(imported = false, failureRecorded = recorded != null)) {
            cursorMs = 6000L
            cursorId = 60L
        }
        assertEquals(6000L, cursorMs)
        assertEquals(60L, cursorId)
    }

    @Test
    fun processingPendingFailureFreesCapacity() {
        val full = fullQueue()
        val afterSuccess = ScreenshotImportPolicy.removeFailure(full, 1001L, 1L)
        assertEquals(ScreenshotImportPolicy.MAX_FAILED_SET_SIZE - 1, afterSuccess.size)
        assertFalse(ScreenshotImportPolicy.hasFailure(afterSuccess, 1001L, 1L))

        val recorded = ScreenshotImportPolicy.recordFailure(afterSuccess, 9000L, 9000L, 1)
        assertNotNull(recorded)
        assertEquals(ScreenshotImportPolicy.MAX_FAILED_SET_SIZE, recorded!!.size)
        assertTrue("9000:9000:1" in recorded)
    }

    @Test
    fun discoveryResumesAfterCapacityBecomesAvailable() {
        val full = fullQueue()
        // Discovery paused.
        assertNull(ScreenshotImportPolicy.recordFailure(full, 5000L, 50L, 1))
        // One pending item succeeds.
        val freed = ScreenshotImportPolicy.removeFailure(full, 1001L, 1L)
        // Previously paused item is now recorded.
        val resumed = ScreenshotImportPolicy.recordFailure(freed, 5000L, 50L, 1)
        assertNotNull(resumed)
        assertTrue("5000:50:1" in resumed!!)
        // Queue is full again, so another new item pauses discovery again.
        assertNull(ScreenshotImportPolicy.recordFailure(resumed, 6000L, 60L, 1))
    }

    @Test
    fun processRestartWhileFullPreservesQueueAndRefusesNewFailure() {
        val full = fullQueue()
        // Simulate SharedPreferences StringSet round trip after process restart.
        val restoredRaw = full.toSet() + "corrupt-entry"
        val restored = ScreenshotImportPolicy.sanitizeFailedEntries(restoredRaw)
        assertEquals(ScreenshotImportPolicy.MAX_FAILED_SET_SIZE, restored.size)
        assertFalse("corrupt-entry" in restored)
        assertTrue("1001:1:1" in restored)
        assertTrue("1500:500:1" in restored)
        assertNull(ScreenshotImportPolicy.recordFailure(restored, 9000L, 9000L, 1))
        // Oldest pending stays first after restart.
        assertEquals(Triple(1001L, 1L, 1), ScreenshotImportPolicy.pendingOrder(restored).first())
    }

    @Test
    fun olderPendingIsNotStarvedByNewerDiscoveredItems() {
        val pending = ScreenshotImportPolicy.recordFailure(
            ScreenshotImportPolicy.recordFailure(emptySet(), 1000L, 1L, 1)!!,
            2000L, 2L, 1
        )!!
        val withNewer = ScreenshotImportPolicy.recordFailure(pending, 3000L, 3L, 1)!!
        val order = ScreenshotImportPolicy.pendingOrder(withNewer)
        assertEquals(listOf(Triple(1000L, 1L, 1), Triple(2000L, 2L, 1), Triple(3000L, 3L, 1)), order)
        // The oldest entry is always in the retry budget first.
        assertTrue(order.take(ScreenshotImportPolicy.MAX_IMPORTS_PER_RUN).first().first == 1000L)
    }

    @Test
    fun constants() {
        assertEquals(500, ScreenshotImportPolicy.MAX_FAILED_SET_SIZE)
        assertEquals(10, ScreenshotImportPolicy.MAX_IMPORTS_PER_RUN)
        assertEquals(40, ScreenshotImportPolicy.MAX_SCANNED_PER_RUN)
    }
}
