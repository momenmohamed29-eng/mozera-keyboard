package com.liquidglass.keyboard

/**
 * Conservative single-token autocorrection. It only corrects when there is one
 * clearly better dictionary candidate and never touches identifiers or URLs.
 */
internal object AutocorrectEngine {
    fun correction(word: String, candidates: List<String>, isArabic: Boolean): String? {
        if (word.length < 3 || word.any { it.isDigit() } ||
            word.any { it in "@._%+'-/" } || word.any { it.isWhitespace() }
        ) return null
        if (!isArabic && word.firstOrNull()?.isUpperCase() == true) return null

        val normalized = KeyboardTextNormalizer.normalize(word)
        if (normalized.length < 3) return null
        val maxDistance = if (normalized.length >= 8) 2 else 1
        // Length filter BEFORE distance: computing editDistance for the whole
        // dictionary on every space/enter was the typing lag the user felt
        // ("المسافة بتعلق والانتر بتعلق"). Only near-length candidates can
        // ever win, so drop the rest first.
        val ranked = candidates.asSequence()
            .filter { candidate ->
                candidate.isNotBlank() &&
                    candidate.none { it.isDigit() || it in "@._%+'-/" || it.isWhitespace() }
            }
            .distinctBy(KeyboardTextNormalizer::normalize)
            .filter { candidate ->
                val target = KeyboardTextNormalizer.normalize(candidate)
                target != normalized && kotlin.math.abs(target.length - normalized.length) <= maxDistance
            }
            .map { candidate ->
                candidate to editDistance(normalized, KeyboardTextNormalizer.normalize(candidate))
            }
            .filter { (_, distance) -> distance in 1..maxDistance }
            .sortedBy { it.second }
            .take(2)
            .toList()

        if (ranked.isEmpty()) return null
        if (ranked.size > 1 && ranked[0].second == ranked[1].second) return null
        return ranked.first().first
    }

    /**
     * Strip-display variant of [correction]: returns up to [limit] typos even
     * when they tie on distance — the STRIP shows the choice to the user
     * (Gboard: typed word + correction side by side), while [correction]
     * stays strict for silent auto-apply. Ties break by pool index: the
     * candidate lists are frequency-ordered, so the common word wins.
     */
    fun correctionCandidates(
        word: String,
        candidates: List<String>,
        isArabic: Boolean,
        limit: Int = 2
    ): List<String> {
        if (word.length < 3 || word.any { it.isDigit() } ||
            word.any { it in "@._%+'-/\u200b" } || word.any { it.isWhitespace() }
        ) return emptyList()
        if (!isArabic && word.firstOrNull()?.isUpperCase() == true) return emptyList()
        val normalized = KeyboardTextNormalizer.normalize(word)
        if (normalized.length < 3) return emptyList()
        val maxDistance = if (normalized.length >= 8) 2 else 1
        return candidates.withIndex().asSequence()
            .filter { (_, candidate) ->
                candidate.isNotBlank() &&
                    candidate.none { it.isDigit() || it in "@._%+'-/" || it.isWhitespace() }
            }
            .filter { (_, candidate) ->
                val target = KeyboardTextNormalizer.normalize(candidate)
                target != normalized &&
                    kotlin.math.abs(target.length - normalized.length) <= maxDistance
            }
            .map { (index, candidate) ->
                candidate to (editDistance(normalized, KeyboardTextNormalizer.normalize(candidate)) to index)
            }
            .filter { (_, pair) -> pair.first in 1..maxDistance }
            .sortedWith(compareBy<Pair<String, Pair<Int, Int>>> { it.second.first }.thenBy { it.second.second })
            .take(limit.coerceIn(1, 3))
            .map { it.first }
            .toList()
    }

    private fun editDistance(left: String, right: String): Int {
        if (kotlin.math.abs(left.length - right.length) > 2) return 3
        if (left.length == right.length) {
            val differences = left.indices.filter { left[it] != right[it] }
            if (differences.size == 2) {
                val first = differences[0]
                val second = differences[1]
                if (second == first + 1 && left[first] == right[second] &&
                    left[second] == right[first]
                ) return 1
            }
        }
        var previous = IntArray(right.length + 1) { it }
        var current = IntArray(right.length + 1)
        for (i in left.indices) {
            current[0] = i + 1
            var rowMin = current[0]
            for (j in right.indices) {
                val cost = if (left[i] == right[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + cost
                )
                rowMin = minOf(rowMin, current[j + 1])
            }
            if (rowMin > 2) return 3
            val swap = previous
            previous = current
            current = swap
        }
        return previous[right.length]
    }
}
