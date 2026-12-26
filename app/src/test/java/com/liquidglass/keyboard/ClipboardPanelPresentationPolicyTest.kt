package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests the production presentation seam for the clipboard panel: an open
 * without a measured keyboard height keeps the normal keyboard and is deferred,
 * never built content-sized (no WRAP_CONTENT fallback). Once a valid height is
 * measured, one coalesced rebuild opens the panel at exactly that height.
 */
class ClipboardPanelPresentationPolicyTest {
    private fun recordNormalKeyboard(currentPx: Int, measuredPx: Int): Int =
        KeyboardHeightPolicy.recordKeyboardHeight(
            currentPx = currentPx,
            measuredPx = measuredPx,
            recordable = KeyboardHeightPolicy.isRecordableMeasurement(
                heightPx = measuredPx,
                normalKeyboardVisible = true,
                floating = false,
                oneHandActive = false
            )
        )

    /** Mirrors the service state machine for a deferred clipboard open. */
    private class OpenState {
        var panelRequested = true
        var deferred = false
        var rebuildScheduled = false
        var rebuildCount = 0
        var capturedKeyboardHeightPx = 0
        var displayedHeightPx = 0
    }

    /** Mirrors onCreateInputView presentation decision. */
    private fun buildInputView(state: OpenState, availablePx: Int) {
        val requested = if (state.panelRequested) {
            KeyboardHeightPolicy.clipboardPanelHeightPx(state.capturedKeyboardHeightPx, availablePx)
        } else 0
        state.deferred = state.panelRequested &&
            ClipboardPanelPresentationPolicy.decide(requested) == ClipboardPanelPresentation.KEEP_KEYBOARD
        state.rebuildScheduled = false
        state.rebuildCount++
        state.displayedHeightPx = if (state.panelRequested && !state.deferred) requested else 0
    }

    /** Mirrors recordMeasuredKeyboardHeight + maybeScheduleDeferredClipboardPanelOpen. */
    private fun onKeyboardLayout(state: OpenState, measuredPx: Int, availablePx: Int) {
        val recordable = KeyboardHeightPolicy.isRecordableMeasurement(
            heightPx = measuredPx,
            normalKeyboardVisible = state.panelRequested && state.deferred,
            floating = false,
            oneHandActive = false
        )
        state.capturedKeyboardHeightPx =
            KeyboardHeightPolicy.recordKeyboardHeight(state.capturedKeyboardHeightPx, measuredPx, recordable)
        val resolved = KeyboardHeightPolicy.clipboardPanelHeightPx(
            state.capturedKeyboardHeightPx,
            availablePx
        )
        if (ClipboardPanelPresentationPolicy.shouldScheduleDeferredOpen(
                panelRequested = state.panelRequested,
                deferred = state.deferred,
                rebuildScheduled = state.rebuildScheduled,
                resolvedPanelHeightPx = resolved
            )
        ) {
            state.rebuildScheduled = true
        }
    }

    @Test
    fun missingMeasurementSelectsKeepKeyboardNotWrapContent() {
        assertEquals(
            ClipboardPanelPresentation.KEEP_KEYBOARD,
            ClipboardPanelPresentationPolicy.decide(0)
        )
        val state = OpenState()
        buildInputView(state, availablePx = 2400)
        // Panel requested before any measurement: no panel height is applied
        // and the normal keyboard remains displayed.
        assertTrue(state.deferred)
        assertEquals(0, state.displayedHeightPx)
        assertFalse(state.rebuildScheduled)
    }

    @Test
    fun validMeasurementOpensPanelAtExactHeight() {
        assertEquals(
            ClipboardPanelPresentation.EXACT_PANEL,
            ClipboardPanelPresentationPolicy.decide(900)
        )
        val state = OpenState()
        buildInputView(state, 2400) // deferred, keyboard displayed
        onKeyboardLayout(state, measuredPx = 900, availablePx = 2400)
        assertTrue(state.rebuildScheduled)
        assertFalse(ClipboardPanelPresentationPolicy.shouldScheduleDeferredOpen(
            panelRequested = true,
            deferred = true,
            rebuildScheduled = true,
            resolvedPanelHeightPx = 900
        ))
        buildInputView(state, 2400) // deferred rebuild runs
        assertFalse(state.deferred)
        assertEquals(900, state.displayedHeightPx)
    }

