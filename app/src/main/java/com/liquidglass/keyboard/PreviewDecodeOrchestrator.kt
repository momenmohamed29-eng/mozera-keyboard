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
 *  - no cache invalidation happened during the decode.
 * Rejected bitmaps are always released and never delivered to callbacks.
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
    private val validated = HashMap<String, String>()
    private val inFlight = HashMap<String, MutableList<(T?) -> Unit>>()
    private var invalidationEpoch = 0L

    private fun safeProbe(fileName: String): PreviewFileIdentity =
        runCatching { probe(fileName) }
            .getOrDefault(PreviewFileIdentity(exists = false, sizeBytes = 0L, lastModifiedMs = 0L))

    private fun keyFor(fileName: String, identity: PreviewFileIdentity): String =
        ClipboardThumbnailCachePolicy.key(fileName, identity.sizeBytes, identity.lastModifiedMs)

    fun state(fileName: String): ClipboardImagePreviewPolicy.PreviewState {
        synchronized(lock) {
            val identity = safeProbe(fileName)
            if (!identity.isUsableFile) return ClipboardImagePreviewPolicy.PreviewState.MISSING
            val fingerprint = identity.fingerprint
                ?: return ClipboardImagePreviewPolicy.PreviewState.MISSING
            val key = keyFor(fileName, identity)
            val cached = cache[key]
            if (cached != null && isUsable(cached) && validated[fileName] == fingerprint) {
                return ClipboardImagePreviewPolicy.PreviewState.READY
            }
            val stale = validated[fileName]
            if (stale != null && stale != fingerprint) validated.remove(fileName)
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
            if (value != null && isUsable(value) && validated[fileName] == fingerprint) return value
            if (value != null) cache.remove(key)
            if (validated[fileName] != fingerprint) validated.remove(fileName)
            return null
        }
    }

    fun request(fileName: String, reqEdgePx: Int, callback: (T?) -> Unit) {
        val startIdentity: PreviewFileIdentity
        val startFingerprint: String
        val key: String
        val startEpoch: Long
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
            if (cached != null && isUsable(cached) && validated[fileName] == startFingerprint) {
                deliver { callback(cached) }
                return
            }
            if (cached != null) cache.remove(key)
            if (failures.containsKey(key)) {
                deliver { callback(null) }
                return
            }
            startEpoch = invalidationEpoch
            val existing = inFlight[key]
            if (existing != null) {
                existing.add(callback)
                return
            }
            inFlight[key] = mutableListOf(callback)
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
                val epochValid = invalidationEpoch == startEpoch
                val usable = isUsable(decoded)
                val accepted = stableBeforeAfter && epochValid && usable && decoded != null
                if (accepted && decoded != null && afterFingerprint != null) {
                    cache[key] = decoded
                    failures.remove(key)
                    validated[fileName] = afterFingerprint
                    publish = decoded
                } else {
                    if (decoded != null) runCatching { releaser(decoded) }
                    if (stableBeforeAfter && epochValid) {
                        // Stable file that genuinely failed to decode: bounded
                        // negative cache prevents repeated decode loops.
                        failures[key] = true
                        if (validated[fileName] == beforeFingerprint) validated.remove(fileName)
                    } else {
                        // Changed, disappeared or invalidated during decode:
                        // never cache failure or publish; leave replacement state intact.
                        if (beforeFingerprint != null && validated[fileName] == beforeFingerprint) {
                            validated.remove(fileName)
                        }
                    }
                    publish = null
                }
                val pending = inFlight.remove(key)
                if (pending != null) callbacks = pending.toList()
            }
            val result = publish
            deliver {
                callbacks.forEach { cb -> runCatching { cb(result) } }
            }
        })
    }

    /**
     * Invalidates cache, failure entry and validated fingerprint for [fileName]
     * (and optional exact [cacheKey]) and bumps the epoch so any decode already
     * in flight cannot publish an outdated bitmap afterwards.
     */
    fun invalidate(fileName: String? = null, cacheKey: String? = null) {
        synchronized(lock) {
            invalidationEpoch += 1L
            if (fileName != null) {
                validated.remove(fileName)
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
            if (cacheKey != null) {
                cache.remove(cacheKey)
                failures.remove(cacheKey)
            }
        }
    }

    /** Test/observation helper: current bounded cache size. */
    fun cachedEntryCount(): Int = synchronized(lock) { cache.size }
}
