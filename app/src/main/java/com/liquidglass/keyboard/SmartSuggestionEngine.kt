package com.liquidglass.keyboard

/**
 * Offline, privacy-preserving suggestion layer.
 *
 * This is deliberately a fast local baseline, not generative AI. Cloud or on-device
 * language models can be added behind the same small interface in a later stage.
 */
data class KeyboardSuggestion(
    val text: String,
    /** Number of UTF-16 code units to replace immediately before the cursor. */
    val replaceLength: Int
)

object SmartSuggestionEngine {
    /** Unicode-safe final word extraction shared by live completion and tests. */
    fun lastWordPrefix(textBeforeCursor: String): String =
        Regex("""[\p{L}\p{N}._%+\'@-]+$""").find(textBeforeCursor.trimEnd())?.value.orEmpty()

    private val arabic = mapOf(
        "هاي" to listOf("إزيك؟", "عامل إيه؟", "أخبارك إيه؟"),
        "هلا" to listOf("أهلًا وسهلًا", "كيف حالك؟", "منور"),
        "سلام" to listOf("السلام عليكم", "وعليكم السلام", "سلام عليكم"),
        "صباح" to listOf("صباح الخير", "صباح الفل", "صباح النور"),
        "مساء" to listOf("مساء الخير", "مساء النور", "مساء الفل"),
        "شكرا" to listOf("شكرًا جدًا", "متشكر ليك", "العفو"),
        "تمام" to listOf("تمام الحمد لله", "زي الفل", "اتفقنا"),
        "معلش" to listOf("ولا يهمك", "حصل خير", "متقلقش"),
        "صبا" to listOf("صباح الخير", "صباح الفل", "صباح النور"),
        "مبروك" to listOf("ألف مبروك", "تستاهل كل خير", "ربنا يفرحك"),
        "ازيك" to listOf("إزيك عامل إيه؟", "أخبارك إيه؟", "يا رب تكون بخير"),
        "إزيك" to listOf("الحمد لله، إنت عامل إيه؟", "كويس الحمد لله، أخبارك؟"),
        "الحمد" to listOf("الحمد لله", "الحمد لله على كل حال", "الحمد لله دائمًا"),
        "ان" to listOf("إن شاء الله", "أنا", "إن شاء الله خير"),
        "إن" to listOf("إن شاء الله", "إن شاء الله خير", "إن شاء الله قريب"),
        "ربنا" to listOf("ربنا يكرمك", "ربنا يخليك", "ربنا يوفقك"),
        "محتاج" to listOf("محتاج مساعدتك", "محتاج أعرف", "محتاج منك خدمة"),
        "ممكن" to listOf("ممكن تساعدني؟", "ممكن توضحلي؟", "ممكن نتكلم؟"),
        "بكره" to listOf("بكرة إن شاء الله", "بكرة مناسب؟", "بكرة نتفق"),
        "النهارده" to listOf("النهارده إن شاء الله", "النهارده مناسب", "النهارده نتكلم"),
        "بحبك" to listOf("ربنا يخليك", "وأنا كمان", "كلامك جميل"),
        "موافق" to listOf("موافق تمامًا", "اتفقنا", "تمام، نبدأ")
    )

    private val english = mapOf(
        "hello" to listOf("How are you?", "Hope you're doing well", "What's up?"),
        "hi" to listOf("How are you?", "Good to hear from you", "What's up?"),
        "good" to listOf("Good morning", "Good evening", "Good to know"),
        "thanks" to listOf("Thanks a lot", "I appreciate it", "You're welcome"),
        "thank" to listOf("Thank you so much", "Thanks a lot", "I appreciate it"),
        "sorry" to listOf("No worries", "It's all good", "I apologize"),
        "please" to listOf("Please let me know", "Whenever you can", "Thank you"),
        "congrats" to listOf("Congratulations!", "Well deserved!", "So happy for you"),
        "see" to listOf("See you soon", "See you later", "See you tomorrow"),
        "love" to listOf("Love that!", "Lovely to hear", "That's wonderful"),
        "how" to listOf("How are you?", "How can I help?", "How does that sound?"),
        "what" to listOf("What do you think?", "What's happening?", "What can I do?"),
        "i" to listOf("I think so", "I understand", "I will check"),
        "can" to listOf("Can you help me?", "Can we talk?", "Can you explain?")
    )

