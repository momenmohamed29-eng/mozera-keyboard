package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardRetentionPolicyTest {
    @Test
    fun typeOfImage() {
        assertEquals(ClipboardRetentionPolicy.Type.IMAGE, ClipboardRetentionPolicy.typeOf("image/png"))
    }

    @Test
    fun typeOfText() {
        assertEquals(ClipboardRetentionPolicy.Type.TEXT, ClipboardRetentionPolicy.typeOf("text/plain"))
        assertEquals(ClipboardRetentionPolicy.Type.TEXT, ClipboardRetentionPolicy.typeOf(null))
    }

    @Test
    fun typeOfOther() {
        assertEquals(ClipboardRetentionPolicy.Type.OTHER, ClipboardRetentionPolicy.typeOf("application/octet-stream"))
    }

    @Test
    fun defaultDurations() {
        assertEquals(72, ClipboardRetentionPolicy.defaultDurationHours(ClipboardRetentionPolicy.Type.TEXT))
        assertEquals(168, ClipboardRetentionPolicy.defaultDurationHours(ClipboardRetentionPolicy.Type.IMAGE))
        assertEquals(24, ClipboardRetentionPolicy.defaultDurationHours(ClipboardRetentionPolicy.Type.OTHER))
    }

    @Test
    fun overrideDuration() {
        assertEquals(10, ClipboardRetentionPolicy.durationHours(ClipboardRetentionPolicy.Type.TEXT, 10))
        assertEquals(72, ClipboardRetentionPolicy.durationHours(ClipboardRetentionPolicy.Type.TEXT, null))
        assertEquals(72, ClipboardRetentionPolicy.durationHours(ClipboardRetentionPolicy.Type.TEXT, -1))
    }

    @Test
    fun expiredWhenOlderThanCutoff() {
        val now = 1_000_000L
        val oneHourMs = 60L * 60L * 1000L
        assertTrue(ClipboardRetentionPolicy.isExpired(now - 10 * oneHourMs, now, 5))
    }

    @Test
    fun notExpiredWhenRecent() {
        val now = 1_000_000L
        assertFalse(ClipboardRetentionPolicy.isExpired(now - 1000L, now, 5))
    }

    @Test
    fun zeroDurationNeverExpires() {
        val now = 1_000_000L
        assertFalse(ClipboardRetentionPolicy.isExpired(0L, now, 0))
    }
}
