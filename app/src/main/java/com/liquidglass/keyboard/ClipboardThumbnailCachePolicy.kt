package com.liquidglass.keyboard

/**
 * Pure rules for the clipboard thumbnail cache.
 *
 * A thumbnail cache entry must never be reused for a different image. Keying
 * only on the file name is unsafe when a file is replaced or when two entries
 * happen to share a name; the key therefore also carries the file size and
 * last-modified time, which change whenever the underlying content changes.
 */
object ClipboardThumbnailCachePolicy {
    fun key(fileName: String, sizeBytes: Long, lastModifiedMs: Long): String =
        "$fileName:$sizeBytes:$lastModifiedMs"

    fun canReuse(
        cachedFileName: String?,
        cachedSizeBytes: Long?,
        cachedLastModifiedMs: Long?,
        requestedFileName: String,
        requestedSizeBytes: Long,
        requestedLastModifiedMs: Long
    ): Boolean =
        cachedFileName == requestedFileName &&
            cachedSizeBytes == requestedSizeBytes &&
            cachedLastModifiedMs == requestedLastModifiedMs
}
