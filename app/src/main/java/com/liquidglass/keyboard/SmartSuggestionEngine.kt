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
    val replaceLength: Int,
    /** Non-null only for clipboard chips: lifecycle key for consume/dismiss. */
    val clipboardKey: String? = null,
    /** Full copied text to paste; [text] may be a shorter preview. */
    val clipboardPayload: String? = null,
    /** Stored image file name when this chip previews a clipboard image. */
    val clipboardImageName: String? = null
)

object SmartSuggestionEngine {
    /** Precompiled patterns: creating Regex per keystroke was measurable typing lag. */
    private val LAST_WORD_PATTERN = Regex("""[\p{L}\p{N}._%+'@-]+$""")
    private val TRAILING_WORD_PATTERN = Regex("""[\p{L}\p{N}._%+'@-]+$""")
    private val SUFFIX_PATTERN = Regex("""[\p{L}]+(?:\s+[\p{L}]+)?$""")

    /** Unicode-safe final word extraction shared by live completion and tests. */
    fun lastWordPrefix(textBeforeCursor: String): String =
        LAST_WORD_PATTERN.find(textBeforeCursor.trimEnd())?.value.orEmpty()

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
    private val arabicWords: List<String> = """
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

    private val englishWords: List<String> = """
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

    // ---- Gboard-quality next-word engine -----------------------------------
    // Curated maps above stay FIRST (locked by tests); these seeded pairs
    // extend every key with the everyday continuations a Gboard user expects,
    // plus two-word contexts ("ان شاء" → الله) tried before unigrams.
    private val englishNextSeed: Map<String, List<String>> = mapOf(
        "how" to listOf("are", "do", "is", "about", "did", "can"),
        "are" to listOf("you", "the", "we", "there", "all", "so"),
        "i" to listOf("am", "will", "have", "want", "need", "was", "can", "just"),
        "you" to listOf("doing", "are", "can", "will", "should", "must", "know", "want", "need"),
        "we" to listOf("are", "can", "will", "should", "need", "have"),
        "he" to listOf("is", "will", "can", "has"),
        "she" to listOf("is", "will", "can", "has"),
        "it" to listOf("is", "was", "will", "can"),
        "this" to listOf("is", "was", "will", "one"),
        "that" to listOf("is", "was", "will", "one"),
        "is" to listOf("not", "the", "a", "so"),
        "are" to listOf("not", "the", "a", "you"),
        "was" to listOf("not", "the", "a", "so"),
        "were" to listOf("not", "the", "a", "you"),
        "have" to listOf("been", "a", "the", "no", "you"),
        "has" to listOf("been", "a", "the", "no"),
        "had" to listOf("been", "a", "the", "no"),
        "do" to listOf("not", "you", "we", "i"),
        "does" to listOf("not", "you", "it", "he"),
        "did" to listOf("not", "you", "we", "i"),
        "can" to listOf("you", "i", "we", "be", "help"),
        "could" to listOf("you", "i", "we", "be", "help"),
        "would" to listOf("you", "i", "we", "be", "like"),
        "should" to listOf("you", "i", "we", "be", "go"),
        "will" to listOf("be", "not", "have", "you", "do"),
        "shall" to listOf("we", "i", "be"),
        "not" to listOf("sure", "now", "yet", "at", "really"),
        "in" to listOf("the", "a", "your", "me", "case"),
        "on" to listOf("the", "a", "your", "me", "time"),
        "at" to listOf("the", "least", "home", "work", "once"),
        "to" to listOf("the", "a", "your", "me", "be"),
        "from" to listOf("the", "a", "your", "me", "home"),
        "with" to listOf("the", "a", "your", "me", "you"),
        "of" to listOf("the", "a", "your", "me", "course"),
        "for" to listOf("the", "a", "your", "me", "you"),
        "my" to listOf("friend", "name", "mom", "dad", "house", "phone", "email", "team", "opinion"),
        "your" to listOf("friend", "name", "help", "opinion", "time", "choice"),
        "our" to listOf("team", "plan", "friend", "home", "time"),
        "and" to listOf("the", "a", "i", "you", "we"),
        "but" to listOf("the", "a", "i", "you", "we"),
        "or" to listOf("the", "a", "i", "you", "we"),
        "because" to listOf("i", "you", "we", "the", "it"),
        "so" to listOf("i", "you", "we", "the", "that"),
        "then" to listOf("i", "you", "we", "the"),
        "what" to listOf("are", "is", "do", "did", "you", "can", "time"),
        "where" to listOf("are", "is", "do", "did", "you", "can"),
        "when" to listOf("are", "is", "do", "did", "you", "can"),
        "why" to listOf("are", "is", "do", "did", "you", "not"),
        "how" to listOf("are", "is", "do", "did", "you", "can", "much"),
        "who" to listOf("is", "are", "you", "know", "said"),
        "hello" to listOf("there", "friend", "everyone"),
        "hi" to listOf("there", "friend", "everyone"),
        "hey" to listOf("there", "friend", "everyone"),
        "good" to listOf("morning", "night", "luck", "idea", "job", "to", "point"),
        "thank" to listOf("you", "god", "him", "her", "them"),
        "nice" to listOf("to", "day", "meeting", "try", "work"),
        "see" to listOf("you", "the", "a", "what", "how"),
        "let" to listOf("me", "us", "you", "the"),
        "need" to listOf("to", "a", "the", "help", "you"),
        "want" to listOf("to", "a", "the", "know", "you"),
        "going" to listOf("to", "be", "on", "with"),
        "just" to listOf("a", "the", "one", "wanted", "saying"),
        "now" to listOf("you", "i", "the", "we"),
        "here" to listOf("is", "we", "you", "i", "goes"),
        "there" to listOf("is", "are", "no", "a", "you"),
        "come" to listOf("on", "here", "with", "back"),
        "give" to listOf("me", "you", "it", "a"),
        "take" to listOf("care", "a", "the", "look", "time"),
        "call" to listOf("me", "you", "back", "later"),
        "send" to listOf("it", "me", "you", "the", "later"),
        "check" to listOf("this", "your", "the", "out"),
        "ok" to listOf("thanks", "i", "will", "sure"),
        "okay" to listOf("thanks", "i", "will", "sure"),
        "sure" to listOf("i", "thing", "thanks", "no"),
        "maybe" to listOf("i", "we", "you", "later"),
        "please" to listOf("i", "you", "send", "help"),
        "sorry" to listOf("about", "i", "for", "if"),
        "wait" to listOf("for", "a", "me", "a minute"),
        "done" to listOf("with", "a", "the", "already"),
        "all" to listOf("right", "the", "a", "you"),
        "right" to listOf("now", "away", "here", "now"),
        "home" to listOf("soon", "later", "now", "tonight"),
        "later" to listOf("today", "tonight", "this", "on"),
        "today" to listOf("i", "we", "the", "is"),
        "tomorrow" to listOf("i", "we", "morning", "at"),
        "meeting" to listOf("today", "tomorrow", "at", "was"),
        "about" to listOf("the", "a", "your", "it"),
        "meeting" to listOf("today", "tomorrow", "at", "was")
    ).mapKeys { KeyboardTextNormalizer.normalize(it.key) }

