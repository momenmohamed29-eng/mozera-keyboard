package com.liquidglass.keyboard

import android.content.Context

object KeyboardPrefs {
    private const val PREFS_NAME = "liquid_glass_prefs"
    private const val KEY_HEIGHT_DP = "key_height_dp"
    private const val KEY_OPACITY = "glass_opacity"
    private const val KEY_BLUR = "glass_blur"
    private const val KEY_SHOW_NUM_ROW = "show_num_row"
    private const val KEY_ARABIC_DIGITS = "arabic_digits"
    private const val KEY_HAPTIC = "haptic_enabled"
    private const val KEY_LANGUAGE = "keyboard_language"
    private const val KEY_LAST_ARABIC_LANGUAGE = "last_arabic_language"
    private const val KEY_LANGUAGE_BUTTON_ACTION = "language_button_action"
    private const val KEY_ENABLED_LANGUAGE_IDS = "enabled_language_ids"
    private const val KEY_SPACE_SWIPE_LANGUAGE = "space_swipe_language"
    private const val KEY_KEYBOARD_STYLE = "keyboard_style"
    private const val KEY_TOOLBAR_ACTIONS = "toolbar_actions"
    private const val KEY_TOOLBAR_VISIBLE_COUNT = "toolbar_visible_count"
    private const val KEY_SPACEBAR_CONTENT = "spacebar_content"
    private const val KEY_REDUCED_MOTION = "reduced_motion"
    private const val KEY_SHOW_SUGGESTIONS = "show_suggestions"
    private const val KEY_AUTOCORRECT = "autocorrect_enabled"
    private const val KEY_ARABIC_HAMZA_NORMALIZATION = "arabic_hamza_normalization"
    private const val KEY_PERSONAL_LEARNING = "personal_learning_enabled"
    private const val KEY_PERSONAL_DATA_LEARNING = "personal_data_learning_enabled"
    private const val KEY_SMART_CLIPBOARD = "smart_clipboard_enabled"
    private const val KEY_TRANSLATION_ENABLED = "translation_enabled"
    private const val KEY_TRANSLATION_TARGET = "translation_target"
    private const val KEY_TRANSLATION_SOURCE = "translation_source"
    private const val KEY_CLIPBOARD_SCREENSHOTS = "clipboard_screenshots"
    private const val KEY_CLIPBOARD_TEXT_RETENTION_HOURS = "clipboard_text_retention_hours"
    private const val KEY_CLIPBOARD_IMAGE_RETENTION_HOURS = "clipboard_image_retention_hours"
    private const val KEY_VOICE_ENABLED = "voice_enabled"
    private const val KEY_PREFERRED_REFRESH_RATE = "preferred_refresh_rate"
    private const val KEY_LONG_PRESS_DURATION_MS = "long_press_duration_ms"
    private const val KEY_AUTOMATIC_LANGUAGE_DETECTION = "automatic_language_detection"
    private const val KEY_FLOATING_MODE = "floating_mode"
    private const val KEY_FLOATING_X = "floating_offset_x"
    private const val KEY_FLOATING_Y = "floating_offset_y"
    private const val KEY_FLOATING_SCALE = "floating_scale"

    fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getKeyHeightDp(context: Context): Int =
        prefs(context).getInt(KEY_HEIGHT_DP, 54).coerceIn(42, 74)

