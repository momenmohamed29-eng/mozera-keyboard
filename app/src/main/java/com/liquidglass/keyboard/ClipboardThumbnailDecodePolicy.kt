package com.liquidglass.keyboard

/**
 * Pure rules for deciding whether a decoded clipboard thumbnail is usable.
 *
 * Validation is ordered so that a recycled Bitmap is never dereferenced for
 * its dimensions: null is checked first, then isRecycled, then dimensions.
 * All access is exception-safe. Visual simplicity (low variation, flat
 * colours, including all-white images) is NOT a failure.
 */
object ClipboardThumbnailDecodePolicy {
    fun isValid(width: Int, height: Int, recycled: Boolean): Boolean {
        if (recycled) return false
        return width > 0 && height > 0
    }

    fun isValid(bitmap: android.graphics.Bitmap?): Boolean {
        if (bitmap == null) return false
        return try {
            if (bitmap.isRecycled) return false
            isValid(bitmap.width, bitmap.height, false)
        } catch (t: Throwable) {
            false
        }
    }

    fun isStaleBinding(tileTag: Any?, requestedFileName: String): Boolean =
        ClipboardThumbnailCachePolicy.isStaleTileTag(tileTag, requestedFileName)
}