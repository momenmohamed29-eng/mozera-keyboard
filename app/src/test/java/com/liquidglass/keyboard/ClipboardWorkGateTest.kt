package com.liquidglass.keyboard

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardWorkGateTest {
    @Test
    fun singleFlightRejectsConcurrentBeginAndRequestsOneRerun() {
        val gate = CoalescingWorkGate()
        assertTrue(gate.begin())
        assertTrue(gate.isRunning())
        assertFalse(gate.begin())
        assertFalse(gate.begin())
        // Coalesced requests collapse into exactly one follow-up run.
        assertTrue(gate.end())
        assertTrue(gate.isRunning())
        assertFalse(gate.end())
        assertFalse(gate.isRunning())
    }

    @Test
    fun resetClearsRunningAndRerun() {
        val gate = CoalescingWorkGate()
        assertTrue(gate.begin())
        assertFalse(gate.begin())
        gate.reset()
        assertFalse(gate.isRunning())
        assertTrue(gate.begin())
        assertFalse(gate.end())
    }

    @Test
    fun concurrentRequestsRunTheWorkBodyOnlyOncePerWinner() {
        val gate = CoalescingWorkGate()
        val winners = AtomicInteger(0)
        val workers = 8
        val start = CountDownLatch(1)
        val done = CountDownLatch(workers)
        repeat(workers) {
            Thread {
                start.await(2, TimeUnit.SECONDS)
                if (gate.begin()) winners.incrementAndGet()
                done.countDown()
            }.start()
        }
        start.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(1, winners.get())
        // One coalesced follow-up is scheduled, and then the gate is free again.
        assertTrue(gate.end())
        assertFalse(gate.end())
        assertFalse(gate.isRunning())
    }
}
