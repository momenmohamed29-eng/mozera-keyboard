package com.liquidglass.keyboard

/**
 * Translation panel + language sheet + edit helpers (v26 split from LiquidGlassImeService — the4,100-line monolith
 * the user flagged: "ملف حجمه كبير جدا بدون سبب").
 */
import android.content.ClipData
import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.mlkit.nl.translate.Translator
import java.util.Locale

    internal fun LiquidGlassImeService.createTranslationLanguageSheet(): View {
        val svc = this
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(7), dp(9), dp(9))
            background = panelSurface(16, true)
        }
        HonorGlassBridge.applyBodyMaterial(panel, 16)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = if (translationLangSheetSource) "ترجمة من" else "ترجمة إلى"
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        header.addView(makeActionButton("×") {
            isTranslationLangSheetVisible = false
            setInputView(onCreateInputView())
        }.apply { textSize = 16f }, LinearLayout.LayoutParams(dp(40), dp(40)))
        panel.addView(header)

        val search = EditText(this).apply {
            hint = "ابحث عن لغة…"
            setSingleLine(true)
            setTextColor(getColor(R.color.mozera_text_primary))
            setHintTextColor(getColor(R.color.mozera_text_secondary))
            textSize = 13f
            setPadding(dp(9), 4, dp(9), 4)
            background = glassKeyDrawable(false, false)
            layoutDirection = if (currentLanguage.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        panel.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply {
            topMargin = dp(4)
            bottomMargin = dp(4)
        })

        val source = translationLangSheetSource
        val current = if (source) translationSourceLanguage else translationTargetLanguage
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val supported = translationLanguageCodes(source)
        val recent = KeyboardPrefs.getRecentTranslationLanguages(svc)

        fun populate(query: String) {
            list.removeAllViews()
            val ordered = RecentLanguagePolicy.ordered(
                recent = recent,
                all = supported,
                query = query,
                labelFor = { code -> translationSheetLabel(code) }
            )
            ordered.forEach { code ->
                val selected = code == current
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(46)
                    setPadding(dp(8), dp(5), dp(8), dp(5))
                    isClickable = true
                    isFocusable = true
                    background = glassKeyDrawable(false, false)
                    setOnClickListener {
                        clearLiveComposition()
                        if (source) {
                            translationSourceLanguage = code
                            KeyboardPrefs.setTranslationSource(svc, code)
                        } else {
                            translationTargetLanguage = code
                            KeyboardPrefs.setTranslationTarget(svc, code)
                        }
                        KeyboardPrefs.recordTranslationLanguage(svc, code)
                        isTranslationLangSheetVisible = false
                        setInputView(onCreateInputView())
                    }
                }
                row.addView(TextView(this).apply {
                    text = if (selected) "✓" else "  "
                    textSize = 15f
                    setTextColor(getColor(R.color.mozera_accent_soft))
                }, LinearLayout.LayoutParams(dp(28), dp(32)))
                row.addView(TextView(this).apply {
                    text = translationSheetLabel(code)
                    textSize = 14f
                    setTextColor(getColor(R.color.mozera_text_primary))
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, dp(34), 1f))
                list.addView(row, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(2) })
            }
            if (ordered.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "لا توجد لغة بهذا الاسم."
                    setTextColor(getColor(R.color.mozera_text_secondary))
                    textSize = 12f
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                })
            }
        }
        populate("")
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                populate(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        scroll.addView(list)
        panel.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300))
        )
        return panel
    }

    internal fun LiquidGlassImeService.createTranslationPanel(): View {
        // Gboard-style composer: [source pill] ⇄ [target pill] on top, live
        // translate field below (reference screenshots 182030/182037).
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(4), dp(7), dp(5))
            background = panelSurface(14, true)
        }
        HonorGlassBridge.applyBodyMaterial(panel, 16)

        val languageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun languageButton(label: String, onClick: () -> Unit): TextView =
            makeActionButton(label, onClick).apply {
                textSize = 10.5f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        languageRow.addView(languageButton(translationLanguageLabel(translationSourceLanguage)) {
            openTranslationLanguageSheet(source = true)
        }.apply {
            background = glassKeyDrawable(true, false)
            minHeight = dp(34)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        languageRow.addView(languageButton("⇄") {
            clearLiveComposition()
            val oldSource = translationSourceLanguage
            val oldTarget = translationTargetLanguage
            translationSourceLanguage = if (oldTarget == "auto") "en" else oldTarget
            translationTargetLanguage = if (oldSource == "auto") {
                if (oldTarget == "en") "ar" else "en"
            } else oldSource
            KeyboardPrefs.setTranslationTarget(this, translationTargetLanguage)
            KeyboardPrefs.setTranslationSource(this, translationSourceLanguage)
            KeyboardPrefs.recordTranslationLanguage(this, translationSourceLanguage)
            KeyboardPrefs.recordTranslationLanguage(this, translationTargetLanguage)
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(38), dp(34)))
        languageRow.addView(languageButton(translationLanguageLabel(translationTargetLanguage)) {
            openTranslationLanguageSheet(source = false)
        }.apply {
            background = glassKeyDrawable(true, false)
            minHeight = dp(34)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        val status = TextView(this).apply {
            text = "●"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.mozera_text_secondary))
            contentDescription = "حالة الترجمة: جاهزة"
        }
        translationStatusView = status
        languageRow.addView(status, LinearLayout.LayoutParams(dp(20), dp(32)))
        val statusLabel = TextView(this).apply {
            text = ""
            textSize = 9f
            maxLines = 1
            visibility = View.GONE
            setTextColor(getColor(R.color.mozera_accent_soft))
            gravity = Gravity.CENTER_VERTICAL
        }
        translationStatusLabel = statusLabel
        statusLabel.setOnClickListener {
            val text = translationDraft
            if (text.isNotBlank()) {
                translationErrorNotified = false
                statusLabel.text = "إعادة المحاولة"
                statusLabel.setTextColor(getColor(R.color.mozera_accent_soft))
                val source = resolveTranslationSource(text)
                liveTranslationController?.retry(text, source, resolveTranslationTarget(text))
                    ?: requestLiveTranslation(text)
            }
        }
        languageRow.addView(statusLabel, LinearLayout.LayoutParams(dp(62), dp(32)))
        languageRow.addView(languageButton("×") {
            finishLiveTranslation()
            liveTranslationController?.close()
            liveTranslationController = null
            isTranslationPanelVisible = false
            translationStatusView = null
            translationStatusLabel = null
            translationInputField = null
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(32), dp(32)))
        panel.addView(languageRow)

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val editor = EditText(this).apply {
            setText(translationDraft)
            setTextColor(getColor(R.color.mozera_text_primary))
            setHintTextColor(getColor(R.color.mozera_text_secondary))
            hint = "اكتب… والترجمة تدخل المحادثة مباشرة"
            textSize = 13f
            minLines = 1
            maxLines = 1
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setPadding(dp(8), 0, dp(8), 0)
            background = glassKeyDrawable(false, false)
            showSoftInputOnFocus = false
            isFocusable = true
            isFocusableInTouchMode = true
            setOnFocusChangeListener { _, hasFocus -> if (hasFocus) translationInputField = this }
            setSelection(text?.length ?: 0)
        }
        translationInputField = editor
        inputRow.addView(editor, LinearLayout.LayoutParams(0, dp(40), 1f))
        panel.addView(inputRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
        ).apply { topMargin = dp(3) })

        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                translationDraft = s?.toString().orEmpty()
                translationStatusView?.apply {
                    // Live translation (user 2026-12-23: text must flow into
                    // the chat automatically — no translate button).
                    text = if (translationDraft.isBlank()) "●" else "…"
                    setTextColor(
                        if (translationDraft.isBlank()) getColor(R.color.mozera_text_secondary)
                        else getColor(R.color.mozera_accent_soft)
                    )
                    contentDescription = if (translationDraft.isBlank()) "جاهزة" else "جارٍ الترجمة"
                }
                requestLiveTranslation(translationDraft)
                updateSmartSuggestions()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        editor.post {
            if (translationDraft.isNotBlank()) requestLiveTranslation(translationDraft)
        }
        return panel
    }

    internal fun LiquidGlassImeService.requestLiveTranslation(source: String) {
        if (!isTranslationPanelVisible || source.isBlank()) {
            if (source.isBlank()) clearLiveComposition()
            return
        }
        // Never block on the NO_PERSONALIZED_LEARNING flag: search boxes
        // (Honor AI search, browser bars) set it, and Gboard still translates
        // there — that gate made live translation dead in every search field
        // (user feedback: "no translation works at all").
        if (isPasswordField() || !KeyboardPrefs.isTranslationEnabled(this)) return
        val connection = translationInputConnection ?: currentInputConnection ?: return
        translationInputConnection = connection
        val resolvedSource = resolveTranslationSource(source)
        val resolvedTarget = resolveTranslationTarget(source)
        KeyboardPrefs.recordTranslationLanguage(this, resolvedSource)
        KeyboardPrefs.recordTranslationLanguage(this, resolvedTarget)
        // Gboard pass-through: translating into the same language is identity,
        // not an error — no red dot, no model call, no flicker.
        if (resolvedTarget == resolvedSource || resolvedTarget == "auto") {
            runCatching { connection.setComposingText(source, 1) }
            translationStatusView?.apply {
                text = "●"
                setTextColor(getColor(R.color.mozera_status_success))
                contentDescription = "الترجمة تعمل"
            }
            translationStatusLabel?.apply {
                text = ""
                visibility = View.GONE
            }
            return
        }
        // Gboard-style: the chat field only ever shows the TRANSLATED text —
        // never flash the source in and out while the engine is thinking
        // (that was the stutter: source → translation → source on every key).
        val controller = liveTranslationController ?: LiveTranslationController(
            this,
            onResult = { translated ->
                val activeConnection = translationInputConnection
                if (isTranslationPanelVisible && activeConnection != null &&
                    currentInputConnection === activeConnection
                ) {
                    translationStatusView?.apply {
                        text = "●"
                        setTextColor(getColor(R.color.mozera_status_success))
                        contentDescription = "الترجمة تعمل"
                    }
                    translationStatusLabel?.apply {
                        text = ""
                        visibility = View.GONE
                    }
                    translationErrorNotified = false
                    runCatching { activeConnection.setComposingText(translated, 1) }
                }
            },
            onError = { message ->
                if (isTranslationPanelVisible) {
                    translationStatusView?.apply {
                        text = "●"
                        setTextColor(getColor(R.color.mozera_accent))
                        contentDescription = "تعذر تنفيذ الترجمة"
                    }
                    translationStatusLabel?.apply {
                        text = "إعادة المحاولة"
                        visibility = View.VISIBLE
                        isClickable = true
                        setTextColor(getColor(R.color.mozera_accent_soft))
                    }
                    if (!translationErrorNotified) {
                        translationErrorNotified = true
                        showToolbarMessage("تعذرت الترجمة. افحص الإنترنت أو أعد تنزيل حزمة اللغة.")
                    }
                }
            },
            onStatus = { state ->
                if (isTranslationPanelVisible) {
                    translationStatusView?.apply {
                        text = "●"
                        setTextColor(getColor(R.color.mozera_accent_soft))
                        contentDescription = if (state == "downloading") {
                            "جارٍ تجهيز حزمة اللغة"
                        } else "جارٍ تنفيذ الترجمة"
                    }
                    translationStatusLabel?.apply {
                        text = if (state == "downloading") "تجهيز اللغة" else ""
                        visibility = if (state == "downloading") View.VISIBLE else View.GONE
                        isClickable = false
                        setTextColor(getColor(R.color.mozera_accent_soft))
                    }
                }
            }
        ).also { liveTranslationController = it }
        controller.request(source, resolvedSource, resolvedTarget)
    }

    /**
     * The stored target defaults to "auto", which ML Kit cannot translate to.
     * Until the user picks a language, auto means "the other side": Arabic
     * input translates to English and everything else to Arabic — the same
     * out-of-the-box behaviour as Gboard.
     */
    internal fun LiquidGlassImeService.resolveTranslationTarget(source: String): String {
        val pref = translationTargetLanguage
        if (pref != "auto") return pref
        return if (resolveTranslationSource(source) == "ar") "en" else "ar"
    }

    internal fun LiquidGlassImeService.resolveTranslationSource(source: String): String {
        if (translationSourceLanguage != "auto") return translationSourceLanguage
        val supported = com.google.mlkit.nl.translate.TranslateLanguage.getAllLanguages()
        return when {
            source.any { it in '\u0600'..'\u06FF' } -> {
                currentLanguage.localeTag.substringBefore('-')
                    .takeIf { it in setOf("ar", "fa", "ur") && it in supported } ?: "ar"
            }
            source.any { it in '\u0400'..'\u04FF' } -> {
                currentLanguage.localeTag.substringBefore('-')
                    .takeIf { it in setOf("ru", "uk") && it in supported } ?: "ru"
            }
            source.any { it in '\u0900'..'\u097F' } -> "hi"
            else -> currentLanguage.localeTag.substringBefore('-')
                .takeIf { it in supported } ?: "en"
        }
    }

    internal fun LiquidGlassImeService.clearLiveComposition() {
        liveTranslationController?.cancelPending()
        runCatching { translationInputConnection?.setComposingText("", 1) }
    }

    internal fun LiquidGlassImeService.finishLiveTranslation() {
        liveTranslationController?.cancelPending()
        runCatching { translationInputConnection?.finishComposingText() }
    }

    internal fun LiquidGlassImeService.runToolbarAction(action: String) {
        when (action) {
            "copy" -> performClipboardEdit("copy")
            "cut" -> performClipboardEdit("cut")
            "paste" -> performClipboardEdit("paste")
            "translate" -> {
                if (isSensitiveEditor()) {
                    showToolbarMessage("الترجمة متوقفة داخل الحقول الحساسة لحماية النص.")
                    return
                }
                if (!KeyboardPrefs.isTranslationEnabled(this)) {
                    showToolbarMessage("الترجمة متوقفة. فعّلها من إعدادات MOZERA.")
                    return
                }
                val connection = currentInputConnection ?: return
                val selected = connection.getSelectedText(0)?.toString().orEmpty()
                translationInputConnection = connection
                translationDraft = selected
                // Restore BOTH languages every open — the sheet's source pick
                // used to vanish on close (user feedback: "I pick the language
                // and it's gone when I come back").
                translationSourceLanguage = KeyboardPrefs.getTranslationSource(this)
                val savedTarget = KeyboardPrefs.getTranslationTarget(this)
                translationTargetLanguage = if (savedTarget == "auto") {
                    if (currentLanguage.isArabic) "en" else "ar"
                } else savedTarget
                translationErrorNotified = false
                isQuickSettingsVisible = false
                isClipboardPanelVisible = false
                isTextEditSheetVisible = false
                isEmojiPanelVisible = false
                clearEmojiSessionState()
                isTranslationPanelVisible = true
                setInputView(onCreateInputView())
            }
            "stickers" -> {
                isStickerPanelVisible = true
                isEmojiPanelVisible = false
                isTextEditSheetVisible = false
                clearEmojiSessionState()
                setInputView(onCreateInputView())
            }
            "emoji" -> {
                openEmojiPanel()
            }
            "clipboard" -> {
                isQuickSettingsVisible = false
                isClipboardPanelVisible = true
                isTextEditSheetVisible = false
                isEmojiPanelVisible = false
                clearEmojiSessionState()
                setInputView(onCreateInputView())
            }
            "text_edit" -> {
                isTextEditSheetVisible = true
                isQuickSettingsVisible = false
                isClipboardPanelVisible = false
                isTranslationPanelVisible = false
                isTranslationLangSheetVisible = false
                isEmojiPanelVisible = false
                isStickerPanelVisible = false
                clearEmojiSessionState()
                setInputView(onCreateInputView())
            }
            "voice" -> launchVoiceInput()
            "settings" -> {
                isQuickSettingsVisible = false
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            "save_snippet" -> saveSelectedSnippet()
        }
    }

    internal fun LiquidGlassImeService.performClipboardEdit(action: String) {
        if (isSensitiveEditor()) {
            showToolbarMessage("أدوات الحافظة متوقفة داخل الحقول الحساسة.")
            return
        }
        val editor = if (isTranslationPanelVisible) translationInputField else null
        if (editor != null && editor.hasFocus()) {
            val start = editor.selectionStart.coerceAtLeast(0)
            val end = editor.selectionEnd.coerceAtLeast(0)
            when (action) {
                "copy", "cut" -> {
                    if (start == end) {
                        showToolbarMessage("حدد نصًا أولاً.")
                        return
                    }
                    val selected = editor.text.substring(minOf(start, end), maxOf(start, end))
                    clipboardManager.setPrimaryClip(ClipData.newPlainText("MOZERA", selected))
                    if (action == "cut") editor.text?.delete(minOf(start, end), maxOf(start, end))
                    translationDraft = editor.text?.toString().orEmpty()
                    showToolbarMessage(if (action == "cut") "تم القص" else "تم النسخ")
                }
                "paste" -> {
                    val service = this
                    clipboardExecutor.execute {
                        val clip = runCatching {
                            clipboardManager.primaryClip?.getItemAt(0)
                                ?.coerceToText(service)?.toString().orEmpty()
                        }.getOrDefault("")
                        handler.post {
                            if (clip.isBlank()) showToolbarMessage("الحافظة فارغة.")
                            else editor.text?.replace(minOf(start, end), maxOf(start, end), clip)
                            translationDraft = editor.text?.toString().orEmpty()
                        }
                    }
                    return
                }
            }
            return
        }
        val connection = currentInputConnection ?: return
        when (action) {
            "copy", "cut" -> {
                val selected = connection.getSelectedText(0)?.toString().orEmpty()
                if (selected.isBlank()) {
                    showToolbarMessage("حدد نصًا أولاً.")
                    return
                }
                clipboardManager.setPrimaryClip(ClipData.newPlainText("MOZERA", selected))
                if (action == "cut") connection.commitText("", 1)
                showToolbarMessage(if (action == "cut") "تم القص" else "تم النسخ")
            }
            "paste" -> {
                val service = this
                clipboardExecutor.execute {
                    val clip = runCatching {
                        clipboardManager.primaryClip?.getItemAt(0)
                            ?.coerceToText(service)?.toString().orEmpty()
                    }.getOrDefault("")
                    handler.post {
                        if (clip.isBlank()) showToolbarMessage("الحافظة فارغة.")
                        else currentInputConnection?.commitText(clip, 1)
                    }
                }
            }
        }
    }


    internal fun LiquidGlassImeService.translationLanguageLabel(code: String): String {
        if (code == "auto") return "تلقائي"
        val locale = Locale.forLanguageTag(code)
        val name = locale.getDisplayLanguage(Locale("ar")).ifBlank { code }
        return "$name (${code})"
    }
