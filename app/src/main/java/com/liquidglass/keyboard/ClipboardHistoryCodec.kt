package com.liquidglass.keyboard

import java.nio.charset.StandardCharsets
import java.util.Base64

/** One copied clipboard text with the wall-clock time it was copied. */
data class ClipboardEntry(
    val text: String,
    /** Epoch millis; 0 means "unknown" (legacy entries) and must not be invented. */
    val copiedAtMs: Long = 0L
)

/**
 * Delimiter-safe, compact persistence format for clipboard history.
 * URL-safe Base64 never contains the period used between entries.
 *
 * v3 entry tokens are `<base64url>~<timestampMs>`; legacy tokens without
 * `~` decode with [ClipboardEntry.copiedAtMs] = 0 so old items never get a
 * fake copy time.
 */
object ClipboardHistoryCodec {
    /** Safety caps only: they are far above any realistic prompt. */
    const val MAX_ENTRIES = 30
    const val MAX_TOTAL_CHARS = 600_000

    /** Merge newest clipboard items first, preserving order and removing duplicates. */
    fun mergeLatest(captured: List<String>, previous: List<String>, limit: Int = MAX_ENTRIES): List<String> {
        if (limit <= 0) return emptyList()
        return (captured.asSequence() + previous.asSequence())
            .filter { it.isNotBlank() }
            .distinct()
            .take(limit)
            .toList()
    }

    /**
     * Merge captured clipboard text into timestamped history.
     *
     * [isNewCopy] is true for a real clipboard-change event: the captured text
     * gets [nowMs] even when it already existed (a re-copy refreshes its time).
     * For an open-keyboard snapshot it is false: text that is already stored
     * keeps its original timestamp, while unseen text (copied while the
     * keyboard was closed) is recorded with [nowMs]. Legacy entries with no
     * timestamp keep 0.
     */
    fun mergeLatestEntries(
        captured: List<String>,
        previous: List<ClipboardEntry>,
        nowMs: Long,
        isNewCopy: Boolean,
        limit: Int = MAX_ENTRIES,
        maxTotalChars: Int = MAX_TOTAL_CHARS
    ): List<ClipboardEntry> {
        if (limit <= 0) return emptyList()
        val previousByText = previous.associateBy { it.text }
        // Keep the user's text exactly as copied, including leading/trailing
        // spaces and newlines. Only drop truly empty captures.
        val cleanCaptured = captured.asSequence()
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
        val capturedEntries = cleanCaptured.map { text ->
            val old = previousByText[text]
            val copiedAt = when {
                isNewCopy -> nowMs
                old != null -> old.copiedAtMs
                else -> nowMs
            }
            ClipboardEntry(text, copiedAt)
        }
        val capturedSet = cleanCaptured.toSet()
        val merged = (capturedEntries.asSequence() + previous.asSequence().filter { it.text !in capturedSet })
            .take(limit)
            .toList()
        // Bound memory by total characters. A single entry that is larger than
        // the cap is skipped instead of breaking the loop, so it cannot push
        // out or corrupt the smaller history entries that follow it.
        val bounded = ArrayList<ClipboardEntry>(merged.size)
        var chars = 0
        for (entry in merged) {
            if (entry.text.length > maxTotalChars) continue
            if (chars + entry.text.length > maxTotalChars) continue
            bounded.add(entry)
            chars += entry.text.length
        }
        return bounded
    }

    fun encode(items: List<String>): String =
        items.joinToString(".") { item ->
            Base64.getUrlEncoder().withoutPadding()
                .encodeToString(item.toByteArray(StandardCharsets.UTF_8))
        }

    fun decode(value: String): List<String> {
        if (value.isBlank()) return emptyList()
        return value.split('.').mapNotNull { token ->
            // Reject non-URL-safe Base64 characters before decoding. Some decoder
            // implementations can otherwise accept malformed input unexpectedly.
            if (token.isBlank() || token.any { char ->
                    !(char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9' || char == '-' || char == '_')
                }) {
                null
            } else {
                runCatching {
                    String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8)
                }.getOrNull()
            }
        }.filter { it.isNotBlank() }
    }

    fun encodeEntries(entries: List<ClipboardEntry>): String =
        entries.joinToString(".") { entry ->
            val encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(entry.text.toByteArray(StandardCharsets.UTF_8))
            "$encoded~${entry.copiedAtMs.coerceAtLeast(0L)}"
        }

    fun decodeEntries(value: String): List<ClipboardEntry> {
        if (value.isBlank()) return emptyList()
        return value.split('.').mapNotNull { token ->
            val tilde = token.lastIndexOf('~')
            val payload = if (tilde > 0) token.substring(0, tilde) else token
            val timestamp = if (tilde > 0) {
                token.substring(tilde + 1).toLongOrNull()?.coerceAtLeast(0L) ?: return@mapNotNull null
            } else 0L
            if (payload.isBlank() || payload.any { char ->
                    !(char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9' || char == '-' || char == '_')
                }) {
                null
            } else {
                runCatching {
                    val text = String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8)
                    text.takeIf { it.isNotBlank() }?.let { ClipboardEntry(it, timestamp) }
                }.getOrNull()
            }
        }
    }
}
