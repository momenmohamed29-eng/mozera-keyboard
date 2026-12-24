package com.liquidglass.keyboard

/**
 * Explicit result of a MediaStore screenshot query.
 *
 * Query failures (null cursor, provider exception, missing column, cursor
 * exception after partial iteration) must never be confused with a successful
 * empty gallery. A partial cursor read is discarded and reported as FAILURE.
 */
internal enum class ScreenshotQueryStatus { SUCCESS_WITH_ROWS, SUCCESS_EMPTY, FAILURE }

internal data class ScreenshotQueryResult(
    val status: ScreenshotQueryStatus,
    val rows: List<Pair<Long, Long>> = emptyList()
) {
    companion object {
        fun success(rows: List<Pair<Long, Long>>): ScreenshotQueryResult =
            if (rows.isEmpty()) ScreenshotQueryResult(ScreenshotQueryStatus.SUCCESS_EMPTY)
            else ScreenshotQueryResult(ScreenshotQueryStatus.SUCCESS_WITH_ROWS, rows.toList())

        fun failure(): ScreenshotQueryResult =
            ScreenshotQueryResult(ScreenshotQueryStatus.FAILURE)
    }
}

/** Minimal cursor seam so the production row-reading loop is JVM-testable. */
internal interface ScreenshotRowCursor {
    fun columnIndexOrThrow(columnName: String): Int
    fun moveToNext(): Boolean
    fun getLong(columnIndex: Int): Long
    fun close()
}

/**
 * Reads a bounded screenshot query snapshot.
 *
 * Returns FAILURE for a null cursor, any exception from opening/iterating the
 * cursor, missing required columns, or a cursor exception after partial rows
 * (partial rows are discarded). Only normal exhaustion or reaching [maxRows]
 * produces a successful snapshot.
 */
internal fun readScreenshotQuery(
    dateAddedColumn: String,
    idColumn: String,
    maxRows: Int,
    openCursor: () -> ScreenshotRowCursor?
): ScreenshotQueryResult {
    return try {
        val cursor = openCursor() ?: return ScreenshotQueryResult.failure()
        try {
            val dateIndex = cursor.columnIndexOrThrow(dateAddedColumn)
            val idIndex = cursor.columnIndexOrThrow(idColumn)
            val rows = ArrayList<Pair<Long, Long>>()
            while (rows.size < maxRows) {
                if (!cursor.moveToNext()) break
                val dateAddedMs = cursor.getLong(dateIndex) * 1000L
                val id = cursor.getLong(idIndex)
                rows.add(dateAddedMs to id)
            }
            ScreenshotQueryResult.success(rows)
        } catch (t: Throwable) {
            // Cursor iteration/access failed (possibly after partial rows):
            // discard everything and report FAILURE.
            ScreenshotQueryResult.failure()
        } finally {
            runCatching { cursor.close() }
        }
    } catch (t: Throwable) {
        ScreenshotQueryResult.failure()
    }
}

internal data class ScreenshotDiscoveryState(
    val cursorMs: Long = 0L,
    val cursorId: Long = 0L,
    val schemaVersion: Int = 0,
    val failedEntries: Set<String> = emptySet()
)

internal interface ScreenshotMediaQuery {
    /** Complete bounded snapshot of the newest screenshot rows (DESC). */
    fun queryNewest(limit: Int): ScreenshotQueryResult

    /** Complete bounded snapshot of rows newer than the cursor (ASC). */
    fun queryNewer(cursorMs: Long, cursorId: Long, scanLimit: Int): ScreenshotQueryResult
}

internal interface ScreenshotDiscoveryStore {
    fun load(): ScreenshotDiscoveryState

    /** Commits the complete new state atomically; returns false on failure. */
    fun save(state: ScreenshotDiscoveryState): Boolean
}

internal enum class ScreenshotRunOutcome {
    COMPLETED,
    BOOTSTRAP_PAUSED,
    BOOTSTRAP_QUERY_FAILED,
    DISCOVERY_QUERY_FAILED,
    PERSIST_FAILED
}

/**
 * Production orchestration for screenshot discovery.
 *
 * Persistence ordering: no cursor/schema/failed-queue state is saved until the
 * corresponding query has completed successfully and returned a complete
 * bounded snapshot. On bootstrap or incremental query failure, the runner
 * returns immediately without calling [ScreenshotDiscoveryStore.save].
 */
