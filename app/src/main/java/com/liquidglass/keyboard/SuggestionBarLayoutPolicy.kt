package com.liquidglass.keyboard

object SuggestionBarLayoutPolicy {
    fun visibleCount(availableWidthPx: Int, chipWidthPx: Int, minVisible: Int = 1, maxVisible: Int = 8): Int {
        if (chipWidthPx <= 0 || availableWidthPx <= 0) return minVisible.coerceIn(1, maxVisible)
        val count = availableWidthPx / chipWidthPx
        return count.coerceIn(minVisible.coerceAtLeast(1), maxVisible.coerceAtLeast(minVisible))
    }

    fun needsHorizontalScroll(totalCount: Int, visibleCount: Int): Boolean = totalCount > visibleCount

    fun inPlaceUpdateAllowed(oldCount: Int, newCount: Int): Boolean = oldCount == newCount

    /**
     * Maximum width for one suggestion chip inside the strip. Uses the measured
     * strip width; returns 0 when the width is not measured yet so the caller
     * keeps the default (unbounded) chip width.
     */
    fun chipMaxWidthPx(availableWidthPx: Int, horizontalReservePx: Int): Int {
        if (availableWidthPx <= 0) return 0
        val usable = availableWidthPx - horizontalReservePx.coerceAtLeast(0)
        return usable.coerceAtLeast(1)
    }

    /** Number of leading chips whose measured widths fit in the available width. */
    fun fittingCount(availableWidthPx: Int, chipWidthsPx: List<Int>, maxVisible: Int = 8): Int {
        if (availableWidthPx <= 0 || chipWidthsPx.isEmpty() || maxVisible <= 0) return 0
        var used = 0
        var count = 0
        for (width in chipWidthsPx) {
            if (count >= maxVisible) break
            if (width <= 0) break
            if (used + width > availableWidthPx) break
            used += width
            count++
        }
        return count
    }
}
