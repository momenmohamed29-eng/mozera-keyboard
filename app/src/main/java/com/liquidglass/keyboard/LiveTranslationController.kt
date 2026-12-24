package com.liquidglass.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Reusable, debounced on-device translation pipeline.
 * Translator instances and downloaded models are reused across keystrokes.
 */
class LiveTranslationController(
    context: Context,
    private val onResult: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onStatus: (String) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val translators = mutableMapOf<String, Translator>()
    private var pending: Runnable? = null
    private var timeout: Runnable? = null
    private var requestId = 0
    private var closed = false

    companion object {
        /** A stuck model/network call must never leave the UI "translating" forever. */
        const val REQUEST_TIMEOUT_MS = 12_000L
    }

    private fun cancelTimeout() {
        timeout?.let(handler::removeCallbacks)
        timeout = null
    }

    private fun scheduleTimeout(id: Int) {
        cancelTimeout()
        val runnable = Runnable {
            if (closed || id != requestId) return@Runnable
            // Invalidate this request so ML Kit callbacks that arrive later
            // cannot change the UI after the timeout.
            requestId++
            timeout = null
            loadingKeys.clear()
            latestWhileLoading.clear()
            onError("انتهت مهلة الترجمة. تحقق من الاتصال ثم أعد المحاولة.")
        }
        timeout = runnable
        handler.postDelayed(runnable, REQUEST_TIMEOUT_MS)
    }

    fun request(text: String, source: String, target: String) {
        val id = ++requestId
        pending?.let(handler::removeCallbacks)
        cancelTimeout()
        if (text.isBlank()) {
            onResult("")
            return
        }
        val task = Runnable {
            if (closed || id != requestId) return@Runnable
            scheduleTimeout(id)
            if (source == "auto") {
                val identifier = LanguageIdentification.getClient()
                identifier.identifyLanguage(text)
                    .addOnSuccessListener { detected ->
                        identifier.close()
                        if (closed || id != requestId) return@addOnSuccessListener
                        if (detected == "und") {
                            cancelTimeout()
                            onError("اكتب جزءًا أوضح أو اختر لغة المصدر يدويًا.")
                        } else {
                            translateResolved(text, detected, target, id)
                        }
                    }
                    .addOnFailureListener { error ->
                        identifier.close()
                        if (!closed && id == requestId) {
                            cancelTimeout()
                            onError(error.localizedMessage ?: "تعذر اكتشاف لغة النص.")
                        }
                    }
            } else {
                translateResolved(text, source, target, id)
            }
        }
        pending = task
        handler.postDelayed(task, 150L)
    }

    private data class PendingTranslation(
        val text: String,
        val requestId: Int,
        val translator: Translator
    )

    private val readyKeys = mutableSetOf<String>()
    private val loadingKeys = mutableSetOf<String>()
    private val latestWhileLoading = mutableMapOf<String, PendingTranslation>()
    private val failedModelKeys = mutableSetOf<String>()

    fun retry(text: String, source: String, target: String) {
        failedModelKeys.remove("$source>$target")
        request(text, source, target)
    }

    private fun translateResolved(text: String, source: String, target: String, id: Int) {
        if (source == target) {
            if (id == requestId) {
                cancelTimeout()
                onError("لغة المصدر والهدف متطابقتان.")
            }
            return
        }
        val key = "$source>$target"
        if (key in failedModelKeys) {
            if (id == requestId) {
                cancelTimeout()
                onError("تعذر تجهيز حزمة اللغة. اضغط إعادة المحاولة بعد عودة الإنترنت.")
            }
            return
        }
        val translator = translators.getOrPut(key) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(source)
                    .setTargetLanguage(target)
                    .build()
            )
        }
        if (key in readyKeys) {
            onStatus("translating")
            translateWithReadyModel(text, translator, id, key)
            return
        }

        onStatus("downloading")
        latestWhileLoading[key] = PendingTranslation(text, id, translator)
        if (!loadingKeys.add(key)) return

        translator.downloadModelIfNeeded()
            .addOnSuccessListener {
                readyKeys.add(key)
                loadingKeys.remove(key)
                val latest = latestWhileLoading.remove(key) ?: return@addOnSuccessListener
                if (!closed && latest.requestId == requestId) {
                    onStatus("translating")
                    translateWithReadyModel(latest.text, latest.translator, latest.requestId, key)
                }
            }
            .addOnFailureListener { error ->
                loadingKeys.remove(key)
                failedModelKeys.add(key)
                val latest = latestWhileLoading.remove(key)
                if (!closed && latest?.requestId == requestId) {
                    cancelTimeout()
                    onError(error.localizedMessage ?: "تعذر تجهيز حزمة اللغة.")
                }
            }
    }

    private fun translateWithReadyModel(text: String, translator: Translator, id: Int, key: String) {
        translator.translate(text)
            .addOnSuccessListener { translated ->
                if (!closed && id == requestId) {
                    cancelTimeout()
                    onResult(translated)
                }
            }
            .addOnFailureListener { error ->
                if (!closed && id == requestId) {
                    cancelTimeout()
                    failedModelKeys.add(key)
                    onError(error.localizedMessage ?: "تعذرت الترجمة.")
                }
            }
    }

    fun cancelPending() {
        requestId++
        pending?.let(handler::removeCallbacks)
        pending = null
        cancelTimeout()
    }

    fun close() {
        if (closed) return
        closed = true
        cancelPending()
        translators.values.forEach { runCatching { it.close() } }
        translators.clear()
        readyKeys.clear()
        loadingKeys.clear()
        latestWhileLoading.clear()
        failedModelKeys.clear()
    }
}
