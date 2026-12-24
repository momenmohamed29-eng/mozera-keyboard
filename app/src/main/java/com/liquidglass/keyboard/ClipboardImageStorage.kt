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

/**
 * Reconciles stored image state with the directory contents. [excludeNames]
 * hides files that belong to the current operation (for example the temp file
 * being written) so they are never treated as orphans.
 */
internal fun reconcileClipboardImages(
    directory: File,
    storedImages: Set<String>,
    storedBindingsRaw: Set<String>?,
    excludeNames: Set<String> = emptySet()
): ClipboardImageHashPolicy.ReconciledState {
    val existing = (directory.list()?.toSet() ?: emptySet()) - excludeNames
    val storedBindings = ClipboardImageHashPolicy.parseBindings(storedBindingsRaw)
    val retainedExisting = storedImages.intersect(existing)
    val missingBindings = retainedExisting.filter { it !in storedBindings.keys }
    val computed = missingBindings.mapNotNull { name ->
        clipboardFileDedupeKey(File(directory, name))?.let { name to it }
    }.toMap()
    return ClipboardImageHashPolicy.reconcile(storedImages, existing, storedBindings, computed)
}
