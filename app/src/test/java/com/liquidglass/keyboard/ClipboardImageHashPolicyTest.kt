package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardImageHashPolicyTest {
    private fun hex(seed: Char): String = seed.toString().repeat(64)

    private fun key(size: Long, seed: Char): String = ClipboardImagePolicy.dedupeKey(size, hex(seed))

    private fun state(images: Set<String>, bindings: Map<String, String>) =
        ClipboardImageHashPolicy.ImageHashState(
            images,
            bindings,
            ClipboardImageHashPolicy.activeHashes(images, bindings)
        )

    @Test
    fun deletedImageCanBeImportedAgain() {
        val key = key(100L, 'a')
        // Import once.
        val imported = ClipboardImageHashPolicy.add(emptySet(), emptyMap(), "mozera_1.png", key)
        assertTrue(ClipboardImageHashPolicy.isDuplicate(key, imported))
        assertEquals(setOf(key), imported.hashes)

        // Delete: the hash must be removed with the last retained reference.
        val afterDelete = ClipboardImageHashPolicy.remove(imported, setOf("mozera_1.png"))
        assertFalse(ClipboardImageHashPolicy.isDuplicate(key, afterDelete))
        assertTrue(afterDelete.hashes.isEmpty())
        assertTrue(afterDelete.images.isEmpty())
        assertTrue(afterDelete.bindings.isEmpty())

        // The same content can be imported again.
        val reimported = ClipboardImageHashPolicy.add(
            afterDelete.images, afterDelete.bindings, "mozera_2.png", key
        )
        assertEquals(setOf("mozera_2.png"), reimported.images)
        assertTrue(ClipboardImageHashPolicy.isDuplicate(key, reimported))
    }

    @Test
    fun evictionCleansRemovedHashAndKeepsOthers() {
        var images = emptySet<String>()
        var bindings = emptyMap<String, String>()
        val keys = mutableMapOf<String, String>()
        for (i in 1..51) {
            val name = "mozera_%03d.png".format(i)
            val key = ClipboardImagePolicy.dedupeKey(100L + i, "%064x".format(i))
            keys[name] = key
            val added = ClipboardImageHashPolicy.add(images, bindings, name, key)
            images = added.images
            bindings = added.bindings
        }
        val full = state(images, bindings)
        assertEquals(51, full.hashes.size)
        val evicted = ClipboardImageHashPolicy.evictionTargets(full.images, emptySet())
        assertEquals(setOf("mozera_001.png"), evicted)

        val after = ClipboardImageHashPolicy.remove(full, evicted)
        assertEquals(50, after.images.size)
        assertEquals(50, after.bindings.size)
        assertEquals(50, after.hashes.size)
        assertFalse(keys.getValue("mozera_001.png") in after.hashes)
        assertTrue(keys.getValue("mozera_002.png") in after.hashes)
        assertFalse(ClipboardImageHashPolicy.isDuplicate(keys.getValue("mozera_001.png"), after))
    }

    @Test
    fun sharedHashIsRemovedOnlyWithItsLastRetainedImage() {
        val key = key(100L, 'a')
        val bindings = mapOf("a.png" to key, "b.png" to key)
        val shared = state(setOf("a.png", "b.png"), bindings)
        assertEquals(setOf(key), shared.hashes)

        // Bindings survive a persistence round trip, including duplicates.
        val encoded = ClipboardImageHashPolicy.encodeBindings(bindings)
        assertEquals(bindings, ClipboardImageHashPolicy.parseBindings(encoded))

        val afterOne = ClipboardImageHashPolicy.remove(shared, setOf("a.png"))
        assertEquals(setOf("b.png"), afterOne.images)
        assertTrue(key in afterOne.hashes)
        assertTrue(ClipboardImageHashPolicy.isDuplicate(key, afterOne))

        val afterBoth = ClipboardImageHashPolicy.remove(afterOne, setOf("b.png"))
        assertTrue(afterBoth.hashes.isEmpty())
        assertFalse(ClipboardImageHashPolicy.isDuplicate(key, afterBoth))
    }

    @Test
    fun existingCorrectBindingIsPreserved() {
        val actual = key(200L, 'b')
        val reconciled = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("live.png"),
            existingFiles = setOf("live.png"),
            actualHashes = mapOf("live.png" to actual)
        )
        assertEquals(setOf("live.png"), reconciled.images)
        assertEquals(mapOf("live.png" to actual), reconciled.bindings)
        assertEquals(setOf(actual), reconciled.hashes)
        assertTrue(reconciled.orphanFiles.isEmpty())
        assertTrue(ClipboardImageHashPolicy.isDuplicate(actual, reconciled))
    }

    @Test
    fun staleHashBindingIsRepairedFromActualFileHash() {
        val stale = key(100L, 'a')
        val actual = key(100L, 'b')
        // Persisted state still carries the old binding entry; reconcile only
        // accepts hashes recomputed from the real retained file.
        val persistedBindings = ClipboardImageHashPolicy.parseBindings(
            ClipboardImageHashPolicy.encodeBindings(mapOf("photo.png" to stale))
        )
        assertEquals(mapOf("photo.png" to stale), persistedBindings)
        val reconciled = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("photo.png"),
            existingFiles = setOf("photo.png"),
            actualHashes = mapOf("photo.png" to actual)
        )
        assertEquals(mapOf("photo.png" to actual), reconciled.bindings)
        assertEquals(setOf(actual), reconciled.hashes)
        assertFalse(stale in reconciled.hashes)
        assertFalse(ClipboardImageHashPolicy.isDuplicate(stale, reconciled))
        assertTrue(ClipboardImageHashPolicy.isDuplicate(actual, reconciled))
    }

    @Test
    fun bindingWithIncorrectFileSizeIsReplaced() {
        // Same SHA-256 but the persisted key claimed a different file size.
        val wrongSize = ClipboardImagePolicy.dedupeKey(999L, hex('c'))
        val actual = ClipboardImagePolicy.dedupeKey(321L, hex('c'))
        assertTrue(wrongSize != actual)
        val reconciled = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("sized.png"),
            existingFiles = setOf("sized.png"),
            actualHashes = mapOf("sized.png" to actual)
        )
        assertEquals(setOf(actual), reconciled.hashes)
        assertFalse(wrongSize in reconciled.hashes)
        assertEquals(mapOf("sized.png" to actual), reconciled.bindings)
    }

    @Test
    fun modifiedFileWithUnchangedFilenameGetsNewHashAndOldKeyIsImportable() {
        val oldKey = key(100L, 'a')
        val newKey = key(120L, 'd')
        val first = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("same_name.png"),
            existingFiles = setOf("same_name.png"),
            actualHashes = mapOf("same_name.png" to oldKey)
        )
        assertEquals(setOf(oldKey), first.hashes)

        // File content changed but kept the same filename.
        val second = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("same_name.png"),
            existingFiles = setOf("same_name.png"),
            actualHashes = mapOf("same_name.png" to newKey)
        )
        assertEquals(setOf(newKey), second.hashes)
        assertFalse(oldKey in second.hashes)
        assertTrue(ClipboardImageHashPolicy.isDuplicate(newKey, second))
        assertFalse(ClipboardImageHashPolicy.isDuplicate(oldKey, second))
    }

    @Test
    fun missingRetainedFileIsDroppedWithItsHash() {
        val goneKey = key(100L, 'a')
        val liveKey = key(200L, 'b')
        val reconciled = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("gone.png", "live.png"),
            existingFiles = setOf("live.png", "orphan.png", "mozera_1.tmp"),
            actualHashes = mapOf("gone.png" to goneKey, "live.png" to liveKey)
        )
        assertEquals(setOf("live.png"), reconciled.images)
        assertEquals(mapOf("live.png" to liveKey), reconciled.bindings)
        assertEquals(setOf(liveKey), reconciled.hashes)
        assertFalse(goneKey in reconciled.hashes)
        assertFalse(ClipboardImageHashPolicy.isDuplicate(goneKey, reconciled))
        // Missing file is not on disk, so only real orphan files are reported.
        assertEquals(setOf("orphan.png", "mozera_1.tmp"), reconciled.orphanFiles)
    }

    @Test
    fun twoRetainedFilesSharingContentHashKeepSharedKey() {
        val sharedKey = key(100L, 'e')
        val reconciled = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("copy_a.png", "copy_b.png"),
            existingFiles = setOf("copy_a.png", "copy_b.png"),
            actualHashes = mapOf("copy_a.png" to sharedKey, "copy_b.png" to sharedKey)
        )
        assertEquals(setOf("copy_a.png", "copy_b.png"), reconciled.images)
        assertEquals(2, reconciled.bindings.size)
        assertEquals(setOf(sharedKey), reconciled.hashes)
        assertTrue(ClipboardImageHashPolicy.isDuplicate(sharedKey, reconciled))

        val afterOne = ClipboardImageHashPolicy.remove(reconciled.asState(), setOf("copy_a.png"))
        assertEquals(setOf("copy_b.png"), afterOne.images)
        assertTrue(sharedKey in afterOne.hashes)
        assertTrue(ClipboardImageHashPolicy.isDuplicate(sharedKey, afterOne))

        val afterBoth = ClipboardImageHashPolicy.remove(afterOne, setOf("copy_b.png"))
        assertTrue(afterBoth.hashes.isEmpty())
        assertFalse(ClipboardImageHashPolicy.isDuplicate(sharedKey, afterBoth))
    }

    @Test
    fun repeatedReconciliationIsIdempotent() {
        val keyA = key(100L, 'a')
        val keyB = key(200L, 'b')
        val stored = setOf("a.png", "b.png", "missing.png")
        val existing = setOf("a.png", "b.png", "orphan.png")
        val actual = mapOf("a.png" to keyA, "b.png" to keyB)
        val first = ClipboardImageHashPolicy.reconcile(stored, existing, actual)

        // Re-run with the exact state that the first run persisted.
        val second = ClipboardImageHashPolicy.reconcile(first.images, existing, actual)
        assertEquals(first, second)
        // Bindings round-trip through persistence unchanged.
        assertEquals(
            first.bindings,
            ClipboardImageHashPolicy.parseBindings(ClipboardImageHashPolicy.encodeBindings(first.bindings))
        )
        // Third run with the persisted bindings as stored names also matches.
        val third = ClipboardImageHashPolicy.reconcile(second.images, existing, actual)
        assertEquals(first, third)
    }

    @Test
    fun interruptedCleanupAndRecoveryHandlesStaleBindingsAndOrphans() {
        val staleKey = key(100L, 'a')
        val liveKey = key(200L, 'b')
        val reconciled = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("gone.png", "live.png"),
            existingFiles = setOf("live.png", "orphan.png", "mozera_1.tmp"),
            actualHashes = mapOf("gone.png" to staleKey, "live.png" to liveKey)
        )
        assertEquals(setOf("live.png"), reconciled.images)
        assertEquals(setOf(liveKey), reconciled.hashes)
        assertEquals(setOf("orphan.png", "mozera_1.tmp"), reconciled.orphanFiles)

        // After orphan deletion and a second reconcile, nothing changes.
        val afterCleanup = ClipboardImageHashPolicy.reconcile(
            reconciled.images,
            setOf("live.png"),
            mapOf("live.png" to liveKey)
        )
        assertEquals(setOf("live.png"), afterCleanup.images)
        assertEquals(setOf(liveKey), afterCleanup.hashes)
        assertTrue(afterCleanup.orphanFiles.isEmpty())

        // Deleted image content is importable again after reconciliation.
        val imported = ClipboardImageHashPolicy.add(
            afterCleanup.images, afterCleanup.bindings, "new.png", staleKey
        )
        assertTrue(ClipboardImageHashPolicy.isDuplicate(staleKey, imported))
    }

    @Test
    fun unreadableOrMalformedActualHashDropsImageSafely() {
        val validKey = key(300L, 'c')
        val reconciled = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("legacy.png", "broken.png", "garbage.png"),
            existingFiles = setOf("legacy.png", "broken.png", "garbage.png"),
            actualHashes = mapOf(
                "legacy.png" to validKey,
                // broken.png unreadable: missing actual hash
                "garbage.png" to "not-a-valid-key"
            )
        )
        assertEquals(setOf("legacy.png"), reconciled.images)
        assertEquals(setOf(validKey), reconciled.hashes)
        assertTrue(reconciled.orphanFiles.contains("broken.png"))
        assertTrue(reconciled.orphanFiles.contains("garbage.png"))

        // Malformed binding entries never create phantom hashes.
        val parsed = ClipboardImageHashPolicy.parseBindings(
            setOf("garbage", "bad|", "|key", "good.png|100:abc")
        )
        assertEquals(mapOf("good.png" to "100:abc"), parsed)
        assertFalse(ClipboardImageHashPolicy.isValidDedupeKey("100:abc"))
        assertTrue(ClipboardImageHashPolicy.isValidDedupeKey(validKey))
        assertFalse(ClipboardImageHashPolicy.isValidDedupeKey("0:${hex('a')}"))
        assertFalse(ClipboardImageHashPolicy.isValidDedupeKey("100:${"A".repeat(64)}"))
    }

    @Test
    fun repeatedImportAttemptsAfterDeduplicationStaySingleEntry() {
        val key = key(100L, 'a')
        val first = ClipboardImageHashPolicy.add(emptySet(), emptyMap(), "a.png", key)
        var images = first.images
        var bindings = first.bindings
        repeat(3) {
            if (!ClipboardImageHashPolicy.isDuplicate(key, state(images, bindings))) {
                val added = ClipboardImageHashPolicy.add(images, bindings, "attempt_$it.png", key)
                images = added.images
                bindings = added.bindings
            }
        }
        assertEquals(setOf("a.png"), images)
        assertEquals(1, bindings.size)
        assertEquals(setOf(key), state(images, bindings).hashes)
    }

    @Test
    fun evictionTargetsNeverRemovePinnedOrProtectedNewImage() {
        val images = (1..6).map { "img_$it.png" }.toSet()
        val targets = ClipboardImageHashPolicy.evictionTargets(
            images,
            pinned = setOf("img_1.png"),
            cap = 4,
            protectedNames = setOf("img_2.png")
        )
        // Excess = 2; unpinned/protected candidates start at img_3.png.
        assertEquals(setOf("img_3.png", "img_4.png"), targets)
    }
}
