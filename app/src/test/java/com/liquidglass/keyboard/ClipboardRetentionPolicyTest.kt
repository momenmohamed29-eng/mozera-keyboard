package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardRetentionPolicyTest {
    private val hour = ClipboardRetentionPolicy.MILLIS_PER_HOUR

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
    fun configuredTextRetentionIsUsed() {
        assertEquals(6, ClipboardRetentionPolicy.durationHours(ClipboardRetentionPolicy.Type.TEXT, 6))
        assertEquals(0, ClipboardRetentionPolicy.durationHours(ClipboardRetentionPolicy.Type.TEXT, 0))
    }

    @Test
    fun configuredImageRetentionIsUsed() {
        assertEquals(24, ClipboardRetentionPolicy.durationHours(ClipboardRetentionPolicy.Type.IMAGE, 24))
        assertEquals(720, ClipboardRetentionPolicy.durationHours(ClipboardRetentionPolicy.Type.IMAGE, 720))
    }

    @Test
    fun invalidRetentionSettingsFallBackToDefault() {
        assertEquals(72, ClipboardRetentionPolicy.sanitizeSettingHours(null, 72))
        assertEquals(72, ClipboardRetentionPolicy.sanitizeSettingHours(-1, 72))
        assertEquals(168, ClipboardRetentionPolicy.sanitizeSettingHours(-99, 168))
        assertEquals(72, ClipboardRetentionPolicy.sanitizeSettingHours(ClipboardRetentionPolicy.MAX_SETTING_HOURS + 1, 72))
        assertEquals(72, ClipboardRetentionPolicy.durationHours(ClipboardRetentionPolicy.Type.TEXT, Int.MAX_VALUE))
        assertEquals(72, ClipboardRetentionPolicy.durationHours(ClipboardRetentionPolicy.Type.TEXT, Int.MIN_VALUE))
        assertEquals(0, ClipboardRetentionPolicy.sanitizeSettingHours(0, 72))
        assertEquals(ClipboardRetentionPolicy.MAX_SETTING_HOURS, ClipboardRetentionPolicy.sanitizeSettingHours(ClipboardRetentionPolicy.MAX_SETTING_HOURS, 72))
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

    @Test
    fun zeroDurationKeepsOldEntriesAndMigratesLegacyTimestamp() {
        val now = 1000 * hour
        val old = ClipboardEntry("old", now - 999 * hour)
        val legacy = ClipboardEntry("legacy", 0L)
        val retained = ClipboardRetentionPolicy.retainEntries(listOf(old, legacy), now, 0)
        assertEquals(listOf("old", "legacy"), retained.map { it.text })
        assertEquals(now - 999 * hour, retained[0].copiedAtMs)
        assertEquals(now, retained[1].copiedAtMs)
    }

    @Test
    fun changingRetentionAffectsExistingStoredEntries() {
        val now = 10_000 * hour
        val entry = ClipboardEntry("existing", now - 5 * hour)
        assertEquals(1, ClipboardRetentionPolicy.retainEntries(listOf(entry), now, 5).size)
        assertTrue(ClipboardRetentionPolicy.retainEntries(listOf(entry), now, 4).isEmpty())
        assertTrue(ClipboardRetentionPolicy.retainEntries(listOf(entry), now, 1).isEmpty())
    }

    @Test
    fun exactBoundaryIsKeptAndOneMillisecondOlderIsExpired() {
        val now = 10_000 * hour
        val atCutoff = now - 5 * hour
        assertFalse(ClipboardRetentionPolicy.isExpired(atCutoff, now, 5))
        assertTrue(ClipboardRetentionPolicy.isExpired(atCutoff - 1, now, 5))
        assertEquals(1, ClipboardRetentionPolicy.retainEntries(listOf(ClipboardEntry("edge", atCutoff)), now, 5).size)
        assertTrue(ClipboardRetentionPolicy.retainEntries(listOf(ClipboardEntry("edge", atCutoff - 1)), now, 5).isEmpty())
    }

    @Test
    fun legacyMissingTimestampGetsNowAndIsNotRetainedForever() {
        val now = 100 * hour
        val retained = ClipboardRetentionPolicy.retainEntries(
            listOf(ClipboardEntry("legacy", 0L)),
            now,
            72
        )
        assertEquals(1, retained.size)
        assertEquals(now, retained[0].copiedAtMs)
        // At exactly 72 hours the boundary entry is still kept; after that it expires.
        assertEquals(1, ClipboardRetentionPolicy.retainEntries(retained, now + 72 * hour, 72).size)
        assertEquals(0, ClipboardRetentionPolicy.retainEntries(retained, now + 72 * hour + 1, 72).size)
    }

    @Test
    fun negativeTimestampIsTreatedAsLegacy() {
        val now = 100 * hour
        val retained = ClipboardRetentionPolicy.retainEntries(
            listOf(ClipboardEntry("negative", -500L)),
            now,
            72
        )
        assertEquals(now, retained.single().copiedAtMs)
    }

    @Test
    fun corruptFutureTimestampIsPinnedToNow() {
        val now = 100 * hour
        val retained = ClipboardRetentionPolicy.retainEntries(
            listOf(ClipboardEntry("future", Long.MAX_VALUE)),
            now,
            72
        )
        assertEquals(now, retained.single().copiedAtMs)
        assertEquals(0, ClipboardRetentionPolicy.retainEntries(retained, now + 73 * hour, 72).size)
    }

    @Test
    fun smallFutureClockSkewIsAccepted() {
        val now = 100 * hour
        val slightlyFuture = now + ClipboardRetentionPolicy.FUTURE_TOLERANCE_MS
        assertEquals(slightlyFuture, ClipboardRetentionPolicy.normalizeTimestamp(slightlyFuture, now))
        assertEquals(
            slightlyFuture,
            ClipboardRetentionPolicy.retainEntries(
                listOf(ClipboardEntry("skew", slightlyFuture)),
                now,
                72
            ).single().copiedAtMs
        )
    }

    @Test
    fun expirationMathNeverOverflows() {
        assertFalse(
            ClipboardRetentionPolicy.isExpired(
                1L,
                1_000L,
                ClipboardRetentionPolicy.MAX_SETTING_HOURS
            )
        )
        // Very large now with the longest supported duration is still safe.
        assertTrue(
            ClipboardRetentionPolicy.isExpired(
                1L,
                Long.MAX_VALUE - 1,
                ClipboardRetentionPolicy.MAX_SETTING_HOURS
            )
        )
        // Future timestamp normalization handles the Long upper bound safely.
        assertEquals(
            Long.MAX_VALUE,
            ClipboardRetentionPolicy.normalizeTimestamp(Long.MAX_VALUE, Long.MAX_VALUE - 1)
        )
        assertEquals(
            1_000L,
            ClipboardRetentionPolicy.normalizeTimestamp(Long.MAX_VALUE, 1_000L)
        )
    }
}
