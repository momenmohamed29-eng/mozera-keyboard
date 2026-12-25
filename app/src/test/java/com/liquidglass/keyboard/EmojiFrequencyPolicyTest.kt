package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiFrequencyPolicyTest {
    @Test
    fun sortByFrequency() {
        val counts = mapOf("😀" to 2, "❤️" to 5, "🔥" to 1)
        assertEquals(listOf("❤️", "😀", "🔥"), EmojiFrequencyPolicy.sortedByFrequency(counts))
    }

    @Test
    fun topN() {
        val counts = mapOf("😀" to 2, "❤️" to 5, "🔥" to 1, "😂" to 3)
        assertEquals(listOf("❤️", "😂"), EmojiFrequencyPolicy.topN(counts, 2))
    }

    @Test
    fun increment() {
        val counts = mapOf("😀" to 2)
        val next = EmojiFrequencyPolicy.increment(counts, "😀")
        assertEquals(3, next["😀"])
    }

    @Test
    fun incrementNew() {
        val counts = emptyMap<String, Int>()
        val next = EmojiFrequencyPolicy.increment(counts, "❤️")
        assertEquals(1, next["❤️"])
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val counts = mapOf("😀" to 2, "❤️" to 5)
        val encoded = EmojiFrequencyPolicy.encode(counts)
        val decoded = EmojiFrequencyPolicy.decode(encoded)
        assertEquals(counts, decoded)
    }

    @Test
    fun decodeIgnoresBlank() {
        val decoded = EmojiFrequencyPolicy.decode("")
        assertTrue(decoded.isEmpty())
    }
}
