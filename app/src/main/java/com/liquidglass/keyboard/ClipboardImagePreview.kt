package com.liquidglass.keyboard

import android.graphics.Bitmap
import java.io.File

/** Shared preview edge: one bounded decode serves both panel tiles and the strip chip. */
internal fun LiquidGlassImeService.clipboardPreviewEdgePx(): Int = dp(72).coerceAtLeast(64)

internal fun LiquidGlassImeService.clipboardPreviewCacheKey(file: File): String =
    ClipboardThumbnailCachePolicy.key(file.name, file.length(), file.lastModified())

internal fun LiquidGlassImeService.clipboardPreviewFingerprint(file: File): String =
    ClipboardImagePreviewPolicy.fingerprint(file.length(), file.lastModified())

internal fun LiquidGlassImeService.clipboardPreviewState(
    file: File
): ClipboardImagePreviewPolicy.PreviewState =
    clipboardPreviewOrchestrator.state(file.name)

internal fun LiquidGlassImeService.cachedClipboardPreview(file: File): Bitmap? =
    clipboardPreviewOrchestrator.cachedReady(file.name)

internal fun LiquidGlassImeService.isClipboardPreviewReady(file: File): Boolean =
    ClipboardImagePreviewPolicy.canInsert(clipboardPreviewState(file))

internal fun LiquidGlassImeService.invalidateClipboardPreviewState(
    fileName: String,
    cacheKey: String? = null
) {
    clipboardPreviewOrchestrator.invalidate(fileName, cacheKey)
}

/**
 * Single-flight, race-safe preview request backed by the production
 * [PreviewDecodeOrchestrator]. A bitmap decoded from changed/disappeared file
 * contents is rejected and recycled; it never reaches the cache or callbacks.
 */
internal fun LiquidGlassImeService.requestClipboardPreview(
    file: File,
    onResult: (Bitmap?) -> Unit
) {
    clipboardPreviewOrchestrator.request(file.name, clipboardPreviewEdgePx(), onResult)
}
