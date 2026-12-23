package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassMaterialMathTest {

    @Test
    fun zeroTransparencyKeepsGlassAtItsDensestSetting() {
        assertEquals(255, GlassMaterialMath.adjustedAlpha(255, 0))
    }

    @Test
    fun fullTransparencyReducesSurfaceAlpha() {
        // New curve (2026-12-23): multiplier = 1 - 0.85 * t, so full
        // transparency keeps15% of the base alpha — a range wide enough for
        // the settings slider to be visibly effective.
        assertEquals(38, GlassMaterialMath.adjustedAlpha(255, 100))
    }

    @Test
    fun increasingTransparencyNeverIncreasesAlpha() {
        val samples = (0..100 step 10).map {
            GlassMaterialMath.adjustedAlpha(200, it)
        }
        assertTrue(samples.zipWithNext().all { (current, next) -> next <= current })
    }

    @Test
    fun transparencyInputIsClamped() {
        assertEquals(
            GlassMaterialMath.adjustedAlpha(255, 0),
            GlassMaterialMath.adjustedAlpha(255, -50)
        )
        assertEquals(
            GlassMaterialMath.adjustedAlpha(255, 100),
            GlassMaterialMath.adjustedAlpha(255, 150)
        )
    }
}