internal class ScreenshotDiscoveryRunner(
    private val query: ScreenshotMediaQuery,
    private val store: ScreenshotDiscoveryStore,
    private val importer: (Long, Long) -> Boolean,
    private val clockNowMs: () -> Long = { System.currentTimeMillis() }
) {
    fun run(): ScreenshotRunOutcome {
        val loaded = store.load()
        var cursorMs = loaded.cursorMs
        var cursorId = loaded.cursorId
        var schema = loaded.schemaVersion
        val failed = ScreenshotImportPolicy.sanitizeFailedEntries(loaded.failedEntries).toMutableSet()
        var importedCount = 0

        fun persist(): Boolean = store.save(
            ScreenshotDiscoveryState(
                cursorMs = cursorMs,
                cursorId = cursorId,
                schemaVersion = schema,
                failedEntries = failed.toSet()
            )
        )

        fun advance(ms: Long, id: Long) {
            val next = ScreenshotImportPolicy.advanceCursor(cursorMs, cursorId, ms, id)
            cursorMs = next.first
            cursorId = next.second
        }

        // Bootstrap (once per install/upgrade): bounded newest window.
        var bootstrapPaused = false
        if (ScreenshotImportPolicy.isBootstrapRequired(schema)) {
            val result = query.queryNewest(ScreenshotImportPolicy.BOOTSTRAP_MAX_ITEMS)
            when (result.status) {
                ScreenshotQueryStatus.FAILURE -> return ScreenshotRunOutcome.BOOTSTRAP_QUERY_FAILED
                ScreenshotQueryStatus.SUCCESS_EMPTY -> {
                    val baseline = ScreenshotImportPolicy.emptyBaselineCursor(clockNowMs())
                    advance(baseline.first, baseline.second)
                    schema = ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION
                    if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
                }
                ScreenshotQueryStatus.SUCCESS_WITH_ROWS -> {
                    val window = ScreenshotImportPolicy.selectBootstrapWindow(
                        result.rows,
                        ScreenshotImportPolicy.BOOTSTRAP_MAX_ITEMS
                    )
                    if (window.isEmpty()) return ScreenshotRunOutcome.BOOTSTRAP_QUERY_FAILED
                    var paused = false
                    for ((ms, id) in window) {
                        if (!ScreenshotImportPolicy.withinImportBudget(importedCount)) {
                            paused = true
                            break
                        }
                        if (ScreenshotImportPolicy.hasFailure(failed, ms, id)) {
                            advance(ms, id)
                            if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
                            continue
                        }
                        val saved = runCatching { importer(ms, id) }.getOrDefault(false)
                        if (saved) {
                            importedCount++
                            advance(ms, id)
                            if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
                        } else {
                            val updated = ScreenshotImportPolicy.recordFailure(failed, ms, id, 1)
                            if (updated == null) {
                                // Queue full: pause without advancing past this item.
                                paused = true
                                break
                            }
                            failed.clear()
                            failed.addAll(updated)
                            advance(ms, id)
                            if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
                        }
                    }
                    if (paused) {
                        // Persist any handled-prefix state; schema stays
                        // unversioned so the bootstrap retries later. The retry
                        // phase still runs below and can free queue capacity.
                        if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
                        bootstrapPaused = true
                    } else {
                        val newest = window.last()
                        advance(newest.first, newest.second)
                        schema = ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION
                        if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
                    }
                }
            }
        }

        // Retry pending failures independently of the discovery cursor.
        val retryList = ScreenshotImportPolicy.pendingOrder(failed)
        var retried = 0
        for ((ms, id, attempts) in retryList) {
            if (!ScreenshotImportPolicy.withinRetryBudget(retried) ||
                !ScreenshotImportPolicy.withinImportBudget(importedCount)
            ) break
            val saved = runCatching { importer(ms, id) }.getOrDefault(false)
            retried++
            if (saved) {
                importedCount++
                val updated = ScreenshotImportPolicy.removeFailure(failed, ms, id)
                failed.clear()
                failed.addAll(updated)
                if (ScreenshotImportPolicy.shouldAdvanceCursor(imported = true, failureRecorded = false)) {
                    advance(ms, id)
                }
                if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
            } else {
                val updated = ScreenshotImportPolicy.recordFailure(failed, ms, id, attempts + 1)
                if (updated != null) {
                    failed.clear()
                    failed.addAll(updated)
                }
                if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
            }
        }

        // Incremental discovery: read the complete bounded snapshot first;
        // only then process rows and commit cursor progress item by item.
        if (bootstrapPaused || ScreenshotImportPolicy.isBootstrapRequired(schema)) {
            return ScreenshotRunOutcome.BOOTSTRAP_PAUSED
        }
        val scanStartMs = cursorMs
        val scanStartId = cursorId
        val scanResult = query.queryNewer(
            scanStartMs,
            scanStartId,
            ScreenshotImportPolicy.MAX_SCANNED_PER_RUN
        )
        if (scanResult.status == ScreenshotQueryStatus.FAILURE) {
            return ScreenshotRunOutcome.DISCOVERY_QUERY_FAILED
        }
        if (scanResult.status == ScreenshotQueryStatus.SUCCESS_EMPTY) {
            return ScreenshotRunOutcome.COMPLETED
        }
        if (scanResult.rows.isEmpty()) return ScreenshotRunOutcome.DISCOVERY_QUERY_FAILED

        var scanned = 0
        for ((ms, id) in scanResult.rows) {
            if (!ScreenshotImportPolicy.withinScanBudget(scanned) ||
                !ScreenshotImportPolicy.withinImportBudget(importedCount)
            ) break
            scanned++
            if (!ScreenshotImportPolicy.shouldProcessNewer(ms, id, scanStartMs, scanStartId)) continue
            if (ScreenshotImportPolicy.hasFailure(failed, ms, id)) {
                advance(ms, id)
                if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
                continue
            }
            val saved = runCatching { importer(ms, id) }.getOrDefault(false)
            if (saved) {
                importedCount++
                advance(ms, id)
                if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
                continue
            }
            val updated = ScreenshotImportPolicy.recordFailure(failed, ms, id, 1)
            if (updated == null) {
                // Queue full: pause discovery without advancing past this item.
                break
            }
            failed.clear()
            failed.addAll(updated)
            advance(ms, id)
            if (!persist()) return ScreenshotRunOutcome.PERSIST_FAILED
        }
        return ScreenshotRunOutcome.COMPLETED
    }
}
