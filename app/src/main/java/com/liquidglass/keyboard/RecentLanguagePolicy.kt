package com.liquidglass.keyboard

/**
 * Pure rules for the translation language picker:
 * most recently used languages first (no duplicates), then search.
 */
object RecentLanguagePolicy {
    const val MAX_RECENT = 5
    private const val SEPARATOR = "|"

    fun decode(raw: String?): List<String> =
        raw.orEmpty().split(SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotBlank() && it != "auto" }
            .distinct()

    fun encode(recent: List<String>): String = recent.distinct().joinToString(SEPARATOR)

    /** Moves [code] to the front and keeps at most [limit] entries. */
    fun record(recent: List<String>, code: String, limit: Int = MAX_RECENT): List<String> {
        val clean = code.trim()
        if (clean.isBlank() || clean == "auto") return recent.distinct().take(limit)
        return (listOf(clean) + recent.filter { it != clean }).distinct().take(limit)
    }

    /**
     * Recent languages first, then the rest. [query] filters by code or by the
     * label returned from [labelFor].
     */
    fun ordered(
        recent: List<String>,
        all: List<String>,
        query: String = "",
        labelFor: (String) -> String = { it }
    ): List<String> {
        val recentClean = recent.filter { it in all }.distinct().take(MAX_RECENT)
        val merged = (recentClean + all.filter { it !in recentClean }).distinct()
        val q = query.trim().lowercase()
        if (q.isEmpty()) return merged
        return merged.filter { code ->
            code.lowercase().contains(q) || labelFor(code).lowercase().contains(q)
        }
    }
}
