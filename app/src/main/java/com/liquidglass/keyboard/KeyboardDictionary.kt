package com.liquidglass.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Prefix index for the bundled offline word lists.
 * Asset I/O and the 50k-word index build always run off the IME main thread.
 *
 * Perf (user bug A): the index now stores pre-normalized words and an exact
 * match set, and [correctCached] keeps an LRU of results. A word that is
 * already valid in the dictionary costs one hash lookup instead of a full
 * edit-distance scan, and the first-letter buckets never re-normalize text.
 */
object KeyboardDictionary {
    private data class Entry(val original: String, val normalized: String)

    private data class Index(
        val byFirstLetter: Map<Char, List<Entry>>,
        val byFirstTwoLetters: Map<String, List<Entry>>,
        val normalizedSet: Set<String>,
        val byNormalizedLength: Map<Int, List<Entry>>
    )

    @Volatile private var arabicIndex: Index? = null
    @Volatile private var englishIndex: Index? = null
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "MOZERA-Dictionary").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val correctionCache: MutableMap<String, String> =
        java.util.Collections.synchronizedMap(
            object : java.util.LinkedHashMap<String, String>(128, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean =
                    size > 512
            }
        )
    private const val NO_CORRECTION = ""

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
            val index = indexFor(appContext, isArabic)
            val bucket = if (normalizedPrefix.length == 1) {
                index.byFirstLetter[normalizedPrefix.first()].orEmpty()
            } else {
                index.byFirstTwoLetters[normalizedPrefix.take(2)].orEmpty()
            }
            val candidates = bucket.asSequence()
                .filter { it.normalized.startsWith(normalizedPrefix) && it.normalized != normalizedPrefix }
                .distinctBy { it.normalized }
                .take(3)
                .map { it.original }
                .toList()
            mainHandler.post { onResult(candidates) }
        }
    }

    /**
     * Corrects [word] using the cached index. Safe to call off the main
     * thread (the IME now calls it from a background executor).
     */
    fun correctCached(
        word: String,
        isArabic: Boolean,
        personalCandidates: List<String> = emptyList()
    ): String? {
        val index = if (isArabic) arabicIndex else englishIndex
        // Index still loading: NEVER fall back to filtering the whole offline
        // list on the IME main thread.
        if (index == null) return null
        val normalized = KeyboardTextNormalizer.normalize(word)
        if (normalized.length < 3) return null
        // Valid dictionary word: nothing to correct (O(1) fast path).
        if (normalized in index.normalizedSet) return null
        val personalNormalized = personalCandidates.map { it to KeyboardTextNormalizer.normalize(it) }
        // A word/name the user deliberately saved (or rejected a correction
        // for) is never overwritten automatically.
        if (personalNormalized.any { it.second == normalized }) return null
        if (personalNormalized.isNotEmpty()) {
            val personal = AutocorrectEngine.bestCorrection(normalized, personalNormalized, isArabic)
            if (personal != null) return personal
        }
        val maxDistance = if (normalized.length >= 8) 2 else 1
        val cacheKey = (if (isArabic) "ar:" else "en:") + normalized
        correctionCache[cacheKey]?.let { cached ->
            return if (cached == NO_CORRECTION) null else cached
        }
        val pool = (normalized.length - maxDistance..normalized.length + maxDistance)
            .flatMap { index.byNormalizedLength[it].orEmpty() }
            .map { it.original to it.normalized }
        val corrected = AutocorrectEngine.bestCorrection(normalized, pool, isArabic)
        correctionCache[cacheKey] = corrected ?: NO_CORRECTION
        return corrected
    }

    /** True once the index for [isArabic] is loaded (safe cheap check). */
    fun isReady(isArabic: Boolean): Boolean =
        (if (isArabic) arabicIndex else englishIndex) != null

    /** Warm both indexes off the main thread at service start. */
    fun preload(context: Context) {
        val appContext = context.applicationContext
        executor.execute {
            runCatching {
                indexFor(appContext, isArabic = true)
                indexFor(appContext, isArabic = false)
            }
        }
    }

    private fun indexFor(context: Context, isArabic: Boolean): Index {
        if (isArabic) {
            return arabicIndex ?: synchronized(this) {
                arabicIndex ?: load(context, "dictionary/ar_words.txt").also { arabicIndex = it }
            }
        }
        return englishIndex ?: synchronized(this) {
            englishIndex ?: load(context, "dictionary/en_words.txt").also { englishIndex = it }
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

        val entries = ArrayList<Entry>(words.size)
        val first = HashMap<Char, MutableList<Entry>>()
        val firstTwo = HashMap<String, MutableList<Entry>>()
        val byLength = HashMap<Int, MutableList<Entry>>()
        val normalizedSet = HashSet<String>(words.size * 2)
        for (word in words) {
            val normalized = KeyboardTextNormalizer.normalize(word)
            if (normalized.isEmpty()) continue
            val entry = Entry(word, normalized)
            entries.add(entry)
            normalizedSet.add(normalized)
            first.getOrPut(normalized.first()) { ArrayList() }.add(entry)
            if (normalized.length >= 2) {
                firstTwo.getOrPut(normalized.take(2)) { ArrayList() }.add(entry)
            }
            byLength.getOrPut(normalized.length) { ArrayList() }.add(entry)
        }
        return Index(first, firstTwo, normalizedSet, byLength)
    }
}
