package com.liquidglass.keyboard

/**
 * One-handed keyboard docking (repair group 4). The keyboard shrinks to a
 * side of the screen so the thumb can reach every key; a chevron restores
 * the full width. Cycling order matches Gboard: off → right → left → off.
 */
object OneHandModePolicy {
    const val OFF = "off"
    const val RIGHT = "right"
    const val LEFT = "left"

    /** Width fraction of the screen while docked. */
    const val DOCK_WIDTH_FRACTION = 0.74f

    fun cycle(current: String): String = when (current) {
        OFF -> RIGHT
        RIGHT -> LEFT
        else -> OFF
    }

    fun isValid(mode: String): Boolean = mode == OFF || mode == RIGHT || mode == LEFT

    fun normalized(mode: String): String = if (isValid(mode)) mode else OFF

    /** Short state label for the quick-settings chip (Arabic UI). */
    fun stateLabel(mode: String): String = when (normalized(mode)) {
        RIGHT -> "يمين"
        LEFT -> "يسار"
        else -> "مغلق"
    }

    fun widthFraction(mode: String): Float =
        if (normalized(mode) == OFF) 1f else DOCK_WIDTH_FRACTION
}
