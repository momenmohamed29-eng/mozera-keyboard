package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardImageHashPolicyTest {
    private fun state(images: Set<String>, bindings: Map<String, String>) =
        ClipboardImageHashPolicy.ImageHashState(
            images,
            bindings,
            ClipboardImageHashPolicy.activeHashes(images, bindings)
        )

    @Test
    fun deletedImageCanBeImportedAgain() {
        val key = ClipboardImagePolicy.dedupeKey(100L, "abc")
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
        val key = ClipboardImagePolicy.dedupeKey(100L, "abc")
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
    fun interruptedCleanupIsRecoveredSafely() {
        val staleKey = ClipboardImagePolicy.dedupeKey(100L, "aaa")
        val liveKey = ClipboardImagePolicy.dedupeKey(200L, "bbb")
        // Crash after prefs commit but before deleting the evicted file, and
        // another crash where an image disappeared from disk without prefs
        // being updated.
        val reconciled = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("gone.png", "live.png"),
            existingFiles = setOf("live.png", "orphan.png", "mozera_1.tmp"),
            storedBindings = mapOf("gone.png" to staleKey, "live.png" to liveKey)
        )
        assertEquals(setOf("live.png"), reconciled.images)
        assertEquals(mapOf("live.png" to liveKey), reconciled.bindings)
        assertEquals(setOf(liveKey), reconciled.hashes)
        assertFalse(staleKey in reconciled.hashes)
        assertFalse(ClipboardImageHashPolicy.isDuplicate(staleKey, reconciled))
        assertEquals(setOf("orphan.png", "mozera_1.tmp"), reconciled.orphanFiles)
    }

    @Test
    fun interruptedPersistenceRecomputesMissingBindingAndDropsUnreadableImage() {
        val computedKey = ClipboardImagePolicy.dedupeKey(300L, "ccc")
        val reconciled = ClipboardImageHashPolicy.reconcile(
            storedImages = setOf("legacy.png", "broken.png"),
            existingFiles = setOf("legacy.png", "broken.png"),
            storedBindings = mapOf("broken.png" to ""),
            computedHashes = mapOf("legacy.png" to computedKey)
        )
        assertEquals(setOf("legacy.png"), reconciled.images)
        assertEquals(setOf(computedKey), reconciled.hashes)
        assertTrue(reconciled.orphanFiles.contains("broken.png"))

        // Malformed binding entries never create phantom hashes.
        val parsed = ClipboardImageHashPolicy.parseBindings(
            setOf("garbage", "bad|", "|key", "good.png|100:abc")
        )
        assertEquals(mapOf("good.png" to "100:abc"), parsed)
    }

    @Test
    fun repeatedImportAttemptsAfterDeduplicationStaySingleEntry() {
        val key = ClipboardImagePolicy.dedupeKey(100L, "abc")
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
