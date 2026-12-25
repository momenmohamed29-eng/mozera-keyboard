package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionBarLayoutPolicyTest {
    @Test
    fun visibleCountBasic() {
        assertEquals(4, SuggestionBarLayoutPolicy.visibleCount(400, 100))
    }

    @Test
    fun visibleCountClampedMin() {
        assertEquals(1, SuggestionBarLayoutPolicy.visibleCount(50, 100))
    }

    @Test
    fun visibleCountClampedMax() {
        assertEquals(8, SuggestionBarLayoutPolicy.visibleCount(10000, 100))
    }

    @Test
    fun visibleCountInvalidInputs() {
        assertEquals(1, SuggestionBarLayoutPolicy.visibleCount(0, 100))
        assertEquals(1, SuggestionBarLayoutPolicy.visibleCount(400, 0))
    }

    @Test
    fun needsScroll() {
        assertTrue(SuggestionBarLayoutPolicy.needsHorizontalScroll(10, 4))
        assertFalse(SuggestionBarLayoutPolicy.needsHorizontalScroll(3, 4))
    }

    @Test
    fun inPlaceUpdate() {
        assertTrue(SuggestionBarLayoutPolicy.inPlaceUpdateAllowed(4, 4))
        assertFalse(SuggestionBarLayoutPolicy.inPlaceUpdateAllowed(4, 5))
    }

    @Test
    fun chipMaxWidthUsesMeasuredWidth() {
        assertEquals(384, SuggestionBarLayoutPolicy.chipMaxWidthPx(400, 16))
        assertEquals(400, SuggestionBarLayoutPolicy.chipMaxWidthPx(400, 0))
        assertEquals(400, SuggestionBarLayoutPolicy.chipMaxWidthPx(400, -10))
        assertEquals(0, SuggestionBarLayoutPolicy.chipMaxWidthPx(0, 16))
        assertEquals(0, SuggestionBarLayoutPolicy.chipMaxWidthPx(-100, 16))
        // Never returns a non-positive usable width.
        assertEquals(1, SuggestionBarLayoutPolicy.chipMaxWidthPx(10, 16))
    }

    @Test
    fun fittingCountAccumulatesMeasuredWidths() {
        assertEquals(2, SuggestionBarLayoutPolicy.fittingCount(250, listOf(100, 100, 100)))
        assertEquals(3, SuggestionBarLayoutPolicy.fittingCount(300, listOf(100, 100, 100)))
        assertEquals(0, SuggestionBarLayoutPolicy.fittingCount(99, listOf(100, 100, 100)))
        assertEquals(2, SuggestionBarLayoutPolicy.fittingCount(1000, listOf(100, 100, 100), maxVisible = 2))
    }

    @Test
    fun fittingCountEdgeCases() {
        assertEquals(0, SuggestionBarLayoutPolicy.fittingCount(0, listOf(100)))
        assertEquals(0, SuggestionBarLayoutPolicy.fittingCount(400, emptyList()))
        assertEquals(0, SuggestionBarLayoutPolicy.fittingCount(400, listOf(100), maxVisible = 0))
        assertEquals(0, SuggestionBarLayoutPolicy.fittingCount(400, listOf(0, 100)))
        assertEquals(2, SuggestionBarLayoutPolicy.fittingCount(100, listOf(40, 40, 40)))
        assertEquals(2, SuggestionBarLayoutPolicy.fittingCount(100, listOf(40, 60)))
    }
}
