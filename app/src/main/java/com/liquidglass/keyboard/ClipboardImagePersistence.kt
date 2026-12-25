package com.liquidglass.keyboard

import android.content.SharedPreferences
import java.io.File

/**
 * Production clipboard image persistence orchestration shared by the IME
 * service ([LiquidGlassImeService.saveClipboardImage],
 * `deleteClipboardImage`) and the settings picker
 * (`MainActivity.importClipboardImageFromUri`).
 *
 * All state mutations happen under [clipboardImageStorageLock], compute the
 * repaired state from the real files via [reconcileClipboardImages], commit
 * through the supplied [SharedPreferences] implementation, and delete files
 * only after a successful commit. Callers run the file/copy/decode work on a
 * background executor; these helpers only perform bounded metadata/file work.
 */
internal object ClipboardImagePersistence {
    const val KEY_IMAGES = "images"
    const val KEY_BINDINGS = "image_hash_bindings"
    const val KEY_HASHES = "image_hashes"
    const val KEY_PINNED = "pinned_images"
    const val KEY_LAST_URI = "last_clipboard_image_uri"

    enum class StoreOutcome { COMMITTED, DUPLICATE, FAILED }

    data class CleanupOutcome(val removedImages: Set<String>, val changed: Boolean)

    /** Commits the reconciled image state (images, bindings, derived hashes). */
    fun persistReconciled(
        prefs: SharedPreferences,
        reconciled: ClipboardImageHashPolicy.ReconciledState
    ): Boolean = prefs.edit()
        .putStringSet(KEY_IMAGES, reconciled.images)
        .putStringSet(KEY_BINDINGS, ClipboardImageHashPolicy.encodeBindings(reconciled.bindings))
        .putStringSet(KEY_HASHES, reconciled.hashes)
        .commit()

    /**
     * Recovery path: reconciles the persisted image list against real files,
     * commits the repaired state, then deletes orphan files. Returns null when
     * the commit fails; files are then left untouched.
     */
    fun reconcileAndPersist(
        prefs: SharedPreferences,
        directory: File,
        excludeNames: Set<String> = emptySet()
    ): ClipboardImageHashPolicy.ReconciledState? {
        synchronized(clipboardImageStorageLock) {
            val storedImages = prefs.getStringSet(KEY_IMAGES, emptySet()) ?: emptySet()
            val reconciled = reconcileClipboardImages(directory, storedImages, excludeNames)
            if (!persistReconciled(prefs, reconciled)) return null
            cleanupClipboardOrphans(directory, reconciled.orphanFiles)
            return reconciled
        }
    }

    /**
     * Manual delete path: reconciles, removes the image from state, commits
     * preferences first, then deletes the file and orphan files. Returns false
     * when the commit fails; the file is then kept.
     */
    fun deleteImage(prefs: SharedPreferences, directory: File, name: String): Boolean {
        if (!ClipboardTypePolicy.isSafeImageName(name)) return false
        synchronized(clipboardImageStorageLock) {
            val storedImages = prefs.getStringSet(KEY_IMAGES, emptySet()) ?: emptySet()
            val reconciled = reconcileClipboardImages(directory, storedImages, excludeNames = setOf(name))
            val remaining = ClipboardImageHashPolicy.remove(reconciled.asState(), setOf(name))
            val remainingPinned = (prefs.getStringSet(KEY_PINNED, emptySet()) ?: emptySet()) - name
            val committed = prefs.edit()
                .putStringSet(KEY_IMAGES, remaining.images)
                .putStringSet(KEY_BINDINGS, ClipboardImageHashPolicy.encodeBindings(remaining.bindings))
                .putStringSet(KEY_HASHES, remaining.hashes)
                .putStringSet(KEY_PINNED, remainingPinned)
                .commit()
            if (!committed) return false
            File(directory, name).delete()
            cleanupClipboardOrphans(directory, reconciled.orphanFiles)
            return true
        }
    }

