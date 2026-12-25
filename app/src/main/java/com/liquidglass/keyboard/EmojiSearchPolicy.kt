package com.liquidglass.keyboard

/**
 * Pure decision helpers for emoji search (repair groups 6/8).
 *
 * Provides multilingual (Arabic/English) keyword matching so the user can
 * find an emoji by typing either its Arabic or English name. The catalog
 * maps each emoji to a list of keywords; a query matches when any keyword
 * starts with or contains the (normalized) query.
 */
object EmojiSearchPolicy {

    /** Normalize a query for matching: trim, lowercase, drop diacritics-ish noise. */
    fun normalizeQuery(raw: String): String = raw.trim().lowercase()

    /** True when [query] is blank (show full category). */
    fun isBlankQuery(query: String): Boolean = normalizeQuery(query).isEmpty()

    /**
     * Score an emoji against a query using its keyword list.
     * Returns 0 when there is no match, higher values for stronger matches
     * (exact keyword == query ranks above prefix/contains).
     */
    fun score(query: String, keywords: List<String>): Int {
        val q = normalizeQuery(query)
        if (q.isEmpty()) return 1
        var best = 0
        for (kw in keywords) {
            val k = kw.trim().lowercase()
            if (k == q) best = maxOf(best, 100)
            else if (k.startsWith(q)) best = maxOf(best, 50)
            else if (k.contains(q)) best = maxOf(best, 20)
        }
        return best
    }

    /** Filter + rank emojis by query against a keyword map. */
    fun search(
        query: String,
        emojiKeywords: Map<String, List<String>>
    ): List<String> {
        val q = normalizeQuery(query)
        if (q.isEmpty()) return emojiKeywords.keys.toList()
        return emojiKeywords.entries
            .mapNotNull { (emoji, keywords) ->
                val s = score(q, keywords)
                if (s > 0) emoji to s else null
            }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    /** Build a default keyword map from the catalog categories (category name as keyword)
     *  merged with the shared multilingual dictionary. */
    fun defaultKeywords(): Map<String, List<String>> {
        val map = LinkedHashMap<String, MutableList<String>>()
        for ((category, emojis) in EmojiCatalog.categories) {
            for (emoji in emojis) {
                map.getOrPut(emoji) { mutableListOf() }.add(category)
            }
        }
        for ((emoji, keywords) in EmojiKeywordDictionary.entries) {
            map.getOrPut(emoji) { mutableListOf() }.addAll(keywords)
        }
        return map
    }
}