    private val arabicPhrases = mapOf(
        "شكرا ليك" to listOf("متشكر ليك جدًا", "ألف شكر ليك", "ربنا يخليك"),
        "صباح الخير" to listOf("صباح النور", "صباح الفل", "صباح الورد"),
        "ان شاء الله" to listOf("إن شاء الله خير", "بإذن الله", "ربنا يسهل")
    )

    private val englishPhrases = mapOf(
        "thank you" to listOf("Thank you so much", "I really appreciate it", "Thanks a lot"),
        "good morning" to listOf("Good morning! How are you?", "Hope you have a great day"),
        "see you" to listOf("See you soon", "See you tomorrow", "Talk to you later")
    )

    private val arabicEmoji = mapOf(
        "بحب" to listOf("❤️", "🥰", "😍"),
        "حب" to listOf("❤️", "💕", "😍"),
        "شكرا" to listOf("🙏", "❤️", "🌹"),
        "فرح" to listOf("😊", "🥳", "🎉"),
        "ضحك" to listOf("😂", "🤣", "😆"),
        "حزين" to listOf("😔", "🥺", "💔"),
        "مبروك" to listOf("🎉", "🥳", "👏"),
        "نار" to listOf("🔥", "❤️‍🔥", "💯"),
        "سعادة" to listOf("😊", "😁", "🌟"),
        "قهوة" to listOf("☕", "🫖", "😋"),
        "اكل" to listOf("🍽️", "🍕", "😋"),
        "جعان" to listOf("🍔", "🌮", "🤤"),
        "شمس" to listOf("☀️", "🌞", "😎"),
        "قمر" to listOf("🌙", "🌕", "✨"),
        "مطر" to listOf("🌧️", "☔", "💧"),
        "سفر" to listOf("✈️", "🧳", "🌍"),
        "بيت" to listOf("🏠", "🏡", "🛋️"),
        "نوم" to listOf("😴", "💤", "🛏️"),
        "تعب" to listOf("😩", "😪", "☕"),
        "صحة" to listOf("💪", "🏥", "🤝"),
        "هدية" to listOf("🎁", "🎀", "🥰"),
        "عيد" to listOf("🎊", "🎉", "🥳"),
        "رمضان" to listOf("🌙", "🕌", "✨"),
        "سوشال" to listOf("📱", "💬", "📸"),
        "صورة" to listOf("📸", "🖼️", "📷"),
        "مذاكرة" to listOf("📚", "📝", "🧠"),
        "شغل" to listOf("💼", "💻", "⌨️"),
        "كرة" to listOf("⚽", "🏀", "🏃"),
        "رياضة" to listOf("🏃", "💪", "⚡"),
        "موبايل" to listOf("📱", "📲", "📞"),
        "سعيد" to listOf("😊", "😄", "🌻"),
        "غاضب" to listOf("😠", "😡", "🤬"),
        "قلق" to listOf("😰", "😥", "😟"),
        "متفائل" to listOf("🤞", "🍀", "💪"),
        "باي" to listOf("👋", "🙋", "😊"),
        "أهلا" to listOf("👋", "🤝", "😊"),
        "صباح" to listOf("🌅", "☕", "😊"),
        "مساء" to listOf("🌇", "🌆", "😌")
    )
    private val englishEmoji = mapOf(
        "love" to listOf("❤️", "🥰", "😍"),
        "happy" to listOf("😊", "😄", "🥳"),
        "sad" to listOf("😔", "🥺", "💔"),
        "laugh" to listOf("😂", "🤣", "😆"),
        "thanks" to listOf("🙏", "❤️", "😊"),
        "fire" to listOf("🔥", "❤️‍🔥", "💯"),
        "congrats" to listOf("🎉", "🥳", "👏"),
        "cool" to listOf("😎", "🔥", "👌"),
        "coffee" to listOf("☕", "🫖", "😋"),
        "food" to listOf("🍽️", "🍕", "😋"),
        "hungry" to listOf("🍔", "🌮", "🤤"),
        "sun" to listOf("☀️", "🌞", "😎"),
        "moon" to listOf("🌙", "🌕", "✨"),
        "rain" to listOf("🌧️", "☔", "💧"),
        "travel" to listOf("✈️", "🧳", "🌍"),
        "home" to listOf("🏠", "🏡", "🛋️"),
        "sleep" to listOf("😴", "💤", "🛏️"),
        "tired" to listOf("😩", "😪", "☕"),
        "gift" to listOf("🎁", "🎀", "🥰"),
        "party" to listOf("🎊", "🎉", "🥳"),
        "phone" to listOf("📱", "📲", "📞"),
        "photo" to listOf("📸", "🖼️", "📷"),
        "study" to listOf("📚", "📝", "🧠"),
        "work" to listOf("💼", "💻", "⌨️"),
        "ball" to listOf("⚽", "🏀", "🏃"),
        "sport" to listOf("🏃", "💪", "⚡"),
        "angry" to listOf("😠", "😡", "🤬"),
        "worried" to listOf("😰", "😥", "😟"),
        "bye" to listOf("👋", "🙋", "😊"),
        "hi" to listOf("👋", "🤝", "😊"),
        "morning" to listOf("🌅", "☕", "😊"),
        "evening" to listOf("🌇", "🌆", "😌"),
        "family" to listOf("👨‍👩‍👧‍👦", "👪", "❤️"),
        "friend" to listOf("🤝", "🫂", "😊"),
        "good" to listOf("👍", "✅", "😊"),
        "bad" to listOf("👎", "❌", "😔"),
        "star" to listOf("⭐", "🌟", "✨"),
        "book" to listOf("📖", "📚", "📝"),
        "car" to listOf("🚗", "🚕", "🛣️")
    )