    /**
     * Persistence step for an already validated image file placed in
     * [directory]: reconciles existing state (excluding the new file itself),
     * deduplicates by content key, then commits the new state with eviction
     * before deleting evicted/orphan files.
     *
     * - [StoreOutcome.DUPLICATE]: same content already retained; the new file
     *   is removed and the reconciled state is committed.
     * - [StoreOutcome.COMMITTED]: new state committed; evicted/orphan files are
     *   deleted after the commit.
     * - [StoreOutcome.FAILED]: commit failed; the new file is removed and all
     *   previously retained files stay untouched.
     */
    fun storeImageFile(
        prefs: SharedPreferences,
        directory: File,
        imageFile: File,
        dedupeKey: String,
        lastUri: String? = null
    ): StoreOutcome {
        synchronized(clipboardImageStorageLock) {
            val storedImages = prefs.getStringSet(KEY_IMAGES, emptySet()) ?: emptySet()
            val reconciled = reconcileClipboardImages(directory, storedImages, excludeNames = setOf(imageFile.name))
            if (ClipboardImageHashPolicy.isDuplicate(dedupeKey, reconciled)) {
                imageFile.delete()
                if (!persistReconciled(prefs, reconciled)) return StoreOutcome.FAILED
                cleanupClipboardOrphans(directory, reconciled.orphanFiles)
                return StoreOutcome.DUPLICATE
            }
            val added = ClipboardImageHashPolicy.add(
                reconciled.images, reconciled.bindings, imageFile.name, dedupeKey
            )
            val pinned = prefs.getStringSet(KEY_PINNED, emptySet()) ?: emptySet()
            val evicted = ClipboardImageHashPolicy.evictionTargets(
                added.images, pinned, protectedNames = setOf(imageFile.name)
            )
            val afterEviction = ClipboardImageHashPolicy.remove(added, evicted)
            val editor = prefs.edit()
                .putStringSet(KEY_IMAGES, afterEviction.images)
                .putStringSet(KEY_BINDINGS, ClipboardImageHashPolicy.encodeBindings(afterEviction.bindings))
                .putStringSet(KEY_HASHES, afterEviction.hashes)
            if (lastUri != null) editor.putString(KEY_LAST_URI, lastUri)
            val committed = editor.commit()
            if (!committed) {
                imageFile.delete()
                return StoreOutcome.FAILED
            }
            evicted.forEach { File(directory, it).delete() }
            cleanupClipboardOrphans(directory, reconciled.orphanFiles)
            return StoreOutcome.COMMITTED
        }
    }

    /**
     * Removes expired (and missing) clipboard image entries from preferences
     * and deletes their files. Pinned state never preserves an expired image:
     * expiration overrides the pin and the pinned reference is removed too.
     *
     * Files in [protectedNames] (for example an image currently being inserted)
     * are not removed during this pass; a later cleanup retries them. When
     * nothing is expired or missing no hashing and no preference write occurs.
     * Legacy (zero) or corrupt future file timestamps are pinned to [nowMs]
     * once so legacy images get a real retention window instead of staying
     * forever. Must run on a background executor.
     */
    fun cleanupExpired(
        prefs: SharedPreferences,
        directory: File,
        nowMs: Long,
        durationHours: Int,
        protectedNames: Set<String> = emptySet()
    ): CleanupOutcome {
        synchronized(clipboardImageStorageLock) {
            val stored = prefs.getStringSet(KEY_IMAGES, emptySet()) ?: emptySet()
            val pinned = prefs.getStringSet(KEY_PINNED, emptySet()) ?: emptySet()
            if (stored.isEmpty() && pinned.isEmpty()) return CleanupOutcome(emptySet(), false)
            val expired = LinkedHashSet<String>()
            val missing = LinkedHashSet<String>()
            var stampedLegacy = false
            for (name in stored) {
                if (!ClipboardTypePolicy.isSafeImageName(name)) {
                    expired.add(name)
                    continue
                }
                val file = File(directory, name)
                if (!file.isFile) {
                    missing.add(name)
                    continue
                }
                val rawModified = file.lastModified()
                val normalized = ClipboardRetentionPolicy.normalizeTimestamp(rawModified, nowMs)
                if (normalized != rawModified &&
                    !ClipboardRetentionPolicy.isExpired(normalized, nowMs, durationHours)
                ) {
                    runCatching { file.setLastModified(normalized) }.getOrDefault(false)
                    stampedLegacy = true
                }
                if (ClipboardRetentionPolicy.isExpired(normalized, nowMs, durationHours) &&
                    name !in protectedNames
                ) {
                    expired.add(name)
                }
            }
            val removals = (expired + missing)
                .filterNot { it in protectedNames }
                .toSet()
            val stalePinned = (pinned - stored) + pinned.intersect(removals)
            if (removals.isEmpty() && stalePinned.isEmpty()) {
                return CleanupOutcome(emptySet(), stampedLegacy)
            }
            if (removals.isEmpty()) {
                val committed = prefs.edit()
                    .putStringSet(KEY_PINNED, pinned - stalePinned)
                    .commit()
                return if (committed) CleanupOutcome(emptySet(), true)
                else CleanupOutcome(emptySet(), false)
            }
            val reconciled = reconcileClipboardImages(directory, stored)
            val remaining = ClipboardImageHashPolicy.remove(reconciled.asState(), removals)
            val committed = prefs.edit()
                .putStringSet(KEY_IMAGES, remaining.images)
                .putStringSet(KEY_BINDINGS, ClipboardImageHashPolicy.encodeBindings(remaining.bindings))
                .putStringSet(KEY_HASHES, remaining.hashes)
                .putStringSet(KEY_PINNED, pinned.filter { it in remaining.images }.toSet())
                .remove(KEY_LAST_URI)
                .commit()
            if (!committed) return CleanupOutcome(emptySet(), false)
            for (name in removals) {
                if (!ClipboardTypePolicy.isSafeImageName(name)) continue
                val file = File(directory, name)
                if (file.isFile) runCatching { file.delete() }
            }
            cleanupClipboardOrphans(directory, reconciled.orphanFiles)
            return CleanupOutcome(removals, true)
        }
    }
}
