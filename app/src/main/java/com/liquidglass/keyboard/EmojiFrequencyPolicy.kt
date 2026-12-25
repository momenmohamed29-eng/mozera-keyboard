package com.liquidglass.keyboard

object EmojiFrequencyPolicy {
    fun sortedByFrequency(counts: Map<String, Int>): List<String> =
        counts.entries.sortedByDescending { it.value }.map { it.key }

    fun topN(counts: Map<String, Int>, n: Int): List<String> =
        sortedByFrequency(counts).take(n.coerceAtLeast(0))

    fun increment(counts: Map<String, Int>, emoji: String): Map<String, Int> {
        if (emoji.isBlank()) return counts
        val next = LinkedHashMap(counts)
        next[emoji] = (next[emoji] ?: 0) + 1
        return next
    }

    fun encode(counts: Map<String, Int>): String =
        counts.entries.joinToString("|") { "${it.key}:${it.value}" }

    fun decode(raw: String): Map<String, Int> {
        val result = LinkedHashMap<String, Int>()
        raw.split("|").forEach { token ->
            val parts = token.split(":")
            val emoji = parts.getOrElse(0) { "" }
            val count = parts.getOrElse(1) { "1" }.toIntOrNull() ?: 1
            if (emoji.isNotBlank()) result[emoji] = (result[emoji] ?: 0) + count
        }
        return result
    }
}
