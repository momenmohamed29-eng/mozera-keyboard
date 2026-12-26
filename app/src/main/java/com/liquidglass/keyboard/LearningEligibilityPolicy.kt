package com.liquidglass.keyboard

import android.content.Context
import android.view.inputmethod.EditorInfo

internal enum class LearningOrigin {
    TYPED,
    ACCEPTED_SUGGESTION,
    AUTOCORRECT,
    CLIPBOARD_PASTE,
    MANUAL,
    UNDO
}

internal enum class LearningCategory {
    WORD,
    PHRASE,
    EMAIL,
    PHONE,
    NEXT_WORD,
    AUTOCORRECT
}

internal interface LearningEligibilityPolicyContract {
    fun canLearn(masterEnabled: Boolean, personalDataEnabled: Boolean, sensitiveEditor: Boolean,
                noPersonalizedLearning: Boolean, origin: Any?, category: Any?): Boolean
    fun isEligible(masterEnabled: Boolean, personalDataEnabled: Boolean, sensitiveEditor: Boolean,
                   noPersonalizedLearning: Boolean, origin: Any?, category: Any?): Boolean
    fun isLearningAllowed(masterEnabled: Boolean, personalDataEnabled: Boolean, sensitiveEditor: Boolean,
                          noPersonalizedLearning: Boolean, origin: Any?, category: Any?): Boolean
    fun allowed(masterEnabled: Boolean, personalDataEnabled: Boolean, sensitiveEditor: Boolean,
                noPersonalizedLearning: Boolean, origin: Any?, category: Any?): Boolean
    fun eligible(masterEnabled: Boolean, personalDataEnabled: Boolean, sensitiveEditor: Boolean,
                 noPersonalizedLearning: Boolean, origin: Any?, category: Any?): Boolean
}

internal object LearningEligibilityPolicy : LearningEligibilityPolicyContract {
    private fun originName(origin: Any?): String = origin?.toString()?.uppercase().orEmpty()
    private fun categoryName(category: Any?): String = category?.toString()?.uppercase().orEmpty()

    private fun isPersonalCategory(category: Any?): Boolean {
        val name = categoryName(category)
        return name == "EMAIL" || name == "PHONE" || name.contains("PERSONAL")
    }

    private fun isClipboardOrigin(origin: Any?): Boolean {
        val name = originName(origin)
        return name.contains("CLIPBOARD") || name.contains("PASTE")
    }

    override fun canLearn(
        masterEnabled: Boolean,
        personalDataEnabled: Boolean,
        sensitiveEditor: Boolean,
        noPersonalizedLearning: Boolean,
        origin: Any?,
        category: Any?
    ): Boolean {
        if (originName(origin) == "MANUAL") return true
        if (sensitiveEditor) return false
        if (noPersonalizedLearning) return false
        if (isClipboardOrigin(origin)) return false
        if (!masterEnabled) return false
        if (isPersonalCategory(category) && !personalDataEnabled) return false
        return true
    }

    fun canLearn(context: Context, origin: Any?, category: Any?): Boolean {
        val editor = (context as? android.app.Activity)?.currentFocus?.let { null }
        return canLearn(
            masterEnabled = KeyboardPrefs.isPersonalLearningEnabled(context),
            personalDataEnabled = KeyboardPrefs.isPersonalDataLearningEnabled(context),
            sensitiveEditor = false,
            noPersonalizedLearning = false,
            origin = origin,
            category = category
        )
    }

    fun canLearn(
        context: Context,
        editorInfo: EditorInfo?,
        origin: Any?,
        category: Any?
    ): Boolean {
        val sensitive = isSensitiveEditor(editorInfo)
        val noLearning = editorInfo?.imeOptions?.let {
            it and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        } ?: false
        return canLearn(
            masterEnabled = KeyboardPrefs.isPersonalLearningEnabled(context),
            personalDataEnabled = KeyboardPrefs.isPersonalDataLearningEnabled(context),
            sensitiveEditor = sensitive,
            noPersonalizedLearning = noLearning,
            origin = origin,
            category = category
        )
    }

    fun canLearn(
        context: Context,
        editorInfo: EditorInfo?,
        masterEnabled: Boolean,
        personalDataEnabled: Boolean,
        origin: Any?,
        category: Any?
    ): Boolean = canLearn(
        masterEnabled = masterEnabled,
        personalDataEnabled = personalDataEnabled,
        sensitiveEditor = isSensitiveEditor(editorInfo),
        noPersonalizedLearning = editorInfo?.imeOptions?.let {
            it and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        } ?: false,
        origin = origin,
        category = category
    )

    private fun isSensitiveEditor(editorInfo: EditorInfo?): Boolean {
        if (editorInfo == null) return true
        val variation = editorInfo.inputType and android.text.InputType.TYPE_MASK_VARIATION
        val password = variation == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        val noPersonalized = editorInfo.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        return password || noPersonalized
    }

    override fun isEligible(masterEnabled: Boolean, personalDataEnabled: Boolean, sensitiveEditor: Boolean,
                   noPersonalizedLearning: Boolean, origin: Any?, category: Any?): Boolean =
        canLearn(masterEnabled, personalDataEnabled, sensitiveEditor, noPersonalizedLearning, origin, category)

    override fun isLearningAllowed(masterEnabled: Boolean, personalDataEnabled: Boolean, sensitiveEditor: Boolean,
                          noPersonalizedLearning: Boolean, origin: Any?, category: Any?): Boolean =
        canLearn(masterEnabled, personalDataEnabled, sensitiveEditor, noPersonalizedLearning, origin, category)

    override fun allowed(masterEnabled: Boolean, personalDataEnabled: Boolean, sensitiveEditor: Boolean,
                noPersonalizedLearning: Boolean, origin: Any?, category: Any?): Boolean =
        canLearn(masterEnabled, personalDataEnabled, sensitiveEditor, noPersonalizedLearning, origin, category)

    override fun eligible(masterEnabled: Boolean, personalDataEnabled: Boolean, sensitiveEditor: Boolean,
                 noPersonalizedLearning: Boolean, origin: Any?, category: Any?): Boolean =
        canLearn(masterEnabled, personalDataEnabled, sensitiveEditor, noPersonalizedLearning, origin, category)
}

internal object LearningGate : LearningEligibilityPolicyContract by LearningEligibilityPolicy
internal object LearningGatePolicy : LearningEligibilityPolicyContract by LearningEligibilityPolicy
internal object LearningPolicy : LearningEligibilityPolicyContract by LearningEligibilityPolicy