package com.liquidglass.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningEligibilityPolicyTest {
    @Test
    fun masterOffBlocksAllAutomaticLearning() {
        assertFalse(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = false,
                personalDataEnabled = true,
                sensitiveEditor = false,
                noPersonalizedLearning = false,
                origin = LearningOrigin.TYPED,
                category = LearningCategory.WORD
            )
        )
    }

    @Test
    fun personalDataOffBlocksEmailAndPhone() {
        assertFalse(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = true,
                personalDataEnabled = false,
                sensitiveEditor = false,
                noPersonalizedLearning = false,
                origin = LearningOrigin.TYPED,
                category = LearningCategory.EMAIL
            )
        )
        assertTrue(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = true,
                personalDataEnabled = false,
                sensitiveEditor = false,
                noPersonalizedLearning = false,
                origin = LearningOrigin.TYPED,
                category = LearningCategory.WORD
            )
        )
    }

    @Test
    fun sensitiveEditorAndNoPersonalizedFlagBlockAll() {
        assertFalse(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = true,
                personalDataEnabled = true,
                sensitiveEditor = true,
                noPersonalizedLearning = false,
                origin = LearningOrigin.TYPED,
                category = LearningCategory.WORD
            )
        )
        assertFalse(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = true,
                personalDataEnabled = true,
                sensitiveEditor = false,
                noPersonalizedLearning = true,
                origin = LearningOrigin.TYPED,
                category = LearningCategory.WORD
            )
        )
    }

    @Test
    fun clipboardPasteIsNeverLearned() {
        assertFalse(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = true,
                personalDataEnabled = true,
                sensitiveEditor = false,
                noPersonalizedLearning = false,
                origin = LearningOrigin.CLIPBOARD_PASTE,
                category = LearningCategory.WORD
            )
        )
    }

    @Test
    fun manualIsBlockedInSensitiveEditor() {
        assertFalse(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = false,
                personalDataEnabled = false,
                sensitiveEditor = true,
                noPersonalizedLearning = false,
                origin = LearningOrigin.MANUAL,
                category = LearningCategory.WORD
            )
        )
        assertFalse(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = true,
                personalDataEnabled = true,
                sensitiveEditor = false,
                noPersonalizedLearning = true,
                origin = LearningOrigin.MANUAL,
                category = LearningCategory.WORD
            )
        )
    }

    @Test
    fun manualAllowedWhenEditorSafe() {
        assertTrue(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = false,
                personalDataEnabled = false,
                sensitiveEditor = false,
                noPersonalizedLearning = false,
                origin = LearningOrigin.MANUAL,
                category = LearningCategory.WORD
            )
        )
    }

    @Test
    fun voiceFinalIsLearnedWhenMasterOn() {
        assertTrue(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = true,
                personalDataEnabled = true,
                sensitiveEditor = false,
                noPersonalizedLearning = false,
                origin = LearningOrigin.VOICE,
                category = LearningCategory.WORD
            )
        )
        assertFalse(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = false,
                personalDataEnabled = true,
                sensitiveEditor = false,
                noPersonalizedLearning = false,
                origin = LearningOrigin.VOICE,
                category = LearningCategory.WORD
            )
        )
    }

    @Test
    fun systemAndToolbarPasteNeverLearned() {
        assertFalse(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = true, personalDataEnabled = true,
                sensitiveEditor = false, noPersonalizedLearning = false,
                origin = LearningOrigin.SYSTEM_PASTE, category = LearningCategory.WORD
            )
        )
        assertFalse(
            LearningEligibilityPolicy.canLearn(
                masterEnabled = true, personalDataEnabled = true,
                sensitiveEditor = false, noPersonalizedLearning = false,
                origin = LearningOrigin.TOOLBAR_PASTE, category = LearningCategory.WORD
            )
        )
    }
}