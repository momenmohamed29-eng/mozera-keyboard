package com.liquidglass.keyboard

import android.content.Context

internal object LearningDataEraser {
    data class EraseResult(val success: Boolean, val failedStores: List<String>)

    fun eraseAll(context: Context): EraseResult {
        val ctx = context.applicationContext
        // Invalidate queued writes synchronously before any disk work.
        PersonalLexiconStore.invalidatePendingWrites()
        NextWordStore.invalidatePendingWrites()
        val failed = mutableListOf<String>()

        // PersonalLexiconStore
        runCatching { PersonalLexiconStore.clear(ctx) }.onFailure { failed.add("PersonalLexiconStore") }

        // NextWordStore
        runCatching { NextWordStore.clear(ctx) }.onFailure { failed.add("NextWordStore") }

        // PhraseStore usage
        runCatching { PhraseStore.clearUsage() }.onFailure { failed.add("PhraseStore") }

        return EraseResult(failed.isEmpty(), failed)
    }
}