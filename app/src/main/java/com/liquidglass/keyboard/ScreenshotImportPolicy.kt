package com.liquidglass.keyboard

/**
 * Pure rules for the opt-in MediaStore screenshot discovery lifecycle.
 *
 * Two phases per run:
 *  1. Retry phase: pending failures are retried independently of the main
 *     cursor, oldest first by (dateAddedMs, id), so newer items cannot starve
 *     older pending work. Retrying an item updates it in place and never needs
 *     extra storage capacity.
 *  2. Discovery phase: items newer than the composite cursor are processed in
 *     ascending (dateAddedMs, id) order. Successes advance the cursor.
 *     Failures are recorded in `screenshot_failed_imports` before the cursor
 *     advances past them.
 *
 * Capacity: the failed set holds at most [MAX_FAILED_SET_SIZE] valid entries.
 * Existing pending entries are never evicted. If a new failed screenshot
 * cannot be recorded because the set is full, discovery pauses (the cursor
 * does not advance past that item) until retry processing frees capacity.
 *
 * Persistence: entries are encoded "ms:id:attempts". Malformed, partial or
 * duplicate entries are sanitized away on load so corrupted state cannot fill
 * the queue or silently skip screenshots.
 */
object ScreenshotImportPolicy {
    const val MAX_IMPORTS_PER_RUN: Int = 10
    const val MAX_SCANNED_PER_RUN: Int = 40
    const val MAX_FAILED_SET_SIZE: Int = 500

    /** Schema version for the bounded newest-window bootstrap (v36). */
    const val DISCOVERY_SCHEMA_VERSION: Int = 1
    const val BOOTSTRAP_MAX_ITEMS: Int = MAX_IMPORTS_PER_RUN

    fun isBootstrapRequired(storedSchema: Int): Boolean =
        storedSchema < DISCOVERY_SCHEMA_VERSION

    /**
     * Picks at most [limit] newest rows and returns them oldest-first so the
     * durable cursor can advance safely while each item is handled. Older
     * gallery history is deliberately outside this bounded bootstrap window.
     */
    fun selectBootstrapWindow(
        newestFirst: List<Pair<Long, Long>>,
        limit: Int = BOOTSTRAP_MAX_ITEMS
    ): List<Pair<Long, Long>> {
        if (limit <= 0) return emptyList()
        return newestFirst.take(limit).sortedWith(compareBy({ it.first }, { it.second }))
    }

    /** Baseline cursor when no screenshots exist yet: capture in the same second still qualifies by id. */
    fun emptyBaselineCursor(nowMs: Long): Pair<Long, Long> =
        ((nowMs.coerceAtLeast(0L) / 1000L) * 1000L) to 0L

    /** Moves the cursor forward only; never moves it backward or skips ahead blindly. */
    fun advanceCursor(
        cursorMs: Long,
        cursorId: Long,
        itemMs: Long,
        itemId: Long
    ): Pair<Long, Long> =
        if (compareCursor(itemMs, itemId, cursorMs, cursorId) > 0) itemMs to itemId
        else cursorMs to cursorId

    fun shouldRun(enabled: Boolean, hasPermission: Boolean): Boolean =
        enabled && hasPermission

    fun compareCursor(dateAddedMs: Long, id: Long, cursorMs: Long, cursorId: Long): Int {
        if (dateAddedMs != cursorMs) return dateAddedMs.compareTo(cursorMs)
        return id.compareTo(cursorId)
    }

    fun shouldProcessNewer(dateAddedMs: Long, id: Long, cursorMs: Long, cursorId: Long): Boolean =
        compareCursor(dateAddedMs, id, cursorMs, cursorId) > 0

    fun withinImportBudget(importedCount: Int): Boolean =
        importedCount < MAX_IMPORTS_PER_RUN

    fun withinScanBudget(scannedCount: Int): Boolean =
        scannedCount < MAX_SCANNED_PER_RUN

    fun withinRetryBudget(retriedCount: Int): Boolean =
        retriedCount < MAX_IMPORTS_PER_RUN

    /**
     * The cursor may move past an item only when the item was imported or its
     * failure was durably queued for retry. It never moves past an unrecorded
     * failure.
     */
    fun shouldAdvanceCursor(imported: Boolean, failureRecorded: Boolean): Boolean =
        imported || failureRecorded

    fun failedEntry(ms: Long, id: Long, attempts: Int): String = "$ms:$id:$attempts"

    fun parseFailedEntry(entry: String): Triple<Long, Long, Int>? {
        val parts = entry.split(":")
        if (parts.size != 3) return null
        val ms = parts[0].toLongOrNull() ?: return null
        val id = parts[1].toLongOrNull() ?: return null
        val attempts = parts[2].toIntOrNull() ?: return null
        if (ms < 0L || id < 0L || attempts < 1) return null
        if (failedEntry(ms, id, attempts) != entry) return null
        return Triple(ms, id, attempts)
    }

    /**
     * Drops malformed entries and collapses duplicates for the same item,
     * keeping the highest attempt count. Valid entries are never dropped.
     */
    fun sanitizeFailedEntries(raw: Set<String>?): Set<String> {
        if (raw == null) return emptySet()
        val best = linkedMapOf<Pair<Long, Long>, Int>()
        for (entry in raw) {
            val parsed = parseFailedEntry(entry) ?: continue
            val key = parsed.first to parsed.second
            val previous = best[key]
            if (previous == null || parsed.third > previous) best[key] = parsed.third
        }
        return best.entries.map { failedEntry(it.key.first, it.key.second, it.value) }.toSet()
    }

    fun hasFailure(failedEntries: Set<String>, ms: Long, id: Long): Boolean =
        failedEntries.any {
            parseFailedEntry(it)?.let { parsed -> parsed.first == ms && parsed.second == id } == true
        }

    /**
     * Returns the new failed set with [ms:id] recorded/updated, or null when
     * the item is new and the queue is already at capacity. Existing entries
     * are replaced in place (never evicted), and malformed entries do not
     * consume capacity.
     */
    fun recordFailure(
        current: Set<String>,
        ms: Long,
        id: Long,
        attempts: Int
    ): Set<String>? {
        if (attempts < 1) return null
        val valid = sanitizeFailedEntries(current)
        val sameItem = valid.filter {
            parseFailedEntry(it)?.let { parsed -> parsed.first == ms && parsed.second == id } == true
        }.toSet()
        if (sameItem.isEmpty() && valid.size >= MAX_FAILED_SET_SIZE) return null
        return (valid - sameItem) + failedEntry(ms, id, attempts)
    }

    fun removeFailure(current: Set<String>, ms: Long, id: Long): Set<String> =
        sanitizeFailedEntries(current).filterNot {
            parseFailedEntry(it)?.let { parsed -> parsed.first == ms && parsed.second == id } == true
        }.toSet()

    /** Pending entries in deterministic oldest-first (dateAddedMs, id) order. */
    fun pendingOrder(failedEntries: Set<String>): List<Triple<Long, Long, Int>> =
        sanitizeFailedEntries(failedEntries).mapNotNull { parseFailedEntry(it) }
            .sortedWith(compareBy({ it.first }, { it.second }))
}
