package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Repair group 3 — floating keyboard geometry.
 *
 * Locks the window sizing and drag-clamping contracts so the floating IME
 * can never be dragged or sized off screen.
 */
class FloatingKeyboardPolicyTest {

    // --- Window width ---

    @Test
    fun widthUsesScreenFraction() {
        assertEquals(
            (1080 * FloatingKeyboardPolicy.WIDTH_FRACTION).toInt(),
            FloatingKeyboardPolicy.windowWidthPx(1080, minPx = 260)
        )
    }

    @Test
    fun widthNeverExceedsScreen() {
        val width = FloatingKeyboardPolicy.windowWidthPx(300, minPx = 260)
        assertTrue(width <= 300)
        assertTrue(width >= 260)
    }

    @Test
    fun widthHonorsMinWhenScreenIsTiny() {
        // Screen smaller than the minimum: the screen wins — never overflow.
        val width = FloatingKeyboardPolicy.windowWidthPx(200, minPx = 260)
        assertEquals(200, width)
    }

    // --- Drag clamping ---

    private fun clamp(
        x: Int,
        y: Int,
        windowWidth: Int = 842,
        windowHeight: Int = 600,
        screenWidth: Int = 1080,
        screenHeight: Int = 2400,
        margin: Int = 8
    ) = FloatingKeyboardPolicy.clampOffset(
        x, y, windowWidth, windowHeight, screenWidth, screenHeight, margin
    )

    @Test
    fun offsetPassesThroughWhenInsideBounds() {
        val (x, y) = clamp(x = 0, y = 400)
        assertEquals(0, x)
        assertEquals(400, y)
    }

    @Test
    fun dragRightIsClampedToScreenEdge() {
        // baseLeft = (1080-842)/2 =119; maxX =1080-842-8-119 =111.
        val (x, _) = clamp(x = 9999, y = 400)
        assertEquals(111, x)
    }

    @Test
    fun dragLeftIsClampedToScreenEdge() {
        // minX =8-119 = -111.
        val (x, _) = clamp(x = -9999, y = 400)
        assertEquals(-111, x)
    }

    @Test
    fun dragUpIsClampedToTopMargin() {
        val (_, y) = clamp(x = 0, y = -500)
        assertEquals(8, y)
    }

    @Test
    fun dragDownIsClampedAboveScreenBottom() {
        // maxY =2400-600-8 =1792.
        val (_, y) = clamp(x = 0, y = 99999)
        assertEquals(1792, y)
    }

    @Test
    fun oversizedWindowPinsToTopMarginInsteadOfNegativeRange() {
        // Window taller than the screen: y range collapses to the margin.
        val (_, y) = clamp(x = 0, y = 500, windowHeight = 3000, screenHeight = 2400)
        assertEquals(8, y)
    }
}
