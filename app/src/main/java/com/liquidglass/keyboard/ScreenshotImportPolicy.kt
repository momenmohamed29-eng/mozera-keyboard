package com.liquidglass.keyboard

/**
 * Pure rules for the opt-in MediaStore screenshot discovery lifecycle.
 *
 * Screenshots captured while the keyboard is closed cannot be observed by the
 * in-process ContentObserver (it is unregistered in onFinishInputView). They
 * are therefore discovered only when the keyboard opens and runs a one-shot
 * scan. This policy keeps those decisions testable without Android context.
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

    fun shouldRun(enabled: Boolean, hasPermission: Boolean): Boolean =
        enabled && hasPermission

    fun shouldImport(dateAddedMs: Long, lastImportedMs: Long): Boolean =
        dateAddedMs > lastImportedMs

    /**
     * New cursor after processing one item. Advances only when the item was
     * actually imported (or already stored), so a transiently unreadable item
     * can be retried on the next open. A skipped (older) item never moves the
     * cursor backwards.
     */
    fun nextCursor(currentCursorMs: Long, dateAddedMs: Long, imported: Boolean): Long =
        if (imported) maxOf(currentCursorMs, dateAddedMs) else currentCursorMs

    fun withinImportBudget(importedCount: Int): Boolean =
        importedCount < MAX_IMPORTS_PER_RUN

    fun withinScanBudget(scannedCount: Int): Boolean =
        scannedCount < MAX_SCANNED_PER_RUN
}