    private val arabicNextSeed: Map<String, List<String>> = mapOf(
        "كيف" to listOf("حالك", "بتاعك", "عندك", "أخبارك", "اليوم"),
        "عامل" to listOf("ايه", "احلامك"),
        "الحمد" to listOf("لله", "والله"),
        "انا" to listOf("هعمل", "هبعت", "عايز", "محتاج", "كتبت", "أكيد", "ممكن"),
        "انت" to listOf("عايز", "محتاج", "قولتلي", "جاهز", "شفت"),
        "احنا" to listOf("هنعمل", "معاك", "متفقين", "بانتظارك"),
        "هو" to listOf("قال", "عمل", "عايز", "شاف"),
        "هي" to listOf("قالت", "عملت", "عايزه", "شفت"),
        "ليه" to listOf("ايه", "كده", "متأخر", "مش كده"),
        "ايه" to listOf("الجديد", "الرأي", "حصل", "القصة"),
        "فين" to listOf("انت", "القطة", "المكان", "الوقت"),
        "امتى" to listOf("هتيجي", "نتقابل", "الشغل", "عندك"),
        "ازاي" to listOf("انت", "الحال", "عاملينها", "تحصل"),
        "مين" to listOf("ده", "قال", "جه", "اللي"),
        "تعمل" to listOf("ايه", "ده", "كده", "النهارده"),
        "نعمل" to listOf("ايه", "كده", "مع بعض", "بكرة"),
        "عايز" to listOf("اعرف", "اشوف", "اساعدك", "اسأل"),
        "محتاج" to listOf("مساعدة", "فلوس", "وقت", "رأيك"),
        "هعمل" to listOf("كده", "معاك", "ايه", "النهارده"),
        "هبعت" to listOf("لك", "الصور", "الملف", "بكرة"),
        "لو" to listOf("سمحت", "عندك", "تقدر", "عايز"),
        "بعد" to listOf("كده", "شوية", "الميعاد", "بكرة"),
        "قبل" to listOf("كده", "شوية", "الميعاد", "بكرة"),
        "دلوقتي" to listOf("ايه", "تمام", "لسه", "هعمل"),
        "بكرة" to listOf("الصبح", "ان شاء الله", "ايه", "هنبدأ"),
        "النهارده" to listOf("ايه", "تمام", "شغل", "ميعاد"),
        "يلا" to listOf("نبدأ", "بينا", "ماشي", "بيني وبينك"),
        "تمام" to listOf("حاضر", "ماشي", "يلا", "ان شاء الله"),
        "اكيد" to listOf("طبعا", "هعمل", "معاك", "ياريت"),
        "مع" to listOf("بعض", "بعضنا", "اللي", "ربنا"),
        "في" to listOf("البيت", "الشغل", "امان", "انتظر"),
        "من" to listOf("فضلك", "امتي", "اول", "النهارده"),
        "على" to listOf("فكرة", "طول", "طول", "طول"),
        "لسه" to listOf("بدر", "مخلصش", "شوية", "تمام"),
        "خلاص" to listOf("تمام", "كده", "عدينا", "جاهز"),
        "قريب" to listOf("جدا", "هشوفك", "هتيجي", "هنقابله"),
        "جدا" to listOf("شكرا", "كويس", "متأخر", "ممتنة"),
        "كويس" to listOf("جدا", "حلو", "تمام", "ان شاء الله"),
        "ماشي" to listOf("حاضر", "تمام", "يلا", "معاك"),
        "حاضر" to listOf("طبعا", "يلا", "تمام", "ان شاء الله"),
        "شكرا" to listOf("عليك", "لى", "جزيلا", "على كل شيء"),
        "صباح" to listOf("الخير", "النور", "الفل", "السعادة"),
        "مساء" to listOf("الخير", "النور", "الفل", "السعادة"),
        "كل" to listOf("سنة", "حاجة", "واحد", "السنة"),
        "يا" to listOf("رب", "كل سنة", "مرحبا", "حبيبي"),
        "ان" to listOf("شاء الله", "شاء الله خير", "تمام", "شوية"),
        "الحمد" to listOf("لله", "لله على كل حال", "لله كثيرا"),
        "الله" to listOf("يكرمك", "يخليك", "يعافيك", "يستر عليك"),
        "ربنا" to listOf("يكرمك", "يخليك", "يوفقك", "يحفظك"),
        "اللي" to listOf("عندك", "حبيت", "قال", "يعمل"),
        "مش" to listOf("عايز", "محتاج", "فكر", "مشكلة"),
        "ممكن" to listOf("تساعدني", "توضحلي", "اسألك", "نشوف"),
        "لما" to listOf("تقدر", "يخلص", "تجي", "تحب"),
        "عشان" to listOf("كده", "ايه", "نعرف", "نعمل"),
        "ده" to listOf("اللي", "حاجة", "كده", "جديد"),
        "دي" to listOf("اللي", "حاجة", "كده", "جديدة"),
        "عندك" to listOf("ايه", "مشكلة", "وقت", "فرصة"),
        "معاك" to listOf("ايه", "حق", "الملفات", "الصور"),
        "بعمل" to listOf("ايه", "كده", "معاك", "النهارده"),
        "خليني" to listOf("اشرح", "أشوف", "أفكر", "أكلمك"),
        "قولي" to listOf("ايه", "لى", "لو سمحت", "براحتك"),
        "ابعت" to listOf("لى", "الصور", "الملف", "الرسالة"),
        "شوف" to listOf("الملف", "الصور", "الرسالة", "معلش"),
        "ابعتلي" to listOf("الصور", "الملف", "الرابط", "التفاصيل"),
        "انتظر" to listOf("ردك", "يك", "الرد", "شوي"),
        "مستني" to listOf("ردك", "يك", "الرد", "شوي"),
        "ياريت" to listOf("تقدر", "تساعدني", "تفهم", "نشوف"),
        "طبعا" to listOf("تمام", "هعمل", "معاك", "ياريت"),
        "بالتأكيد" to listOf("تمام", "هعمل", "معاك", "ياريت"),
        "وحشني" to listOf("كنت", "جدا", "اوى", "كل يوم"),
        "بحب" to listOf("كنت", "جدا", "الكل", "الحياة"),
        "الفل" to listOf("تمام", "عايز", "قولي", "جاهز")
    ).mapKeys { KeyboardTextNormalizer.normalize(it.key) }

