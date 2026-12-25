package com.liquidglass.keyboard

object ClipboardRetentionPolicy {
    enum class Type { TEXT, IMAGE, OTHER }

    fun typeOf(mimeType: String?): Type = when {
        mimeType == null -> Type.TEXT
        mimeType.startsWith("image/") -> Type.IMAGE
        mimeType.startsWith("text/") -> Type.TEXT
        else -> Type.OTHER
    }

    fun defaultDurationHours(type: Type): Int = when (type) {
        Type.TEXT -> 72
        Type.IMAGE -> 168
        Type.OTHER -> 24
    }

    fun durationHours(type: Type, overrideHours: Int?): Int =
        if (overrideHours != null && overrideHours >= 0) overrideHours else defaultDurationHours(type)

    fun isExpired(copiedAtMs: Long, nowMs: Long, durationHours: Int): Boolean {
        if (durationHours <= 0) return false
        val cutoff = nowMs - durationHours * 60L * 60L * 1000L
        return copiedAtMs < cutoff
    }

    fun filterExpired(entries: List<Pair<Long, Type>>, nowMs: Long, overrides: Map<Type, Int> = emptyMap()): List<Pair<Long, Type>> =
        entries.filterNot { (ts, type) -> isExpired(ts, nowMs, durationHours(type, overrides[type])) }
}
