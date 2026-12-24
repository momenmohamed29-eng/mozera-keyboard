package com.liquidglass.keyboard

/**
 * Pure rules for the clipboard thumbnail cache.
 *
 * A thumbnail cache entry must never be reused for a different image. Keying
 * only on the file name is unsafe when a file is replaced or when two entries
 * happen to share a name; the key therefore also carries the file size and
 * last-modified time, which change whenever the underlying content changes.
 *
 * For app-managed files (immutable, timestamped names written once) the
 * metadata key is sufficient: replacement creates a new file and deletion
 * removes it. A content hash can be supplied when it is already known (for
 * example after import) to disambiguate collisions where two different
 * images happen to share name, size and mtime. Hashing is never performed on
 * the UI thread by this policy; callers pass a hash they already computed.
 *
 * Invalidation: callers must remove the (metadata) key when an image is
 * replaced, deleted or re-imported. `isStaleTileTag` guards against binding a
 * late decode to a recycled tile.
 */
object ClipboardThumbnailCachePolicy {
    fun key(fileName: String, sizeBytes: Long, lastModifiedMs: Long, contentHash: String? = null): String =
        if (contentHash.isNullOrBlank()) "$fileName:$sizeBytes:$lastModifiedMs"
        else "$fileName:$sizeBytes:$lastModifiedMs:$contentHash"

    fun canReuse(
        cachedFileName: String?,
        cachedSizeBytes: Long?,
        cachedLastModifiedMs: Long?,
        requestedFileName: String,
        requestedSizeBytes: Long,
        requestedLastModifiedMs: Long,
        cachedContentHash: String? = null,
        requestedContentHash: String? = null
    ): Boolean =
        cachedFileName == requestedFileName &&
            cachedSizeBytes == requestedSizeBytes &&
            cachedLastModifiedMs == requestedLastModifiedMs &&
            (cachedContentHash == null || requestedContentHash == null ||
                cachedContentHash == requestedContentHash)

    fun isStaleTileTag(tileTag: Any?, requestedFileName: String): Boolean =
        tileTag != requestedFileName
}