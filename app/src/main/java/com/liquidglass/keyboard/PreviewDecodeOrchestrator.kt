package com.liquidglass.keyboard

/**
 * Metadata identity of a file captured before/after an asynchronous decode.
 * This is a metadata fingerprint (size + last-modified), not cryptographic
 * content identity. App-managed clipboard image files are written once under
 * unique names, so name + size + mtime is the cache identity.
 */
internal data class PreviewFileIdentity(
    val exists: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long
) {
    val isUsableFile: Boolean get() = exists && sizeBytes > 0L
    val fingerprint: String?
        get() = if (isUsableFile) {
            ClipboardImagePreviewPolicy.fingerprint(sizeBytes, lastModifiedMs)
        } else null
}

/**
 * Race-safe preview decode orchestration (production code, JVM-testable).
 *
 * Single-flight per metadata key with bounded callbacks, bounded valid LRU
 * cache and bounded failure cache. Every decode captures the file identity
 * before decoding and probes it again after decoding. A decoded bitmap is
 * published/cached only when:
 *  - the file existed with a usable fingerprint before and after decode,
 *  - both metadata fingerprints are equal,
 *  - no invalidation for that file (or a global invalidation) happened during
 *    the decode,
 *  - the operation is still the active operation for its metadata key.
 *
 * Invalidation is per-file by default. Each file has a monotonic generation
 * counter entry that exists only while at least one operation for that file is
 * still outstanding, so the generation map cannot grow without bound and an
 * obsolete operation can never become valid again through generation reuse.
 * In-flight operations are identified by object identity, not only by cache
 * key: invalidating a file detaches its active in-flight entries so a later
 * request starts a fresh decode immediately, while the old operation keeps its
 * own callback group and can never remove or overwrite the new operation's
 * in-flight/cache/validation state. Rejected bitmaps are always released
 * exactly once and never delivered to callbacks.
 */
