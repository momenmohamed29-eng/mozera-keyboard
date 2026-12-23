package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartSuggestionEngineTest {

    @Test
    fun arabicPhraseSuggestionsReplaceBothWords() {
        val suggestions = SmartSuggestionEngine.suggest("أنا بقول شكرا ليك", true)

        assertEquals(3, suggestions.size)
        assertEquals("متشكر ليك جدًا", suggestions.first().text)
        assertEquals("شكرا ليك".length, suggestions.first().replaceLength)
    }

    @Test
    fun englishPhraseSuggestionsReplaceBothWords() {
        val suggestions = SmartSuggestionEngine.suggest("I just wanted to say thank you", false)

        assertEquals("Thank you so much", suggestions.first().text)
        assertEquals("thank you".length, suggestions.first().replaceLength)
    }

    @Test
    fun arabicPrefixSuggestionsRemainAvailable() {
        val suggestions = SmartSuggestionEngine.suggest("ممكن تساعدني في صبا", true)

        assertTrue(suggestions.any { it.text == "صباح الخير" })
        assertEquals("صبا".length, suggestions.first().replaceLength)
    }

    @Test
    fun arabicNextWordPredictionsAppearAfterSpace() {
        val suggestions = SmartSuggestionEngine.suggest("صباح ", true)

        assertEquals(listOf("الخير", "النور", "الفل"), suggestions.map { it.text })
        assertTrue(suggestions.all { it.replaceLength == 0 })
    }

    @Test
    fun englishNextWordPredictionsAppearAfterSpace() {
        val suggestions = SmartSuggestionEngine.suggest("good ", false)

        assertEquals(listOf("morning", "afternoon", "evening"), suggestions.map { it.text })
        assertTrue(suggestions.all { it.replaceLength == 0 })
    }

    @Test
    fun emptyAndPunctuationOnlyInputHasNoSuggestions() {
        assertTrue(SmartSuggestionEngine.suggest("", true).isEmpty())
        assertTrue(SmartSuggestionEngine.suggest("hello !!!", false).isEmpty())
    }
    @Test
    fun lastWordPrefixSupportsArabicAndEnglish() {
        assertEquals("keyboard", SmartSuggestionEngine.lastWordPrefix("type keyboard"))
        assertEquals("الكيبورد", SmartSuggestionEngine.lastWordPrefix("اكتب الكيبورد"))
        assertEquals("123", SmartSuggestionEngine.lastWordPrefix("hello 123"))
    }

    @Test
    fun offlineStarterVocabularyIsAvailableForBothLanguages() {
        assertTrue(SmartSuggestionEngine.offlineWords(true).contains("النهارده"))
        assertTrue(SmartSuggestionEngine.offlineWords(false).contains("keyboard"))
        assertTrue(SmartSuggestionEngine.offlineWords(false).isNotEmpty())
    }

    @Test
    fun emailLikePersonalCompletionsCanBeSuggestedFromPartialPrefix() {
        val suggestions = SmartSuggestionEngine.suggest(
            "mome",
            false,
            listOf("momen.mido@example.com")
        )
        assertTrue(suggestions.any { it.text == "momen.mido@example.com" })
        assertEquals(4, suggestions.first { it.text == "momen.mido@example.com" }.replaceLength)
    }

    @Test
    fun tokenPrefixSupportsDotsAndApostrophes() {
        assertEquals("mo'men.mido", SmartSuggestionEngine.lastWordPrefix("send to mo'men.mido"))
        assertEquals("momen.mido@example.com", SmartSuggestionEngine.lastWordPrefix("email momen.mido@example.com"))
    }

    @Test
    fun contextualEmojiSuggestionsAppearBesideWordSuggestions() {
        val suggestions = SmartSuggestionEngine.suggest("love", false)
        assertTrue(suggestions.any { it.text == "❤️" })
        assertTrue(suggestions.any { it.replaceLength == 0 && it.text == "❤️" })
    }

    @Test
    fun arabicEmojiSuggestionsAreAvailable() {
        val suggestions = SmartSuggestionEngine.suggest("بحب", true)
        assertTrue(suggestions.any { it.text == "❤️" })
    }


    @Test
    fun arabicSuggestionsNormalizeHamzaAndAlifVariants() {
        val suggestions = SmartSuggestionEngine.suggest("اه", true, listOf("أهلا", "إهداء"))
        // Both hamza/alef variants must match; contextual emoji may sit beside
        // them (replaceLength 0), so assert membership, not exact order.
        val texts = suggestions.map { it.text }
        assertTrue(texts.contains("أهلا"))
        assertTrue(texts.contains("إهداء"))
    }

    @Test
    fun offlineFallbackStillWorksWhenDictionaryProviderReturnsUnmatchedWords() {
        val suggestions = SmartSuggestionEngine.suggest("key", false, listOf("كتاب", "قلم"))
        assertTrue(suggestions.any { it.text == "keyboard" })
    }

    @Test
    fun suggestionsStartAfterTheFirstTypedLetter() {
        val suggestions = SmartSuggestionEngine.suggest(
            "k", false, SmartSuggestionEngine.offlineWords(false)
        )
        assertTrue(suggestions.any { it.text == "keyboard" })
        assertEquals(1, suggestions.first().replaceLength)
    }

    @Test
    fun dictionaryCandidatesAreFilteredByTheTypedPrefix() {
        val suggestions = SmartSuggestionEngine.suggest(
            "app", false, listOf("apple", "banana", "application")
        )
        assertEquals(listOf("apple", "application", "appreciate"), suggestions.map { it.text })
    }

    @Test
    fun offlineFallbackProducesArabicAndEnglishCompletions() {
        val english = SmartSuggestionEngine.suggest(
            "key", false, SmartSuggestionEngine.offlineWords(false)
        )
        val arabic = SmartSuggestionEngine.suggest(
            "النهار", true, SmartSuggestionEngine.offlineWords(true)
        )
        assertTrue(english.any { it.text == "keyboard" })
        assertTrue(arabic.any { it.text == "النهارده" })
    }

}
