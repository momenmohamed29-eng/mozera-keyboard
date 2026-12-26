package com.liquidglass.keyboard

/**
 * Voice typing panel (v26 split from LiquidGlassImeService — the4,100-line monolith
 * the user flagged: "ملف حجمه كبير جدا بدون سبب").
 */
import android.Manifest
import android.content.pm.PackageManager
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

    internal fun LiquidGlassImeService.createVoicePanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = panelSurface(16, true)
        }
        HonorGlassBridge.applyBodyMaterial(panel, 16)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = if (currentLanguage.isArabic) "الإملاء الصوتي" else "Voice typing"
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        header.addView(makeActionButton("×") {
            stopInlineVoice(cancel = true)
            isVoicePanelVisible = false
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(38), dp(34)))
        panel.addView(header)
        voiceStatusView = TextView(this).apply {
            text = voiceStatus
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 12f
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        panel.addView(voiceStatusView)
        voiceTranscriptView = TextView(this).apply {
            text = voiceTranscript.ifBlank { if (currentLanguage.isArabic) "اضغط بدء وابدأ الكلام…" else "Tap start and speak…" }
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 15f
            minHeight = dp(48)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            background = glassKeyDrawable(false, false)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        panel.addView(voiceTranscriptView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        voiceStartButton = makeActionButton(if (voiceIsListening) "■ إيقاف" else "● بدء الاستماع") {
            if (voiceIsListening) stopInlineVoice(cancel = false) else startInlineVoice()
        }
        controls.addView(voiceStartButton, LinearLayout.LayoutParams(0, dp(40), 1f))
        controls.addView(makeActionButton("تنسيق") {
            voiceTranscript = VoiceTextFormatter.normalize(voiceTranscript)
            refreshVoicePanel()
        }, LinearLayout.LayoutParams(dp(76), dp(40)))
        controls.addView(makeActionButton("إدراج") {
            val text = voiceTranscript.trim()
            if (text.isNotEmpty()) {
                voiceInsertInProgress = true
                currentInputConnection?.commitText(text, 1)
                handler.postDelayed({ voiceInsertInProgress = false }, 500)
            }
            stopInlineVoice(cancel = true)
            isVoicePanelVisible = false
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(76), dp(40)))
        panel.addView(controls)
        return panel
    }

    internal fun LiquidGlassImeService.refreshVoicePanel() {
        voiceStatusView?.text = voiceStatus
        voiceTranscriptView?.text = voiceTranscript.ifBlank { if (currentLanguage.isArabic) "اضغط بدء وابدأ الكلام…" else "Tap start and speak…" }
        voiceStartButton?.text = if (voiceIsListening) "■ إيقاف" else "● بدء الاستماع"
    }

    internal fun LiquidGlassImeService.startInlineVoice() {
        // Password-only gate (same rule as launchVoiceInput): search boxes
        // set IME_FLAG_NO_PERSONALIZED_LEARNING and must keep the mic alive
        // (user feedback 2026-12-23: "the mic stopped working").
        if (isPasswordField()) {
            showToolbarMessage("الإملاء الصوتي غير متاح داخل كلمات المرور.")
            return
        }
        if (!KeyboardPrefs.isVoiceEnabled(this)) {
            showToolbarMessage("الإملاء الصوتي متوقف من الإعدادات.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showToolbarMessage("إذن الميكروفون غير متاح.")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showToolbarMessage("خدمة التعرف على الكلام غير متاحة على الجهاز.")
            return
        }
        val connection = currentInputConnection ?: return
        val service = this
        voiceRecognitionController?.destroy()
        voiceInputConnection = connection
        voiceHasComposingText = false
        voiceStopRequested = false
        voiceTranscript = ""
        voiceIsListening = true

        val controller = VoiceRecognitionController(this, object : VoiceRecognitionController.Listener {
            override fun onReadyForSpeech() {
                showToolbarMessage("اتكلم الآن…")
            }

            override fun onEndOfSpeech() {
                showToolbarMessage("جاري معالجة الكلام…")
            }

            override fun onError() {
                voiceIsListening = false
                voiceStopRequested = false
                if (voiceHasComposingText) voiceInputConnection?.finishComposingText()
                voiceHasComposingText = false
                voiceInputConnection = null
                voiceRecognitionController = null
                showToolbarMessage("تعذر التعرف على الكلام. حاول مرة أخرى.")
            }

            override fun onResults(results: List<String>) {
                voiceIsListening = false
                voiceStopRequested = false
                val finalText = results.firstOrNull().orEmpty().trim()
                if (finalText.isNotEmpty() && currentInputConnection === voiceInputConnection) {
                    service.voiceInsertInProgress = true
                    voiceInputConnection?.commitText(finalText, 1)
                    handler.postDelayed({ service.voiceInsertInProgress = false }, 500)
                    showToolbarMessage("تم إدراج النص الصوتي.")
                } else {
                    if (voiceHasComposingText) voiceInputConnection?.finishComposingText()
                    showToolbarMessage("لم يتم التعرف على كلام.")
                }
                voiceHasComposingText = false
                voiceInputConnection = null
                voiceRecognitionController = null
            }

            override fun onPartialResult(text: String) {
                val partial = text.trim()
                if (partial.isNotEmpty() && currentInputConnection === voiceInputConnection) {
                    voiceTranscript = partial
                    voiceHasComposingText = voiceInputConnection?.setComposingText(partial, 1) == true
                }
            }
        })
        voiceRecognitionController = controller
        showToolbarMessage("الميكروفون يعمل…")
        if (!controller.start(currentLanguage.localeTag)) {
            voiceIsListening = false
            voiceInputConnection = null
            voiceRecognitionController = null
            showToolbarMessage("تعذر بدء الاستماع. حاول مرة أخرى.")
        }
    }

    internal fun LiquidGlassImeService.stopInlineVoice(cancel: Boolean) {
        if (cancel) {
            if (voiceHasComposingText) voiceInputConnection?.setComposingText("", 1)
            voiceIsListening = false
            voiceStopRequested = false
            voiceHasComposingText = false
            voiceInputConnection = null
            voiceRecognitionController?.cancel()
            voiceRecognitionController = null
            return
        }
        if (voiceIsListening && !voiceStopRequested) {
            // Keep the composing region alive until the recognizer returns its
            // final result; otherwise the final phrase would be inserted twice.
            voiceStopRequested = true
            voiceRecognitionController?.stopListening()
            showToolbarMessage("جاري إنهاء الإملاء…")
        }
    }