internal class PreviewDecodeOrchestrator<T>(
    private val executor: (Runnable) -> Unit,
    private val probe: (String) -> PreviewFileIdentity,
    private val decoder: (String, Int) -> T?,
    private val releaser: (T) -> Unit,
    private val isUsable: (T?) -> Boolean,
    private val deliver: ((() -> Unit) -> Unit) = { it() },
    cacheCapacity: Int = 32,
    failureCapacity: Int = 32
) {
    private data class ValidatedEntry(val fingerprint: String, val operationId: Long)

    private class DecodeOperation<T>(
        val id: Long,
        val fileName: String,
        val key: String,
        val fingerprint: String,
        val generation: Long,
        val globalEpoch: Long,
        val reqEdgePx: Int
    ) {
        val callbacks = mutableListOf<(T?) -> Unit>()
        var cancelled: Boolean = false
    }

    private val lock = Any()
    private val cacheLimit = cacheCapacity.coerceAtLeast(1)
    private val failureLimit = failureCapacity.coerceAtLeast(1)
    private val cache = object : LinkedHashMap<String, T>(cacheLimit, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>?): Boolean =
            size > cacheLimit
    }
    private val failures = object : LinkedHashMap<String, Boolean>(failureLimit, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
            size > failureLimit
    }
    private val validated = HashMap<String, ValidatedEntry>()
    private val inFlight = HashMap<String, DecodeOperation<T>>()
    /** Monotonic per-file invalidations. Entries are kept only while operations are outstanding. */
    private val fileGenerations = HashMap<String, Long>()
    private val outstandingOpsByFile = HashMap<String, Int>()
    private var nextGeneration = 0L
    private var nextOperationId = 0L
    private var globalEpoch = 0L

    private fun safeProbe(fileName: String): PreviewFileIdentity =
        runCatching { probe(fileName) }
            .getOrDefault(PreviewFileIdentity(exists = false, sizeBytes = 0L, lastModifiedMs = 0L))

    private fun keyFor(fileName: String, identity: PreviewFileIdentity): String =
        ClipboardThumbnailCachePolicy.key(fileName, identity.sizeBytes, identity.lastModifiedMs)

    private fun currentGeneration(fileName: String): Long =
        fileGenerations[fileName] ?: 0L

    private fun removeCacheAndFailuresForFile(fileName: String) {
        val prefix = "$fileName:"
        val cacheIterator = cache.keys.iterator()
        while (cacheIterator.hasNext()) {
            if (cacheIterator.next().startsWith(prefix)) cacheIterator.remove()
        }
        val failureIterator = failures.keys.iterator()
        while (failureIterator.hasNext()) {
            if (failureIterator.next().startsWith(prefix)) failureIterator.remove()
        }
    }

    fun state(fileName: String): ClipboardImagePreviewPolicy.PreviewState {
        synchronized(lock) {
            val identity = safeProbe(fileName)
            if (!identity.isUsableFile) return ClipboardImagePreviewPolicy.PreviewState.MISSING
            val fingerprint = identity.fingerprint
                ?: return ClipboardImagePreviewPolicy.PreviewState.MISSING
            val key = keyFor(fileName, identity)
            val cached = cache[key]
            val entry = validated[fileName]
            if (cached != null && isUsable(cached) && entry?.fingerprint == fingerprint) {
                return ClipboardImagePreviewPolicy.PreviewState.READY
            }
            if (entry != null && entry.fingerprint != fingerprint) validated.remove(fileName)
            return if (failures.containsKey(key)) {
                ClipboardImagePreviewPolicy.PreviewState.FAILED
            } else {
                ClipboardImagePreviewPolicy.PreviewState.LOADING
            }
        }
    }

    /** Returns a cache entry only when it is valid for the current file identity. */
    fun cachedReady(fileName: String): T? {
        synchronized(lock) {
            val identity = safeProbe(fileName)
            if (!identity.isUsableFile) return null
            val fingerprint = identity.fingerprint ?: return null
            val key = keyFor(fileName, identity)
            val value = cache[key]
            val entry = validated[fileName]
            if (value != null && isUsable(value) && entry?.fingerprint == fingerprint) return value
            if (value != null) cache.remove(key)
            if (entry != null && entry.fingerprint != fingerprint) validated.remove(fileName)
            return null
        }
    }

    fun request(fileName: String, reqEdgePx: Int, callback: (T?) -> Unit) {
        val startIdentity: PreviewFileIdentity
        val startFingerprint: String
        val key: String
        val startGeneration: Long
        val startGlobalEpoch: Long
        val operation: DecodeOperation<T>
        synchronized(lock) {
            startIdentity = safeProbe(fileName)
            if (!startIdentity.isUsableFile) {
                deliver { callback(null) }
                return
            }
            startFingerprint = startIdentity.fingerprint ?: run {
                deliver { callback(null) }
                return
            }
            key = keyFor(fileName, startIdentity)
            val cached = cache[key]
            val entry = validated[fileName]
            if (cached != null && isUsable(cached) && entry?.fingerprint == startFingerprint) {
                deliver { callback(cached) }
                return
            }
            if (cached != null) cache.remove(key)
            if (failures.containsKey(key)) {
                deliver { callback(null) }
                return
            }
            startGeneration = currentGeneration(fileName)
            startGlobalEpoch = globalEpoch
            val existing = inFlight[key]
            if (existing != null &&
                !existing.cancelled &&
                existing.generation == startGeneration &&
                existing.globalEpoch == startGlobalEpoch
            ) {
                existing.callbacks.add(callback)
                return
            }
            operation = DecodeOperation<T>(
                id = ++nextOperationId,
                fileName = fileName,
                key = key,
                fingerprint = startFingerprint,
                generation = startGeneration,
                globalEpoch = startGlobalEpoch,
                reqEdgePx = reqEdgePx
            )
            operation.callbacks.add(callback)
            inFlight[key] = operation
            outstandingOpsByFile[fileName] = (outstandingOpsByFile[fileName] ?: 0) + 1
        }

        executor(Runnable {
            val decoded = runCatching { decoder(fileName, reqEdgePx) }.getOrNull()
            val afterIdentity = safeProbe(fileName)
            val afterFingerprint = afterIdentity.fingerprint
            val beforeFingerprint = startIdentity.fingerprint
            val stableBeforeAfter = beforeFingerprint != null &&
                afterIdentity.isUsableFile &&
                afterFingerprint != null &&
                beforeFingerprint == afterFingerprint &&
                startIdentity.sizeBytes == afterIdentity.sizeBytes &&
                startIdentity.lastModifiedMs == afterIdentity.lastModifiedMs

            var publish: T? = null
            var callbacks: List<(T?) -> Unit> = emptyList()
            synchronized(lock) {
                val generationValid = currentGeneration(fileName) == startGeneration
                val globalValid = globalEpoch == startGlobalEpoch
                val operationValid = !operation.cancelled && generationValid && globalValid
                val usable = isUsable(decoded)
                val accepted = stableBeforeAfter && operationValid && usable && decoded != null
                if (accepted && decoded != null && afterFingerprint != null) {
                    cache[key] = decoded
                    failures.remove(key)
                    validated[fileName] = ValidatedEntry(afterFingerprint, operation.id)
                    publish = decoded
                } else {
                    if (decoded != null) runCatching { releaser(decoded) }
                    val ownsValidated = validated[fileName]?.operationId == operation.id
                    if (stableBeforeAfter && operationValid) {
                        // Stable file that genuinely failed to decode: bounded
                        // negative cache prevents repeated decode loops.
                        failures[key] = true
                        if (ownsValidated) validated.remove(fileName)
                    } else {
                        // Changed, disappeared or invalidated during decode:
                        // never cache failure or publish; only clear validation
                        // state owned by this exact operation.
                        if (ownsValidated) validated.remove(fileName)
                    }
                    publish = null
                }
                callbacks = operation.callbacks.toList()
                // Remove only this exact operation; a newer operation may own
                // the same metadata key after an invalidation.
                if (inFlight[key] === operation) {
                    inFlight.remove(key)
                }
                val remaining = (outstandingOpsByFile[fileName] ?: 1) - 1
                if (remaining <= 0) {
                    outstandingOpsByFile.remove(fileName)
                    // No operation for this file is outstanding anymore, so no
                    // stale operation can compare against this generation key.
                    fileGenerations.remove(fileName)
                } else {
                    outstandingOpsByFile[fileName] = remaining
                }
            }
            val result = publish
            deliver {
                callbacks.forEach { cb -> runCatching { cb(result) } }
            }
        })
    }

    /**
     * Targeted invalidation by default: clears cache, failure entries and
     * validated fingerprint for [fileName] only, bumps that file's generation
     * and detaches that file's active in-flight operations so they reject
     * their result and later requests start fresh decodes. Unrelated files
     * are never affected.
     *
     * With [fileName] == null and [cacheKey] == null this is an explicit full
     * invalidation: all caches/validation are cleared and every in-flight
     * operation is detached and rejected via the global epoch.
     *
     * With [fileName] == null and a non-null [cacheKey] only that exact cache
     * key and its in-flight operation are invalidated.
     */
    fun invalidate(fileName: String? = null, cacheKey: String? = null) {
        synchronized(lock) {
            if (fileName != null) {
                validated.remove(fileName)
                removeCacheAndFailuresForFile(fileName)
                if ((outstandingOpsByFile[fileName] ?: 0) > 0) {
                    fileGenerations[fileName] = ++nextGeneration
                }
                val iterator = inFlight.values.iterator()
                while (iterator.hasNext()) {
                    val operation = iterator.next()
                    if (operation.fileName == fileName) {
                        operation.cancelled = true
                        iterator.remove()
                    }
                }
            } else if (cacheKey == null) {
                globalEpoch += 1L
                validated.clear()
                cache.clear()
                failures.clear()
                inFlight.values.forEach { it.cancelled = true }
                inFlight.clear()
            }
            if (cacheKey != null) {
                cache.remove(cacheKey)
                failures.remove(cacheKey)
                val operation = inFlight[cacheKey]
                if (operation != null) {
                    operation.cancelled = true
                    inFlight.remove(cacheKey)
                }
            }
        }
    }

    /** File names that currently have an in-flight decode operation. */
    fun activeFileNames(): Set<String> = synchronized(lock) {
        inFlight.values.mapTo(LinkedHashSet()) { it.fileName }
    }

    /** Test/observation helper: current bounded cache size. */
    fun cachedEntryCount(): Int = synchronized(lock) { cache.size }

    /** Test/observation helper: number of per-file generation entries kept. */
    fun trackedGenerationCount(): Int = synchronized(lock) { fileGenerations.size }
}
