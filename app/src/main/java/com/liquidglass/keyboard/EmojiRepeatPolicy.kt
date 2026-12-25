package com.liquidglass.keyboard

object EmojiRepeatPolicy {
    val REPEAT_COUNTS = listOf(3, 5, 10)

    fun isValid(count: Int): Boolean = count in REPEAT_COUNTS

    fun repeat(emoji: String, count: Int): String {
        val n = if (isValid(count)) count else count.coerceIn(1, 10)
        return emoji.repeat(n)
    }

    fun label(count: Int): String = "×$count"
}
