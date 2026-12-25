package com.liquidglass.keyboard

object EmojiHeadingPolicy {
    fun frequentlyUsed(isArabic: Boolean): String =
        if (isArabic) "الأكثر استخدامًا" else "Frequently Used"

    fun recents(isArabic: Boolean): String =
        if (isArabic) "الأخيرة" else "Recent"
}
