package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class EmojiHeadingPolicyTest {
    @Test
    fun arabicFrequentlyUsed() {
        assertEquals("الأكثر استخدامًا", EmojiHeadingPolicy.frequentlyUsed(true))
    }

    @Test
    fun englishFrequentlyUsed() {
        assertEquals("Frequently Used", EmojiHeadingPolicy.frequentlyUsed(false))
    }

    @Test
    fun arabicRecents() {
        assertEquals("الأخيرة", EmojiHeadingPolicy.recents(true))
    }
}
