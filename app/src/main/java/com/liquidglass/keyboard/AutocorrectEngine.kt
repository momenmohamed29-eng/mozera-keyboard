package com.liquidglass.keyboard

/**
 * Conservative single-token autocorrection. It only corrects when there is one
 * clearly better dictionary candidate and never touches identifiers or URLs.
 *
 * Arabic uses a confusion-weighted edit distance (requirements §4/H):
 * neighbouring keys on the Arabic Gboard layout and common phonetic pairs
 * (ث/ت, س/ص, ة/ه …) cost less than an arbitrary substitution. That makes
 * «اطتر» reach «أكثر/اكتر» while keeping the ambiguity rejection strict.
 */
internal object AutocorrectEngine {
    private const val EPSILON = 0.01

    /** Substitution pairs that Arabic typists commonly confuse (cost 0.5). */
    private val arabicConfusions: Map<Char, String> = mapOf(
        'ت' to "ث", 'ث' to "تس", 'س' to "صثش", 'ص' to "سض", 'ض' to "صظ",
        'ط' to "تظ", 'ظ' to "ضطزذ", 'ذ' to "زظد", 'ز' to "ذظس", 'ه' to "ة",
        'ة' to "ه", 'ك' to "ق", 'ق' to "ك", 'ج' to "ح", 'ح' to "جخه",
        'خ' to "حغ", 'غ' to "خق", 'د' to "ذ", 'ذ' to "د", 'ر' to "ز"
    )

    /** Arabic Gboard key rows used for adjacency cost (cost 0.75). */
    private val arabicRows = listOf(
        "ضصثقفغعهخحج",
        "شسيبلاتنمكط",
        "ذءؤرىةوزظد"
    )

    private val arabicNeighbours: Map<Char, String> = buildMap {
        for (row in arabicRows) {
            for (index in row.indices) {
                val ch = row[index]
                val near = buildString {
                    if (index > 0) append(row[index - 1])
                    if (index < row.lastIndex) append(row[index + 1])
                }
                if (near.isNotEmpty()) put(ch, (get(ch).orEmpty() + near))
            }
        }
    }

    fun correction(word: String, candidates: List<String>, isArabic: Boolean): String? {
        if (!eligible(word, isArabic)) return null
        val normalized = KeyboardTextNormalizer.normalize(word)
        if (normalized.length < 3) return null
        val pool = candidates.asSequence()
            .filter { isPlainCandidate(it) }
            .map { it to KeyboardTextNormalizer.normalize(it) }
            .distinctBy { it.second }
            .toList()
        return bestCorrection(normalized, pool, isArabic)
    }

    /** Core of [correction] for callers that already hold normalized candidates. */
    fun bestCorrection(
        normalizedWord: String,
        candidates: List<Pair<String, String>>,
        isArabic: Boolean
    ): String? {
        if (normalizedWord.length < 3) return null
        val scored = scoreAll(normalizedWord, candidates, isArabic, maxResults = 2)
        if (scored.isEmpty()) return null
        val best = scored[0]
        val second = scored.getOrNull(1)
        if (second != null && second.first - best.first <= EPSILON) return null
        return best.second
    }

    /**
     * Strip-display variant of [correction]: returns up to [limit] typos even
     * when they tie on distance — the STRIP shows the choice to the user
     * (typed word + correction side by side), while [correction] stays strict
     * for silent auto-apply. Ties break by pool index: the candidate lists are
     * frequency-ordered, so the common word wins.
     */
    fun correctionCandidates(
        word: String,
        candidates: List<String>,
        isArabic: Boolean,
        limit: Int = 2
    ): List<String> {
        if (!eligible(word, isArabic, extra = "\u200b")) return emptyList()
        val normalized = KeyboardTextNormalizer.normalize(word)
        if (normalized.length < 3) return emptyList()
        return correctionCandidatesFromNormalized(
            normalized,
            candidates.asSequence()
                .filter { isPlainCandidate(it) }
                .map { it to KeyboardTextNormalizer.normalize(it) }
                .toList(),
            isArabic,
            limit
        )
    }

    fun correctionCandidatesFromNormalized(
        normalizedWord: String,
        candidates: List<Pair<String, String>>,
        isArabic: Boolean,
        limit: Int = 2
    ): List<String> {
        if (normalizedWord.length < 3) return emptyList()
        return scoreAll(normalizedWord, candidates, isArabic, limit.coerceIn(1, 3))
            .map { it.second }
    }

