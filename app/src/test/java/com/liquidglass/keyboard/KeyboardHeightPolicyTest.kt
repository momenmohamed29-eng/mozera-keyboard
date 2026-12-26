package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the exact keyboard/clipboard-panel height policy used
 * by LiquidGlassImeService.
 */
class KeyboardHeightPolicyTest {
    private fun recordNormalKeyboard(currentPx: Int, measuredPx: Int): Int {
        val recordable = KeyboardHeightPolicy.isRecordableMeasurement(
            heightPx = measuredPx,
            normalKeyboardVisible = true,
            floating = false,
            oneHandActive = false
        )
        return KeyboardHeightPolicy.recordKeyboardHeight(currentPx, measuredPx, recordable)
    }

    @Test
    fun clipboardPanelEqualsKeyboardContentHeightForSmallAndLargeConfigurations() {
        for (keyboardHeight in listOf(560, 720, 900, 1240)) {
            val available = 2400
            val stored = recordNormalKeyboard(0, keyboardHeight)
            assertEquals(keyboardHeight, stored)
            val panel = KeyboardHeightPolicy.clipboardPanelHeightPx(stored, available)
            assertEquals("panel must equal keyboard height for $keyboardHeight", keyboardHeight, panel)
            assertTrue(KeyboardHeightPolicy.hasExactPanelHeight(panel))
        }
    }

    @Test
    fun clipboardPanelNeverExceedsAvailableContentBounds() {
        // Available content area (insets/navigation mode/orientation) is
        // smaller than the measured keyboard height: the panel follows it.
        assertEquals(
            720,
            KeyboardHeightPolicy.clipboardPanelHeightPx(
                keyboardContentHeightPx = 1000,
                availableContentHeightPx = 720
            )
        )
        // Unknown available bounds keep the exact measured keyboard height.
        assertEquals(
            1000,
            KeyboardHeightPolicy.clipboardPanelHeightPx(
                keyboardContentHeightPx = 1000,
                availableContentHeightPx = 0
            )
        )
    }

    @Test
    fun availableBoundsChangeRestoresExactKeyboardHeight() {
        val keyboardHeight = 1000
        val clamped = KeyboardHeightPolicy.clipboardPanelHeightPx(keyboardHeight, 720)
        assertEquals(720, clamped)
        val restored = KeyboardHeightPolicy.clipboardPanelHeightPx(keyboardHeight, 2400)
        assertEquals(keyboardHeight, restored)
    }

    @Test
    fun panelHeightFollowsLayoutClampWhilePanelIsOpen() {
        // Window laid the panel out shorter than requested: follow the real
        // clamped height exactly, never grow beyond the request.
        assertEquals(640, KeyboardHeightPolicy.clampedPanelHeightPx(900, 640))
        assertEquals(900, KeyboardHeightPolicy.clampedPanelHeightPx(900, 900))
        assertEquals(900, KeyboardHeightPolicy.clampedPanelHeightPx(900, 1200))
        assertEquals(0, KeyboardHeightPolicy.clampedPanelHeightPx(0, 640))
    }

    @Test
    fun heightChangeWhilePanelIsOpenFollowsBoundsAndKeyboardMeasurement() {
        // Keyboard measured at 900 with full available height.
        val keyboardHeight = recordNormalKeyboard(0, 900)
        var panelHeight = KeyboardHeightPolicy.clipboardPanelHeightPx(keyboardHeight, 2400)
        assertEquals(900, panelHeight)
        // Insets/nav-mode change shrinks the available content bounds.
        panelHeight = KeyboardHeightPolicy.clipboardPanelHeightPx(keyboardHeight, 760)
        assertEquals(760, panelHeight)
        // Bounds grow back: the exact keyboard height returns.
        panelHeight = KeyboardHeightPolicy.clipboardPanelHeightPx(keyboardHeight, 2400)
        assertEquals(900, panelHeight)
    }