    fun setKeyHeightDp(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_HEIGHT_DP, value.coerceIn(42, 74)).apply()
    }

    fun getGlassOpacity(context: Context): Int =
        prefs(context).getInt(KEY_OPACITY, 62).coerceIn(0, 100)

    fun setGlassOpacity(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_OPACITY, value.coerceIn(0, 100)).apply()
    }

    fun getGlassBlur(context: Context): Int =
        prefs(context).getInt(KEY_BLUR, 32).coerceIn(0, 80)

    fun setGlassBlur(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_BLUR, value.coerceIn(0, 80)).apply()
    }

    fun isShowNumRow(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_NUM_ROW, true)

    fun setShowNumRow(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_NUM_ROW, enabled).apply()
    }

    fun isArabicDigits(context: Context): Boolean = isArabicDigits(context, false)

    fun isArabicDigits(context: Context, defaultValue: Boolean): Boolean =
        prefs(context).getBoolean(KEY_ARABIC_DIGITS, defaultValue)

    fun getLanguageId(context: Context): String =
        prefs(context).getString(KEY_LANGUAGE, "ar-EG") ?: "ar-EG"

    fun setLanguageId(context: Context, id: String) {
        val editor = prefs(context).edit().putString(KEY_LANGUAGE, id)
        if (KeyboardLanguages.find(id).isArabic) editor.putString(KEY_LAST_ARABIC_LANGUAGE, id)
        editor.apply()
    }

    fun getLastArabicLanguageId(context: Context): String =
        prefs(context).getString(KEY_LAST_ARABIC_LANGUAGE, "ar-EG") ?: "ar-EG"

    fun getEnabledLanguageIds(context: Context): List<String> {
        val saved = prefs(context).getString(KEY_ENABLED_LANGUAGE_IDS, null)
        return EnabledLanguagePolicy.sanitize(
            saved?.split(","),
            KeyboardLanguages.all.map { it.id },
            listOf("ar-EG", "en-US", getLanguageId(context), getLastArabicLanguageId(context))
        )
    }

    fun setEnabledLanguageIds(context: Context, ids: List<String>) {
        val enabled = EnabledLanguagePolicy.sanitize(
            ids,
            KeyboardLanguages.all.map { it.id },
            listOf("ar-EG", "en-US")
        )
        val current = getLanguageId(context)
        val editor = prefs(context).edit()
            .putString(KEY_ENABLED_LANGUAGE_IDS, enabled.joinToString(","))
        if (current !in enabled) {
            editor.putString(KEY_LANGUAGE, enabled.first())
            val replacement = KeyboardLanguages.find(enabled.first())
            if (replacement.isArabic) editor.putString(KEY_LAST_ARABIC_LANGUAGE, replacement.id)
        }
        editor.apply()
    }

    fun getNextEnabledLanguageId(context: Context, currentId: String): String =
        EnabledLanguagePolicy.next(currentId, getEnabledLanguageIds(context))

    // "switch" is the simple default; "picker" opens the full language list.
    fun getLanguageButtonAction(context: Context): String =
        prefs(context).getString(KEY_LANGUAGE_BUTTON_ACTION, "switch") ?: "switch"

    fun setLanguageButtonAction(context: Context, action: String) {
        prefs(context).edit().putString(KEY_LANGUAGE_BUTTON_ACTION, if (action == "picker") "picker" else "switch").apply()
    }

    // Spacebar shows the active language or stays visually blank; brand animation is retired.
    fun getSpacebarContent(context: Context): String =
        prefs(context).getString(KEY_SPACEBAR_CONTENT, "language")
            ?.takeIf { it == "hidden" } ?: "language"

    fun setSpacebarContent(context: Context, mode: String) {
        val safeMode = if (mode == "hidden") "hidden" else "language"
        prefs(context).edit().putString(KEY_SPACEBAR_CONTENT, safeMode).apply()
    }

    fun isSpaceSwipeLanguageEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPACE_SWIPE_LANGUAGE, true)

    fun setSpaceSwipeLanguageEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPACE_SWIPE_LANGUAGE, enabled).apply()
    }

    val defaultToolbarActions = listOf("clipboard", "copy", "cut", "paste", "translate", "voice", "settings", "emoji", "text_edit", "save_snippet")
    val allToolbarActions = listOf("clipboard", "copy", "cut", "paste", "translate", "emoji", "text_edit", "save_snippet", "voice", "settings")

    fun getToolbarActions(context: Context): List<String> {
        val saved = prefs(context).getString(KEY_TOOLBAR_ACTIONS, null)
        return ToolbarActionPolicy.sanitize(saved, allToolbarActions, defaultToolbarActions)
    }

    fun setToolbarActions(context: Context, actions: List<String>) {
        val raw = actions.joinToString(",")
        val valid = ToolbarActionPolicy.sanitize(raw, allToolbarActions, defaultToolbarActions)
        prefs(context).edit().putString(KEY_TOOLBAR_ACTIONS, valid.joinToString(",")).apply()
    }

    fun getToolbarVisibleCount(context: Context): Int =
        prefs(context).getInt(KEY_TOOLBAR_VISIBLE_COUNT, 5).coerceIn(1, 5)

    fun setToolbarVisibleCount(context: Context, count: Int) {
        prefs(context).edit().putInt(KEY_TOOLBAR_VISIBLE_COUNT, count.coerceIn(1, 5)).apply()
    }

    // Visual profiles affect key shape and surface only, not letter order.
    fun getKeyboardStyle(context: Context): String =
        prefs(context).getString(KEY_KEYBOARD_STYLE, "google")
            ?.takeIf { it in setOf("google", "ios", "samsung") } ?: "google"

    fun setKeyboardStyle(context: Context, style: String) {
        val safeStyle = if (style in setOf("google", "ios", "samsung")) style else "google"
        prefs(context).edit().putString(KEY_KEYBOARD_STYLE, safeStyle).apply()
    }

    fun setArabicDigits(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ARABIC_DIGITS, enabled).apply()
    }

    fun isReducedMotionEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_REDUCED_MOTION, true)

    fun setReducedMotionEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_REDUCED_MOTION, enabled).apply()
    }

    fun isShowSuggestionsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_SUGGESTIONS, true)

    fun setShowSuggestionsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_SUGGESTIONS, enabled).apply()
    }

    /** Learns ordinary words after repeated use; all learning stays on-device. */
    fun isAutocorrectEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOCORRECT, true)

    fun setAutocorrectEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTOCORRECT, enabled).apply()
    }

    fun isArabicHamzaNormalizationEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ARABIC_HAMZA_NORMALIZATION, false)

    fun setArabicHamzaNormalizationEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ARABIC_HAMZA_NORMALIZATION, enabled).apply()
    }

    fun isPersonalLearningEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PERSONAL_LEARNING, true)

    fun setPersonalLearningEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PERSONAL_LEARNING, enabled).apply()
        if (!enabled) {
            PersonalLexiconStore.invalidatePendingWrites()
            NextWordStore.invalidatePendingWrites()
        }
    }

    /** Email addresses and phone numbers require a separate explicit opt-in. */
    fun isPersonalDataLearningEnabled(context: Context): Boolean =
        // Default ON like Gboard: the keyboard learns typed emails/phone
        // numbers locally (user feedback 2026-12-23: "it should learn my
        // email"). Storage stays encrypted and device-local; the settings
        // toggle can turn it off.
        prefs(context).getBoolean(KEY_PERSONAL_DATA_LEARNING, true)

    fun setPersonalDataLearningEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PERSONAL_DATA_LEARNING, enabled).apply()
        if (!enabled) {
            PersonalLexiconStore.invalidatePendingWrites()
            NextWordStore.invalidatePendingWrites()
        }
    }

    fun isSmartClipboardEnabled(context: Context): Boolean =
        // Default ON like Gboard so copied text and screenshots appear in the
        // keyboard immediately (user feedback 2026-12-23). Settings can turn
        // it off.
        prefs(context).getBoolean(KEY_SMART_CLIPBOARD, true)

    fun setSmartClipboardEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SMART_CLIPBOARD, enabled).apply()
    }


    fun isTranslationEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TRANSLATION_ENABLED, true)

    fun setTranslationEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TRANSLATION_ENABLED, enabled).apply()
    }

    /** auto follows the opposite typing language; other values are fixed ML Kit targets. */
    fun getTranslationTarget(context: Context): String =
        prefs(context).getString(KEY_TRANSLATION_TARGET, "auto")
            ?.takeIf { it == "auto" || it.matches(Regex("[a-z]{2,3}")) } ?: "auto"

    fun setTranslationTarget(context: Context, target: String) {
        val safeTarget = target.takeIf { it == "auto" || it.matches(Regex("[a-z]{2,3}")) } ?: "auto"
        prefs(context).edit().putString(KEY_TRANSLATION_TARGET, safeTarget).apply()
    }

    /** Source language ("auto" or a code) — persisted so the sheet's choice survives leaving the panel. */
    fun getTranslationSource(context: Context): String =
        prefs(context).getString(KEY_TRANSLATION_SOURCE, "auto")
            ?.takeIf { it == "auto" || it.matches(Regex("[a-z]{2,3}")) } ?: "auto"

    fun setTranslationSource(context: Context, source: String) {
        val safeSource = source.takeIf { it == "auto" || it.matches(Regex("[a-z]{2,3}")) } ?: "auto"
        prefs(context).edit().putString(KEY_TRANSLATION_SOURCE, safeSource).apply()
    }

    /** Screenshots auto-imported into the smart clipboard (needs the photos permission). */
    fun isScreenshotImportEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLIPBOARD_SCREENSHOTS, false)

    fun setScreenshotImportEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CLIPBOARD_SCREENSHOTS, enabled).apply()
    }

    /**
     * Clipboard retention hours. Missing, wrong-typed (corrupt) or out-of-range
     * stored values fall back to the type default. Zero means "do not expire
     * automatically". Changing a value applies to existing stored entries on
     * the next read and cleanup.
     */
    private fun readRetentionHours(context: Context, key: String, defaultHours: Int): Int {
        val stored = runCatching { prefs(context).getInt(key, defaultHours) }.getOrNull()
        return ClipboardRetentionPolicy.sanitizeSettingHours(stored, defaultHours)
    }

    fun getClipboardTextRetentionHours(context: Context): Int =
        readRetentionHours(
            context,
            KEY_CLIPBOARD_TEXT_RETENTION_HOURS,
            ClipboardRetentionPolicy.DEFAULT_TEXT_HOURS
        )

    fun setClipboardTextRetentionHours(context: Context, hours: Int) {
        val safe = ClipboardRetentionPolicy.sanitizeSettingHours(
            hours,
            ClipboardRetentionPolicy.DEFAULT_TEXT_HOURS
        )
        prefs(context).edit().putInt(KEY_CLIPBOARD_TEXT_RETENTION_HOURS, safe).apply()
    }

    fun getClipboardImageRetentionHours(context: Context): Int =
        readRetentionHours(
            context,
            KEY_CLIPBOARD_IMAGE_RETENTION_HOURS,
            ClipboardRetentionPolicy.DEFAULT_IMAGE_HOURS
        )

    fun setClipboardImageRetentionHours(context: Context, hours: Int) {
        val safe = ClipboardRetentionPolicy.sanitizeSettingHours(
            hours,
            ClipboardRetentionPolicy.DEFAULT_IMAGE_HOURS
        )
        prefs(context).edit().putInt(KEY_CLIPBOARD_IMAGE_RETENTION_HOURS, safe).apply()
    }

    fun isAutomaticLanguageDetectionEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOMATIC_LANGUAGE_DETECTION, true)

    fun setAutomaticLanguageDetectionEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTOMATIC_LANGUAGE_DETECTION, enabled).apply()
    }

    fun getLongPressDurationMs(context: Context): Int =
        LongPressDurationPolicy.normalize(prefs(context).getInt(KEY_LONG_PRESS_DURATION_MS, LongPressDurationPolicy.USE_SYSTEM_DEFAULT))

    fun setLongPressDurationMs(context: Context, durationMs: Int) {
        prefs(context).edit()
            .putInt(KEY_LONG_PRESS_DURATION_MS, LongPressDurationPolicy.normalize(durationMs))
            .apply()
    }

    fun getPreferredRefreshRate(context: Context): Int =
        prefs(context).getInt(KEY_PREFERRED_REFRESH_RATE, 0).takeIf { it in setOf(0, 60, 90, 120) } ?: 0

    fun setPreferredRefreshRate(context: Context, rate: Int) {
        val safeRate = if (rate in setOf(60, 90, 120)) rate else 0
        prefs(context).edit().putInt(KEY_PREFERRED_REFRESH_RATE, safeRate).apply()
    }

    fun isVoiceEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VOICE_ENABLED, true)

    fun setVoiceEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_VOICE_ENABLED, enabled).apply()
    }

    fun isHapticEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC, true)

    fun setHapticEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC, enabled).apply()
    }

    private const val KEY_ONE_HAND_MODE = "one_hand_mode"
    private const val KEY_SPLIT_MODE = "split_mode"

    /** Split keyboard halves with a center gap — repair group4. */
    fun isSplitMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPLIT_MODE, false)

    fun setSplitMode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPLIT_MODE, enabled).apply()
    }

    /** One-handed dock: "off" | "right" | "left" — repair group4. */
    fun getOneHandMode(context: Context): String =
        prefs(context).getString(KEY_ONE_HAND_MODE, OneHandModePolicy.OFF) ?: OneHandModePolicy.OFF

    fun setOneHandMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_ONE_HAND_MODE, mode).apply()
    }

    /** Floating (draggable) keyboard window — repair group3. */
    fun isFloatingMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FLOATING_MODE, false)

    fun setFloatingMode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FLOATING_MODE, enabled).apply()
    }

    fun getFloatingOffset(context: Context): Pair<Int, Int> =
        Pair(
            prefs(context).getInt(KEY_FLOATING_X, 0),
            prefs(context).getInt(KEY_FLOATING_Y, 0)
        )

    fun setFloatingOffset(context: Context, x: Int, y: Int) {
        prefs(context).edit().putInt(KEY_FLOATING_X, x).putInt(KEY_FLOATING_Y, y).apply()
    }

    /** Width fraction of the screen used by the floating window (0.4–1.0). */
    fun getFloatingScale(context: Context): Float =
        prefs(context).getFloat(KEY_FLOATING_SCALE, 0.78f).coerceIn(0.4f, 1f)

    fun setFloatingScale(context: Context, scale: Float) {
        prefs(context).edit().putFloat(KEY_FLOATING_SCALE, scale.coerceIn(0.4f, 1f)).apply()
    }

    private const val KEY_TRANSLATION_RECENT = "translation_recent_languages"

    /** Last five translation languages, newest first (persisted). */
    fun getRecentTranslationLanguages(context: Context): List<String> =
        RecentLanguagePolicy.decode(prefs(context).getString(KEY_TRANSLATION_RECENT, ""))

    fun recordTranslationLanguage(context: Context, code: String) {
        val current = getRecentTranslationLanguages(context)
        val updated = RecentLanguagePolicy.record(current, code)
        if (updated == current) return
        prefs(context).edit()
            .putString(KEY_TRANSLATION_RECENT, RecentLanguagePolicy.encode(updated))
            .apply()
    }
}
