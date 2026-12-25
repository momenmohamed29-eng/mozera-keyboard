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
 *
 * Timestamp migration: legacy (zero/negative) and corrupt future image file
 * timestamps are normalized once. When the normalized timestamp can be written
 * to the file and read back, the file mtime is the durable record. When the
 * file cannot be stamped, the normalized timestamp is stored durably in
 * [KEY_TIMESTAMP_MIGRATIONS] so later cleanups and process restarts reuse the
 * same timestamp instead of renewing it. A migration is reported as completed
 * only after one of the two persistence paths succeeded.
 */
internal object ClipboardImagePersistence {
    const val KEY_IMAGES = "images"
    const val KEY_BINDINGS = "image_hash_bindings"
    const val KEY_HASHES = "image_hashes"
    const val KEY_PINNED = "pinned_images"
    const val KEY_LAST_URI = "last_clipboard_image_uri"
    const val KEY_TIMESTAMP_MIGRATIONS = "image_timestamp_migrations"
    private const val METADATA_SEPARATOR = "|"

    enum class StoreOutcome { COMMITTED, DUPLICATE, FAILED }

    data class CleanupOutcome(val removedImages: Set<String>, val changed: Boolean)

    /**
     * Normalized timestamps whose file stamp and preference commit both failed
     * in this process. This is only a retry-stability aid: the durable record
     * is the file mtime or [KEY_TIMESTAMP_MIGRATIONS], never this map.
     */
    private val transientTimestampFallbacks = HashMap<String, Long>()

    private fun transientKey(directory: File, name: String): String =
        directory.absolutePath + "\u0000" + name

    private fun forgetTransientTimestamps(directory: File, names: Collection<String>) {
        names.forEach { transientTimestampFallbacks.remove(transientKey(directory, it)) }
    }

    private fun pruneTransientTimestamps(directory: File, retainedNames: Set<String>) {
        val prefix = directory.absolutePath + "\u0000"
        transientTimestampFallbacks.keys.removeAll { key ->
            key.startsWith(prefix) && key.substring(prefix.length) !in retainedNames
        }
    }

    /** Encodes one durable fallback timestamp; unsafe names and invalid times are dropped. */
    fun encodeTimestampMigration(name: String, timestampMs: Long): String? {
        if (!ClipboardTypePolicy.isSafeImageName(name)) return null
        if (timestampMs <= 0L) return null
        return "$name$METADATA_SEPARATOR$timestampMs"
    }

    fun encodeTimestampMigrations(migrations: Map<String, Long>): Set<String> =
        migrations.entries.mapNotNull { encodeTimestampMigration(it.key, it.value) }.toSet()

    /** Parses stored fallback timestamps; malformed entries are dropped safely. */
    fun parseTimestampMigrations(raw: Set<String>?): Map<String, Long> {
        val out = linkedMapOf<String, Long>()
        raw?.forEach { entry ->
            val index = entry.lastIndexOf(METADATA_SEPARATOR)
            if (index <= 0 || index >= entry.length - 1) return@forEach
            val name = entry.substring(0, index)
            if (!ClipboardTypePolicy.isSafeImageName(name)) return@forEach
            val timestampMs = entry.substring(index + 1).toLongOrNull() ?: return@forEach
            if (timestampMs <= 0L) return@forEach
            out[name] = timestampMs
        }
        return out
    }

    /**
     * Writes the normalized timestamp to the file and verifies that the
     * expected value was actually persisted. Any failure or mismatch returns
     * false so the caller can use the durable metadata fallback.
     */
    private fun persistFileTimestamp(
        file: File,
        expectedMs: Long,
        timestampWriter: (File, Long) -> Boolean
    ): Boolean {
        val written = runCatching { timestampWriter(file, expectedMs) }.getOrDefault(false)
        if (!written) return false
        return runCatching { file.lastModified() == expectedMs }.getOrDefault(false)
    }

