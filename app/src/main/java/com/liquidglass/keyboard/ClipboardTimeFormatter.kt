package com.liquidglass.keyboard

import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Formats the copy time shown under a clipboard item.
 *
 * Same calendar day: time only (for example "12:45 PM").
 * Older item: short date + time.
 * Missing timestamp (<= 0): empty string, so the UI hides it instead of
 * inventing a time.
 */
object ClipboardTimeFormatter {
    fun format(
        copiedAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        locale: Locale = Locale.getDefault()
    ): String {
        if (copiedAtMs <= 0L) return ""
        val time = DateFormat.getTimeInstance(DateFormat.SHORT, locale)
            .format(Date(copiedAtMs))
        if (isSameDay(copiedAtMs, nowMs)) return time
        val date = DateFormat.getDateInstance(DateFormat.SHORT, locale)
            .format(Date(copiedAtMs))
        return "$date • $time"
    }

    private fun isSameDay(a: Long, b: Long): Boolean {
        val ca = Calendar.getInstance().apply { timeInMillis = a }
        val cb = Calendar.getInstance().apply { timeInMillis = b }
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) &&
            ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }
}
