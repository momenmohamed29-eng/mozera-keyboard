package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardThumbnailCachePolicyTest {
    @Test
    fun cacheKeyIncludesNameSizeAndModifiedTime() {
        assertEquals("a.png:10:5", ClipboardThumbnailCachePolicy.key("a.png", 10, 5))
    }

    @Test
    fun cacheKeyIncludesContentHashWhenProvided() {
        assertEquals("a.png:10:5:abc", ClipboardThumbnailCachePolicy.key("a.png", 10, 5, "abc"))
        assertFalse(
            ClipboardThumbnailCachePolicy.key("a.png", 10, 5, "abc") ==
                ClipboardThumbnailCachePolicy.key("a.png", 10, 5, "def")
        )
    }

    @Test
    fun contentHashDisambiguatesMetadataCollision() {
        // Same name/size/mtime but different content must not share a key.
        val k1 = ClipboardThumbnailCachePolicy.key("a.png", 10, 5, "hash1")
        val k2 = ClipboardThumbnailCachePolicy.key("a.png", 10, 5, "hash2")
        assertFalse(k1 == k2)
    }

    @Test
    fun rejectsReuseWhenSizeDiffers() {
        assertFalse(
            ClipboardThumbnailCachePolicy.canReuse(
                cachedFileName = "a.png",
                cachedSizeBytes = 10,
                cachedLastModifiedMs = 5,
                requestedFileName = "a.png",
                requestedSizeBytes = 11,
                requestedLastModifiedMs = 5
            )
        )
    }

    @Test
    fun rejectsReuseWhenModifiedTimeDiffers() {
        assertFalse(
            ClipboardThumbnailCachePolicy.canReuse(
                cachedFileName = "a.png",
                cachedSizeBytes = 10,
                cachedLastModifiedMs = 5,
                requestedFileName = "a.png",
                requestedSizeBytes = 10,
                requestedLastModifiedMs = 6
            )
        )
    }

    @Test
    fun rejectsReuseWhenNameDiffers() {
        assertFalse(
            ClipboardThumbnailCachePolicy.canReuse(
                cachedFileName = "a.png",
                cachedSizeBytes = 10,
                cachedLastModifiedMs = 5,
                requestedFileName = "b.png",
                requestedSizeBytes = 10,
                requestedLastModifiedMs = 5
            )
        )
    }

    @Test
    fun rejectsReuseWhenContentHashDiffers() {
        assertFalse(
            ClipboardThumbnailCachePolicy.canReuse(
                cachedFileName = "a.png",
                cachedSizeBytes = 10,
                cachedLastModifiedMs = 5,
                requestedFileName = "a.png",
                requestedSizeBytes = 10,
                requestedLastModifiedMs = 5,
                cachedContentHash = "hash1",
                requestedContentHash = "hash2"
            )
        )
    }

    @Test
    fun allowsReuseWhenAllMatch() {
        assertTrue(
            ClipboardThumbnailCachePolicy.canReuse(
                cachedFileName = "a.png",
                cachedSizeBytes = 10,
                cachedLastModifiedMs = 5,
                requestedFileName = "a.png",
                requestedSizeBytes = 10,
                requestedLastModifiedMs = 5
            )
        )
    }

    @Test
    fun allowsReuseWhenHashesBothNull() {
        assertTrue(
            ClipboardThumbnailCachePolicy.canReuse(
                cachedFileName = "a.png",
                cachedSizeBytes = 10,
                cachedLastModifiedMs = 5,
                requestedFileName = "a.png",
                requestedSizeBytes = 10,
                requestedLastModifiedMs = 5,
                cachedContentHash = null,
                requestedContentHash = null
            )
        )
    }

    @Test
    fun allowsReuseWhenOnlyOneHashPresent() {
        assertTrue(
            ClipboardThumbnailCachePolicy.canReuse(
                cachedFileName = "a.png",
                cachedSizeBytes = 10,
                cachedLastModifiedMs = 5,
                requestedFileName = "a.png",
                requestedSizeBytes = 10,
                requestedLastModifiedMs = 5,
                cachedContentHash = "hash1",
                requestedContentHash = null
            )
        )
    }

    @Test
    fun staleTileTagDetected() {
        assertTrue(ClipboardThumbnailCachePolicy.isStaleTileTag("old.png", "new.png"))
        assertFalse(ClipboardThumbnailCachePolicy.isStaleTileTag("a.png", "a.png"))
    }
}