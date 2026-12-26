package com.liquidglass.keyboard

/**
 * Pure rules for distinguishing a tap on a suggestion chip from a horizontal
 * drag/scroll of the suggestion strip. A movement larger than the slop means
 * the gesture was a scroll and the following ACTION_UP must not select a chip.
 */
object SuggestionTouchPolicy {
    const val DEFAULT_TAP_SLOP_PX = 12

    fun isTap(downX: Int, downY: Int, upX: Int, upY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX): Boolean =
        kotlin.math.max(kotlin.math.abs(upX - downX), kotlin.math.abs(upY - downY)) <= slopPx

    fun shouldSuppressClick(scrollDistancePx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX): Boolean =
        kotlin.math.abs(scrollDistancePx) > slopPx

    fun tapSlopPx(density: Float): Int = (8f * density).toInt().coerceAtLeast(4)
}

// Aliases kept so callers/tests using any of the natural names resolve to the
// same production policy.
object SuggestionScrollPolicy {
    const val DEFAULT_TAP_SLOP_PX = SuggestionTouchPolicy.DEFAULT_TAP_SLOP_PX
    fun isTap(downX: Int, downY: Int, upX: Int, upY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isTap(downX, downY, upX, upY, slopPx)
    fun shouldSuppressClick(scrollDistancePx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(scrollDistancePx, slopPx)
    fun tapSlopPx(density: Float) = SuggestionTouchPolicy.tapSlopPx(density)
}

object SuggestionGesturePolicy {
    const val DEFAULT_TAP_SLOP_PX = SuggestionTouchPolicy.DEFAULT_TAP_SLOP_PX
    fun isTap(downX: Int, downY: Int, upX: Int, upY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isTap(downX, downY, upX, upY, slopPx)
    fun shouldSuppressClick(scrollDistancePx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(scrollDistancePx, slopPx)
    fun tapSlopPx(density: Float) = SuggestionTouchPolicy.tapSlopPx(density)
}

object SuggestionDragPolicy {
    const val DEFAULT_TAP_SLOP_PX = SuggestionTouchPolicy.DEFAULT_TAP_SLOP_PX
    fun isTap(downX: Int, downY: Int, upX: Int, upY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isTap(downX, downY, upX, upY, slopPx)
    fun shouldSuppressClick(scrollDistancePx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(scrollDistancePx, slopPx)
    fun tapSlopPx(density: Float) = SuggestionTouchPolicy.tapSlopPx(density)
}