package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewDecodeOrchestratorTest {
    private class Harness {
        val identities = mutableMapOf<String, PreviewFileIdentity?>(
            FILE to PreviewFileIdentity(true, 100L, 1000L)
        )
        val tasks = ArrayDeque<Runnable>()
        val recycled = mutableListOf<String>()
        var decode: (String, Int) -> String? = { _, _ -> "bitmap-1" }
        var decoderCalls = 0

        val orchestrator = PreviewDecodeOrchestrator<String>(
            executor = { task -> tasks.addLast(task) },
            probe = { name -> identities[name] ?: PreviewFileIdentity(false, 0L, 0L) },
            decoder = { name, edge ->
                decoderCalls++
                decode(name, edge)
            },
            releaser = { bitmap -> recycled.add(bitmap) },
            isUsable = { bitmap -> bitmap != null && bitmap != "invalid" },
            deliver = { action -> action() }
        )

        fun runNextTask() {
            assertTrue("expected a queued decode task", tasks.isNotEmpty())
            tasks.removeFirst().run()
        }
    }

    @Test
    fun stableFileIsAcceptedCachedAndReused() {
        val h = Harness()
        var first: String? = null
        h.orchestrator.request(FILE, 96) { first = it }
        assertEquals(1, h.tasks.size)
        h.runNextTask()
        assertEquals("bitmap-1", first)
        assertTrue(h.recycled.isEmpty())
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(FILE)
        )
        assertEquals("bitmap-1", h.orchestrator.cachedReady(FILE))
        assertEquals(1, h.orchestrator.cachedEntryCount())

        var second: String? = null
        h.orchestrator.request(FILE, 96) { second = it }
        assertEquals("bitmap-1", second)
        assertTrue("cached hit must not schedule another decode", h.tasks.isEmpty())
        assertEquals(1, h.decoderCalls)
    }

    @Test
    fun sizeChangeDuringDecodeRejectsAndRecyclesTheBitmap() {
        val h = Harness()
        h.decode = { _, _ ->
            h.identities[FILE] = PreviewFileIdentity(true, 200L, 1000L)
            "stale-bitmap"
        }
        var result: String? = "unset"
        h.orchestrator.request(FILE, 96) { result = it }
        h.runNextTask()
        assertNull(result)
        assertEquals(listOf("stale-bitmap"), h.recycled)
        assertEquals(0, h.orchestrator.cachedEntryCount())
        assertNull(h.orchestrator.cachedReady(FILE))
        assertTrue(h.orchestrator.state(FILE) != ClipboardImagePreviewPolicy.PreviewState.READY)

        // The replacement file can be decoded by a subsequent request.
        h.decode = { _, _ -> "replacement-bitmap" }
        var replacement: String? = null
        h.orchestrator.request(FILE, 96) { replacement = it }
        h.runNextTask()
        assertEquals("replacement-bitmap", replacement)
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(FILE)
        )
        assertEquals("replacement-bitmap", h.orchestrator.cachedReady(FILE))
    }

    @Test
    fun timestampChangeDuringDecodeRejectsAndRecyclesTheBitmap() {
        val h = Harness()
        h.decode = { _, _ ->
            h.identities[FILE] = PreviewFileIdentity(true, 100L, 2000L)
            "old-mtime-bitmap"
        }
        var result: String? = "unset"
        h.orchestrator.request(FILE, 96) { result = it }
        h.runNextTask()
        assertNull(result)
        assertEquals(listOf("old-mtime-bitmap"), h.recycled)
        assertEquals(0, h.orchestrator.cachedEntryCount())
    }

    @Test
    fun missingFileDuringDecodeRejectsAndRecyclesTheBitmap() {
        val h = Harness()
        h.decode = { _, _ ->
            h.identities.remove(FILE)
            "vanished-file-bitmap"
        }
        var result: String? = "unset"
        h.orchestrator.request(FILE, 96) { result = it }
        h.runNextTask()
        assertNull(result)
        assertEquals(listOf("vanished-file-bitmap"), h.recycled)
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.MISSING,
            h.orchestrator.state(FILE)
        )
        assertEquals(0, h.orchestrator.cachedEntryCount())
    }

    @Test
    fun stableDecodeFailureIsCachedAndRecycledInvalidBitmap() {
        val h = Harness()
        h.decode = { _, _ -> "invalid" }
        var result: String? = "unset"
        h.orchestrator.request(FILE, 96) { result = it }
        h.runNextTask()
        assertNull(result)
        assertEquals(listOf("invalid"), h.recycled)
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.FAILED,
            h.orchestrator.state(FILE)
        )

        var second: String? = "unset"
        h.orchestrator.request(FILE, 96) { second = it }
        assertNull(second)
        assertTrue("failed fingerprint must not loop decode", h.tasks.isEmpty())
        assertEquals(1, h.decoderCalls)

        // Changing the file identity allows a fresh attempt.
        h.identities[FILE] = PreviewFileIdentity(true, 100L, 3000L)
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.LOADING,
            h.orchestrator.state(FILE)
        )
        h.decode = { _, _ -> "fixed-bitmap" }
        var third: String? = null
        h.orchestrator.request(FILE, 96) { third = it }
        h.runNextTask()
        assertEquals("fixed-bitmap", third)
    }

    @Test
    fun concurrentCallbacksJoinOneDecodeAndNeverReceiveStaleBitmap() {
        val h = Harness()
        var first: String? = "unset"
        var second: String? = "unset"
        h.orchestrator.request(FILE, 96) { first = it }
        h.orchestrator.request(FILE, 96) { second = it }
        assertEquals("joining requests must not start another decode", 1, h.tasks.size)
        h.decode = { _, _ ->
            h.identities.remove(FILE)
            "shared-stale-bitmap"
        }
        h.runNextTask()
        assertNull(first)
        assertNull(second)
        assertEquals(listOf("shared-stale-bitmap"), h.recycled)
        assertEquals(0, h.orchestrator.cachedEntryCount())
    }

    @Test
    fun cacheInvalidationDuringInFlightDecodeCannotPublishOutdatedBitmap() {
        val h = Harness()
        h.decode = { _, _ -> "outdated-bitmap" }
        var first: String? = "unset"
        h.orchestrator.request(FILE, 96) { first = it }
        assertEquals(1, h.tasks.size)

        // Invalidate while decode is still running, then join the in-flight work.
        h.orchestrator.invalidate(FILE)
        var joined: String? = "unset"
        h.orchestrator.request(FILE, 96) { joined = it }
        h.runNextTask()
        assertNull(first)
        assertNull(joined)
        assertEquals(listOf("outdated-bitmap"), h.recycled)
        assertEquals(0, h.orchestrator.cachedEntryCount())
        assertNull(h.orchestrator.cachedReady(FILE))
        assertTrue(h.orchestrator.state(FILE) != ClipboardImagePreviewPolicy.PreviewState.READY)

        // A later request decodes and publishes the fresh content.
        h.decode = { _, _ -> "fresh-bitmap" }
        var fresh: String? = null
        h.orchestrator.request(FILE, 96) { fresh = it }
        h.runNextTask()
        assertEquals("fresh-bitmap", fresh)
        assertEquals("fresh-bitmap", h.orchestrator.cachedReady(FILE))
    }

    @Test
    fun invalidationRemovesPublishedCacheAndForcesNextRequestToDecodeAgain() {
        val h = Harness()
        var first: String? = null
        h.orchestrator.request(FILE, 96) { first = it }
        h.runNextTask()
        assertEquals("bitmap-1", first)
        assertEquals(1, h.decoderCalls)

        h.orchestrator.invalidate(FILE)
        assertNull(h.orchestrator.cachedReady(FILE))
        assertEquals(0, h.orchestrator.cachedEntryCount())
        assertTrue(h.orchestrator.state(FILE) != ClipboardImagePreviewPolicy.PreviewState.READY)

        h.decode = { _, _ -> "after-invalidation" }
        var second: String? = null
        h.orchestrator.request(FILE, 96) { second = it }
        h.runNextTask()
        assertEquals("after-invalidation", second)
        assertEquals(2, h.decoderCalls)
    }

    @Test
    fun missingOrEmptyFileNeverSchedulesDecode() {
        val h = Harness()
        h.identities[FILE] = PreviewFileIdentity(false, 0L, 0L)
        var missing: String? = "unset"
        h.orchestrator.request(FILE, 96) { missing = it }
        assertNull(missing)
        assertTrue(h.tasks.isEmpty())
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.MISSING,
            h.orchestrator.state(FILE)
        )

        h.identities[FILE] = PreviewFileIdentity(true, 0L, 1000L)
        assertNull(h.orchestrator.cachedReady(FILE))
        assertFalse(h.orchestrator.state(FILE) == ClipboardImagePreviewPolicy.PreviewState.READY)
        assertEquals(0, h.decoderCalls)
    }

    companion object {
        private const val FILE = "mozera_sample.png"
    }
}
