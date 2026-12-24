package com.liquidglass.keyboard

/**
 * Bounded single-flight gate with coalescing.
 *
 * Requests that arrive while work is running are collapsed into at most one
 * follow-up run. There is no queue and no retry loop here: callers run work
 * only while [begin] returns true and stop when [end] returns false.
 */
class CoalescingWorkGate {
    private val lock = Any()
    private var running = false
    private var rerun = false

    fun begin(): Boolean = synchronized(lock) {
        if (running) {
            rerun = true
            false
        } else {
            running = true
            true
        }
    }

    /** Returns true when one coalesced follow-up run is needed. */
    fun end(): Boolean = synchronized(lock) {
        if (rerun) {
            rerun = false
            true
        } else {
            running = false
            false
        }
    }

    fun isRunning(): Boolean = synchronized(lock) { running }

    fun reset() = synchronized(lock) {
        running = false
        rerun = false
    }
}
