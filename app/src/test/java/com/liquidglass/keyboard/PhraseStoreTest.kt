package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhraseStoreTest {
    @Test
    fun curatedCollectionsAreLargeInBothLanguages() {
        assertTrue(PhraseStore.size(true) >= 120)
        assertTrue(PhraseStore.size(false) >= 120)
    }

    @Test
    fun arabicPartialFirstWordOffersPhrase() {
        val matches = PhraseStore.suggest("انا اقول السلا", true)
        assertTrue(matches.any { it.text == "السلام عليكم" })
    }

    @Test
    fun arabicTwoTypedWordsOfferCompletePhrase() {
        val matches = PhraseStore.suggest("ازيك عامل ا", true)
        assertTrue(matches.isNotEmpty())
        assertEquals("ازيك عامل ايه؟", matches.first().text)
        assertEquals("ازيك عامل ا".length, matches.first().replaceLength)
    }

    @Test
    fun userExamplesAreAvailable() {
        assertTrue(PhraseStore.all(true).contains("ازيك عامل ايه؟"))
        assertTrue(PhraseStore.all(true).contains("إيه الأخبار؟"))
        assertTrue(PhraseStore.all(true).contains("السلام عليكم ورحمة الله وبركاته"))
        assertTrue(PhraseStore.all(true).contains("لا إله إلا الله"))
        assertTrue(PhraseStore.all(true).contains("صلى الله على سيدنا محمد"))
        assertTrue(PhraseStore.all(true).contains("صلي على النبي"))
        assertTrue(PhraseStore.all(true).contains("كل سنة وأنت طيب"))
        assertTrue(PhraseStore.all(true).contains("ربنا يوفقك"))
        assertTrue(PhraseStore.all(true).contains("أشوفك على خير"))
        assertTrue(PhraseStore.all(true).contains("تمام، مفيش مشكلة"))
    }

    @Test
    fun englishPartialPhraseOffersCompletion() {
        val matches = PhraseStore.suggest("I just wanted to say thank you so", false)
        assertEquals("thank you so much", matches.first().text)
        assertEquals("thank you so".length, matches.first().replaceLength)
    }

    @Test
    fun hamzaAndDiacriticsAreNormalizedForMatching() {
        val matches = PhraseStore.suggest("اقول ازيك عامل ", true)
        assertTrue(matches.any { it.text == "ازيك عامل ايه؟" })
    }

    @Test
    fun fullyTypedPhraseIsNotSuggestedAgain() {
        val matches = PhraseStore.suggest("ازيك عامل ايه؟", true)
        assertFalse(matches.any { it.text == "ازيك عامل ايه؟" })
    }

    @Test
    fun singleLetterDoesNotTriggerPhraseFlood() {
        assertTrue(PhraseStore.suggest("ا", true).isEmpty())
        assertTrue(PhraseStore.suggest("t", false).isEmpty())
    }

    @Test
    fun suggestionsNeverExceedLimitAndStayReasonablyShort() {
        val matches = PhraseStore.suggest("ربنا ي", true, limit = 2)
        assertTrue(matches.size <= 2)
        assertTrue(matches.all { it.text.length <= 60 && it.replaceLength > 0 })
    }

    @Test
    fun usageCountsBoostFrequentlySelectedPhrase() {
        val before = PhraseStore.suggest("شكرا ج", true, limit = 1).firstOrNull()?.text
        assertTrue(before != null)
        PhraseStore.recordUsage("شكراً جزيلاً")
        val after = PhraseStore.suggest("شكرا ج", true, limit = 1).firstOrNull()?.text
        assertEquals("شكراً جزيلاً", after)
        PhraseStore.clearUsage()
    }
}
