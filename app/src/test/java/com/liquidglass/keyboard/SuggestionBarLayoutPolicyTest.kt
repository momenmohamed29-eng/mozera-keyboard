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
}