    /** Two-word contexts tried before unigrams (Gboard-style). */
    private val bigramSeed: Map<String, List<String>> = mapOf(
        "ان شاء" to listOf("الله", "خير", "يسير", "يتمم"),
        "كل سنة" to listOf("وانت طيب", "وانتي طيبة"),
        "لا اعرف" to listOf("ممكن", "طيب"),
        "مش عارف" to listOf("ايه", "كده", "ليه"),
        "عايز ا" to listOf("اعرف", "اشوف", "اساعدك"),
        "محتاج ا" to listOf("اعرف", "اساعد", "اسألك"),
        "هنبعت" to listOf("لك", "الصور", "الملف"),
        "how are" to listOf("you", "you doing", "you today"),
        "how do" to listOf("you", "i", "we"),
        "thank you" to listOf("so much", "very much", "for"),
        "are you" to listOf("sure", "ok", "coming", "there"),
        "i will" to listOf("be", "check", "send", "call"),
        "i am" to listOf("not", "going", "here", "fine"),
        "let me" to listOf("know", "check", "see", "help"),
        "can you" to listOf("please", "help", "send", "check"),
        "do you" to listOf("have", "know", "want", "like"),
        "i want" to listOf("to", "a", "the", "you"),
        "see you" to listOf("soon", "later", "tomorrow", "there"),
        "good morning" to listOf("everyone", "friend", "team")
    ).mapKeys { KeyboardTextNormalizer.normalize(it.key) }

