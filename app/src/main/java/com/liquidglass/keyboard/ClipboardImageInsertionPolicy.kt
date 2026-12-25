package com.liquidglass.keyboard

/**
 * Pure rules for preventing duplicate image insertion.
 *
 * Pressing a tile (or the suggestion chip) more than once while a previous
 * commitContent call is still in flight must not start a second insertion.
 * The policy operates on the set of file names currently being inserted.
 *
 * Atomicity note: this object models the *decision* for a single-threaded
 * immutable set. The production path uses `java.util.concurrent.ConcurrentSet.add`,
 * whose Boolean result is the atomic acquisition: it returns true only when the
 * name was not already present. `canStart` + `start` are kept for tests, but
 * production must never call them as two separate steps.
 *
 * Guarantee: the guard prevents overlapping (re-entrant or concurrent)
 * insertions of the SAME file name within one process. It does NOT prove that
 * the target application consumed or rendered the content -- `commitContent`
 * returning true only means the editor accepted the request synchronously.
 * Sequential inserts of the same image are allowed once the guard is released.
 * The guard is in-memory only and resets on process death.
 */
object ClipboardImageInsertionPolicy {
    /** Short per-image guard against accidental double taps after a successful insert. */
    const val DUPLICATE_TAP_WINDOW_MS: Long = 800L
    /**
     * After commitContent accepts an image, the target app may still read the
     * FileProvider URI. Retention cleanup does not delete an image within this
     * grace window so a just-inserted file cannot disappear under the app.
     */
    const val CLEANUP_PROTECTION_MS: Long = 5L * 60L * 1000L

    fun isDuplicateTap(
        lastAcceptedAtMs: Long,
        nowMs: Long,
        windowMs: Long = DUPLICATE_TAP_WINDOW_MS
    ): Boolean =
        lastAcceptedAtMs > 0L && nowMs >= lastAcceptedAtMs && nowMs - lastAcceptedAtMs < windowMs

    fun canStart(inserting: Set<String>, fileName: String): Boolean =
        fileName.isNotBlank() && fileName !in inserting

    fun start(inserting: Set<String>, fileName: String): Set<String> =
        if (canStart(inserting, fileName)) inserting + fileName else inserting

    fun finish(inserting: Set<String>, fileName: String): Set<String> =
        inserting - fileName

    /** Single decision combining the check and the add (models atomic acquire). */
    fun acquire(inserting: Set<String>, fileName: String): Pair<Boolean, Set<String>> =
        if (canStart(inserting, fileName)) true to (inserting + fileName)
        else false to inserting

    /** Alias for finish; releases the guard after success or failure. */
    fun release(inserting: Set<String>, fileName: String): Set<String> =
        finish(inserting, fileName)
}