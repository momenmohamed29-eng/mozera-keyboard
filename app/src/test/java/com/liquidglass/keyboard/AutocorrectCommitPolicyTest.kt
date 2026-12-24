package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutocorrectCommitPolicyTest {
    @Test
    fun appliesCorrectionOnlyWhenWordStillMatchesAndDiffers() {
        assertTrue(AutocorrectCommitPolicy.shouldApplyCorrection("the", "teh", true))
        assertFalse(AutocorrectCommitPolicy.shouldApplyCorrection("the", "teh", false))
        assertFalse(AutocorrectCommitPolicy.shouldApplyCorrection(null, "teh", true))
        assertFalse(AutocorrectCommitPolicy.shouldApplyCorrection("", "teh", true))
        assertFalse(AutocorrectCommitPolicy.shouldApplyCorrection("teh", "teh", true))
    }

    @Test
    fun doesNotCachePrefetchWhenDictionaryNotReady() {
        assertFalse(AutocorrectCommitPolicy.shouldCachePrefetch(false))
        assertTrue(AutocorrectCommitPolicy.shouldCachePrefetch(true))
    }

    @Test
    fun restoresOriginalWordOnCommitFailure() {
        assertEquals("teh ", AutocorrectCommitPolicy.restoreTextOnCommitFailure("teh", " "))
    }
}