    private fun nextWordsFor(isArabic: Boolean, key: String): List<String> {
        val curated = if (isArabic) arabicNextWords else englishNextWords
        val seeded = if (isArabic) arabicNextSeed else englishNextSeed
        return ((curated[key] ?: emptyList()) + (seeded[key] ?: emptyList()) +
            (bigramSeed[key] ?: emptyList())).distinct()
    }

    /** First-letter buckets so typo correction scans hundreds, not 50k. */
    private val arabicByFirst: Map<Char, List<String>> by lazy {
        arabicWords.groupBy { KeyboardTextNormalizer.normalize(it).firstOrNull() ?: ' ' }
    }
    private val englishByFirst: Map<Char, List<String>> by lazy {
        englishWords.groupBy { KeyboardTextNormalizer.normalize(it).firstOrNull() ?: ' ' }
    }

    /** Eagerly touch every lazy table so the first keystroke never pays
     *  the groupBy/map-build cost on the IME main thread (typing lag). */
    fun warmUp() {
        arabicWords.size; englishWords.size
        arabicByFirst.size; englishByFirst.size
        arabicPhrases.size; englishPhrases.size
        arabicNextWords.size; englishNextWords.size
        arabicNextSeed.size; englishNextSeed.size
        bigramSeed.size
        arabic.size; english.size
    }