    @Test
    fun returningToKeyboardRestoresExactPreviousHeight() {
        val keyboardHeight = recordNormalKeyboard(0, 900)
        // A temporary panel measurement (clamped or not) is never recordable.
        val panelMeasurement = 760
        val panelRecordable = KeyboardHeightPolicy.isRecordableMeasurement(
            heightPx = panelMeasurement,
            normalKeyboardVisible = false,
            floating = false,
            oneHandActive = false
        )
        assertFalse(panelRecordable)
        assertEquals(
            keyboardHeight,
            KeyboardHeightPolicy.recordKeyboardHeight(keyboardHeight, panelMeasurement, panelRecordable)
        )
        // Returning to the normal keyboard re-measures the same exact height.
        assertEquals(900, recordNormalKeyboard(keyboardHeight, 900))
    }

    @Test
    fun repeatedOpenCloseCyclesDoNotAccumulateHeightChanges() {
        var stored = recordNormalKeyboard(0, 880)
        repeat(6) {
            val panel = KeyboardHeightPolicy.clipboardPanelHeightPx(stored, 2400)
            assertEquals(880, panel)
            // Panel layout passes (even a clamped one) never change the stored height.
            assertFalse(
                KeyboardHeightPolicy.isRecordableMeasurement(
                    heightPx = 700,
                    normalKeyboardVisible = false,
                    floating = false,
                    oneHandActive = false
                )
            )
            stored = recordNormalKeyboard(stored, 880)
            assertEquals(880, stored)
        }
    }

    @Test
    fun panelFloatingOneHandedAndZeroMeasurementsNeverOverwriteKeyboardHeight() {
        val keyboardHeight = 900
        assertFalse(KeyboardHeightPolicy.isRecordableMeasurement(900, normalKeyboardVisible = false, floating = false, oneHandActive = false))
        assertFalse(KeyboardHeightPolicy.isRecordableMeasurement(900, normalKeyboardVisible = true, floating = true, oneHandActive = false))
        assertFalse(KeyboardHeightPolicy.isRecordableMeasurement(900, normalKeyboardVisible = true, floating = false, oneHandActive = true))
        assertFalse(KeyboardHeightPolicy.isRecordableMeasurement(0, normalKeyboardVisible = true, floating = false, oneHandActive = false))
        assertTrue(KeyboardHeightPolicy.isRecordableMeasurement(900, normalKeyboardVisible = true, floating = false, oneHandActive = false))
        assertEquals(900, KeyboardHeightPolicy.recordKeyboardHeight(keyboardHeight, 700, recordable = false))
        assertEquals(900, KeyboardHeightPolicy.recordKeyboardHeight(keyboardHeight, 0, recordable = true))
        // A fresh normal-keyboard measurement replaces the stored value.
        assertEquals(940, KeyboardHeightPolicy.recordKeyboardHeight(keyboardHeight, 940, recordable = true))
    }

    @Test
    fun panelHeightNeverDependsOnClipboardContentOrScrolling() {
        // Same keyboard height and bounds always resolve to the same outer
        // height, regardless of repeated calls (content/scroll changes cannot
        // change it; there is no content input).
        val first = KeyboardHeightPolicy.clipboardPanelHeightPx(900, 2400)
        repeat(5) {
            assertEquals(first, KeyboardHeightPolicy.clipboardPanelHeightPx(900, 2400))
        }
        assertTrue(KeyboardHeightPolicy.hasExactPanelHeight(first))
    }

    @Test
    fun missingKeyboardMeasurementIsNeverEstimated() {
        assertEquals(0, KeyboardHeightPolicy.clipboardPanelHeightPx(0, 2400))
        assertEquals(0, KeyboardHeightPolicy.clipboardPanelHeightPx(0, 0))
        assertFalse(KeyboardHeightPolicy.hasExactPanelHeight(0))
        assertEquals(0, KeyboardHeightPolicy.recordKeyboardHeight(0, 0, recordable = true))
    }
}
