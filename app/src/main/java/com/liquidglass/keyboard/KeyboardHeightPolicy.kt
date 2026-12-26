package com.liquidglass.keyboard

/**
 * Pure, JVM-testable rules for exact keyboard/clipboard-panel height parity.
 *
 * Source of truth: the measured content-area height (px) of the currently
 * displayed, docked normal keyboard. It is refreshed on every normal-keyboard
 * layout pass, so preference, orientation, inset and navigation-mode changes
 * never leave a stale one-shot capture. Panel, floating and one-handed
 * geometries must never overwrite it, and no user height preference is ever
 * written from a measurement.
 *
 * The clipboard panel consumes exactly that height, clamped only to the real
 * available IME content height when the window/system bounds are smaller.
 * Nothing here estimates a height from dp.
 */
internal object KeyboardHeightPolicy {
    /**
     * True only for a positive measurement of the displayed docked normal
     * keyboard. Panel, floating or one-handed measurements are not recordable.
     */
    fun isRecordableMeasurement(
        heightPx: Int,
        normalKeyboardVisible: Boolean,
        floating: Boolean,
        oneHandActive: Boolean
    ): Boolean =
        heightPx > 0 && normalKeyboardVisible && !floating && !oneHandActive

    /**
     * Stores every fresh recordable normal-keyboard measurement so the height
     * follows layout changes instead of freezing on the first capture. Any
     * other measurement (zero, panel, floating, one-handed) leaves the stored
     * keyboard height untouched.
     */
    fun recordKeyboardHeight(currentPx: Int, measuredPx: Int, recordable: Boolean): Int =
        if (recordable && measuredPx > 0) measuredPx else currentPx

    /**
     * Exact clipboard panel height in px: the stored measured keyboard content
     * height, clamped only to the current available IME content height so the
     * panel can never exceed the window bounds the keyboard itself is limited
     * by. Returns 0 when no valid keyboard measurement exists yet; callers must
     * not invent an estimate in that case.
     */
    fun clipboardPanelHeightPx(
        keyboardContentHeightPx: Int,
        availableContentHeightPx: Int
    ): Int {
        if (keyboardContentHeightPx <= 0) return 0
        if (availableContentHeightPx <= 0) return keyboardContentHeightPx
        return minOf(keyboardContentHeightPx, availableContentHeightPx)
    }

    /**
     * After a layout pass, if the window laid the panel out shorter than
     * requested, that laid-out height is the real available content height
     * (system bars/insets/orientation clamp). Returns the corrected panel
     * height, which is never larger than the requested height.
     */
    fun clampedPanelHeightPx(requestedHeightPx: Int, laidOutHeightPx: Int): Int =
        when {
            requestedHeightPx <= 0 -> 0
            laidOutHeightPx in 1 until requestedHeightPx -> laidOutHeightPx
            else -> requestedHeightPx
        }

    /**
     * True when the clipboard panel root must use an exact pixel height (the
     * measured keyboard height, clamped to available bounds) instead of
     * wrapping its content. The resolved height never depends on clipboard
     * content or scrolling.
     */
    fun hasExactPanelHeight(resolvedPanelHeightPx: Int): Boolean = resolvedPanelHeightPx > 0
}
