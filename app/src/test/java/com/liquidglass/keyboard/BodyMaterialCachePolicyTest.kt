package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyMaterialCachePolicyTest {
    @Test
    fun rejectsReuseWhenRadiusDiffers() {
        assertFalse(
            BodyMaterialCachePolicy.canReuse(
                cachedRadiusDp = 16,
                cachedDark = true,
                requestedRadiusDp = 28,
                requestedDark = true
            )
        )
    }

    @Test
    fun rejectsReuseWhenDarkDiffers() {
        assertFalse(
            BodyMaterialCachePolicy.canReuse(
                cachedRadiusDp = 16,
                cachedDark = true,
                requestedRadiusDp = 16,
                requestedDark = false
            )
        )
    }

    @Test
    fun rejectsReuseWhenNothingCached() {
        assertFalse(
            BodyMaterialCachePolicy.canReuse(
                cachedRadiusDp = null,
                cachedDark = true,
                requestedRadiusDp = 16,
                requestedDark = true
            )
        )
    }

    @Test
    fun allowsReuseWhenBothMatch() {
        assertTrue(
            BodyMaterialCachePolicy.canReuse(
                cachedRadiusDp = 14,
                cachedDark = false,
                requestedRadiusDp = 14,
                requestedDark = false
            )
        )
    }

    @Test
    fun cacheKeyCombinesRadiusAndDark() {
        assertEquals(16 to true, BodyMaterialCachePolicy.key(16, true))
        assertEquals(28 to false, BodyMaterialCachePolicy.key(28, false))
        assertTrue(BodyMaterialCachePolicy.key(16, true) != BodyMaterialCachePolicy.key(28, true))
        assertTrue(BodyMaterialCachePolicy.key(16, true) != BodyMaterialCachePolicy.key(16, false))
    }
}
