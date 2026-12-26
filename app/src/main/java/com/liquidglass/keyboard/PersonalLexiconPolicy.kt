package com.liquidglass.keyboard

internal enum class PersonalEntryKind { WORD, EMAIL, PHONE }

internal data class PersonalEntry(
    val value: String,
    val kind: PersonalEntryKind,
    val count: Int
)

internal object PersonalLexiconPolicy {
    private val emailPattern = Regex("""[A-Za-z0-9.!#$%&'*+/=?^`{|}~-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$""")
    private val phonePattern = Regex("""\+?[0-9][0-9 .()\-]{5,}[0-9]$""")
    private val wordPattern = Regex("""[\p{L}][\p{L}\p{M}'’\-]{1,30}$""")
    /** Multi-word names/phrases typed by the user, e.g. «محمد عبد الرحيم». */
    private val phrasePattern = Regex("""[\p{L}][\p{L}\p{M}'’\- ]{1,38}[\p{L}\p{M}]$""")
    private val wordTokenPattern = Regex("""[\p{L}][\p{L}\p{M}'’\-]*""")

    fun completedToken(textBeforeCursor: String): String? {
        if (textBeforeCursor.isEmpty() || textBeforeCursor.last().isLetterOrDigit()) return null
        val withoutSeparator = textBeforeCursor.dropLast(1).trimEnd()
        if (withoutSeparator.isBlank()) return null
        return when {
            emailPattern.containsMatchIn(withoutSeparator) ->
                emailPattern.find(withoutSeparator)?.value
            phonePattern.containsMatchIn(withoutSeparator) ->
                phonePattern.find(withoutSeparator)?.value
            wordPattern.containsMatchIn(withoutSeparator) ->
                wordPattern.find(withoutSeparator)?.value
            else -> null
        }
    }

    /**
     * Trailing multi-word expression (2..[maxWords] plain words) ending at the
     * completed boundary. Lets names like «محمد عبد الرحيم» be learned as one
     * unit instead of unrelated single words.
     */
    fun completedPhrase(textBeforeCursor: String, maxWords: Int = 3): String? {
        if (textBeforeCursor.isEmpty() || textBeforeCursor.last().isLetterOrDigit()) return null
        val withoutSeparator = textBeforeCursor.dropLast(1).trimEnd()
        if (withoutSeparator.isBlank()) return null
        // Only the segment after the last sentence punctuation / line break.
        val segment = withoutSeparator.split('\n').lastOrNull().orEmpty()
            .split(Regex("""[.!?؟،؛:;,()\[\]"]+""")).lastOrNull().orEmpty().trim()
        if (segment.isEmpty()) return null
        val tokens = wordTokenPattern.findAll(segment).map { it.value }.toList()
        if (tokens.size < 2) return null
        // The phrase must start at the tail and contain no digits/symbols.
        for (count in minOf(maxWords, tokens.size) downTo 2) {
            val tail = tokens.takeLast(count)
            val phrase = tail.joinToString(" ")
            if (phrase.length in 3..40) return phrase
        }
        return null
    }

    fun classify(value: String, allowPersonalData: Boolean, allowWords: Boolean = true): PersonalEntryKind? {
        val token = value.trim()
        return when {
            emailPattern.matches(token) && allowPersonalData -> PersonalEntryKind.EMAIL
            phonePattern.matches(token) && allowPersonalData -> PersonalEntryKind.PHONE
            wordPattern.matches(token) && allowWords -> PersonalEntryKind.WORD
            else -> null
        }
    }

    /** Manual dictionary entries may be single words or multi-word names. */
    fun classifyManualEntry(value: String): PersonalEntryKind? {
        val token = value.trim().replace(Regex("\\s+"), " ")
        if (wordPattern.matches(token) || phrasePattern.matches(token)) return PersonalEntryKind.WORD
        return null
    }

    fun isMultiWord(value: String): Boolean = value.trim().contains(' ')

    fun shouldSuggest(entry: PersonalEntry): Boolean =
        entry.kind != PersonalEntryKind.WORD || entry.count >= 1

    fun matchesPrefix(entry: PersonalEntry, prefix: String): Boolean {
        val normalizedEntry = KeyboardTextNormalizer.normalize(entry.value)
        val normalizedPrefix = KeyboardTextNormalizer.normalize(prefix)
        if (normalizedPrefix.isEmpty()) return false
        return normalizedEntry.startsWith(normalizedPrefix)
    }

    /**
     * Multi-word entries match the trailing typed words: typing «محمد عب»
     * offers «محمد عبد الرحيم». Returns the number of typed characters that
     * the entry replaces (from the start of its first typed word).
     */
    fun matchMultiWord(entry: PersonalEntry, textBeforeCursor: String): Int {
        if (!isMultiWord(entry.value)) return 0
        val trimmed = textBeforeCursor.trimEnd()
        if (trimmed.isEmpty()) return 0
        val entryNorm = KeyboardTextNormalizer.normalize(entry.value)
        val typedWords = wordTokenPattern.findAll(trimmed).toList()
        if (typedWords.isEmpty()) return 0
        val entryWords = entryNorm.split(' ').filter { it.isNotEmpty() }
        if (entryWords.size < 2) return 0
        // Try the longest typed suffix that still fits the phrase prefix.
        var bestStart = -1
        for (k in minOf(typedWords.size, entryWords.size) downTo 1) {
            val tailTyped = typedWords.takeLast(k)
            var ok = true
            for (i in 0 until k - 1) {
                if (KeyboardTextNormalizer.normalize(tailTyped[i].value) != entryWords[i]) {
                    ok = false
                    break
                }
            }
            if (!ok) continue
            val lastTyped = KeyboardTextNormalizer.normalize(tailTyped.last().value)
            if (lastTyped.isEmpty()) continue
            if (k == entryWords.size) {
                // Fully typed phrase: nothing to complete unless the last word
                // is still a strict prefix of the phrase's final word.
                if (lastTyped.length < entryWords.last().length) {
                    bestStart = tailTyped.first().range.first
                    break
                }
                continue
            }
            if (entryWords[k - 1].startsWith(lastTyped) && lastTyped.length < entryWords[k - 1].length) {
                bestStart = tailTyped.first().range.first
                break
            }
        }
        if (bestStart < 0) return 0
        return trimmed.length - bestStart
    }
}
