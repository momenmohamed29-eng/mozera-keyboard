package com.liquidglass.keyboard

import android.content.Context
import android.view.inputmethod.EditorInfo

internal enum class LearningOrigin {
    TYPED,
    ACCEPTED_SUGGESTION,
    AUTOCORRECT,
    CLIPBOARD_PASTE,
    SYSTEM_PASTE,
    TOOLBAR_PASTE,
    VOICE,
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
    fun canLearn(
        masterEnabled: Boolean,
        personalDataEnabled: Boolean,
        sensitiveEditor: Boolean,
        noPersonalizedLearning: Boolean,
        origin: LearningOrigin,
        category: LearningCategory
    ): Boolean
}

internal object LearningEligibilityPolicy : LearningEligibilityPolicyContract {
    override fun canLearn(
        masterEnabled: Boolean,
        personalDataEnabled: Boolean,
        sensitiveEditor: Boolean,
        noPersonalizedLearning: Boolean,
        origin: LearningOrigin,
        category: LearningCategory
    ): Boolean {
        // Fail-closed: sensitive editors and no-personalized-learning flag
        // block all origins, including explicit MANUAL dictionary actions.
        if (sensitiveEditor) return false
        if (noPersonalizedLearning) return false
        // Explicit user actions are allowed once the editor is safe.
        if (origin == LearningOrigin.MANUAL) return true
        // Any paste origin is never learned.
        if (origin == LearningOrigin.CLIPBOARD_PASTE ||
            origin == LearningOrigin.SYSTEM_PASTE ||
            origin == LearningOrigin.TOOLBAR_PASTE
        ) return false
        // Master OFF blocks every automatic category.
        if (!masterEnabled) return false
        // Personal-data categories require the separate opt-in.
        val personalCategory = category == LearningCategory.EMAIL ||
            category == LearningCategory.PHONE
        if (personalCategory && !personalDataEnabled) return false
        return true
    }

    fun canLearn(
        context: Context,
        editorInfo: EditorInfo?,
        origin: LearningOrigin,
        category: LearningCategory
    ): Boolean {
        val sensitive = isSensitiveEditor(editorInfo)
        val noLearning = editorInfo?.imeOptions?.let {
            it and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        } ?: true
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
        editorInfo: EditorInfo?,
        masterEnabled: Boolean,
        personalDataEnabled: Boolean,
        origin: LearningOrigin,
        category: LearningCategory
    ): Boolean = canLearn(
        masterEnabled = masterEnabled,
        personalDataEnabled = personalDataEnabled,
        sensitiveEditor = isSensitiveEditor(editorInfo),
        noPersonalizedLearning = editorInfo?.imeOptions?.let {
            it and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        } ?: true,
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
}

internal object LearningGate : LearningEligibilityPolicyContract by LearningEligibilityPolicy
internal object LearningGatePolicy : LearningEligibilityPolicyContract by LearningEligibilityPolicy
internal object LearningPolicy : LearningEligibilityPolicyContract by LearningEligibilityPolicy