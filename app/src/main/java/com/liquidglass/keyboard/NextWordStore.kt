package com.liquidglass.keyboard

import android.content.Context
import java.util.concurrent.Executors

/**
 * Learned next-word pairs (Gboard-style on-device bigram model): every
 * completed word records (previous word -> word). After a space the strip
 * shows what THIS user actually writes next — the missing "smart" layer the
 * curated phrase tables alone could never provide (user: "بعد المسافة
 * بيتشال نهائي… اقترح الكلمة اللي بعدها").
 *
 * Storage: one prefs string, capped, written on a single background thread.
 */
internal object NextWordStore {
    private const val PREFS = "mozera_next_words"
    private const val KEY = "pairs"
    private const val MAX_PAIRS = 2000
    private const val MAX_PER_KEY = 4

    private val lock = Any()
    private var cached: Map<String, List<String>>? = null
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mozera-next-words").apply { isDaemon = true }
    }

    fun learn(context: Context, previous: String, word: String) {
        val prev = KeyboardTextNormalizer.normalize(previous)
        val next = KeyboardTextNormalizer.normalize(word)
        if (prev.isEmpty() || next.isEmpty() || prev == next) return
        if (prev.length > 24 || next.length > 24) return
        val key = "$prev\t$next"
        executor.execute {
            runCatching {
                synchronized(lock) {
                    val prefs = context.applicationContext
                        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    val counts = decode(prefs.getString(KEY, null).orEmpty()).toMutableMap()
                    counts[key] = (counts[key] ?: 0) + 1
                    // Cap: drop the lowest-count pairs first.
                    val trimmed = if (counts.size > MAX_PAIRS) {
                        counts.entries.sortedByDescending { it.value }
                            .take(MAX_PAIRS).associate { it.key to it.value }
                    } else counts
                    prefs.edit().putString(KEY, encode(trimmed)).apply()
                    cached = null
                }
            }
        }
    }

    /** Up to [limit] words the user types after [previous], most recent/frequent first. */
    fun next(context: Context, previous: String, limit: Int = 4): List<String> {
        val prev = KeyboardTextNormalizer.normalize(previous)
        if (prev.isEmpty()) return emptyList()
        val pairs = synchronized(lock) {
            cached ?: run {
                val prefs = context.applicationContext
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val decoded = decode(prefs.getString(KEY, null).orEmpty())
                val grouped = decoded.entries.groupBy({ it.key.substringBefore('\t') },
                    { it.key.substringAfter('\t') to it.value })
                    .mapValues { (_, list) ->
                        list.sortedByDescending { it.second }
                            .take(MAX_PER_KEY)
                            .map { it.first }
                    }
                cached = grouped
                grouped
            }
        }
        return pairs[prev].orEmpty().take(limit.coerceIn(1, 5))
    }

    private fun decode(raw: String): Map<String, Int> {
        if (raw.isBlank()) return emptyMap()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 3) return@mapNotNull null
            val count = parts[2].toIntOrNull() ?: return@mapNotNull null
            "${parts[0]}\t${parts[1]}" to count
        }.toMap()
    }

    private fun encode(counts: Map<String, Int>): String =
        counts.entries.joinToString("\n") { (key, count) ->
            "${key.substringBefore('\t')}\t${key.substringAfter('\t')}\t$count"
        }
}
