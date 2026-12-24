package com.liquidglass.keyboard

import java.io.File
import java.security.MessageDigest

/**
 * Process-wide lock that serializes clipboard image file and metadata changes
 * (clipboard save, screenshot retry, device import, manual delete). Callers
 * always run it on a background executor, never on the IME main thread.
 */
internal val clipboardImageStorageLock = Any()

/** Reads the leading bytes used for content-based MIME detection. */
internal fun readClipboardImageHeader(file: File): ByteArray? = runCatching {
    file.inputStream().use { input ->
        val buffer = ByteArray(ClipboardImageFormatPolicy.HEADER_BYTES)
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        buffer.copyOf(total)
    }
}.getOrNull()

/** Computes the content dedupe key (size + SHA-256) for a stored image file. */
internal fun clipboardFileDedupeKey(file: File): String? = runCatching {
    if (!file.isFile || file.length() <= 0L) return@runCatching null
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    ClipboardImagePolicy.dedupeKey(
        file.length(),
        digest.digest().joinToString("") { "%02x".format(it) }
    )
}.getOrNull()

/** Random-access byte source backed by a file; must be closed with `use`. */
private class FileClipboardImageByteSource(file: File) :
    ClipboardImageByteSource, java.io.Closeable {
    private val raf = java.io.RandomAccessFile(file, "r")
    override val size: Long = raf.length()

    override fun read(offset: Long, length: Int): ByteArray? {
        if (offset < 0L || length < 0 || offset > size || length.toLong() > size - offset) return null
        val buffer = ByteArray(length)
        return try {
            raf.seek(offset)
            raf.readFully(buffer)
            buffer
        } catch (error: Exception) {
            null
        }
    }

    override fun close() {
        runCatching { raf.close() }
    }
}

private fun validateStructureOnFile(file: File, mime: String): Boolean = runCatching {
    FileClipboardImageByteSource(file).use { source ->
        ClipboardImageValidationPolicy.validateStructure(mime, source)
    }
}.getOrDefault(false)

/**
 * Validates an imported image file before it enters the clipboard store.
 *
 * 1. File size, content-detected MIME type, and supported-format check.
 * 2. Streaming container structure check (truncation, CRC, sizes, limits).
 * 3. Bounds-only BitmapFactory pass for real dimensions and decode limits.
 * 4. Real bounded BitmapFactory decode (sampled preview) with the temporary
 *    Bitmap always recycled in a finally block.
 *
 * Returns the detected MIME type on success or null on any failure. Must be
 * called on a background executor: it reads and decodes file content.
 */
internal fun validateClipboardImageFile(file: File): String? {
    if (!file.isFile || file.length() <= 0L) return null
    if (!ClipboardImagePolicy.isWithinSizeLimit(file.length())) return null
    val mime = ClipboardImageFormatPolicy.detect(readClipboardImageHeader(file)) ?: return null
    if (!ClipboardImagePolicy.isSupportedImageMime(mime)) return null
    if (!validateStructureOnFile(file, mime)) return null
    return try {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (!ClipboardImageValidationPolicy.isWithinDecodeLimits(width, height)) return null
        val sample = ClipboardImageValidationPolicy.decodeSampleSize(width, height)
        val options = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, options)
        }.getOrNull()
        ClipboardImageValidationPolicy.withTemporaryDecodedResource(
            resource = decoded,
            release = { bitmap -> bitmap.recycle() }
        ) { bitmap ->
            if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
                null
            } else {
                mime
            }
        }
    } catch (t: Throwable) {
        null
    }
}

/**
 * Validates a stored clipboard image and decodes a bounded display preview.
 *
 * The same structure, format and dimension/dimension-limit checks as the
 * import path run before BitmapFactory decodes anything. Returns null for a
 * missing, empty, damaged, unsupported or unreadable file. The returned bitmap
 * is owned by the caller (cache or recycle it); an invalid bitmap is recycled
 * before returning null. Must run on a background executor.
 */
internal fun decodeValidatedClipboardPreview(
    file: File,
    reqEdgePx: Int
): android.graphics.Bitmap? {
    if (!file.isFile || file.length() <= 0L) return null
    if (!ClipboardImagePolicy.isWithinSizeLimit(file.length())) return null
    val mime = ClipboardImageFormatPolicy.detect(readClipboardImageHeader(file)) ?: return null
    if (!ClipboardImagePolicy.isSupportedImageMime(mime)) return null
    if (!validateStructureOnFile(file, mime)) return null
    return try {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (!ClipboardImageValidationPolicy.isWithinDecodeLimits(width, height)) return null
        val maxEdge = reqEdgePx.coerceAtLeast(16)
        val sample = ClipboardImageValidationPolicy.decodeSampleSize(width, height, maxEdge)
        val options = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, options)
        }.getOrNull()
        if (ClipboardThumbnailDecodePolicy.isValid(decoded) && decoded != null) {
            decoded
        } else {
            if (decoded != null) runCatching { decoded.recycle() }
            null
        }
    } catch (t: Throwable) {
        null
    }
}

/**
 * Reconciles stored image state with the directory contents. [excludeNames]
 * hides files that belong to the current operation (for example the temp file
 * being written) so they are never treated as orphans.
 *
 * Stored bindings are never trusted: every retained file is hashed again from
 * its actual bytes and size, so a stale binding or changed file content is
 * repaired. Unreadable files are dropped from the retained set and reported as
 * orphans for cleanup.
 */
internal fun reconcileClipboardImages(
    directory: File,
    storedImages: Set<String>,
    excludeNames: Set<String> = emptySet()
): ClipboardImageHashPolicy.ReconciledState {
    val existing = (directory.list()?.toSet() ?: emptySet()) - excludeNames
    val retainedExisting = storedImages.intersect(existing)
    val actualHashes = retainedExisting.mapNotNull { name ->
        clipboardFileDedupeKey(File(directory, name))
            ?.takeIf { ClipboardImageHashPolicy.isValidDedupeKey(it) }
            ?.let { name to it }
    }.toMap()
    return ClipboardImageHashPolicy.reconcile(storedImages, existing, actualHashes)
}

/**
 * Deletes orphan files reported by [reconcileClipboardImages] after the
 * reconciled state has been committed. Non-regular entries (for example a
 * broken directory or an already-missing file) are skipped safely. Returns the
 * number of files actually deleted.
 */
internal fun cleanupClipboardOrphans(directory: File, orphanFiles: Set<String>): Int {
    var deleted = 0
    for (name in orphanFiles) {
        val file = File(directory, name)
        if (file.isFile && runCatching { file.delete() }.getOrDefault(false)) deleted++
    }
    return deleted
}
