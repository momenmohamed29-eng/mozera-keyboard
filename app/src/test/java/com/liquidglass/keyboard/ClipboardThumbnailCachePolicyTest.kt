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
}
