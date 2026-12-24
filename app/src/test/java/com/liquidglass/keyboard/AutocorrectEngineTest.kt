package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutocorrectEngineTest {
    @Test
    fun correctsUniqueAdjacentTransposition() {
        assertEquals("the", AutocorrectEngine.correction("teh", listOf("the", "then"), false))
    }

    @Test
    fun doesNotCorrectEmailOrNumberLikeTokens() {
        assertNull(AutocorrectEngine.correction("momen.mail", listOf("moment", "moral"), false))
        assertNull(AutocorrectEngine.correction("12345678", listOf("1234567"), false))
    }

    @Test
    fun leavesAmbiguousCorrectionsAlone() {
        assertNull(AutocorrectEngine.correction("form", listOf("farm", "firm"), false))
    }

    @Test
    fun correctsCommonAllahMisspellingWithoutChangingTheCorrectWord() {
        assertEquals("الله", AutocorrectEngine.correction("اللة", listOf("الله"), true))
        assertNull(AutocorrectEngine.correction("الله", listOf("الله"), true))
    }

    @Test
    fun normalizesKnownArabicHamzaForms() {
        assertEquals("أحمد", ArabicHamzaNormalizer.normalizeWord("احمد"))
        assertEquals("إبراهيم", ArabicHamzaNormalizer.normalizeWord("ابراهيم"))
        assertEquals("إلى", ArabicHamzaNormalizer.normalizeWord("الى"))
    }

    @Test
    fun preservesAllahAndAmbiguousArabicForms() {
        assertEquals("الله", ArabicHamzaNormalizer.normalizeWord("الله"))
        assertEquals("ان", ArabicHamzaNormalizer.normalizeWord("ان"))
    }

    @Test
    fun doesNotNormalizeIdentifiers() {
        assertEquals("ahmed@example.com", ArabicHamzaNormalizer.normalizeWord("ahmed@example.com"))
    }

    @Test
    fun arabicConfusionWeightFindsAktharForAhtr() {
        // User bug H: typing «اطتر» must reach «أكثر».
        val candidates = listOf("أكثر", "أحمد", "كتاب", "اخر")
        val shown = AutocorrectEngine.correctionCandidates("اطتر", candidates, true, limit = 2)
        assertTrue(shown.contains("أكثر"))
        assertEquals("أكثر", AutocorrectEngine.correction("اطتر", candidates, true))
    }

    @Test
    fun arabicConfusionWeightStillRejectsAmbiguousWords() {
        // A valid word that only matches distractors at equal cost stays alone.
        assertNull(AutocorrectEngine.correction("صباح", listOf("صباح"), true))
    }

    @Test
    fun arabicKeyboardNeighbourTypoIsFound() {
        assertEquals("كتاب", AutocorrectEngine.correction("كطاب", listOf("كتاب", "حساب"), true))
    }
}
