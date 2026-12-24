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
): ClipboardImagePreviewPolicy.PreviewState {
    val exists = file.isFile
    val length = if (exists) file.length() else 0L
    val fingerprint = ClipboardImagePreviewPolicy.fingerprint(length, file.lastModified())
    val validated = clipboardPreviewValidated[file.name]
    val key = ClipboardThumbnailCachePolicy.key(file.name, length, file.lastModified())
    val failed = clipboardThumbnailFailures.get(key) == true
    return ClipboardImagePreviewPolicy.state(
        fileExists = exists,
        fileLength = length,
        validatedFingerprint = validated,
        currentFingerprint = fingerprint,
        failedFingerprint = if (failed) fingerprint else null
    )
}

internal fun LiquidGlassImeService.isClipboardPreviewReady(file: File): Boolean =
    ClipboardImagePreviewPolicy.canInsert(clipboardPreviewState(file))

internal fun LiquidGlassImeService.clearClipboardPreviewState(fileName: String) {
    clipboardPreviewValidated.remove(fileName)
}

/**
 * Single-flight, bounded preview decode for panel tiles and the strip chip.
 *
 * Concurrent requests for the same file metadata join one background decode.
 * Success is cached in the bounded LRU cache and bound to the current file
 * fingerprint. Failure is cached per metadata key so a broken/truncated file
 * is not decoded again on every suggestion refresh or panel rebuild. Invalid
 * bitmaps are recycled before returning null.
 */
internal fun LiquidGlassImeService.requestClipboardPreview(
    file: File,
    onResult: (Bitmap?) -> Unit
) {
    val key = clipboardPreviewCacheKey(file)
    val cached = clipboardThumbnailCache.get(key)
    if (ClipboardThumbnailDecodePolicy.isValid(cached) && cached != null) {
        clipboardPreviewValidated[file.name] = clipboardPreviewFingerprint(file)
        onResult(cached)
        return
    }
    if (cached != null) clipboardThumbnailCache.remove(key)
    val state = clipboardPreviewState(file)
    if (!ClipboardImagePreviewPolicy.canRequestPreview(state)) {
        onResult(null)
        return
    }
    val alreadyRunning = synchronized(clipboardPreviewInFlightLock) {
        val existing = clipboardPreviewInFlight[key]
        if (existing != null) {
            existing.add(onResult)
            true
        } else {
            clipboardPreviewInFlight[key] = mutableListOf(onResult)
            false
        }
    }
    if (alreadyRunning) return
    imageExecutor.execute {
        val bitmap = runCatching {
            decodeValidatedClipboardPreview(file, clipboardPreviewEdgePx())
        }.getOrNull()
        val valid = ClipboardThumbnailDecodePolicy.isValid(bitmap)
        val fingerprint = clipboardPreviewFingerprint(file)
        if (valid && bitmap != null) {
            clipboardThumbnailCache.put(key, bitmap)
            clipboardThumbnailFailures.remove(key)
            clipboardPreviewValidated[file.name] = fingerprint
        } else {
            if (bitmap != null && !bitmap.isRecycled) runCatching { bitmap.recycle() }
            if (ClipboardImagePreviewPolicy.shouldRememberFailure(fingerprint)) {
                clipboardThumbnailFailures.put(key, true)
            }
            clipboardPreviewValidated.remove(file.name)
        }
        val pending = synchronized(clipboardPreviewInFlightLock) {
            clipboardPreviewInFlight.remove(key)
        } ?: emptyList()
        handler.post {
            pending.forEach { callback ->
                runCatching { callback(if (valid) bitmap else null) }
            }
        }
    }
}