    @Test
    fun deferredOpenWaitsThroughInvalidMeasurementsThenOpensOnce() {
        val state = OpenState()
        buildInputView(state, 2400)
        // Zero, floating/one-handed-style invalid measurements do not open it.
        onKeyboardLayout(state, measuredPx = 0, availablePx = 2400)
        assertFalse(state.rebuildScheduled)
        assertEquals(0, state.capturedKeyboardHeightPx)
        onKeyboardLayout(state, measuredPx = 760, availablePx = 2400)
        assertTrue(state.rebuildScheduled)
        assertEquals(760, state.capturedKeyboardHeightPx)
        // Further layout passes before the rebuild runs never open at a stale/zero height.
        onKeyboardLayout(state, measuredPx = 760, availablePx = 2400)
        buildInputView(state, 2400)
        assertEquals(760, state.displayedHeightPx)
        assertFalse(state.deferred)
    }

    @Test
    fun repeatedRetriesDoNotCauseDuplicateRebuildsOrLoops() {
        val state = OpenState()
        buildInputView(state, 2400)
        val initialBuilds = state.rebuildCount
        // Several layout passes after the first valid measurement: only the
        // first schedules a rebuild; the rest are coalesced.
        repeat(5) { onKeyboardLayout(state, measuredPx = 880, availablePx = 2400) }
        assertTrue(state.rebuildScheduled)
        buildInputView(state, 2400)
        assertEquals(initialBuilds + 1, state.rebuildCount)
        assertEquals(880, state.displayedHeightPx)
        // Once open, repeated layout passes never schedule deferred rebuilds.
        state.rebuildScheduled = false
        repeat(5) { onKeyboardLayout(state, measuredPx = 880, availablePx = 2400) }
        assertFalse(state.rebuildScheduled)
        assertEquals(initialBuilds + 1, state.rebuildCount)
    }

    @Test
    fun temporaryPanelMeasurementsNeverOverwriteKeyboardHeight() {
        val state = OpenState()
        buildInputView(state, 2400)
        onKeyboardLayout(state, measuredPx = 900, availablePx = 2400)
        buildInputView(state, 2400)
        assertEquals(900, state.capturedKeyboardHeightPx)
        // Panel layout measurements (not the normal keyboard) are not recordable.
        val recordable = KeyboardHeightPolicy.isRecordableMeasurement(
            heightPx = 640,
            normalKeyboardVisible = false,
            floating = false,
            oneHandActive = false
        )
        assertFalse(recordable)
        state.capturedKeyboardHeightPx = KeyboardHeightPolicy.recordKeyboardHeight(
            state.capturedKeyboardHeightPx, 640, recordable
        )
        assertEquals(900, state.capturedKeyboardHeightPx)
        // Closing and returning to the keyboard restores the exact height.
        state.panelRequested = false
        state.deferred = false
        buildInputView(state, 2400)
        assertEquals(0, state.displayedHeightPx)
        assertEquals(900, state.capturedKeyboardHeightPx)
        state.panelRequested = true
        buildInputView(state, 2400)
        assertEquals(900, state.displayedHeightPx)
    }

    @Test
    fun exactHeightRemainsClampedToAvailableBoundsWhenOpening() {
        val state = OpenState()
        buildInputView(state, availablePx = 2400)
        onKeyboardLayout(state, measuredPx = 1000, availablePx = 2400)
        buildInputView(state, availablePx = 720)
        assertEquals(720, state.displayedHeightPx)
        assertFalse(state.deferred)
    }
}
