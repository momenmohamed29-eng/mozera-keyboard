package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyMaterialCachePolicyTest {
    @Test
    fun rejectsReuseWhenRadiusDiffers() {
        assertFalse(
            KeyMaterialCachePolicy.canReuse(
                cachedRadiusDp = 12,
                cachedLifted = false,
                requestedRadiusDp = 16,
                requestedLifted = false
            )
        )
    }

    @Test
    fun rejectsReuseWhenLiftedDiffers() {
        assertFalse(
            KeyMaterialCachePolicy.canReuse(
                cachedRadiusDp = 12,
                cachedLifted = false,
                requestedRadiusDp = 12,
                requestedLifted = true
            )
        )
    }

    @Test
    fun rejectsReuseWhenNothingCached() {
        assertFalse(
            KeyMaterialCachePolicy.canReuse(
                cachedRadiusDp = null,
                cachedLifted = false,
                requestedRadiusDp = 12,
                requestedLifted = false
            )
        )
    }

    @Test
    fun allowsReuseWhenBothMatch() {
        assertTrue(
            KeyMaterialCachePolicy.canReuse(
                cachedRadiusDp = 16,
                cachedLifted = true,
                requestedRadiusDp = 16,
                requestedLifted = true
            )
        )
    }

    @Test
    fun cacheKeyCombinesRadiusAndLifted() {
        assertEquals(12 to false, KeyMaterialCachePolicy.key(12, false))
        assertEquals(16 to true, KeyMaterialCachePolicy.key(16, true))
        // Distinct radii must not collapse onto the same key.
        assertTrue(KeyMaterialCachePolicy.key(12, false) != KeyMaterialCachePolicy.key(16, false))
        // Distinct lift states must not collapse onto the same key.
        assertTrue(KeyMaterialCachePolicy.key(12, false) != KeyMaterialCachePolicy.key(12, true))
    }
}
