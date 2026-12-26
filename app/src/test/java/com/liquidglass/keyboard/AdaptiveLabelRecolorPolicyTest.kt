package com.liquidglass.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLabelRecolorPolicyTest {
    @Test
    fun realContentImageKeepsItsOwnColours() {
        // A clipboard thumbnail marked with keepOwnColors must never receive
        // the SRC_IN adaptive label filter (it would become a solid block).
        assertFalse(
            AdaptiveLabelRecolorPolicy.shouldApplyLabelFilter(
                isImageView = true,
                keepOwnColors = true
            )
        )
    }

    @Test
    fun decorativeIconReceivesAdaptiveLabelFilter() {
        assertTrue(
            AdaptiveLabelRecolorPolicy.shouldApplyLabelFilter(
                isImageView = true,
                keepOwnColors = false
            )
        )
    }

    @Test
    fun nonImageViewIsNeverHandledByTheImageFilterRule() {
        assertFalse(
            AdaptiveLabelRecolorPolicy.shouldApplyLabelFilter(
                isImageView = false,
                keepOwnColors = false
            )
        )
        assertFalse(
            AdaptiveLabelRecolorPolicy.shouldApplyLabelFilter(
                isImageView = false,
                keepOwnColors = true
            )
        )
    }
}
