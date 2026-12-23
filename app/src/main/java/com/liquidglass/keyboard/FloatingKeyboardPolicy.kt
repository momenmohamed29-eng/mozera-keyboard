package com.liquidglass.keyboard

/**
 * Pure geometry for the draggable floating keyboard (repair group 3).
 *
 * The floating mode resizes the IME's own window (smaller width, gravity
 * `TOP or CENTER_HORIZONTAL`) and moves it with `WindowManager.LayoutParams`
 * x/y offsets. All arithmetic lives here so the drag clamping contract is
 * unit-testable on the JVM without a device (requirements §14: "one-handed,
 * draggable floating, and split keyboard modes").
 */
internal object FloatingKeyboardPolicy {

    /** Fraction of the screen width the floating window occupies. */
    const val WIDTH_FRACTION = 0.78f

    /**
     * Floating window width in pixels for a screen of [screenWidthPx].
     * Never narrower than [minPx] (caller converts dp) unless the screen
     * itself is smaller, and never wider than the screen.
     */
    fun windowWidthPx(
        screenWidthPx: Int,
        minPx: Int,
        fraction: Float = WIDTH_FRACTION
    ): Int {
        val desired = (screenWidthPx * fraction).toInt()
        val lowerBound = minPx.coerceIn(1, screenWidthPx)
        return desired.coerceIn(lowerBound, screenWidthPx)
    }

    /**
     * Clamp a drag offset so the floating window stays fully on screen.
     *
     * Coordinate contract (matches the window attributes applied by the IME):
     * - `x` is a horizontal delta from the centered position (gravity
     *   `CENTER_HORIZONTAL`), so the window's left edge is
     *   `(screenWidth - windowWidth) / 2 + x`.
     * - `y` is measured from the screen top (gravity `TOP`).
     * - [margin] keeps a minimum border on every side.
     *
     * Returns `x to y`.
     */
    fun clampOffset(
        x: Int,
        y: Int,
        windowWidth: Int,
        windowHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        margin: Int
    ): Pair<Int, Int> {
        val baseLeft = (screenWidth - windowWidth) / 2
        val minX = margin - baseLeft
        val maxX = (screenWidth - windowWidth - margin) - baseLeft
        val clampedX = if (maxX >= minX) x.coerceIn(minX, maxX) else 0

        val maxY = screenHeight - windowHeight - margin
        val clampedY = if (maxY >= margin) y.coerceIn(margin, maxY) else margin
        return clampedX to clampedY
    }
}
