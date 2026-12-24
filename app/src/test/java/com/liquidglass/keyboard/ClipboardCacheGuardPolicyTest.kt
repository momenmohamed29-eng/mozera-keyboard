package com.liquidglass.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardCacheGuardPolicyTest {
    @Test
    fun staleRequestIdIsDetected() {
        assertTrue(ClipboardCacheGuardPolicy.isStale(1, 2))
        assertFalse(ClipboardCacheGuardPolicy.isStale(2, 2))
    }

    @Test
    fun loadWritesOnlyWhenCacheEmpty() {
        assertTrue(ClipboardCacheGuardPolicy.shouldWriteCacheOnLoad(null))
        assertFalse(ClipboardCacheGuardPolicy.shouldWriteCacheOnLoad(listOf("a")))
    }
}