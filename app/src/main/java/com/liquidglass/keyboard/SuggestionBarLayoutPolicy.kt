package com.liquidglass.keyboard

object SuggestionBarLayoutPolicy {
    fun visibleCount(availableWidthPx: Int, chipWidthPx: Int, minVisible: Int = 1, maxVisible: Int = 8): Int {
        if (chipWidthPx <= 0 || availableWidthPx <= 0) return minVisible.coerceIn(1, maxVisible)
        val count = availableWidthPx / chipWidthPx
        return count.coerceIn(minVisible.coerceAtLeast(1), maxVisible.coerceAtLeast(minVisible))
    }

    fun needsHorizontalScroll(totalCount: Int, visibleCount: Int): Boolean = totalCount > visibleCount

    fun inPlaceUpdateAllowed(oldCount: Int, newCount: Int): Boolean = oldCount == newCount
}
