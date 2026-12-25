package com.liquidglass.keyboard

object EmojiKeywordDictionary {
    val entries: Map<String, List<String>> = linkedMapOf(
        "🐱" to listOf("cat", "kitten", "pet", "قطة", "قط", "حيوان أليف", "حيوان"),
        "📷" to listOf("picture", "camera", "photo", "image", "صورة", "كاميرا", "تصوير", "صوّر"),
        "❤️" to listOf("love", "heart", "حب", "أحبك", "قلب", "عشق"),
        "😂" to listOf("laugh", "funny", "lol", "ضحك", "مضحك", "ههه"),
        "🔥" to listOf("fire", "flame", "hot", "نار", "حريق", "لهب"),
        "😀" to listOf("smile", "happy", "grin", "ابتسامة", "سعادة", "ضحك"),
        "😢" to listOf("cry", "sad", "tears", "بكاء", "حزن", "دموع"),
        "👍" to listOf("thumbs up", "like", "ok", "إعجاب", "موافقة", "حسنا"),
        "🙏" to listOf("pray", "please", "thanks", "صلاة", "رجاء", "شكرا"),
        "🎉" to listOf("party", "celebrate", "tada", "حفلة", "احتفال", "تهنئة")
    )

    fun requiredMappings(): Map<String, List<String>> = linkedMapOf(
        "🐱" to listOf("cat", "قطة", "قط", "حيوان أليف"),
        "📷" to listOf("picture", "camera", "photo", "صورة", "كاميرا", "تصوير"),
        "❤️" to listOf("love", "حب", "أحبك", "قلب"),
        "😂" to listOf("laugh", "ضحك", "مضحك"),
        "🔥" to listOf("fire", "نار", "حريق")
    )
}