    /** Returns (cost, originalCandidate), ascending by cost then pool index. */
    private fun scoreAll(
        normalizedWord: String,
        candidates: List<Pair<String, String>>,
        isArabic: Boolean,
        maxResults: Int
    ): List<Pair<Double, String>> {
        val maxCost = maxCostFor(normalizedWord.length, isArabic)
        val scored = ArrayList<Pair<Double, String>>(maxResults + 1)
        var index = 0
        for ((original, normalized) in candidates) {
            index++
            if (normalized.length < 2 || normalized == normalizedWord) continue
            if (kotlin.math.abs(normalized.length - normalizedWord.length) > maxCost + EPSILON) continue
            if (isArabic) {
                if (!arabicBagMayMatch(normalizedWord, normalized, maxCost)) continue
                val cost = arabicDistance(normalizedWord, normalized, maxCost)
                if (cost > maxCost + EPSILON) continue
                insertScored(scored, cost to original, index, maxResults)
            } else {
                val cost = editDistance(normalizedWord, normalized).toDouble()
                if (cost < 1.0 || cost > maxCost + EPSILON) continue
                insertScored(scored, cost to original, index, maxResults)
            }
        }
        return scored
    }

    private fun insertScored(
        scored: MutableList<Pair<Double, String>>,
        item: Pair<Double, String>,
        index: Int,
        maxResults: Int
    ) {
        var position = scored.size
        for (i in scored.indices) {
            val current = scored[i]
            if (item.first < current.first - EPSILON) {
                position = i
                break
            }
        }
        scored.add(position, item)
        if (scored.size > maxResults) scored.removeAt(scored.size - 1)
    }

    private fun maxCostFor(length: Int, isArabic: Boolean): Double = when {
        isArabic && length >= 8 -> 2.0
        isArabic && length >= 4 -> 1.5
        isArabic -> 1.0
        length >= 8 -> 2.0
        else -> 1.0
    }

    private fun eligible(word: String, isArabic: Boolean, extra: String = ""): Boolean {
        if (word.length < 3 || word.any { it.isDigit() } ||
            word.any { it in "@._%+'-/$extra" } || word.any { it.isWhitespace() }
        ) return false
        if (!isArabic && word.firstOrNull()?.isUpperCase() == true) return false
        return true
    }

    private fun isPlainCandidate(candidate: String): Boolean =
        candidate.isNotBlank() &&
            candidate.none { it.isDigit() || it in "@._%+'-/\\u200b" || it.isWhitespace() }

    /**
     * Cheap upper-bound prefilter for the weighted distance: with at most
     * [maxCost] edits, most letters must still overlap. Avoids running the
     * full DP over thousands of same-length words.
     */
    private fun arabicBagMayMatch(left: String, right: String, maxCost: Double): Boolean {
        // Length difference already consumes budget.
        val remaining = maxCost - kotlin.math.abs(left.length - right.length)
        if (remaining < 0) return false
        // Count how many chars of left are present in right (multiset).
        var matched = 0
        val used = BooleanArray(right.length)
        for (ch in left) {
            for (j in right.indices) {
                if (!used[j] && right[j] == ch) {
                    used[j] = true
                    matched++
                    break
                }
            }
        }
        val unmatched = left.length - matched
        // Every unmatched char costs at least 0.5 (confusion) or 1 (insert/delete).
        return unmatched * 0.5 <= remaining + EPSILON
    }

    private fun arabicDistance(left: String, right: String, maxCost: Double): Double {
        val n = left.length
        val m = right.length
        var previous = DoubleArray(m + 1) { it.toDouble() }
        var current = DoubleArray(m + 1)
        for (i in 1..n) {
            current[0] = i.toDouble()
            var rowMin = current[0]
            val a = left[i - 1]
            for (j in 1..m) {
                val substitution = previous[j - 1] + substitutionCost(a, right[j - 1])
                val deletion = previous[j] + 1.0
                val insertion = current[j - 1] + 1.0
                current[j] = minOf(substitution, deletion, insertion)
                rowMin = minOf(rowMin, current[j])
            }
            if (rowMin > maxCost + EPSILON) return maxCost + 1.0
            val swap = previous
            previous = current
            current = swap
        }
        return previous[m]
    }

    private fun substitutionCost(left: Char, right: Char): Double {
        if (left == right) return 0.0
        if (arabicConfusions[left]?.contains(right) == true) return 0.5
        if (arabicNeighbours[left]?.contains(right) == true) return 0.75
        return 1.0
    }

    /** Integer Damerau-Levenshtein (transposition = 1) used for English. */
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
