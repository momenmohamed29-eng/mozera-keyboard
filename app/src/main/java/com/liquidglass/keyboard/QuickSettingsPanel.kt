package com.liquidglass.keyboard

/**
 * Quick settings panel (v26 split from LiquidGlassImeService — the4,100-line monolith
 * the user flagged: "ملف حجمه كبير جدا بدون سبب").
 */
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

    internal fun LiquidGlassImeService.createQuickSettingsPanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = panelSurface(16, true)
        }
        HonorGlassBridge.applyBodyMaterial(panel, 16)
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = "الأدوات السريعة"
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        titleRow.addView(makeActionButton("تعديل") {
            isQuickSettingsVisible = false
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra("open_toolbar_customizer", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }, LinearLayout.LayoutParams(dp(68), dp(38)))
        titleRow.addView(makeActionButton("×") {
            isQuickSettingsVisible = false
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(40), dp(38)))
        panel.addView(titleRow)

        // Gboard-style toggle chips: functional one-tap controls with state
        // (user feedback 2026-12-23: quick settings like Gboard).
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(4))
        }
        fun chip(label: String, onClick: () -> Unit): TextView = makeActionButton(label, onClick).apply {
            textSize = 11f
            maxLines = 1
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = if (HonorGlassBridge.isAvailable()) clearGlassKeyDrawable(true)
                else glassKeyDrawable(true, false)
            contentDescription = label
        }
        val oneHandMode = KeyboardPrefs.getOneHandMode(this)
        chipRow.addView(
            chip("✋ يد واحدة: ${OneHandModePolicy.stateLabel(oneHandMode)}") {
                KeyboardPrefs.setOneHandMode(
                    this,
                    OneHandModePolicy.cycle(oneHandMode)
                )
                setInputView(onCreateInputView())
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        val hapticOn = KeyboardPrefs.isHapticEnabled(this)
        val splitOn = KeyboardPrefs.isSplitMode(this)
        chipRow.addView(
            chip(if (splitOn) "تقسيم: تشغيل" else "تقسيم: إيقاف") {
                KeyboardPrefs.setSplitMode(this, !splitOn)
                setInputView(onCreateInputView())
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        chipRow.addView(
            chip(if (hapticOn) "اهتزاز: تشغيل" else "اهتزاز: إيقاف") {
                KeyboardPrefs.setHapticEnabled(this, !hapticOn)
                isQuickSettingsVisible = false
                setInputView(onCreateInputView())
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        chipRow.addView(
            chip(if (isTranslationPanelVisible) "文 ترجمة: تشغيل" else "文 ترجمة") {
                runToolbarAction("translate")
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        chipRow.addView(
            chip(if (isClipboardPanelVisible) "▣ حافظة: تشغيل" else "▣ حافظة") {
                runToolbarAction("clipboard")
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        chipRow.addView(
            chip("🎤 صوت") {
                isQuickSettingsVisible = false
                setInputView(onCreateInputView())
                launchVoiceInput()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        chipRow.addView(
            chip("⚙ إعدادات") {
                runToolbarAction("settings")
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(chipRow)
        }
        panel.addView(chipScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val actionScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // The toggle chips above already own translate/clipboard/voice/
        // settings — showing them again in the actions row was the
        // "translation appears twice" complaint (2026-12-23).
        val chipOwned = setOf("translate", "clipboard", "voice", "settings")
        val visibleActions = KeyboardPrefs.getToolbarActions(this)
            .filter { it !in chipOwned }
            .take(KeyboardPrefs.getToolbarVisibleCount(this))
        visibleActions.forEach { action ->
            val label = toolbarLabel(action)
            actions.addView(makeActionButton(label) {
                runToolbarAction(action)
            }.apply {
                textSize = 10f
                gravity = Gravity.CENTER
                compoundDrawablePadding = dp(4)
                setCompoundDrawablesWithIntrinsicBounds(0, toolbarIconResource(action), 0, 0)
                setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.mozera_text_primary)))
                contentDescription = label
            }, LinearLayout.LayoutParams(dp(76), dp(58)).apply {
                leftMargin = dp(2)
                rightMargin = dp(2)
            })
        }
        actionScroll.addView(actions)
        panel.addView(actionScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(62)
        ))
        return panel
    }

    internal fun LiquidGlassImeService.translationLanguageCodes(source: Boolean): List<String> {
        val supported = runCatching {
            com.google.mlkit.nl.translate.TranslateLanguage.getAllLanguages().sorted()
        }.getOrDefault(
            listOf(
                "ar", "en", "fr", "es", "de", "it", "pt", "tr", "ru", "zh", "ja", "ko",
                "hi", "ur", "fa", "ms", "id", "bn", "sw", "nl", "sv", "pl", "uk", "th",
                "vi", "fil", "cs", "el", "he", "ro", "bg", "da", "fi", "hu", "no"
            )
        )
        return if (source) listOf("auto") + supported else supported
    }

    /**
     * In-keyboard language sheet (user feedback 2026-12-23): the old
     * AlertDialog from the IME service never appeared — the picker must live
     * INSIDE the keyboard like Gboard's "Translate from" list.
     */
    internal fun LiquidGlassImeService.openTranslationLanguageSheet(source: Boolean) {
        translationLangSheetSource = source
        isTranslationLangSheetVisible = true
        isTranslationPanelVisible = true
        setInputView(onCreateInputView())
    }

    internal fun LiquidGlassImeService.translationSheetLabel(code: String): String {
        if (code == "auto") return "كشف اللغة تلقائيًا"
        return runCatching {
            val locale = Locale.forLanguageTag(code)
            val en = locale.getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
            val ar = locale.getDisplayLanguage(Locale("ar"))
            if (ar.isBlank() || ar.equals(en, true)) en else "$ar • $en"
        }.getOrDefault(code)
    }