    private fun emojiSuggestions(prefix: String, isArabic: Boolean): List<KeyboardSuggestion> {
        if (prefix.length < 2) return emptyList()
        val source = if (isArabic) arabicEmoji else englishEmoji
        return source.entries.asSequence()
            .filter { (word, _) -> KeyboardTextNormalizer.normalize(word).startsWith(KeyboardTextNormalizer.normalize(prefix)) }
            .flatMap { it.value.asSequence() }
            .distinct()
            .take(3)
            .map { KeyboardSuggestion(it, 0) }
            .toList()
    }

    private fun mergeEmoji(
        words: List<KeyboardSuggestion>,
        prefix: String,
        isArabic: Boolean
    ): List<KeyboardSuggestion> {
        val emojis = emojiSuggestions(prefix, isArabic)
        val wordLimit = if (emojis.isEmpty()) 3 else 2
        return (words.take(wordLimit) + emojis.take(3 - minOf(wordLimit, words.size)))
            .distinctBy { it.text }
            .take(3)
    }

    private val arabicCompletions = listOf(
        "الحمد لله", "إن شاء الله", "ربنا يكرمك", "بإذن الله", "عامل إيه", "أخبارك إيه",
        "من فضلك", "لو سمحت", "على فكرة", "في أقرب وقت", "أنا معاك", "تحت أمرك"
    )
    private val englishCompletions = listOf(
        "actually", "amazing", "because", "definitely", "exactly", "hopefully",
        "interesting", "probably", "understand", "appreciate", "tomorrow", "together"
    )

    /**
     * Uses the text immediately before the cursor. A two-word phrase match takes
     * priority; otherwise suggestions are based on the final word. The returned
     * replacement length ensures the IME replaces exactly the text that matched.
     */
    // Expanded offline starter lexicons. A separately licensed frequency pack is
    // still needed for full-scale vocabulary coverage and ranking.
    private val arabicWords = """
        الله الحمد صباح مساء الخير النور الفل الورد عامل إزيك أخبارك تمام كويس جميل حلو شكرا شكرًا
        متشكر العفو معلش آسف ممكن سمحت حاضر أكيد طبعا خلاص إن شاء الله بإذن الله ربنا يكرمك يخليك
        يوفقك يسهل يبارك يفرحك معاك معايا أنا انت أنت انتي إنتي احنا إحنا هو هي هما هم ده دي دول
        اللي النهارده بكرة امبارح دلوقتي حالا بعدين قريب بعيد فوق تحت هنا هناك في على من إلى عن مع
        عند بعد قبل بين كل بعض حاجة حاجات موضوع كلام كلمة رسالة سؤال إجابة رد وقت يوم أسبوع شهر سنة
        ساعة دقيقة شغل دراسة مدرسة جامعة كتاب درس امتحان مذاكرة مشروع فكرة مشكلة حل مساعدة خدمة بيت
        منزل أوضة غرفة باب شارع طريق مكان عربية موبايل تليفون كمبيوتر تطبيق برنامج فلوس سعر حساب شراء
        بيع جديد قديم كبير صغير طويل قصير سريع بطيء سهل صعب مهم ضروري عايز عاوز محتاج محتاجة نقدر
        اقدر تقدر يقدر نعمل اعمل تعمل يعمل نشوف اشوف أقول اقول تقول يقول تعرف اعرف تعرفي يعرف نعرف
        فهمت فاهم فاهمة مش عارف عارف ليه ازاي إزاي امتى إمتى فين أين مين ماذا ايه إيه هل ولا أو و لكن
        عشان علشان لأن جدا جدًا قوي أوي شوية كتير قليل كفاية زيادة أفضل احسن أحسن أحلى أجمل ممتاز
        رائع تساعدني تشرحلي توضحلي تقولي تبعتلي تكلمني ترد ابعت ابعتلي مناسب فاضي عندك وقت نتكلم
        نبدأ نخلص نكمل نراجع نجرب صباح الخير مساء الخير تصبح على خير يوم سعيد يوم جميل بالتوفيق مبروك
        ألف مبروك كل سنة وانت طيب عيد سعيد رمضان كريم جمعة مباركة أحب بحب بحبك بحترم سعيد مبسوط زعلان
        تعبان فرحان قلقان متضايق مستني منتظر جاهز الحمد لله شكرا ليك شكرا جدا ولا يهمك حصل خير
    """.trimIndent().split(Regex("\\s+")).distinct()