    /** Commits the reconciled image state (images, bindings, derived hashes). */
    fun persistReconciled(
        prefs: SharedPreferences,
        reconciled: ClipboardImageHashPolicy.ReconciledState
    ): Boolean {
        val storedMetadata = parseTimestampMigrations(
            prefs.getStringSet(KEY_TIMESTAMP_MIGRATIONS, emptySet())
        )
        val retainedMetadata = storedMetadata.filterKeys { it in reconciled.images }
        val editor = prefs.edit()
            .putStringSet(KEY_IMAGES, reconciled.images)
            .putStringSet(KEY_BINDINGS, ClipboardImageHashPolicy.encodeBindings(reconciled.bindings))
            .putStringSet(KEY_HASHES, reconciled.hashes)
        if (retainedMetadata.size != storedMetadata.size) {
            editor.putStringSet(
                KEY_TIMESTAMP_MIGRATIONS,
                encodeTimestampMigrations(retainedMetadata)
            )
        }
        return editor.commit()
    }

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
            pruneTransientTimestamps(directory, reconciled.images)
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
            val remainingMetadata = parseTimestampMigrations(
                prefs.getStringSet(KEY_TIMESTAMP_MIGRATIONS, emptySet())
            ) - name
            val committed = prefs.edit()
                .putStringSet(KEY_IMAGES, remaining.images)
                .putStringSet(KEY_BINDINGS, ClipboardImageHashPolicy.encodeBindings(remaining.bindings))
                .putStringSet(KEY_HASHES, remaining.hashes)
                .putStringSet(KEY_PINNED, remainingPinned)
                .putStringSet(
                    KEY_TIMESTAMP_MIGRATIONS,
                    encodeTimestampMigrations(remainingMetadata)
                )
                .commit()
            if (!committed) return false
            forgetTransientTimestamps(directory, listOf(name))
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
                pruneTransientTimestamps(directory, reconciled.images)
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
            val retainedMetadata = parseTimestampMigrations(
                prefs.getStringSet(KEY_TIMESTAMP_MIGRATIONS, emptySet())
            ).filterKeys { it in afterEviction.images }
            val editor = prefs.edit()
                .putStringSet(KEY_IMAGES, afterEviction.images)
                .putStringSet(KEY_BINDINGS, ClipboardImageHashPolicy.encodeBindings(afterEviction.bindings))
                .putStringSet(KEY_HASHES, afterEviction.hashes)
                .putStringSet(
                    KEY_TIMESTAMP_MIGRATIONS,
                    encodeTimestampMigrations(retainedMetadata)
                )
            if (lastUri != null) editor.putString(KEY_LAST_URI, lastUri)
            val committed = editor.commit()
            if (!committed) {
                imageFile.delete()
                return StoreOutcome.FAILED
            }
            pruneTransientTimestamps(directory, afterEviction.images)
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
     * nothing is expired, missing, migrated or stale no hashing and no
     * preference write occurs.
     *
     * Legacy (zero/negative) or corrupt future file timestamps are normalized
     * to [nowMs] once. The file mtime is written and verified through
     * [timestampWriter]; when that fails the normalized timestamp is recorded
     * durably in [KEY_TIMESTAMP_MIGRATIONS] so later cleanups, including after
     * a process restart, reuse the same timestamp. If neither path persists,
     * the migration is not reported as completed, the image is never deleted
     * for that reason, and the same normalized timestamp is retried in-process.
     * Must run on a background executor.
     */
    fun cleanupExpired(
        prefs: SharedPreferences,
        directory: File,
        nowMs: Long,
        durationHours: Int,
        protectedNames: Set<String> = emptySet(),
        timestampWriter: (File, Long) -> Boolean = { file, timestampMs ->
            runCatching { file.setLastModified(timestampMs) }.getOrDefault(false)
        }
    ): CleanupOutcome {
        synchronized(clipboardImageStorageLock) {
            val stored = prefs.getStringSet(KEY_IMAGES, emptySet()) ?: emptySet()
            val pinned = prefs.getStringSet(KEY_PINNED, emptySet()) ?: emptySet()
            if (stored.isEmpty() && pinned.isEmpty()) return CleanupOutcome(emptySet(), false)
            val storedMetadata = parseTimestampMigrations(
                prefs.getStringSet(KEY_TIMESTAMP_MIGRATIONS, emptySet())
            )
            val fallbackUpdates = LinkedHashMap<String, Long>()
            var fileStampedMigration = false
            val expired = LinkedHashSet<String>()
            val missing = LinkedHashSet<String>()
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
                val key = transientKey(directory, name)
                val durableTimestamp = storedMetadata[name]
                if (durableTimestamp != null) {
                    transientTimestampFallbacks.remove(key)
                    if (ClipboardRetentionPolicy.isExpired(durableTimestamp, nowMs, durationHours) &&
                        name !in protectedNames
                    ) {
                        expired.add(name)
                    }
                    continue
                }
                val rawModified = file.lastModified()
                val pendingTimestamp = transientTimestampFallbacks[key]
                val normalized = pendingTimestamp
                    ?: ClipboardRetentionPolicy.normalizeTimestamp(rawModified, nowMs)
                val effectiveTimestamp = if (normalized != rawModified) {
                    if (!ClipboardRetentionPolicy.isExpired(normalized, nowMs, durationHours)) {
                        if (persistFileTimestamp(file, normalized, timestampWriter)) {
                            fileStampedMigration = true
                            transientTimestampFallbacks.remove(key)
                        } else {
                            fallbackUpdates[name] = normalized
                        }
                    }
                    normalized
                } else {
                    if (pendingTimestamp != null) transientTimestampFallbacks.remove(key)
                    rawModified
                }
                if (ClipboardRetentionPolicy.isExpired(effectiveTimestamp, nowMs, durationHours) &&
                    name !in protectedNames
                ) {
                    expired.add(name)
                }
            }
            val removals = (expired + missing)
                .filterNot { it in protectedNames }
                .toSet()
            val stalePinned = (pinned - stored) + pinned.intersect(removals)
            val metadataAfter = storedMetadata.toMutableMap()
            metadataAfter.putAll(fallbackUpdates)
            metadataAfter.keys.retainAll(stored)
            removals.forEach { metadataAfter.remove(it) }
            val metadataChanged = metadataAfter != storedMetadata
            if (removals.isEmpty() && stalePinned.isEmpty() && !metadataChanged) {
                return CleanupOutcome(emptySet(), fileStampedMigration)
            }
            if (removals.isEmpty()) {
                val editor = prefs.edit()
                if (stalePinned.isNotEmpty()) {
                    editor.putStringSet(KEY_PINNED, pinned - stalePinned)
                }
                if (metadataChanged) {
                    editor.putStringSet(
                        KEY_TIMESTAMP_MIGRATIONS,
                        encodeTimestampMigrations(metadataAfter)
                    )
                }
                val committed = editor.commit()
                if (!committed) {
                    fallbackUpdates.forEach { (name, timestampMs) ->
                        transientTimestampFallbacks[transientKey(directory, name)] = timestampMs
                    }
                    return CleanupOutcome(emptySet(), fileStampedMigration)
                }
                forgetTransientTimestamps(directory, fallbackUpdates.keys)
                pruneTransientTimestamps(directory, metadataAfter.keys)
                return CleanupOutcome(emptySet(), true)
            }
            val reconciled = reconcileClipboardImages(directory, stored)
            val remaining = ClipboardImageHashPolicy.remove(reconciled.asState(), removals)
            val metadataRemaining = metadataAfter.filterKeys { it in remaining.images }
            val committed = prefs.edit()
                .putStringSet(KEY_IMAGES, remaining.images)
                .putStringSet(KEY_BINDINGS, ClipboardImageHashPolicy.encodeBindings(remaining.bindings))
                .putStringSet(KEY_HASHES, remaining.hashes)
                .putStringSet(KEY_PINNED, pinned.filter { it in remaining.images }.toSet())
                .putStringSet(
                    KEY_TIMESTAMP_MIGRATIONS,
                    encodeTimestampMigrations(metadataRemaining)
                )
                .remove(KEY_LAST_URI)
                .commit()
            if (!committed) {
                fallbackUpdates.forEach { (name, timestampMs) ->
                    transientTimestampFallbacks[transientKey(directory, name)] = timestampMs
                }
                return CleanupOutcome(emptySet(), fileStampedMigration)
            }
            forgetTransientTimestamps(directory, fallbackUpdates.keys)
            pruneTransientTimestamps(directory, remaining.images)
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
