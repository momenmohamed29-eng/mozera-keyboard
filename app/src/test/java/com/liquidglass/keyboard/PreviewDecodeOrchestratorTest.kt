package com.liquidglass.keyboard

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewDecodeOrchestratorTest {
    private class Harness(cacheCapacity: Int = 32) {
        val identities = mutableMapOf<String, PreviewFileIdentity?>(
            FILE to PreviewFileIdentity(true, 100L, 1000L),
            OTHER to PreviewFileIdentity(true, 100L, 1000L)
        )
        val tasks = ArrayDeque<Runnable>()
        val recycled: MutableList<String> = Collections.synchronizedList(mutableListOf())
        @Volatile var decode: (String, Int) -> String? = { _, _ -> "bitmap-1" }
        private val calls = AtomicInteger()
        val decoderCalls: Int get() = calls.get()

        val orchestrator = PreviewDecodeOrchestrator<String>(
            executor = { task -> synchronized(tasks) { tasks.addLast(task) } },
            probe = { name -> identities[name] ?: PreviewFileIdentity(false, 0L, 0L) },
            decoder = { name, edge ->
                calls.incrementAndGet()
                decode(name, edge)
            },
            releaser = { bitmap -> recycled.add(bitmap) },
            isUsable = { bitmap -> bitmap != null && bitmap != "invalid" },
            deliver = { action -> action() },
            cacheCapacity = cacheCapacity
        )

        fun runNextTask() {
            val task = synchronized(tasks) {
                assertTrue("expected a queued decode task", tasks.isNotEmpty())
                tasks.removeFirst()
            }
            task.run()
        }

        fun startNextTask(): Thread {
            val task = synchronized(tasks) {
                assertTrue("expected a queued decode task", tasks.isNotEmpty())
                tasks.removeFirst()
            }
            return Thread(task, "preview-test").apply {
                isDaemon = true
                start()
            }
        }

        fun pendingTaskCount(): Int = synchronized(tasks) { tasks.size }

        fun hasPendingTasks(): Boolean = synchronized(tasks) { tasks.isNotEmpty() }
    }

    private fun awaitLatch(latch: CountDownLatch) {
        assertTrue("decode barrier timed out", latch.await(5, TimeUnit.SECONDS))
    }

    private fun joinThread(thread: Thread) {
        thread.join(5000)
        assertFalse("decode thread did not finish", thread.isAlive)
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
        val calls = AtomicInteger()
        h.decode = { _, _ ->
            if (calls.incrementAndGet() == 1) "outdated-bitmap" else "fresh-bitmap"
        }
        var first: String? = "unset"
        h.orchestrator.request(FILE, 96) { first = it }
        assertEquals(1, h.pendingTaskCount())

        // Invalidate while the old decode is still in flight, then request again.
        h.orchestrator.invalidate(FILE)
        var afterInvalidation: String? = "unset"
        h.orchestrator.request(FILE, 96) { afterInvalidation = it }
        assertEquals("fresh request must schedule its own decode", 2, h.pendingTaskCount())

        // Old operation completes first: rejected, released once, new intact.
        h.runNextTask()
        assertNull(first)
        assertEquals("unset", afterInvalidation)
        assertEquals(listOf("outdated-bitmap"), h.recycled)
        assertEquals(0, h.orchestrator.cachedEntryCount())

        // Fresh operation completes and publishes.
        h.runNextTask()
        assertEquals("fresh-bitmap", afterInvalidation)
        assertEquals("fresh-bitmap", h.orchestrator.cachedReady(FILE))
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(FILE)
        )
        assertEquals(1, h.orchestrator.cachedEntryCount())
        assertEquals(listOf("outdated-bitmap"), h.recycled)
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

    // A. Per-file invalidation isolation
    @Test
    fun invalidatingFileARejectsOnlyAAndLeavesInFlightFileBAccepted() {
        val h = Harness()
        val aEntered = CountDownLatch(1)
        val releaseA = CountDownLatch(1)
        val bEntered = CountDownLatch(1)
        val releaseB = CountDownLatch(1)
        h.decode = { name, _ ->
            when (name) {
                FILE -> {
                    aEntered.countDown()
                    awaitLatch(releaseA)
                    "bitmap-A"
                }
                OTHER -> {
                    bEntered.countDown()
                    awaitLatch(releaseB)
                    "bitmap-B"
                }
                else -> null
            }
        }
        var resultA: String? = "unset"
        var resultB: String? = "unset"
        h.orchestrator.request(FILE, 96) { resultA = it }
        h.orchestrator.request(OTHER, 96) { resultB = it }
        assertEquals(2, h.pendingTaskCount())

        val threadA = h.startNextTask()
        val threadB = h.startNextTask()
        awaitLatch(aEntered)
        awaitLatch(bEntered)

        h.orchestrator.invalidate(FILE)
        releaseA.countDown()
        releaseB.countDown()
        joinThread(threadA)
        joinThread(threadB)

        assertNull("invalidated file A must be rejected", resultA)
        assertEquals("unrelated file B must still be delivered", "bitmap-B", resultB)
        assertEquals("bitmap-B", h.orchestrator.cachedReady(OTHER))
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(OTHER)
        )
        assertNull(h.orchestrator.cachedReady(FILE))
        assertEquals(1, h.orchestrator.cachedEntryCount())
        assertEquals(listOf("bitmap-A"), h.recycled)
    }

    // B. Fresh request after invalidation
    @Test
    fun freshRequestAfterInvalidationStartsDistinctDecodeAndOldCannotOverwriteIt() {
        val h = Harness()
        val oldEntered = CountDownLatch(1)
        val releaseOld = CountDownLatch(1)
        val calls = AtomicInteger()
        h.decode = { _, _ ->
            if (calls.incrementAndGet() == 1) {
                oldEntered.countDown()
                awaitLatch(releaseOld)
                "old-bitmap"
            } else {
                "new-bitmap"
            }
        }
        var oldResult: String? = "unset"
        h.orchestrator.request(FILE, 96) { oldResult = it }
        val oldThread = h.startNextTask()
        awaitLatch(oldEntered)

        h.orchestrator.invalidate(FILE)
        var newResult: String? = "unset"
        h.orchestrator.request(FILE, 96) { newResult = it }
        assertEquals("request after invalidation must start a new decode", 1, h.pendingTaskCount())

        // Complete A-new while A-old is still blocked/running.
        h.runNextTask()
        assertEquals("new-bitmap", newResult)
        assertEquals("new-bitmap", h.orchestrator.cachedReady(FILE))
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(FILE)
        )
        assertEquals(1, h.orchestrator.cachedEntryCount())

        // A-old finishes later and must stay isolated from A-new.
        releaseOld.countDown()
        joinThread(oldThread)
        assertNull(oldResult)
        assertEquals(listOf("old-bitmap"), h.recycled)
        assertEquals("new-bitmap", h.orchestrator.cachedReady(FILE))
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(FILE)
        )
        assertEquals(1, h.orchestrator.cachedEntryCount())

        // New cached state serves later callers without decoding again.
        var cachedResult: String? = null
        h.orchestrator.request(FILE, 96) { cachedResult = it }
        assertEquals("new-bitmap", cachedResult)
        assertFalse(h.hasPendingTasks())
        assertEquals(2, h.decoderCalls)
    }

    // C. Multiple callbacks and operation isolation
    @Test
    fun oldAndNewCallbackGroupsAreIsolatedAndCallbackErrorsDoNotBlockDelivery() {
        val h = Harness()
        val oldEntered = CountDownLatch(1)
        val releaseOld = CountDownLatch(1)
        val calls = AtomicInteger()
        h.decode = { _, _ ->
            if (calls.incrementAndGet() == 1) {
                oldEntered.countDown()
                awaitLatch(releaseOld)
                "old-bitmap"
            } else {
                "new-bitmap"
            }
        }
        val oldFirstCalls = AtomicInteger()
        val oldSecondCalls = AtomicInteger()
        val newFirstCalls = AtomicInteger()
        val newSecondCalls = AtomicInteger()
        var oldSecondResult: String? = "unset"
        var newSecondResult: String? = "unset"
        var oldFirstResult: String? = "unset"
        var newFirstResult: String? = "unset"

        h.orchestrator.request(FILE, 96) {
            oldFirstCalls.incrementAndGet()
            oldFirstResult = it
            throw IllegalStateException("old callback failure")
        }
        h.orchestrator.request(FILE, 96) {
            oldSecondCalls.incrementAndGet()
            oldSecondResult = it
        }
        assertEquals("requests before invalidation share one operation", 1, h.pendingTaskCount())

        val oldThread = h.startNextTask()
        awaitLatch(oldEntered)
        h.orchestrator.invalidate(FILE)

        h.orchestrator.request(FILE, 96) {
            newFirstCalls.incrementAndGet()
            newFirstResult = it
            throw IllegalStateException("new callback failure")
        }
        h.orchestrator.request(FILE, 96) {
            newSecondCalls.incrementAndGet()
            newSecondResult = it
        }
        assertEquals("requests after invalidation share one fresh operation", 1, h.pendingTaskCount())
        assertEquals("old callbacks must not receive the new result yet", "unset", oldSecondResult)

        h.runNextTask()
        assertEquals(1, newFirstCalls.get())
        assertEquals(1, newSecondCalls.get())
        assertEquals("new-bitmap", newFirstResult)
        assertEquals("new-bitmap", newSecondResult)

        releaseOld.countDown()
        joinThread(oldThread)
        assertEquals(1, oldFirstCalls.get())
        assertEquals(1, oldSecondCalls.get())
        assertNull(oldFirstResult)
        assertNull(oldSecondResult)
        assertEquals(listOf("old-bitmap"), h.recycled)
        assertEquals("new-bitmap", h.orchestrator.cachedReady(FILE))
    }

    // D. Cache and invalidation behavior
    @Test
    fun targetedInvalidationClearsOnlyTargetFileCacheAndFailureState() {
        val h = Harness()
        var failA = false
        h.decode = { name, _ ->
            if (name == FILE && failA) "invalid" else "bitmap-$name"
        }
        var resultA: String? = null
        var resultB: String? = null
        h.orchestrator.request(FILE, 96) { resultA = it }
        h.orchestrator.request(OTHER, 96) { resultB = it }
        h.runNextTask()
        h.runNextTask()
        assertEquals("bitmap-$FILE", resultA)
        assertEquals("bitmap-$OTHER", resultB)
        assertEquals(2, h.orchestrator.cachedEntryCount())

        h.orchestrator.invalidate(FILE)
        assertNull(h.orchestrator.cachedReady(FILE))
        assertEquals("bitmap-$OTHER", h.orchestrator.cachedReady(OTHER))
        assertEquals(1, h.orchestrator.cachedEntryCount())
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(OTHER)
        )
        // Other file remains a cache hit with no new decode.
        var otherAgain: String? = null
        h.orchestrator.request(OTHER, 96) { otherAgain = it }
        assertEquals("bitmap-$OTHER", otherAgain)
        assertFalse(h.hasPendingTasks())

        // Target A now fails stably and enters the negative cache.
        failA = true
        h.identities[FILE] = PreviewFileIdentity(true, 100L, 9000L)
        var failed: String? = "unset"
        h.orchestrator.request(FILE, 96) { failed = it }
        h.runNextTask()
        assertNull(failed)
        assertEquals(listOf("invalid"), h.recycled)
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.FAILED,
            h.orchestrator.state(FILE)
        )
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(OTHER)
        )

        // Invalidation clears only A's failure state; B stays cached.
        h.orchestrator.invalidate(FILE)
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.LOADING,
            h.orchestrator.state(FILE)
        )
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(OTHER)
        )
        assertEquals("bitmap-$OTHER", h.orchestrator.cachedReady(OTHER))
        assertNull(h.orchestrator.cachedReady(FILE))
    }

    @Test
    fun repeatedInvalidationIsSafeAndGenerationMapIsPrunedAfterOutstandingWork() {
        val h = Harness()
        // Invalidation with no in-flight work must not accumulate generations.
        h.orchestrator.invalidate(FILE)
        h.orchestrator.invalidate(FILE)
        assertEquals(0, h.orchestrator.trackedGenerationCount())

        val oldEntered = CountDownLatch(1)
        val releaseOld = CountDownLatch(1)
        val calls = AtomicInteger()
        h.decode = { _, _ ->
            if (calls.incrementAndGet() == 1) {
                oldEntered.countDown()
                awaitLatch(releaseOld)
                "old-bitmap"
            } else {
                "new-bitmap"
            }
        }
        var oldResult: String? = "unset"
        h.orchestrator.request(FILE, 96) { oldResult = it }
        val oldThread = h.startNextTask()
        awaitLatch(oldEntered)

        h.orchestrator.invalidate(FILE)
        assertEquals(1, h.orchestrator.trackedGenerationCount())
        h.orchestrator.invalidate(FILE)
        assertEquals(1, h.orchestrator.trackedGenerationCount())

        var newResult: String? = "unset"
        h.orchestrator.request(FILE, 96) { newResult = it }
        h.runNextTask()
        assertEquals("new-bitmap", newResult)
        assertEquals("new-bitmap", h.orchestrator.cachedReady(FILE))
        // Old operation is still outstanding, so its file generation entry stays.
        assertEquals(1, h.orchestrator.trackedGenerationCount())

        releaseOld.countDown()
        joinThread(oldThread)
        assertNull(oldResult)
        assertEquals(listOf("old-bitmap"), h.recycled)
        assertEquals("new-bitmap", h.orchestrator.cachedReady(FILE))
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(FILE)
        )
        // No outstanding operation remains; generation entry is pruned.
        assertEquals(0, h.orchestrator.trackedGenerationCount())
    }

    // E. Resource lifecycle
    @Test
    fun acceptedCachedBitmapsAreNotReleasedByInvalidationOrCacheEviction() {
        val h = Harness(cacheCapacity = 1)
        h.decode = { name, _ -> "bitmap-$name" }
        var first: String? = null
        h.orchestrator.request(FILE, 96) { first = it }
        h.runNextTask()
        assertEquals("bitmap-$FILE", first)
        assertEquals(1, h.orchestrator.cachedEntryCount())
        assertTrue(h.recycled.isEmpty())

        // Capacity 1 evicts FILE when OTHER is cached; neither is recycled.
        var second: String? = null
        h.orchestrator.request(OTHER, 96) { second = it }
        h.runNextTask()
        assertEquals("bitmap-$OTHER", second)
        assertEquals(1, h.orchestrator.cachedEntryCount())
        assertEquals("bitmap-$OTHER", h.orchestrator.cachedReady(OTHER))
        assertTrue("accepted cached bitmaps must not be recycled on eviction", h.recycled.isEmpty())

        h.orchestrator.invalidate(OTHER)
        assertNull(h.orchestrator.cachedReady(OTHER))
        assertEquals(0, h.orchestrator.cachedEntryCount())
        assertTrue("invalidated cached bitmap must not be recycled while still referenced", h.recycled.isEmpty())
    }

    @Test
    fun failedPreviewOfOneImageLeavesAnotherValidImageReadyAndInsertable() {
        val h = Harness()
        h.decode = { name, _ -> if (name == FILE) "invalid" else "bitmap-$name" }
        var failedResult: String? = "unset"
        var validResult: String? = "unset"
        h.orchestrator.request(FILE, 96) { failedResult = it }
        h.orchestrator.request(OTHER, 96) { validResult = it }
        h.runNextTask()
        h.runNextTask()
        assertNull(failedResult)
        assertEquals("bitmap-$OTHER", validResult)
        val failedState = h.orchestrator.state(FILE)
        val validState = h.orchestrator.state(OTHER)
        assertEquals(ClipboardImagePreviewPolicy.PreviewState.FAILED, failedState)
        assertEquals(ClipboardImagePreviewPolicy.PreviewState.READY, validState)
        assertFalse(ClipboardImagePreviewPolicy.canInsert(failedState))
        assertTrue(ClipboardImagePreviewPolicy.canInsert(validState))
        assertNull(h.orchestrator.cachedReady(FILE))
        assertEquals("bitmap-$OTHER", h.orchestrator.cachedReady(OTHER))
    }

    @Test
    fun multipleImagesAreCachedIndependentlyAndDuplicateRequestsReuseEachPreview() {
        val h = Harness()
        h.decode = { name, _ -> "bitmap-$name" }
        val third = "mozera_third.png"
        h.identities[third] = PreviewFileIdentity(true, 300L, 3000L)
        var first: String? = null
        var second: String? = null
        var thirdResult: String? = "unset"
        h.orchestrator.request(FILE, 96) { first = it }
        h.orchestrator.request(OTHER, 96) { second = it }
        h.orchestrator.request(third, 96) { thirdResult = it }
        assertEquals(3, h.pendingTaskCount())
        h.runNextTask()
        h.runNextTask()
        h.runNextTask()
        assertEquals("bitmap-$FILE", first)
        assertEquals("bitmap-$OTHER", second)
        assertEquals("bitmap-$third", thirdResult)
        assertEquals(3, h.orchestrator.cachedEntryCount())
        assertEquals(3, h.decoderCalls)

        // Duplicate requests for every image hit the cache: no new decode.
        var firstAgain: String? = null
        var secondAgain: String? = null
        var thirdAgain: String? = "unset"
        h.orchestrator.request(FILE, 96) { firstAgain = it }
        h.orchestrator.request(OTHER, 96) { secondAgain = it }
        h.orchestrator.request(third, 96) { thirdAgain = it }
        assertEquals("bitmap-$FILE", firstAgain)
        assertEquals("bitmap-$OTHER", secondAgain)
        assertEquals("bitmap-$third", thirdAgain)
        assertFalse(h.hasPendingTasks())
        assertEquals(3, h.decoderCalls)
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(FILE)
        )
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(OTHER)
        )
        assertEquals(
            ClipboardImagePreviewPolicy.PreviewState.READY,
            h.orchestrator.state(third)
        )
    }

    @Test
    fun activeFileNamesReportsOnlyInFlightOperations() {
        val h = Harness()
        assertTrue(h.orchestrator.activeFileNames().isEmpty())
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        h.decode = { _, _ ->
            entered.countDown()
            awaitLatch(release)
            "bitmap"
        }
        h.orchestrator.request(FILE, 96) { }
        val thread = h.startNextTask()
        awaitLatch(entered)
        assertEquals(setOf(FILE), h.orchestrator.activeFileNames())
        release.countDown()
        joinThread(thread)
        assertTrue(h.orchestrator.activeFileNames().isEmpty())
    }

    companion object {
        private const val FILE = "mozera_sample.png"
        private const val OTHER = "mozera_other.png"
    }
}
