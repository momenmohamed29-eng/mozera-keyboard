package com.liquidglass.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Prefix index for the bundled offline word lists.
 * Asset I/O and the 50k-word index build always run off the IME main thread.
 */
object KeyboardDictionary {
    private data class Index(
        val byFirstLetter: Map<Char, List<String>>,
        val byFirstTwoLetters: Map<String, List<String>>,
        val allWords: List<String>,
        val byNormalizedLength: Map<Int, List<String>>
    )

    @Volatile private var arabicIndex: Index? = null
    @Volatile private var englishIndex: Index? = null
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "MOZERA-Dictionary").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    fun completionsAsync(
        context: Context,
        prefix: String,
        isArabic: Boolean,
        onResult: (List<String>) -> Unit
    ) {
        val normalizedPrefix = KeyboardTextNormalizer.normalize(prefix)
        if (normalizedPrefix.isEmpty()) {
            onResult(emptyList())
            return
        }
        val appContext = context.applicationContext
        executor.execute {
            val index = if (isArabic) {
                arabicIndex ?: synchronized(this) {
                    arabicIndex ?: load(appContext, "dictionary/ar_words.txt").also { arabicIndex = it }
                }
            } else {
                englishIndex ?: synchronized(this) {
                    englishIndex ?: load(appContext, "dictionary/en_words.txt").also { englishIndex = it }
                }
            }
            val bucket = if (normalizedPrefix.length == 1) {
                index.byFirstLetter[normalizedPrefix.first()].orEmpty()
            } else {
                index.byFirstTwoLetters[normalizedPrefix.take(2)].orEmpty()
            }
            val candidates = bucket.asSequence()
                .filter { KeyboardTextNormalizer.normalize(it).startsWith(normalizedPrefix) && KeyboardTextNormalizer.normalize(it) != normalizedPrefix }
                .distinctBy { KeyboardTextNormalizer.normalize(it) }
                .take(3)
                .toList()
            mainHandler.post { onResult(candidates) }
        }
    }

    fun correctCached(
        word: String,
        isArabic: Boolean,
        personalCandidates: List<String> = emptyList()
    ): String? {
        val index = if (isArabic) arabicIndex else englishIndex
        // Index still loading: NEVER fall back to filtering the whole offline
        // list on the IME main thread — that freeze killed the keyboard the
        // moment autocorrect was enabled (user: "الكيبورد بيموت مني").
        if (index == null) return null
        val normalizedLength = KeyboardTextNormalizer.normalize(word).length
        val maxDistance = if (normalizedLength >= 8) 2 else 1
        val dictionaryCandidates = (normalizedLength - maxDistance..normalizedLength + maxDistance)
            .flatMap { index.byNormalizedLength[it].orEmpty() }
        return AutocorrectEngine.correction(
            word, dictionaryCandidates + personalCandidates, isArabic
        )
    }

    /** Warm both indexes off the main thread at service start. */
    fun preload(context: Context) {
        val appContext = context.applicationContext
        executor.execute {
            runCatching {
                if (arabicIndex == null) synchronized(this) {
                    if (arabicIndex == null) arabicIndex = load(appContext, "dictionary/ar_words.txt")
                }
                if (englishIndex == null) synchronized(this) {
                    if (englishIndex == null) englishIndex = load(appContext, "dictionary/en_words.txt")
                }
            }
        }
    }

    private fun load(context: Context, assetPath: String): Index {
        val bundledWords = runCatching {
            context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter { it.isNotBlank() }.toList()
            }
        }.getOrDefault(emptyList())

        // No dictionary text assets are currently packaged in the repository.
        // Use the offline starter vocabulary rather than silently indexing nothing.
        val words = bundledWords.ifEmpty {
            SmartSuggestionEngine.offlineWords(assetPath.contains("ar_words"))
        }

        val first = mutableMapOf<Char, MutableList<String>>()
        val firstTwo = mutableMapOf<String, MutableList<String>>()
        words.forEach { word ->
            val normalized = KeyboardTextNormalizer.normalize(word)
            if (normalized.isNotEmpty()) {
                first.getOrPut(normalized.first()) { mutableListOf() }.add(word)
                if (normalized.length >= 2) {
                    firstTwo.getOrPut(normalized.take(2)) { mutableListOf() }.add(word)
                }
            }
        }
        val byLength = words.groupBy { KeyboardTextNormalizer.normalize(it).length }
        return Index(first, firstTwo, words, byLength)
    }

}
