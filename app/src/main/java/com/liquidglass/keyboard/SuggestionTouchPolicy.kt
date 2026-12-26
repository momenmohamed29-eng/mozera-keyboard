package com.liquidglass.keyboard

import kotlin.math.abs

/**
 * Pure rules for distinguishing a tap on a suggestion chip from a horizontal
 * drag/scroll of the suggestion strip.
 *
 * The decision is based on the displacement from the initial touch position
 * (not on the total distance travelled), so small back-and-forth movement does
 * not turn a tap into a drag. A predominantly vertical gesture is never
 * classified as a horizontal suggestion-strip drag.
 */
object SuggestionTouchPolicy {
    const val DEFAULT_TAP_SLOP_PX = 12

    /** A tap when both axes stay within the slop of the initial down point. */
    fun isTap(downX: Int, downY: Int, upX: Int, upY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX): Boolean =
        abs(upX - downX) <= slopPx && abs(upY - downY) <= slopPx

    /** Horizontal drag when the horizontal displacement dominates and exceeds the slop. */
    fun isHorizontalDrag(
        startX: Int,
        startY: Int,
        currentX: Int,
        currentY: Int,
        slopPx: Int = DEFAULT_TAP_SLOP_PX
    ): Boolean = isHorizontalDrag(currentX - startX, currentY - startY, slopPx)

    fun isHorizontalDrag(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX): Boolean =
        abs(horizontalDisplacementPx) > slopPx &&
            abs(horizontalDisplacementPx) >= abs(verticalDisplacementPx)

    fun isHorizontalScroll(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX): Boolean =
        isHorizontalDrag(startX, startY, currentX, currentY, slopPx)

    fun isHorizontalScroll(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX): Boolean =
        isHorizontalDrag(horizontalDisplacementPx, verticalDisplacementPx, slopPx)

    fun isScroll(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX): Boolean =
        isHorizontalDrag(startX, startY, currentX, currentY, slopPx)

    fun isDrag(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX): Boolean =
        isHorizontalDrag(startX, startY, currentX, currentY, slopPx)

    /** Suppress a chip click when the horizontal displacement exceeds the slop (and dominates vertical). */
    fun shouldSuppressClick(scrollDistancePx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX): Boolean =
        abs(scrollDistancePx) > slopPx

    fun shouldSuppressClick(
        horizontalDisplacementPx: Int,
        verticalDisplacementPx: Int,
        slopPx: Int = DEFAULT_TAP_SLOP_PX
    ): Boolean = isHorizontalDrag(horizontalDisplacementPx, verticalDisplacementPx, slopPx)

    fun shouldSuppressClick(
        startX: Int,
        startY: Int,
        currentX: Int,
        currentY: Int,
        slopPx: Int = DEFAULT_TAP_SLOP_PX
    ): Boolean = isHorizontalDrag(startX, startY, currentX, currentY, slopPx)

    fun horizontalDisplacement(startX: Int, currentX: Int): Int = currentX - startX

    fun verticalDisplacement(startY: Int, currentY: Int): Int = currentY - startY

    fun tapSlopPx(density: Float): Int = (8f * density).toInt().coerceAtLeast(4)
}