    fun suggest(
        textBeforeCursor: String,
        isArabic: Boolean,
        dictionaryCandidates: List<String> = emptyList()
    ): List<KeyboardSuggestion> {
        val trimmed = textBeforeCursor.trimEnd()
        if (trimmed.isEmpty()) return emptyList()
        val isAfterSpace = textBeforeCursor.lastOrNull()?.isWhitespace() == true
        val lastWord = LAST_WORD_PATTERN.find(trimmed)?.value ?: return emptyList()
        val normalizedLastWord = KeyboardTextNormalizer.normalize(lastWord)
        if (normalizedLastWord.isEmpty()) return emptyList()

        // A trailing separator means the user finished the previous word:
        // show next-word predictions and insert them without deleting that word.
        // Two-word context first ("ان شاء" → الله), then unigram — Gboard's
        // ordering — with curated entries always ahead of seeded ones.
        if (isAfterSpace) {
            val beforeLast = trimmed.dropLast(lastWord.length).trimEnd()
            val prevNorm = KeyboardTextNormalizer.normalize(
                TRAILING_WORD_PATTERN.find(beforeLast)?.value ?: ""
            )
            val next = (if (prevNorm.isNotEmpty()) {
                nextWordsFor(isArabic, "$prevNorm $normalizedLastWord")
            } else emptyList())
                .ifEmpty { nextWordsFor(isArabic, normalizedLastWord) }
                .take(3)
            return next.map { KeyboardSuggestion(it, 0) }
        }

        val suffix = SUFFIX_PATTERN.find(trimmed)?.value ?: lastWord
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
        val completions = (dictionaryCandidates.asSequence() + fallbackWords.asSequence())
            .filter { candidate ->
                val norm = KeyboardTextNormalizer.normalize(candidate)
                if (norm == normalizedLastWord) return@filter false
                // Multi-word learned entries are already matched to the typed
                // trailing words by the personal lexicon; keep them intact.
                if (norm.contains(' ')) return@filter true
                norm.startsWith(normalizedLastWord)
            }
            .distinctBy { KeyboardTextNormalizer.normalize(it) }
            .take(4)
            .map { candidate ->
                val replace = if (candidate.contains(' ')) {
                    PersonalLexiconPolicy.matchMultiWord(
                        PersonalEntry(candidate, PersonalEntryKind.WORD, 2), textBeforeCursor
                    ).takeIf { it > 0 } ?: lastWord.length
                } else lastWord.length
                KeyboardSuggestion(candidate, replace)
            }
            .toList()

        val result = mutableListOf<KeyboardSuggestion>()
        val used = mutableSetOf<String>()
        fun addWord(s: KeyboardSuggestion): Boolean =
            used.add(KeyboardTextNormalizer.normalize(s.text)) && result.add(s)

        // Gboard ALWAYS leads with the correction for a wrong typed word —
        // even when prefix completions already fill the row (user: typing
        // "عبيك" must show "عليك" next to it, autocorrect on or off).
        var correctionShown = false
        // Corrections target the word being TYPED. After a space the strip is
        // pure next-word prediction — never a re-correction of the previous
        // word (test contract + Gboard behavior).
        // A word that is already valid in the supplied dictionary/personal
        // vocabulary is never flagged as a typo (user bug B/H).
        val typedIsKnownWord = dictionaryCandidates.any {
            KeyboardTextNormalizer.normalize(it) == normalizedLastWord
        }
        if (normalizedLastWord.length >= 3 && !isAfterSpace && !typedIsKnownWord) {
            val firstChar = normalizedLastWord.firstOrNull()
            val pool = ((if (isArabic) arabicByFirst else englishByFirst)[firstChar].orEmpty())
                .asSequence()
                .filter {
                    val n = KeyboardTextNormalizer.normalize(it)
                    kotlin.math.abs(n.length - normalizedLastWord.length) <= 2
                }
                .take(600) + dictionaryCandidates
            AutocorrectEngine.correctionCandidates(lastWord, pool.toList(), isArabic, limit = 2)
                .forEach { fixed ->
                    if (KeyboardTextNormalizer.normalize(fixed) != normalizedLastWord && result.size < 3) {
                        addWord(KeyboardSuggestion(fixed, lastWord.length))
                        correctionShown = true
                    }
                }
        }

        // Bilingual phrase completion (user bug D): recognize the trailing
        // typed words as the beginning of a curated phrase. Runs off the main
        // thread with the rest of suggestion generation; only phrases that
        // actually complete the typed text are returned.
        if (result.size < 4) {
            PhraseStore.suggest(textBeforeCursor, isArabic, limit = 2).forEach { match ->
                if (result.size < 4 && match.text.length <= 60 &&
                    KeyboardTextNormalizer.normalize(match.text) != normalizedTypedTail(trimmed)
                ) {
                    addWord(KeyboardSuggestion(match.text, match.replaceLength))
                }
            }
        }

        // Context first (Gboard's ranking): the word after the PRECEDING
        // word, when it still matches the typed prefix — typing "هنبـ" in
        // "هبعت" context yields "هبعت" before generic corpus matches.
        val beforeLast = trimmed.dropLast(lastWord.length).trimEnd()
        val prevNorm = KeyboardTextNormalizer.normalize(
            TRAILING_WORD_PATTERN.find(beforeLast)?.value ?: ""
        )
        if (prevNorm.isNotEmpty()) {
            nextWordsFor(isArabic, prevNorm).forEach { next ->
                val norm = KeyboardTextNormalizer.normalize(next)
                if (result.size < 4 && norm.startsWith(normalizedLastWord) && norm != normalizedLastWord) {
                    addWord(KeyboardSuggestion(next, lastWord.length))
                }
            }
        }

        completions.forEach { if (result.size < 4) addWord(it) }

        // The typed word itself, right beside its correction (Gboard): the
        // user chooses — keep mine or take the fix.
        if (correctionShown && result.size < 4 &&
            result.none { KeyboardTextNormalizer.normalize(it.text) == normalizedLastWord }
        ) {
            // The typed word chip replaces nothing: keep the user's own word
            // visible beside the correction (tapping it only adds the space).
            addWord(KeyboardSuggestion(lastWord, 0))
        }

        // Short row? Pad with the next word after the PRECEDING word — the
        // same context Gboard uses — so every chip stays useful.
        if (result.size < 4 && prevNorm.isNotEmpty()) {
            nextWordsFor(isArabic, prevNorm).forEach { next ->
                if (result.size < 4) addWord(KeyboardSuggestion(next, 0))
            }
        }
        return mergeEmoji(result, lastWord, isArabic)
    }

    private fun normalizedTypedTail(trimmed: String): String =
        KeyboardTextNormalizer.normalize(trimmed.takeLast(60))

}
