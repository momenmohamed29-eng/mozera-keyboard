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
}
