package com.liquidglass.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionTouchPolicyTest {
    @Test
    fun smallMovementIsATap() {
        assertTrue(SuggestionTouchPolicy.isTap(10, 10, 14, 12))
        assertTrue(SuggestionScrollPolicy.isTap(10, 10, 14, 12))
        assertTrue(SuggestionGesturePolicy.isTap(10, 10, 14, 12))
        assertTrue(SuggestionDragPolicy.isTap(10, 10, 14, 12))
    }

    @Test
    fun largeHorizontalMovementIsScrollNotTap() {
        assertFalse(SuggestionTouchPolicy.isTap(10, 10, 40, 10))
        assertTrue(SuggestionTouchPolicy.shouldSuppressClick(40))
    }

    @Test
    fun movementAtOrBelowSlopDoesNotSuppress() {
        assertFalse(SuggestionTouchPolicy.shouldSuppressClick(12))
        assertFalse(SuggestionTouchPolicy.shouldSuppressClick(-12))
        assertTrue(SuggestionTouchPolicy.shouldSuppressClick(13))
    }

    @Test
    fun tapSlopScalesWithDensity() {
        assertTrue(SuggestionTouchPolicy.tapSlopPx(2f) >= 8)
        assertTrue(SuggestionTouchPolicy.tapSlopPx(1f) >= 4)
    }

    @Test
    fun smallHorizontalMovementRemainsTap() {
        assertTrue(SuggestionTouchPolicy.isTap(0, 0, 3, 0, 12))
        assertFalse(SuggestionTouchPolicy.shouldSuppressClick(3, 0, 12))
    }

    @Test
    fun movementExactlyAtSlopBoundaryFollowsPolicy() {
        // At slop: not a drag, not suppressed.
        assertFalse(SuggestionTouchPolicy.shouldSuppressClick(12, 0, 12))
        assertTrue(SuggestionTouchPolicy.isTap(0, 0, 12, 0, 12))
        // One above: drag.
        assertTrue(SuggestionTouchPolicy.shouldSuppressClick(13, 0, 12))
        assertFalse(SuggestionTouchPolicy.isTap(0, 0, 13, 0, 12))
    }

    @Test
    fun movementAboveSlopBecomesDrag() {
        assertTrue(SuggestionTouchPolicy.isHorizontalDrag(0, 0, 20, 0, 12))
        assertTrue(SuggestionTouchPolicy.shouldSuppressClick(0, 0, 20, 0, 12))
    }

    @Test
    fun predominantlyVerticalMovementIsNotHorizontalDrag() {
        assertFalse(SuggestionTouchPolicy.isHorizontalDrag(0, 0, 5, 20, 12))
        assertFalse(SuggestionTouchPolicy.shouldSuppressClick(5, 20, 12))
    }

    @Test
    fun equalDiagonalMovementIsNotHorizontalDrag() {
        // A tie must not be classified as horizontal dominance.
        assertFalse(SuggestionTouchPolicy.isHorizontalDrag(0, 0, 20, 20, 12))
        assertFalse(SuggestionTouchPolicy.shouldSuppressClick(20, 20, 12))
        assertTrue(SuggestionTouchPolicy.isHorizontalDrag(0, 0, 21, 20, 12))
        assertFalse(SuggestionTouchPolicy.isHorizontalDrag(0, 0, 20, 21, 12))
    }

    @Test
    fun backAndForthUsesDisplacementNotCumulative() {
        // Net displacement small -> not a drag, even if travel was large.
        assertFalse(SuggestionTouchPolicy.shouldSuppressClick(2, 0, 12))
        assertFalse(SuggestionTouchPolicy.isHorizontalDrag(0, 0, 2, 0, 12))
    }

    @Test
    fun differentRuntimeTouchSlopValues() {
        // Small slop: 5px is a drag.
        assertTrue(SuggestionTouchPolicy.shouldSuppressClick(5, 0, 4))
        // Large slop: 5px stays a tap.
        assertFalse(SuggestionTouchPolicy.shouldSuppressClick(5, 0, 10))
        assertTrue(SuggestionTouchPolicy.isTap(0, 0, 5, 0, 10))
    }

    @Test
    fun multiTouchAndCancelDoNotCorruptPolicy() {
        // Policy itself is stateless; calling with clean inputs is independent.
        assertFalse(SuggestionTouchPolicy.shouldSuppressClick(0, 0, 12))
        assertTrue(SuggestionTouchPolicy.shouldSuppressClick(20, 0, 12))
        assertFalse(SuggestionTouchPolicy.shouldSuppressClick(0, 0, 12))
    }

    @Test
    fun aliasesParity() {
        assertTrue(SuggestionScrollPolicy.shouldSuppressClick(20, 0, 12) == SuggestionTouchPolicy.shouldSuppressClick(20, 0, 12))
        assertTrue(SuggestionGesturePolicy.isHorizontalDrag(0, 0, 20, 0, 12) == SuggestionTouchPolicy.isHorizontalDrag(0, 0, 20, 0, 12))
        assertTrue(SuggestionDragPolicy.isTap(0, 0, 2, 0, 12) == SuggestionTouchPolicy.isTap(0, 0, 2, 0, 12))
    }
}