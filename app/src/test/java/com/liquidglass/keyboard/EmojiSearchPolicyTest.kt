package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiSearchPolicyTest {
    @Test
    fun blankQueryReturnsAllEmojis() {
        val map = mapOf("😀" to listOf("face"), "❤️" to listOf("heart"))
        val result = EmojiSearchPolicy.search("", map)
        assertEquals(2, result.size)
    }

    @Test
    fun exactMatchRanksFirst() {
        val map = mapOf("😀" to listOf("smile"), "😊" to listOf("smile face"))
        val result = EmojiSearchPolicy.search("smile", map)
        assertTrue(result.isNotEmpty())
        assertEquals("😀", result.first())
    }

    @Test
    fun prefixMatchWorks() {
        val map = mapOf("😀" to listOf("happy"), "😢" to listOf("sad"))
        val result = EmojiSearchPolicy.search("hap", map)
        assertEquals(listOf("😀"), result)
    }

    @Test
    fun containsMatchWorks() {
        val map = mapOf("😀" to listOf("grinning face"), "😢" to listOf("crying"))
        val result = EmojiSearchPolicy.search("face", map)
        assertEquals(listOf("😀"), result)
    }

    @Test
    fun noMatchReturnsEmpty() {
        val map = mapOf("😀" to listOf("happy"), "😢" to listOf("sad"))
        val result = EmojiSearchPolicy.search("xyz", map)
        assertTrue(result.isEmpty())
    }

    @Test
    fun normalizeTrimsAndLowercases() {
        assertEquals("smile", EmojiSearchPolicy.normalizeQuery("  SMILE  "))
    }

    @Test
    fun isBlankQueryDetectsBlank() {
        assertTrue(EmojiSearchPolicy.isBlankQuery("   "))
        assertTrue(!EmojiSearchPolicy.isBlankQuery("a"))
    }

    @Test
    fun defaultKeywordsNotEmpty() {
        val kw = EmojiSearchPolicy.defaultKeywords()
        assertTrue(kw.isNotEmpty())
        assertTrue(kw.values.all { it.isNotEmpty() })
    }
}