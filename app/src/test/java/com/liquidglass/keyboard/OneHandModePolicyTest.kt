package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneHandModePolicyTest {

    @Test
    fun cycleGoesOffRightLeftOff() {
        assertEquals(OneHandModePolicy.RIGHT, OneHandModePolicy.cycle(OneHandModePolicy.OFF))
        assertEquals(OneHandModePolicy.LEFT, OneHandModePolicy.cycle(OneHandModePolicy.RIGHT))
        assertEquals(OneHandModePolicy.OFF, OneHandModePolicy.cycle(OneHandModePolicy.LEFT))
    }

    @Test
    fun invalidModesFallBackToOff() {
        assertEquals(OneHandModePolicy.OFF, OneHandModePolicy.normalized("bogus"))
        assertTrue(OneHandModePolicy.isValid(OneHandModePolicy.OFF))
        assertFalse(OneHandModePolicy.isValid("top"))
    }

    @Test
    fun dockedWidthIsShrunkFullWidthWhenOff() {
        assertEquals(1f, OneHandModePolicy.widthFraction(OneHandModePolicy.OFF))
        assertEquals(OneHandModePolicy.DOCK_WIDTH_FRACTION, OneHandModePolicy.widthFraction(OneHandModePolicy.RIGHT))
        assertEquals(OneHandModePolicy.DOCK_WIDTH_FRACTION, OneHandModePolicy.widthFraction(OneHandModePolicy.LEFT))
    }

    @Test
    fun stateLabelDescribesDockSide() {
        assertEquals("مغلق", OneHandModePolicy.stateLabel(OneHandModePolicy.OFF))
        assertEquals("يمين", OneHandModePolicy.stateLabel(OneHandModePolicy.RIGHT))
        assertEquals("يسار", OneHandModePolicy.stateLabel(OneHandModePolicy.LEFT))
    }
}
