package com.liquidglass.keyboard

import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiKeywordDictionaryTest {
    private val map = EmojiSearchPolicy.defaultKeywords()

    private fun search(query: String): List<String> = EmojiSearchPolicy.search(query, map)

    @Test
    fun catMapsToCatEmoji() {
        assertTrue("🐱" in search("cat"))
    }

    @Test
    fun arabicCatMapsToCatEmoji() {
        assertTrue("🐱" in search("قطة"))
    }

    @Test
    fun pictureMapsToCameraEmoji() {
        assertTrue("📷" in search("picture"))
    }

    @Test
    fun cameraArabicMapsToCameraEmoji() {
        assertTrue("📷" in search("كاميرا"))
    }

    @Test
    fun loveMapsToHeartEmoji() {
        assertTrue("❤️" in search("love"))
    }

    @Test
    fun arabicLoveMapsToHeartEmoji() {
        assertTrue("❤️" in search("حب"))
    }

    @Test
    fun laughMapsToLaughingEmoji() {
        assertTrue("😂" in search("laugh"))
    }

    @Test
    fun arabicLaughMapsToLaughingEmoji() {
        assertTrue("😂" in search("ضحك"))
    }

    @Test
    fun fireMapsToFireEmoji() {
        assertTrue("🔥" in search("fire"))
    }

    @Test
    fun arabicFireMapsToFireEmoji() {
        assertTrue("🔥" in search("نار"))
    }

    @Test
    fun requiredMappingsPresent() {
        val required = EmojiKeywordDictionary.requiredMappings()
        required.forEach { (emoji, keywords) ->
            keywords.forEach { kw ->
                assertTrue("$emoji should be found by $kw", emoji in search(kw))
            }
        }
    }
}