    private val englishWords = """
        hello hi thanks thank please sorry welcome morning evening night today tomorrow yesterday
        good great amazing awesome nice happy better best beautiful wonderful congratulations appreciate
        understand definitely probably actually exactly hopefully interesting together friend family
        home school university study learn read write type message question answer help support problem
        solution idea project application keyboard phone computer settings language Arabic English words
        suggestions prediction dictionary emoji favorite recent love like enjoy need want make find tell
        ask explain show send call talk speak meet start finish continue check review test build create
        update improve change fix working ready available important possible simple easy difficult fast
        slow large small free open source license privacy offline online local personal user data secure
        safe again morning afternoon evening thank you good morning good evening good night how are you
        what do you think can you help could you please I think I know I understand I will check see you
        soon later tomorrow have a nice day take care no problem sounds good that's great all right
        of course because definitely exactly interesting probably actually amazing wonderful appreciate
    """.trimIndent().split(Regex("\\s+")).distinct()

    /** Starter offline vocabulary used when optional dictionary assets are unavailable. */
    internal fun offlineWords(isArabic: Boolean): List<String> =
        if (isArabic) arabicWords else englishWords

    // Keys MUST be stored normalized: lookups pass KeyboardTextNormalizer
    // output, so raw forms like "إن"/"مساء" never matched (bug found
    // 2026-12-23). Expansion addresses the "suggestions are very poor"
    // complaint with common Egyptian-Arabic and English bigrams.
    private val arabicNextWords = mapOf(
        "صباح" to listOf("الخير", "النور", "الفل"),
        "مساء" to listOf("الخير", "النور", "الفل"),
        "الحمد" to listOf("لله", "لله دائمًا", "لله على كل حال"),
        "ان" to listOf("شاء الله", "شاء الله خير", "شاء الله قريب"),
        "شكرا" to listOf("ليك", "جزيلا", "جدا", "على مجهودك"),
        "ربنا" to listOf("يكرمك", "يخليك", "يوفقك"),
        "عامل" to listOf("إيه؟", "إيه النهارده؟", "إيه؟"),
        "اخبارك" to listOf("إيه؟", "إيه النهارده؟", "إيه معاك؟"),
        "ممكن" to listOf("تساعدني؟", "توضحلي؟", "أسألك سؤال؟"),
        "لو" to listOf("سمحت", "ممكن", "تقدر"),
        "يا" to listOf("رب", "كل سنة وانت طيب", "مرحبا"),
        "كل" to listOf("سنة وانت طيب", "حاجة", "واحد"),
        "انشاء" to listOf("الله", "الله يسهل", "الله يتمم"),
        "الله" to listOf("يكرمك", "يخليك", "يعافيك"),
        "عايز" to listOf("أساعدك", "أفهم", "أعرف"),
        "اعمل" to listOf("إيه", "كده", "ازاي"),
        "ازاي" to listOf("أقدر", "نعمل", "تحصل"),
        "ليه" to listOf("كده", "أه", "مش عارف"),
        "حد" to listOf("يعرف", "يساعدني", "يلا"),
        "بكرة" to listOf("إن شاء الله", "الصبح", "نبدأ"),
        "دلوقتي" to listOf("تمام", "عايز", "لسه"),
        "يلا" to listOf("نبدأ", "بينا", "بيني وبينك"),
        "تمام" to listOf("إن شاء الله", "يلا", "كويس"),
        "مرحبا" to listOf("بيك", "بكم", "وسهلا"),
        "أهلا" to listOf("وسهلا", "بك", "بكم")
    ).mapKeys { KeyboardTextNormalizer.normalize(it.key) }
    private val englishNextWords = mapOf(
        "good" to listOf("morning", "afternoon", "evening"),
        "thank" to listOf("you", "you so much", "you very much"),
        "see" to listOf("you soon", "you later", "you tomorrow"),
        "how" to listOf("are you?", "can I help?", "does that sound?"),
        "i" to listOf("think so", "understand", "will check"),
        "can" to listOf("you help me?", "we talk?", "you explain?"),
        "please" to listOf("let me know", "help me", "check this"),
        "have" to listOf("a nice day", "a good one", "a great weekend"),
        "let" to listOf("me know", "us check", "me see"),
        "what" to listOf("do you think?", "time is it?", "happened?"),
        "where" to listOf("are you?", "should we go?", "is it?"),
        "when" to listOf("can we meet?", "is it due?", "are you coming?"),
        "why" to listOf("not?", "do you think so?", "is that?"),
        "do" to listOf("you think so?", "need anything?", "want to talk?"),
        "are" to listOf("you coming?", "you free?", "we ready?"),
        "is" to listOf("it ready?", "that ok?", "there anything else?"),
        "was" to listOf("good", "great", "interesting"),
        "will" to listOf("check and reply", "be there", "send it soon"),
        "thanks" to listOf("a lot", "for your help", "so much"),
        "hello" to listOf("there", "everyone", "friend"),
        "morning" to listOf("everyone", "friend", "team")
    )