// Aliases kept so callers/tests using any of the natural names resolve to the
// same production policy.
object SuggestionScrollPolicy {
    const val DEFAULT_TAP_SLOP_PX = SuggestionTouchPolicy.DEFAULT_TAP_SLOP_PX
    fun isTap(downX: Int, downY: Int, upX: Int, upY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isTap(downX, downY, upX, upY, slopPx)
    fun isHorizontalDrag(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalDrag(startX, startY, currentX, currentY, slopPx)
    fun isHorizontalDrag(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalDrag(horizontalDisplacementPx, verticalDisplacementPx, slopPx)
    fun isHorizontalScroll(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalScroll(startX, startY, currentX, currentY, slopPx)
    fun isHorizontalScroll(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalScroll(horizontalDisplacementPx, verticalDisplacementPx, slopPx)
    fun isScroll(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isScroll(startX, startY, currentX, currentY, slopPx)
    fun isDrag(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isDrag(startX, startY, currentX, currentY, slopPx)
    fun shouldSuppressClick(scrollDistancePx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(scrollDistancePx, slopPx)
    fun shouldSuppressClick(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(horizontalDisplacementPx, verticalDisplacementPx, slopPx)
    fun shouldSuppressClick(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(startX, startY, currentX, currentY, slopPx)
    fun horizontalDisplacement(startX: Int, currentX: Int) = SuggestionTouchPolicy.horizontalDisplacement(startX, currentX)
    fun verticalDisplacement(startY: Int, currentY: Int) = SuggestionTouchPolicy.verticalDisplacement(startY, currentY)
    fun tapSlopPx(density: Float) = SuggestionTouchPolicy.tapSlopPx(density)
}

object SuggestionGesturePolicy {
    const val DEFAULT_TAP_SLOP_PX = SuggestionTouchPolicy.DEFAULT_TAP_SLOP_PX
    fun isTap(downX: Int, downY: Int, upX: Int, upY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isTap(downX, downY, upX, upY, slopPx)
    fun isHorizontalDrag(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalDrag(startX, startY, currentX, currentY, slopPx)
    fun isHorizontalDrag(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalDrag(horizontalDisplacementPx, verticalDisplacementPx, slopPx)
    fun isHorizontalScroll(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalScroll(startX, startY, currentX, currentY, slopPx)
    fun isHorizontalScroll(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalScroll(horizontalDisplacementPx, verticalDisplacementPx, slopPx)
    fun isScroll(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isScroll(startX, startY, currentX, currentY, slopPx)
    fun isDrag(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isDrag(startX, startY, currentX, currentY, slopPx)
    fun shouldSuppressClick(scrollDistancePx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(scrollDistancePx, slopPx)
    fun shouldSuppressClick(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(horizontalDisplacementPx, verticalDisplacementPx, slopPx)
    fun shouldSuppressClick(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(startX, startY, currentX, currentY, slopPx)
    fun horizontalDisplacement(startX: Int, currentX: Int) = SuggestionTouchPolicy.horizontalDisplacement(startX, currentX)
    fun verticalDisplacement(startY: Int, currentY: Int) = SuggestionTouchPolicy.verticalDisplacement(startY, currentY)
    fun tapSlopPx(density: Float) = SuggestionTouchPolicy.tapSlopPx(density)
}

object SuggestionDragPolicy {
    const val DEFAULT_TAP_SLOP_PX = SuggestionTouchPolicy.DEFAULT_TAP_SLOP_PX
    fun isTap(downX: Int, downY: Int, upX: Int, upY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isTap(downX, downY, upX, upY, slopPx)
    fun isHorizontalDrag(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalDrag(startX, startY, currentX, currentY, slopPx)
    fun isHorizontalDrag(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalDrag(horizontalDisplacementPx, verticalDisplacementPx, slopPx)
    fun isHorizontalScroll(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalScroll(startX, startY, currentX, currentY, slopPx)
    fun isHorizontalScroll(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isHorizontalScroll(horizontalDisplacementPx, verticalDisplacementPx, slopPx)
    fun isScroll(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isScroll(startX, startY, currentX, currentY, slopPx)
    fun isDrag(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.isDrag(startX, startY, currentX, currentY, slopPx)
    fun shouldSuppressClick(scrollDistancePx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(scrollDistancePx, slopPx)
    fun shouldSuppressClick(horizontalDisplacementPx: Int, verticalDisplacementPx: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(horizontalDisplacementPx, verticalDisplacementPx, slopPx)
    fun shouldSuppressClick(startX: Int, startY: Int, currentX: Int, currentY: Int, slopPx: Int = DEFAULT_TAP_SLOP_PX) =
        SuggestionTouchPolicy.shouldSuppressClick(startX, startY, currentX, currentY, slopPx)
    fun horizontalDisplacement(startX: Int, currentX: Int) = SuggestionTouchPolicy.horizontalDisplacement(startX, currentX)
    fun verticalDisplacement(startY: Int, currentY: Int) = SuggestionTouchPolicy.verticalDisplacement(startY, currentY)
    fun tapSlopPx(density: Float) = SuggestionTouchPolicy.tapSlopPx(density)
}