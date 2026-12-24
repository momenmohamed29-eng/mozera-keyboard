package com.liquidglass.keyboard

/**
 * Pure rules for clipboard image import (user bug E). Kept free of Android
 * types so they can be unit-tested on the JVM.
 */
object ClipboardImagePolicy {
    /** Imported clipboard images are capped at 20 MB. */
    const val MAX_IMAGE_BYTES: Long = 20L * 1024L * 1024L

    /** Maximum stored clipboard images; unpinned extras are pruned oldest first. */
    const val MAX_STORED_IMAGES: Int = 50

    private val extensionByMime = mapOf(
        "image/jpeg" to ".jpg",
        "image/jpg" to ".jpg",
        "image/png" to ".png",
        "image/webp" to ".webp",
        "image/gif" to ".gif",
        "image/heic" to ".heic",
        "image/heif" to ".heif",
        "image/bmp" to ".bmp"
    )

    /** Formats whose content is reliably detected and decodable on Android. */
    private val supportedMimes = extensionByMime.keys

    /**
     * True only for concrete, supported image MIME types. Image wildcards
     * are never treated as a real detected format.
     */
    fun isSupportedImageMime(mime: String?): Boolean {
        val normalized = mime?.trim()?.lowercase()?.substringBefore(';')?.trim() ?: return false
        return normalized in supportedMimes
    }

    fun extensionForMime(mime: String?): String =
        extensionByMime[mime?.lowercase()?.substringBefore(';')?.trim()] ?: ".img"

    fun isWithinSizeLimit(bytes: Long): Boolean = bytes in 1..MAX_IMAGE_BYTES

    fun isMissingPermission(hasPermission: Boolean, needsPermission: Boolean): Boolean =
        needsPermission && !hasPermission

    /**
     * Number of unpinned images to evict so the store stays within [cap].
     */
    fun evictionCount(totalImages: Int, pinnedImages: Int, cap: Int = MAX_STORED_IMAGES): Int =
        (totalImages - cap).coerceAtLeast(0).coerceAtMost((totalImages - pinnedImages).coerceAtLeast(0))

    /** Stable content key for duplicate detection (size + SHA-256). */
    fun dedupeKey(sizeBytes: Long, sha256Hex: String): String = "$sizeBytes:${sha256Hex.lowercase()}"
}
