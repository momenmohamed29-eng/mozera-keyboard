package com.liquidglass.keyboard

/**
 * One normalization contract for live suggestions and dictionary indexing.
 * Keeping both sides identical is essential for Arabic prefixes containing
 * hamza variants, diacritics, tatweel, or alif maqsurah.
 *
 * Perf (typing smoothness = top priority): the regexes are compiled ONCE
 * and results are memoized — compiling Patterns per keystroke × thousands
 * of dictionary candidates was the autocorrect lag ("كل حاجة بتهنج").
 */
internal object KeyboardTextNormalizer {
    private val diacritics = Regex("[\u064B-\u0652\u0640]")
    private val alifVariants = Regex("[\u0623\u0625\u0622\u0671]")

    private val cache: MutableMap<String, String> =
        java.util.Collections.synchronizedMap(
            object : java.util.LinkedHashMap<String, String>(512, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean =
                    size > 40000
            }
        )

    fun normalize(value: String): String {
        cache[value]?.let { return it }
        val result = value.trim()
            .lowercase()
            .replace(diacritics, "")
            .replace(alifVariants, "\u0627")
            .replace('\u0649', '\u064A')
        if (cache.size < 40000) cache[value] = result
        return result
    }
}
