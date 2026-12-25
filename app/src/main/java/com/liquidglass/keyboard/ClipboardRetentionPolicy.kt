package com.liquidglass.keyboard

object ClipboardRetentionPolicy {
    enum class Type { TEXT, IMAGE, OTHER }

    const val MILLIS_PER_HOUR = 60L * 60L * 1000L
    const val DEFAULT_TEXT_HOURS = 72
    const val DEFAULT_IMAGE_HOURS = 168
    const val DEFAULT_OTHER_HOURS = 24
    /** Values above one year are corrupt settings and fall back to the default. */
    const val MAX_SETTING_HOURS = 24 * 365
    /** Small clock-skew tolerance for timestamps that are slightly in the future. */
    const val FUTURE_TOLERANCE_MS = 5L * 60L * 1000L

    fun typeOf(mimeType: String?): Type = when {
        mimeType == null -> Type.TEXT
        mimeType.startsWith("image/") -> Type.IMAGE
        mimeType.startsWith("text/") -> Type.TEXT
        else -> Type.OTHER
    }

    fun defaultDurationHours(type: Type): Int = when (type) {
        Type.TEXT -> DEFAULT_TEXT_HOURS
        Type.IMAGE -> DEFAULT_IMAGE_HOURS
        Type.OTHER -> DEFAULT_OTHER_HOURS
    }

    /**
     * Sanitizes a stored or applied retention setting. Missing (null), negative
     * or unreasonably large values fall back to [defaultHours]. Zero is a valid
     * explicit setting that means "do not expire automatically".
     */
    fun sanitizeSettingHours(value: Int?, defaultHours: Int): Int =
        if (value != null && value in 0..MAX_SETTING_HOURS) value else defaultHours

    fun durationHours(type: Type, overrideHours: Int?): Int =
        if (overrideHours != null && overrideHours in 0..MAX_SETTING_HOURS) overrideHours
        else defaultDurationHours(type)

    /**
     * Normalizes a stored timestamp. Missing (0 or negative) legacy timestamps
     * and corrupt future timestamps are pinned to [nowMs] so the entry gets a
     * real retention window instead of being kept forever. Callers that persist
     * entries must write the normalized timestamp back.
     */
    fun normalizeTimestamp(copiedAtMs: Long, nowMs: Long): Long {
        if (copiedAtMs <= 0L) return nowMs
        val upper = if (nowMs > Long.MAX_VALUE - FUTURE_TOLERANCE_MS) Long.MAX_VALUE
        else nowMs + FUTURE_TOLERANCE_MS
        return if (copiedAtMs > upper) nowMs else copiedAtMs
    }

    /**
     * Expiry check for an already normalized timestamp. Missing/future
     * timestamps must pass through [normalizeTimestamp] first (as
     * [retainEntries] does). Duration 0 means no automatic expiry. The cutoff
     * calculation is clamped so it can never overflow.
     */
    fun isExpired(copiedAtMs: Long, nowMs: Long, durationHours: Int): Boolean {
        if (durationHours <= 0) return false
        val hours = durationHours.toLong().coerceAtMost(MAX_SETTING_HOURS.toLong())
        val durationMs = hours * MILLIS_PER_HOUR
        val cutoff = if (nowMs < Long.MIN_VALUE + durationMs) Long.MIN_VALUE else nowMs - durationMs
        return copiedAtMs < cutoff
    }

    fun filterExpired(entries: List<Pair<Long, Type>>, nowMs: Long, overrides: Map<Type, Int> = emptyMap()): List<Pair<Long, Type>> =
        entries.filterNot { (ts, type) -> isExpired(ts, nowMs, durationHours(type, overrides[type])) }

    /**
     * Applies timestamp normalization and expiry to text history entries.
     * Legacy entries get [nowMs] as their timestamp and expired entries are
     * dropped. Persisting the result makes the legacy timestamp migration
     * permanent.
     */
    fun retainEntries(
        entries: List<ClipboardEntry>,
        nowMs: Long,
        durationHours: Int
    ): List<ClipboardEntry> =
        entries.map { it.copy(copiedAtMs = normalizeTimestamp(it.copiedAtMs, nowMs)) }
            .filterNot { isExpired(it.copiedAtMs, nowMs, durationHours) }
}