    fun suggest(
        textBeforeCursor: String,
        isArabic: Boolean,
        dictionaryCandidates: List<String> = emptyList()
    ): List<KeyboardSuggestion> {
        val trimmed = textBeforeCursor.trimEnd()
        if (trimmed.isEmpty()) return emptyList()
        val isAfterSpace = textBeforeCursor.lastOrNull()?.isWhitespace() == true
        val lastWord = Regex("[\\p{L}\\p{N}._%+'@-]+$").find(trimmed)?.value ?: return emptyList()
        val normalizedLastWord = KeyboardTextNormalizer.normalize(lastWord)
        if (normalizedLastWord.isEmpty()) return emptyList()

        // A trailing separator means the user finished the previous word:
        // show next-word predictions and insert them without deleting that word.
        if (isAfterSpace) {
            val next = if (isArabic) arabicNextWords[normalizedLastWord]
                else englishNextWords[normalizedLastWord]
            return next.orEmpty().take(3).map { KeyboardSuggestion(it, 0) }
        }

        val suffix = Regex("[\\p{L}]+(?:\\s+[\\p{L}]+)?$").find(trimmed)?.value ?: lastWord
        val phraseDictionary = if (isArabic) arabicPhrases else englishPhrases
        phraseDictionary[KeyboardTextNormalizer.normalize(suffix)]?.let { phrases ->
            return mergeEmoji(phrases.map { KeyboardSuggestion(it, suffix.length) }, lastWord, isArabic)
        }

        val dictionary = if (isArabic) arabic else english
        dictionary[normalizedLastWord]?.let { matches ->
            return mergeEmoji(matches.map { KeyboardSuggestion(it, lastWord.length) }, lastWord, isArabic)
        }

        // Candidate sources are not trusted to have pre-filtered their output.
        // Always match the live prefix here so a full dictionary can be safely
        // supplied by any provider (bundled, downloaded, or learned vocabulary).
        // Keep the large frequency dictionary first, but always retain the
        // bundled fallback. A stale/partial provider response must never blank
        // suggestions that the offline lexicon can still provide.
        val fallbackWords = if (isArabic) arabicWords else englishWords
        return (dictionaryCandidates.asSequence() + fallbackWords.asSequence())
            .filter { KeyboardTextNormalizer.normalize(it).startsWith(normalizedLastWord) && KeyboardTextNormalizer.normalize(it) != normalizedLastWord }
            .distinctBy { KeyboardTextNormalizer.normalize(it) }
            .take(3)
            .map { KeyboardSuggestion(it, lastWord.length) }
            .toList()
            .let { mergeEmoji(it, lastWord, isArabic) }
    }

}
