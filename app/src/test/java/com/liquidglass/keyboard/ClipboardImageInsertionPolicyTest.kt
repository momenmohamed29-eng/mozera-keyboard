package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardImageInsertionPolicyTest {
    @Test
    fun canStartWhenNotAlreadyInserting() {
        assertTrue(ClipboardImageInsertionPolicy.canStart(emptySet(), "a.png"))
    }

    @Test
    fun cannotStartWhenAlreadyInsertingSameFile() {
        assertFalse(ClipboardImageInsertionPolicy.canStart(setOf("a.png"), "a.png"))
    }

    @Test
    fun cannotStartForBlankFileName() {
        assertFalse(ClipboardImageInsertionPolicy.canStart(emptySet(), " "))
    }

    @Test
    fun startAddsFileNameOnlyWhenAllowed() {
        assertEquals(setOf("a.png"), ClipboardImageInsertionPolicy.start(emptySet(), "a.png"))
        assertEquals(setOf("a.png"), ClipboardImageInsertionPolicy.start(setOf("a.png"), "a.png"))
    }

    @Test
    fun finishRemovesFileName() {
        assertEquals(emptySet<String>(), ClipboardImageInsertionPolicy.finish(setOf("a.png"), "a.png"))
    }

    @Test
    fun acquireSucceedsWhenNotAlreadyInserting() {
        val (acquired, next) = ClipboardImageInsertionPolicy.acquire(emptySet(), "a.png")
        assertTrue(acquired)
        assertEquals(setOf("a.png"), next)
    }

    @Test
    fun acquireFailsWhenAlreadyInsertingSameFile() {
        val (acquired, next) = ClipboardImageInsertionPolicy.acquire(setOf("a.png"), "a.png")
        assertFalse(acquired)
        assertEquals(setOf("a.png"), next)
    }

    @Test
    fun acquireFailsForBlankFileName() {
        val (acquired, next) = ClipboardImageInsertionPolicy.acquire(emptySet(), " ")
        assertFalse(acquired)
        assertEquals(emptySet<String>(), next)
    }

    @Test
    fun acquireAllowsDifferentFilesConcurrently() {
        val (a, s1) = ClipboardImageInsertionPolicy.acquire(emptySet(), "a.png")
        val (b, s2) = ClipboardImageInsertionPolicy.acquire(s1, "b.png")
        assertTrue(a)
        assertTrue(b)
        assertEquals(setOf("a.png", "b.png"), s2)
    }

    @Test
    fun acquireBlocksDuplicateWhileInFlight() {
        val (_, s1) = ClipboardImageInsertionPolicy.acquire(emptySet(), "a.png")
        val (acquired, s2) = ClipboardImageInsertionPolicy.acquire(s1, "a.png")
        assertFalse(acquired)
        assertEquals(s1, s2)
    }

    @Test
    fun releaseAfterSuccessAllowsReacquire() {
        val (_, s1) = ClipboardImageInsertionPolicy.acquire(emptySet(), "a.png")
        val released = ClipboardImageInsertionPolicy.release(s1, "a.png")
        val (acquired, _) = ClipboardImageInsertionPolicy.acquire(released, "a.png")
        assertTrue(acquired)
    }

    @Test
    fun releaseAfterFailureAllowsReacquire() {
        val (_, s1) = ClipboardImageInsertionPolicy.acquire(emptySet(), "a.png")
        // Simulate failure path: still release in finally.
        val released = ClipboardImageInsertionPolicy.release(s1, "a.png")
        val (acquired, _) = ClipboardImageInsertionPolicy.acquire(released, "a.png")
        assertTrue(acquired)
    }

    @Test
    fun repeatedSequentialAcquiresAllowedAfterRelease() {
        var set = emptySet<String>()
        repeat(3) {
            val (acquired, next) = ClipboardImageInsertionPolicy.acquire(set, "a.png")
            assertTrue(acquired)
            set = ClipboardImageInsertionPolicy.release(next, "a.png")
        }
    }

    @Test
    fun duplicateTapInsideCooldownIsBlocked() {
        assertTrue(ClipboardImageInsertionPolicy.isDuplicateTap(1000L, 1200L))
        assertFalse(ClipboardImageInsertionPolicy.isDuplicateTap(1000L, 1900L))
    }

    @Test
    fun firstTapAndClockRollbackAreNotTreatedAsDuplicates() {
        assertFalse(ClipboardImageInsertionPolicy.isDuplicateTap(0L, 500L))
        // elapsedRealtime never rolls back, but a stale/zero baseline must be safe.
        assertFalse(ClipboardImageInsertionPolicy.isDuplicateTap(2000L, 1500L))
    }
}