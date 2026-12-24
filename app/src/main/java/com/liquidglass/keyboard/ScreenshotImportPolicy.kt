package com.liquidglass.keyboard

/**
 * Pure rules for the opt-in MediaStore screenshot discovery lifecycle.
 *
 * Two phases per open:
 *  1. Retry phase: previously failed items are retried independently of the
 *     main cursor, so cursor advancement cannot strand them.
 *  2. Scan phase: new items newer than the composite cursor are processed;
 *     failures are recorded for the next retry phase.
 *
 * Cursor: composite (dateAddedMs, id) distinguishes identical timestamps.
 * Failed entries: "ms:id:attempts"; abandoned after MAX_FAILED_RETRIES.
 * Overflow: deterministic eviction of the entry with the most attempts
 * (tie-break: smallest ms then id); never random.
 */
object ScreenshotImportPolicy {
    const val MAX_IMPORTS_PER_RUN: Int = 10
    const val MAX_SCANNED_PER_RUN: Int = 40
    const val MAX_FAILED_SET_SIZE: Int = 500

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

    fun failedEntry(ms: Long, id: Long, attempts: Int): String = "$ms:$id:$attempts"

    fun parseFailedEntry(entry: String): Triple<Long, Long, Int>? {
        val parts = entry.split(":")
        if (parts.size != 3) return null
        val ms = parts[0].toLongOrNull() ?: return null
        val id = parts[1].toLongOrNull() ?: return null
        val attempts = parts[2].toIntOrNull() ?: return null
        return Triple(ms, id, attempts)
    }

    // Back-compat helpers
    fun shouldImport(dateAddedMs: Long, lastImportedMs: Long): Boolean =
        dateAddedMs > lastImportedMs

    fun nextCursorMs(current: Long, dateAddedMs: Long, imported: Boolean): Long =
        if (imported && dateAddedMs > current) dateAddedMs else current
}