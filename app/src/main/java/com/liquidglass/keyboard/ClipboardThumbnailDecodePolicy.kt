package com.liquidglass.keyboard

/**
 * Pure rules for deciding whether a decoded clipboard thumbnail is usable.
 *
 * A bitmap is usable when decoding succeeded and produced a non-recycled
 * bitmap with positive dimensions. Visual simplicity (low variation, flat
 * colours, including all-white images) is NOT a failure: legitimate
 * screenshots and icons can be visually simple, so such images are preserved.
 * `isUniformBitmap` is intentionally NOT used here.
 */
object ClipboardThumbnailDecodePolicy {
    fun isValid(width: Int, height: Int, recycled: Boolean): Boolean =
        !recycled && width > 0 && height > 0

    fun isValid(bitmap: android.graphics.Bitmap?): Boolean =
        bitmap != null && isValid(bitmap.width, bitmap.height, bitmap.isRecycled)

    fun isStaleBinding(tileTag: Any?, requestedFileName: String): Boolean =
        ClipboardThumbnailCachePolicy.isStaleTileTag(tileTag, requestedFileName)
}