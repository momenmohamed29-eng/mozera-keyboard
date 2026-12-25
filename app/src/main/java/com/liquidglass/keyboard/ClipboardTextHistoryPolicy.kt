package com.liquidglass.keyboard

/**
 * Pure persistence rules for clipboard text history across all stored formats:
 *  - `text_history_v3`: timestamped Base64url entries (`payload~timestampMs`).
 *  - `text_history_v2`: timestamped entries written by later builds.
 *  - `text_history`: legacy pipe-separated raw text without timestamps.
 *
 * Production reads v3 first, then v2, then the legacy key. Cleanup and deletion
 * rewrite v3 and v2 together and remove the legacy key so deleted or expired
 * entries cannot come back from an older format.
 */
object ClipboardTextHistoryPolicy {
    const val KEY_V3 = "text_history_v3"
    const val KEY_V2 = "text_history_v2"
    const val KEY_LEGACY = "text_history"

    fun rawEntries(v3: String?, v2: String?, legacy: String?): List<ClipboardEntry> {
        if (v3 != null) return ClipboardHistoryCodec.decodeEntries(v3)
        if (v2 != null) return ClipboardHistoryCodec.decodeEntries(v2)
        return legacy.orEmpty()
            .split('|')
            .filter { it.isNotBlank() }
            .map { ClipboardEntry(it, 0L) }
    }

    fun retain(raw: List<ClipboardEntry>, nowMs: Long, durationHours: Int): List<ClipboardEntry> =
        ClipboardRetentionPolicy.retainEntries(raw, nowMs, durationHours)

    /** True when expiry or legacy timestamp migration changed stored data. */
    fun requiresRewrite(original: List<ClipboardEntry>, retained: List<ClipboardEntry>): Boolean =
        original != retained

    /** Exact text match only: entries with similar text are preserved. */
    fun delete(entries: List<ClipboardEntry>, text: String): List<ClipboardEntry> =
        entries.filterNot { it.text == text }

    fun v3Value(entries: List<ClipboardEntry>): String = ClipboardHistoryCodec.encodeEntries(entries)

    fun v2Value(entries: List<ClipboardEntry>): String = ClipboardHistoryCodec.encode(entries.map { it.text })
}
