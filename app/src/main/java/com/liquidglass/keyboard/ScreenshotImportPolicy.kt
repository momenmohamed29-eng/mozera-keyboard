package com.liquidglass.keyboard

/**
 * Pure rules for the opt-in MediaStore screenshot discovery lifecycle.
 *
 * Screenshots captured while the keyboard is closed cannot be observed by the
 * in-process ContentObserver (it is unregistered in onFinishInputView). They
 * are therefore discovered only when the keyboard opens and runs a one-shot
 * scan. This policy keeps those decisions testable without Android context.
 *
 * Cursor: a composite (dateAddedMs, id) so screenshots sharing a timestamp
 * can be distinguished. `inFailedSet` lets a previously failed item be retried
 * even when it is older than the cursor. Budgets keep each run bounded; the
 * next run continues from the cursor without losing retry opportunities for
 * failed items recorded in the failed set.
 *
 * Limitations (honest): discovery depends on (a) the READ_MEDIA_IMAGES /
 * READ_EXTERNAL_STORAGE permission, (b) MediaStore having indexed the capture,
 * and (c) the OEM screenshot path matching the "%Screenshot%" filter. Partial
 * photo access (Android 14+) and OEMs that store captures outside the scanned
 * paths may still hide screenshots; no background polling or continuous
 * monitoring is performed.
 */
object ScreenshotImportPolicy {
    const val MAX_IMPORTS_PER_RUN: Int = 10
    const val MAX_SCANNED_PER_RUN: Int = 40
    const val MAX_FAILED_SET_SIZE: Int = 50

    fun shouldRun(enabled: Boolean, hasPermission: Boolean): Boolean =
        enabled && hasPermission

    /** Composite cursor comparison: returns negative/0/positive. */
    fun compareCursor(
        dateAddedMs: Long, id: Long,
        cursorMs: Long, cursorId: Long
    ): Int {
        if (dateAddedMs != cursorMs) return dateAddedMs.compareTo(cursorMs)
        return id.compareTo(cursorId)
    }

    /**
     * Whether an item should be processed in this run: newer than cursor, or
     * previously failed (retry), subject to budgets handled by caller.
     */
    fun shouldProcess(
        dateAddedMs: Long, id: Long,
        cursorMs: Long, cursorId: Long,
        inFailedSet: Boolean
    ): Boolean =
        inFailedSet || compareCursor(dateAddedMs, id, cursorMs, cursorId) > 0

    fun shouldImport(dateAddedMs: Long, lastImportedMs: Long): Boolean =
        dateAddedMs > lastImportedMs

    fun nextCursorMs(current: Long, dateAddedMs: Long, imported: Boolean): Long =
        if (imported && dateAddedMs > current) dateAddedMs else current

    fun withinImportBudget(importedCount: Int): Boolean =
        importedCount < MAX_IMPORTS_PER_RUN

    fun withinScanBudget(scannedCount: Int): Boolean =
        scannedCount < MAX_SCANNED_PER_RUN
}