package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotDiscoveryRunnerTest {
    private class FakeQuery : ScreenshotMediaQuery {
        var newestResult: ScreenshotQueryResult = ScreenshotQueryResult.failure()
        var newerResult: ScreenshotQueryResult = ScreenshotQueryResult.success(emptyList())
        var newestCalls = 0
        var newerCalls = 0
        var lastNewestLimit = 0
        var lastNewerCursor: Pair<Long, Long>? = null

        override fun queryNewest(limit: Int): ScreenshotQueryResult {
            newestCalls++
            lastNewestLimit = limit
            return newestResult
        }

        override fun queryNewer(cursorMs: Long, cursorId: Long, scanLimit: Int): ScreenshotQueryResult {
            newerCalls++
            lastNewerCursor = cursorMs to cursorId
            return newerResult
        }
    }

    private class FakeStore(initial: ScreenshotDiscoveryState) : ScreenshotDiscoveryStore {
        var state: ScreenshotDiscoveryState = initial
        var saveCalls = 0
        var failSaves = false

        override fun load(): ScreenshotDiscoveryState = state

        override fun save(state: ScreenshotDiscoveryState): Boolean {
            saveCalls++
            if (failSaves) return false
            this.state = state.copy(failedEntries = state.failedEntries.toSet())
            return true
        }
    }

    private class FakeCursor(
        private val rows: List<Pair<Long, Long>>,
        private val throwOnMoveAfter: Int = -1,
        private val missingColumn: Boolean = false
    ) : ScreenshotRowCursor {
        private var index = -1
        var closed = false

        override fun columnIndexOrThrow(columnName: String): Int {
            if (missingColumn) throw IllegalArgumentException("missing $columnName")
            return if (columnName == DATE_COLUMN) 0 else 1
        }

        override fun moveToNext(): Boolean {
            if (throwOnMoveAfter >= 0 && index + 1 == throwOnMoveAfter) {
                throw IllegalStateException("cursor failed after partial iteration")
            }
            index++
            return index < rows.size
        }

        override fun getLong(columnIndex: Int): Long = rows[index].let { if (columnIndex == 0) it.first / 1000L else it.second }

        override fun close() {
            closed = true
        }

        companion object {
            const val DATE_COLUMN = "date_added"
            const val ID_COLUMN = "_id"
        }
    }

    private fun readFrom(open: () -> ScreenshotRowCursor?): ScreenshotQueryResult =
        readScreenshotQuery(FakeCursor.DATE_COLUMN, FakeCursor.ID_COLUMN, 10, open)

    @Test
    fun successfulEmptyQueryEstablishesBaselineAndSchema() {
        val query = FakeQuery().apply {
            newestResult = ScreenshotQueryResult.success(emptyList())
        }
        val store = FakeStore(ScreenshotDiscoveryState())
        val imported = mutableListOf<Long>()
        val runner = ScreenshotDiscoveryRunner(
            query = query,
            store = store,
            importer = { _, id -> imported.add(id); true },
            clockNowMs = { 1_700_000_000_999L }
        )
        assertEquals(ScreenshotRunOutcome.COMPLETED, runner.run())
        assertEquals(ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION, store.state.schemaVersion)
        assertEquals(1_700_000_000_000L to 0L, store.state.cursorMs to store.state.cursorId)
        assertTrue(imported.isEmpty())
        assertEquals(ScreenshotImportPolicy.BOOTSTRAP_MAX_ITEMS, query.lastNewestLimit)
        assertTrue(store.saveCalls > 0)
    }

    @Test
    fun successfulNonEmptyQueryProcessesBoundedNewestWindowOldestFirst() {
        val newestFirst = (25 downTo 1).map { id -> id * 1000L to id.toLong() }
        val query = FakeQuery().apply {
            newestResult = ScreenshotQueryResult.success(newestFirst)
            newerResult = ScreenshotQueryResult.success(emptyList())
        }
        val store = FakeStore(ScreenshotDiscoveryState())
        val imported = mutableListOf<Pair<Long, Long>>()
        val runner = ScreenshotDiscoveryRunner(
            query = query,
            store = store,
            importer = { ms, id -> imported.add(ms to id); true }
        )
        assertEquals(ScreenshotRunOutcome.COMPLETED, runner.run())
        assertEquals((16L..25L).toList(), imported.map { it.second })
        assertEquals(ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION, store.state.schemaVersion)
        assertEquals(25_000L to 25L, store.state.cursorMs to store.state.cursorId)
    }

    @Test
    fun nullCursorIsQueryFailureAndBootstrapDoesNotAdvanceOrPersist() {
        val initial = ScreenshotDiscoveryState(
            cursorMs = 7000L,
            cursorId = 7L,
            schemaVersion = 0,
            failedEntries = setOf(ScreenshotImportPolicy.failedEntry(9000L, 9L, 2))
        )
        val result = readFrom { null }
        assertEquals(ScreenshotQueryStatus.FAILURE, result.status)
        assertTrue(result.rows.isEmpty())

        val query = FakeQuery().apply { newestResult = result }
        val store = FakeStore(initial)
        val imported = mutableListOf<Long>()
        val runner = ScreenshotDiscoveryRunner(
            query = query,
            store = store,
            importer = { _, id -> imported.add(id); true }
        )
        assertEquals(ScreenshotRunOutcome.BOOTSTRAP_QUERY_FAILED, runner.run())
        assertEquals(initial, store.state)
        assertEquals(0, store.saveCalls)
        assertTrue(imported.isEmpty())
    }

    @Test
    fun providerExceptionIsQueryFailure() {
        val result = readFrom { throw IllegalStateException("provider died") }
        assertEquals(ScreenshotQueryStatus.FAILURE, result.status)
        val store = FakeStore(ScreenshotDiscoveryState(cursorMs = 500L, cursorId = 5L))
        val runner = ScreenshotDiscoveryRunner(
            query = FakeQuery().apply { newestResult = result },
            store = store,
            importer = { _, _ -> true }
        )
        assertEquals(ScreenshotRunOutcome.BOOTSTRAP_QUERY_FAILED, runner.run())
        assertEquals(0, store.saveCalls)
        assertEquals(500L to 5L, store.state.cursorMs to store.state.cursorId)
    }

    @Test
    fun cursorExceptionAfterPartialIterationDiscardsRowsAndFails() {
        val rows = listOf(1000L to 1L, 2000L to 2L, 3000L to 3L)
        val cursor = FakeCursor(rows, throwOnMoveAfter = 2)
        val result = readFrom { cursor }
        assertEquals(ScreenshotQueryStatus.FAILURE, result.status)
        assertTrue(result.rows.isEmpty())
        assertTrue(cursor.closed)

        val store = FakeStore(ScreenshotDiscoveryState(cursorMs = 500L, cursorId = 5L))
        val imported = mutableListOf<Long>()
        val runner = ScreenshotDiscoveryRunner(
            query = FakeQuery().apply { newestResult = result },
            store = store,
            importer = { _, id -> imported.add(id); true }
        )
        assertEquals(ScreenshotRunOutcome.BOOTSTRAP_QUERY_FAILED, runner.run())
        assertEquals(0, store.saveCalls)
        assertTrue(imported.isEmpty())
        assertEquals(500L to 5L, store.state.cursorMs to store.state.cursorId)
    }

    @Test
    fun missingRequiredColumnIsQueryFailure() {
        val result = readFrom { FakeCursor(listOf(1000L to 1L), missingColumn = true) }
        assertEquals(ScreenshotQueryStatus.FAILURE, result.status)
        assertTrue(result.rows.isEmpty())
    }

    @Test
    fun cursorReaderDistinguishesEmptyFromRowsAndClosesCursor() {
        val empty = FakeCursor(emptyList())
        assertEquals(ScreenshotQueryStatus.SUCCESS_EMPTY, readFrom { empty }.status)
        assertTrue(empty.closed)

        val rows = listOf(1000L to 1L, 2000L to 2L)
        val nonEmpty = FakeCursor(rows)
        val result = readFrom { nonEmpty }
        assertEquals(ScreenshotQueryStatus.SUCCESS_WITH_ROWS, result.status)
        assertEquals(rows, result.rows)
        assertTrue(nonEmpty.closed)
    }

    @Test
    fun failedBootstrapRetriesLaterAndCompletes() {
        val query = FakeQuery().apply { newestResult = ScreenshotQueryResult.failure() }
        val store = FakeStore(ScreenshotDiscoveryState(cursorMs = 100L, cursorId = 1L))
        val imported = mutableListOf<Long>()
        val runner = ScreenshotDiscoveryRunner(
            query = query,
            store = store,
            importer = { _, id -> imported.add(id); true },
            clockNowMs = { 2_000_000_000_000L }
        )
        assertEquals(ScreenshotRunOutcome.BOOTSTRAP_QUERY_FAILED, runner.run())
        assertEquals(0, store.saveCalls)
        assertEquals(100L to 1L, store.state.cursorMs to store.state.cursorId)
        assertEquals(0, store.state.schemaVersion)

        query.newestResult = ScreenshotQueryResult.success(listOf(5000L to 5L, 4000L to 4L))
        query.newerResult = ScreenshotQueryResult.success(emptyList())
        assertEquals(ScreenshotRunOutcome.COMPLETED, runner.run())
        assertEquals(listOf(4L, 5L), imported)
        assertEquals(ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION, store.state.schemaVersion)
        assertEquals(5000L to 5L, store.state.cursorMs to store.state.cursorId)
    }

    @Test
    fun failedIncrementalQueryDoesNotConsumeNewScreenshots() {
        val initial = ScreenshotDiscoveryState(
            cursorMs = 1000L,
            cursorId = 1L,
            schemaVersion = ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION
        )
        val query = FakeQuery().apply {
            newerResult = readFrom { FakeCursor(listOf(2000L to 2L), throwOnMoveAfter = 1) }
        }
        val store = FakeStore(initial)
        val imported = mutableListOf<Long>()
        val runner = ScreenshotDiscoveryRunner(
            query = query,
            store = store,
            importer = { _, id -> imported.add(id); true }
        )
        assertEquals(ScreenshotRunOutcome.DISCOVERY_QUERY_FAILED, runner.run())
        assertEquals(initial, store.state)
        assertEquals(0, store.saveCalls)
        assertTrue(imported.isEmpty())
        assertEquals(1000L to 1L, query.lastNewerCursor)

        // A later opening with a successful query discovers the same capture.
        query.newerResult = ScreenshotQueryResult.success(listOf(2000L to 2L))
        assertEquals(ScreenshotRunOutcome.COMPLETED, runner.run())
        assertEquals(listOf(2L), imported)
        assertEquals(2000L to 2L, store.state.cursorMs to store.state.cursorId)
    }

    @Test
    fun incrementalNullCursorFailureDoesNotAdvanceCursor() {
        val initial = ScreenshotDiscoveryState(
            cursorMs = 1000L,
            cursorId = 1L,
            schemaVersion = ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION
        )
        val query = FakeQuery().apply { newerResult = readFrom { null } }
        val store = FakeStore(initial)
        val runner = ScreenshotDiscoveryRunner(
            query = query,
            store = store,
            importer = { _, _ -> true }
        )
        assertEquals(ScreenshotRunOutcome.DISCOVERY_QUERY_FAILED, runner.run())
        assertEquals(initial, store.state)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun failedIncrementalQueryPreservesExistingFailureQueue() {
        val pending = ScreenshotImportPolicy.failedEntry(900L, 9L, 2)
        val initial = ScreenshotDiscoveryState(
            cursorMs = 1000L,
            cursorId = 1L,
            schemaVersion = ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION,
            failedEntries = setOf(pending)
        )
        val query = FakeQuery().apply { newerResult = ScreenshotQueryResult.failure() }
        val store = FakeStore(initial)
        val importerIds = mutableListOf<Long>()
        val runner = ScreenshotDiscoveryRunner(
            query = query,
            store = store,
            importer = { _, id -> importerIds.add(id); false }
        )
        assertEquals(ScreenshotRunOutcome.DISCOVERY_QUERY_FAILED, runner.run())
        // Only the independent retry phase attempted the queued item; the queue survives.
        assertEquals(listOf(9L), importerIds)
        assertTrue(ScreenshotImportPolicy.hasFailure(store.state.failedEntries, 900L, 9L))
        assertEquals(1, ScreenshotImportPolicy.sanitizeFailedEntries(store.state.failedEntries).size)
        assertEquals(1000L to 1L, store.state.cursorMs to store.state.cursorId)
        assertTrue(query.newerCalls >= 1)
    }

    @Test
    fun failedBootstrapQueryPreservesFailureQueueExactly() {
        val pending = ScreenshotImportPolicy.failedEntry(800L, 8L, 4)
        val initial = ScreenshotDiscoveryState(
            cursorMs = 1000L,
            cursorId = 1L,
            schemaVersion = 0,
            failedEntries = setOf(pending)
        )
        val query = FakeQuery().apply { newestResult = ScreenshotQueryResult.failure() }
        val store = FakeStore(initial)
        val runner = ScreenshotDiscoveryRunner(
            query = query,
            store = store,
            importer = { _, _ -> true }
        )
        assertEquals(ScreenshotRunOutcome.BOOTSTRAP_QUERY_FAILED, runner.run())
        assertEquals(initial, store.state)
        assertEquals(0, store.saveCalls)
        assertFalse(store.state.failedEntries.isEmpty())
    }

    @Test
    fun successfulIncrementalImportsRowsAndCommitsCursorPerItem() {
        val initial = ScreenshotDiscoveryState(
            cursorMs = 1000L,
            cursorId = 1L,
            schemaVersion = ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION
        )
        val query = FakeQuery().apply {
            newerResult = ScreenshotQueryResult.success(listOf(2000L to 2L, 3000L to 3L))
        }
        val store = FakeStore(initial)
        val imported = mutableListOf<Pair<Long, Long>>()
        val runner = ScreenshotDiscoveryRunner(
            query = query,
            store = store,
            importer = { ms, id -> imported.add(ms to id); true }
        )
        assertEquals(ScreenshotRunOutcome.COMPLETED, runner.run())
        assertEquals(listOf(2000L to 2L, 3000L to 3L), imported)
        assertEquals(3000L to 3L, store.state.cursorMs to store.state.cursorId)
        assertEquals(2, store.saveCalls)
    }

    @Test
    fun persistFailureStopsBeforeReportingCompletion() {
        val query = FakeQuery().apply {
            newestResult = ScreenshotQueryResult.success(emptyList())
        }
        val store = FakeStore(ScreenshotDiscoveryState()).apply { failSaves = true }
        val runner = ScreenshotDiscoveryRunner(
            query = query,
            store = store,
            importer = { _, _ -> true },
            clockNowMs = { 1_700_000_000_000L }
        )
        assertEquals(ScreenshotRunOutcome.PERSIST_FAILED, runner.run())
        assertEquals(0, store.state.schemaVersion)
        assertEquals(0L to 0L, store.state.cursorMs to store.state.cursorId)
    }
}
