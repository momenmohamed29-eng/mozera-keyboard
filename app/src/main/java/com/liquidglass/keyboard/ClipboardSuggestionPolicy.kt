package com.liquidglass.keyboard

/**
 * Pure lifecycle for the clipboard suggestion chip (review notes 2 and 3).
 *
 * The chip is offered for text OR image clips, shows a short preview, can be
 * hidden with an explicit X, disappears after a successful paste and never
 * re-offers the same consumed/hidden content. State changes ONLY on user
 * action (paste success or dismiss) — never while the suggestion is being
 * prepared, so an async word-suggestion update can never consume it silently.
 */
object ClipboardSuggestionPolicy {
    const val WINDOW_MS = 8000L
    const val MAX_CONSUMED_KEYS = 128
    const val PREVIEW_MAX_CHARS = 22
    const val IMAGE_CHIP_TEXT = "صورة من الحافظة"

    /** Label shown beside the image thumbnail (or alone until it decodes). */
    fun imageChipLabel(hasThumbnail: Boolean): String =
        if (hasThumbnail) "صورة" else IMAGE_CHIP_TEXT

    fun textKey(text: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return "t:${text.length}:$hex"
    }

    fun imageKey(fileName: String): String = "i:$fileName"

    fun withinWindow(copiedAtMs: Long, nowMs: Long): Boolean =
        copiedAtMs > 0L && nowMs >= copiedAtMs && nowMs - copiedAtMs <= WINDOW_MS

    /** Single-line, whitespace-collapsed preview for the narrow suggestion chip. */
    fun previewText(text: String, maxChars: Int = PREVIEW_MAX_CHARS): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.length <= maxChars) return clean
        return clean.take((maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
    }

    /** True when a clipboard chip for [key] may be shown in the current state. */
    fun shouldOffer(
        key: String?,
        consumedKeys: Set<String>,
        smartClipboardEnabled: Boolean,
        active: Boolean,
        withinWindow: Boolean
    ): Boolean {
        if (!smartClipboardEnabled || !active || !withinWindow) return false
        if (key.isNullOrBlank()) return false
        return key !in consumedKeys
    }

    /** Bounded consumed/hidden key set: when full, old keys are dropped at once. */
    fun addConsumed(
        consumedKeys: Set<String>,
        key: String,
        limit: Int = MAX_CONSUMED_KEYS
    ): Set<String> {
        if (key.isBlank()) return consumedKeys
        if (key in consumedKeys) return consumedKeys
        if (consumedKeys.size >= limit) return setOf(key)
        return consumedKeys + key
    }

    /**
     * Builds the final strip: one clipboard chip always takes the first slot
     * and is never dropped by async word suggestions (review note 1).
     */
    fun mergeIntoStrip(
        clipboardChip: KeyboardSuggestion?,
        suggestions: List<KeyboardSuggestion>,
        limit: Int
    ): List<KeyboardSuggestion> {
        val max = limit.coerceAtLeast(1)
        if (clipboardChip == null) return suggestions.take(max)
        val rest = suggestions.filterNot { suggestion ->
            suggestion.isClipboard() || suggestion.text == clipboardChip.text
        }
        return (listOf(clipboardChip) + rest).distinctBy { it.text }.take(max)
    }
}

/** Clipboard chips carry a key; word/emoji suggestions do not. */
internal fun KeyboardSuggestion.isClipboard(): Boolean = clipboardKey != null
