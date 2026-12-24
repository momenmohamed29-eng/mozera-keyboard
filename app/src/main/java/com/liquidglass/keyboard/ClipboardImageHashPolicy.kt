package com.liquidglass.keyboard

/**
 * Pure rules that keep the clipboard image deduplication hashes synchronized
 * with the retained image files and the `images` collection.
 *
 * Persistent model (all in `mozera_smart_clipboard`):
 *  - `images`: file names retained in `clipboard-images/`.
 *  - `image_hash_bindings`: "fileName|size:sha256" entries, one per retained image.
 *  - `image_hashes`: derived set of dedupe keys; it always equals the set of
 *    keys referenced by retained images. A key is removed only when no retained
 *    image references it, so two retained entries sharing one hash never lose
 *    deduplication when one of them is deleted.
 *
 * Recovery: [reconcile] intersects the stored collection with files on disk and
 * rebuilds bindings only from hashes recomputed from the actual retained file
 * content (size + SHA-256). Stored bindings are never trusted, so stale hashes,
 * wrong sizes and modified files are repaired. Malformed or unreadable entries
 * are dropped, and orphan files (including leftover temp files) are reported
 * so interrupted cleanup or partially persisted state is repaired instead of
 * skipping imports. Reconciliation is idempotent.
 */
object ClipboardImageHashPolicy {
    private const val SEPARATOR = "|"

    data class ImageHashState(
        val images: Set<String>,
        val bindings: Map<String, String>,
        val hashes: Set<String>
    )

    data class ReconciledState(
        val images: Set<String>,
        val bindings: Map<String, String>,
        val hashes: Set<String>,
        val orphanFiles: Set<String>
    ) {
        fun asState(): ImageHashState = ImageHashState(images, bindings, hashes)
    }

    fun encodeBinding(fileName: String, dedupeKey: String): String? {
        if (fileName.isBlank() || dedupeKey.isBlank()) return null
        if (fileName.contains(SEPARATOR) || dedupeKey.contains(SEPARATOR)) return null
        return "$fileName$SEPARATOR$dedupeKey"
    }

    fun encodeBindings(bindings: Map<String, String>): Set<String> =
        bindings.entries.mapNotNull { encodeBinding(it.key, it.value) }.toSet()

    /** Parses stored bindings; malformed entries are dropped safely. */
    fun parseBindings(raw: Set<String>?): Map<String, String> {
        val out = linkedMapOf<String, String>()
        raw?.forEach { entry ->
            val index = entry.indexOf(SEPARATOR)
            if (index <= 0 || index >= entry.length - 1) return@forEach
            val name = entry.substring(0, index)
            val key = entry.substring(index + 1)
            if (name.isBlank() || key.isBlank()) return@forEach
            out[name] = key
        }
        return out
    }

    private val dedupeKeyPattern = Regex("^[1-9][0-9]*:[0-9a-f]{64}$")

    /** True only for a well-formed "size:sha256" key produced from a real file. */
    fun isValidDedupeKey(key: String?): Boolean = key != null && dedupeKeyPattern.matches(key)

    fun activeHashes(images: Set<String>, bindings: Map<String, String>): Set<String> =
        images.mapNotNull { bindings[it] }.toSet()

    fun isDuplicate(dedupeKey: String, state: ReconciledState): Boolean =
        dedupeKey in state.hashes

    fun isDuplicate(dedupeKey: String, state: ImageHashState): Boolean =
        dedupeKey in state.hashes

    /**
     * Reconciles persisted state with the files that really exist.
     *
     * [actualHashes] carries keys recomputed from the real retained file
     * content and size. Stored bindings are intentionally not accepted as
     * input: a filename that exists is not proof that an old binding is still
     * valid. Images whose actual key is missing or malformed are not retained.
     */
    fun reconcile(
        storedImages: Set<String>,
        existingFiles: Set<String>,
        actualHashes: Map<String, String>
    ): ReconciledState {
        val bindings = linkedMapOf<String, String>()
        for (name in storedImages.filter { it in existingFiles }.sorted()) {
            val key = actualHashes[name]?.takeIf { isValidDedupeKey(it) } ?: continue
            bindings[name] = key
        }
        val retained = bindings.keys.toSet()
        val orphans = existingFiles - retained
        return ReconciledState(retained, bindings, activeHashes(retained, bindings), orphans)
    }

    /** Adds a retained image and recomputes the derived hash set. */
    fun add(
        images: Set<String>,
        bindings: Map<String, String>,
        fileName: String,
        dedupeKey: String
    ): ImageHashState {
        val nextImages = images + fileName
        val nextBindings = bindings + (fileName to dedupeKey)
        return ImageHashState(nextImages, nextBindings, activeHashes(nextImages, nextBindings))
    }

    /**
     * Removes images (manual deletion or eviction) and recomputes hashes from
     * the remaining images only. A hash stays while any retained image uses it.
     */
    fun remove(state: ImageHashState, removedNames: Set<String>): ImageHashState {
        val images = state.images - removedNames
        val bindings = state.bindings.filterKeys { it in images }
        return ImageHashState(images, bindings, activeHashes(images, bindings))
    }

    /** Deterministic unpinned eviction targets (oldest names first). */
    fun evictionTargets(
        images: Set<String>,
        pinned: Set<String>,
        cap: Int = ClipboardImagePolicy.MAX_STORED_IMAGES,
        protectedNames: Set<String> = emptySet()
    ): Set<String> =
        images.filterNot { it in pinned || it in protectedNames }.sorted()
            .take(ClipboardImagePolicy.evictionCount(images.size, pinned.size, cap))
            .toSet()
}
