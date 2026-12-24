package com.liquidglass.keyboard

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Repeatable micro-benchmarks for the typing pipeline (user bug A).
 *
 * These run on the JVM without a device. They do not prove device latency,
 * but they measure the work that moved off the IME main thread and guard it
 * against regressions of order-of-magnitude size.
 */
class TypingPipelinePerformanceTest {
    /** Synthetic 50k-style normalized dictionary buckets. */
    private fun syntheticPool(size: Int = 8000): List<Pair<String, String>> {
        val alphabet = "ابتثجحخدذرزسشصضطظعغفقكلمنهوي"
        val result = ArrayList<Pair<String, String>>(size)
        var seed = 12345L
        repeat(size) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val len = 4 + ((seed ushr 33) % 4).toInt()
            val sb = StringBuilder(len)
            var s = seed
            repeat(len) {
                s = s * 6364136223846793005L + 1442695040888963407L
                sb.append(alphabet[((s ushr 33) % alphabet.length).toInt()])
            }
            val word = sb.toString()
            result.add(word to word)
        }
        return result
    }

    @Test
    fun weightedCorrectionOverLargeBucketStaysFast() {
        val pool = syntheticPool()
        // Warm up JIT.
        repeat(50) { AutocorrectEngine.bestCorrection("اطتر", pool, true) }
        val start = System.nanoTime()
        val iterations = 20
        repeat(iterations) { AutocorrectEngine.bestCorrection("اطتر", pool, true) }
        val averageMs = (System.nanoTime() - start) / 1_000_000.0 / iterations
        println("MOZERA-BENCH correction(8000 candidates, Arabic) avg=%.3f ms".format(averageMs))
        assertTrue("Correction over 8000 candidates took $averageMs ms", averageMs < 25.0)
    }

    @Test
    fun suggestionGenerationStaysFastForBothLanguages() {
        // Warm up JIT and lazy tables.
        SmartSuggestionEngine.warmUp()
        PhraseStore.warmUp()
        repeat(50) {
            SmartSuggestionEngine.suggest("hello wor", false)
            SmartSuggestionEngine.suggest("ازيك عامل ا", true)
            SmartSuggestionEngine.suggest("good ", false)
        }
        val inputs = listOf(
            "hello wor" to false,
            "ازيك عامل ا" to true,
            "good " to false,
            "thank you so" to false,
            "ممكن تساعدني في" to true,
            "ربنا ي" to true
        )
        val iterations = 100
        var total = 0L
        repeat(iterations) {
            for ((text, arabic) in inputs) {
                val start = System.nanoTime()
                SmartSuggestionEngine.suggest(text, arabic)
                total += System.nanoTime() - start
            }
        }
        val averageMs = total / 1_000_000.0 / (iterations * inputs.size)
        println("MOZERA-BENCH suggestion generation avg=%.3f ms".format(averageMs))
        assertTrue("Suggestion generation took $averageMs ms", averageMs < 15.0)
    }

    @Test
    fun phraseMatchingStaysFast() {
        PhraseStore.warmUp()
        repeat(50) { PhraseStore.suggest("ازيك عامل ا", true) }
        val start = System.nanoTime()
        val iterations = 200
        repeat(iterations) { PhraseStore.suggest("ازيك عامل ا", true) }
        val averageMs = (System.nanoTime() - start) / 1_000_000.0 / iterations
        println("MOZERA-BENCH phrase matching avg=%.4f ms".format(averageMs))
        assertTrue("Phrase matching took $averageMs ms", averageMs < 5.0)
    }
}
