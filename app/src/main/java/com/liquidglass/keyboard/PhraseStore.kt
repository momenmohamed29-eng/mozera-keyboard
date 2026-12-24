package com.liquidglass.keyboard

/**
 * Curated bilingual phrase store (user bug D).
 *
 * Offline, local and fast: every phrase is indexed by the first normalized
 * letter of its first word. Matching works on the trailing words before the
 * cursor, so typing a meaningful part of a known phrase (for example
 * «ازيك عامل ا» or «ربنا يك») offers the complete expression. Phrases are
 * ordinary optional suggestions — never forced.
 */
internal object PhraseStore {
    data class PhraseMatch(val text: String, val replaceLength: Int)

    private val arabicPhrases: List<String> = listOf(
        // Greetings and replies
        "ازيك عامل ايه؟", "إيه الأخبار؟", "مرحبا، كيف حالك؟", "السلام عليكم",
        "السلام عليكم ورحمة الله وبركاته", "وعليكم السلام ورحمة الله وبركاته",
        "صباح الخير", "صباح النور", "صباح الفل", "صباح الورد", "صباح السكر",
        "مساء الخير", "مساء النور", "مساء الفل", "مساء الورد",
        "أخبارك إيه؟", "عامل إيه؟", "إزيك عامل إيه؟", "يا هلا بيك", "أهلًا وسهلًا",
        "نورت المكان", "منور يا غالي", "تصبح على خير", "وأنت من أهله",
        "على خير إن شاء الله", "أشوفك على خير", "أشوفك بكرة", "نلتقي على خير",
        "وحشتني جدًا", "وأنا كمان", "الحمد لله بخير", "كويس الحمد لله",
        // Replies and social
        "الحمد لله", "الحمد لله على كل حال", "تمام، مفيش مشكلة", "معلش", "ولا يهمك",
        "حصل خير", "متقلقش", "زي الفل", "اتفقنا", "ماشي يا سيدي",
        "كل سنة وأنت طيب", "عيد مبارك", "عيد سعيد", "رمضان كريم", "جمعة مباركة",
        "مبروك ألف مبروك", "تستاهل كل خير", "ربنا يفرحك", "بالتوفيق إن شاء الله",
        "ربنا يوفقك", "عقبال عندك", "إن شاء الله", "ما شاء الله", "بإذن الله",
        "ربنا يكرمك", "ربنا يخليك", "ربنا يحفظك", "ربنا يسهلك", "ربنا يعينك",
        "ربنا يشفيك", "سلامتك ألف سلامة", "ألف سلامة عليك", "عود أحمد إن شاء الله",
        // Thanks and apologies
        "شكراً جزيلاً", "ألف شكر", "متشكر ليك جدًا", "شكرًا على مجهودك", "جزاك الله خيرًا",
        "شكراً ليك", "شكراً لمتابعتك", "أشكرك على وقتك", "آسف على التأخير",
        "أعتذر عن الإزعاج", "آسف جدًا", "من فضلك", "لو سمحت", "من فضلك انتظرني لحظة",
        // Polite requests and questions
        "ممكن تساعدني؟", "ممكن توضحلي؟", "ممكن نتكلم؟", "ممكن أسألك سؤال؟",
        "لو سمحت ممكن تبعتلي؟", "ما هو رأيك في الموضوع؟", "إيه رأيك؟", "إيه اللي حصل؟",
        "فين أنت؟", "امتى نتقابل؟", "إزاي الحال؟", "على فكرة", "في أقرب وقت",
        "أنا معاك", "تحت أمرك", "حاضر إن شاء الله", "معلش على الإزعاج",
        // Work and email
        "شكراً على رسالتك", "تحية طيبة وبعد", "أرجو الرد في أقرب وقت",
        "سأرد عليك في أقرب وقت", "تم الإرسال بنجاح", "جارٍ المراجعة الآن",
        "سأبعت لك الملف الآن", "من فضلك راجع الملف", "هل وصلتك الرسالة؟",
        "أرسل لي التفاصيل من فضلك", "أعتذر عن عدم الحضور", "نتقابل في الاجتماع",
        "بالتوفيق في الشغل", "خطوة ممتازة", "عمل رائع", "شغل جميل جدًا",
        // Encouragement
        "ربنا ينصرتك إن شاء الله", "متستسلمش", "كمّل وأنت واثق", "أنت قدها",
        "ربنا يوفقك لما يحب ويرضى", "خير إن شاء الله", "ربنا يخفف عنك",
        // Everyday Egyptian
        "أنا رايح الشغل", "أنا جاي على الطريق", "هتأخر شوية", "معلش على التأخير",
        "هبعتلك على الواتس", "ابعتلي اللوكيشن", "أنا في البيت", "مفيش مشكلة",
        "خد بالك من نفسك", "ألف سلامة", "تسلم إيدك", "يا عم الحج",
        "على راحتك", "ماشي أنا موافق", "نتقابل في القهوة", "النهارده الجو حلو",
        "إن شاء الله نعمل كده", "ربنا يسترها", "أنا تحت أمرك", "أي حاجة تحتاجها كلمني",
        "قولي لو محتاج حاجة", "أكيد طبعًا", "ياريت تقدر تجي", "متنساش تكلمني",
        // MSA and common expressions
        "لا إله إلا الله", "سبحان الله وبحمده", "سبحان الله العظيم",
        "سيدنا محمد رسول الله", "صلى الله على سيدنا محمد", "صلي على النبي",
        "ما شاء الله تبارك الله", "سأكون معك في الموعد", "يرجى التأكد من البيانات",
        "هل يمكنك مساعدتي؟", "شكرًا لك على جهودك", "أتمنى لك يومًا سعيدًا",
        "أسأل الله أن يوفقك", "أشكرك على تعاونك", "أرجو المعذرة على الإزعاج",
        "كل التوفيق لك", "أحسنت!", "ما شاء الله عليك", "الله يعطيك العافية",
        "الله يعينك", "الله يكون في عونك", "تعبت معايا"
    )

    private val englishPhrases: List<String> = listOf(
        // Greetings and replies
        "how are you?", "how are you doing?", "what's up?", "what do you think?",
        "good to hear from you", "hope you're doing well", "nice to meet you",
        "good morning", "good afternoon", "good evening", "good night",
        "how can I help you?", "how can I help?", "how does that sound?", "how much is it?",
        "thank you", "thank you so much", "thank you very much", "thanks a lot",
        "I really appreciate it", "I appreciate it", "you're welcome", "no problem",
        "no worries", "it's all good", "that's great", "sounds good", "sounds great",
        "all right", "of course", "take care", "have a nice day", "have a good one",
        // Conversation
        "see you soon", "see you later", "see you tomorrow", "talk to you later",
        "let me know", "please let me know", "let me check", "let me see",
        "I will check and reply", "I will be there", "I will send it soon",
        "I think so", "I understand", "I'm not sure", "I don't know", "I'm on my way",
        "I'll be there soon", "I'm running late", "sorry for the delay",
        "sorry about that", "my apologies", "excuse me", "I apologize",
        // Questions and requests
        "can you help me?", "can we talk?", "can you explain?", "could you please",
        "could you send it?", "would you like to", "do you have time?",
        "are you free?", "are you coming?", "are you sure?", "where are you?",
        "when can we meet?", "what happened?", "what time is it?", "what's happening?",
        "let me know when you're free", "whenever you can", "if you don't mind",
        "please check this", "please send it to me", "wait for me", "one moment please",
        // Work and email
        "dear sir", "best regards", "kind regards", "thank you for your time",
        "thank you for your message", "looking forward to hearing from you",
        "please find the attached file", "as soon as possible", "I will get back to you",
        "I will get back to you soon", "please review the attached document",
        "let's schedule a meeting", "confirm the meeting time", "great work",
        "well done", "good job", "nice work", "that's a good idea", "good point",
        "let's do it", "let's get started", "let's take a break", "I'm working on it",
        // Thanks, apologies, celebration
        "congratulations!", "well deserved!", "so happy for you", "happy birthday",
        "all the best", "best of luck", "good luck", "wish me luck",
        "you can do it", "keep up the good work", "proud of you", "I'm so proud of you",
        "get well soon", "feel better soon", "take a rest", "safe travels",
        // Daily life
        "I'm at home", "I'm at work", "I'm on the way", "I'm coming home",
        "I'll call you back", "call me when you can", "send me your location",
        "I'll send you the photos", "let's meet later", "see you at the cafe",
        "it's a nice day today", "the weather is nice", "I'm busy right now",
        "give me five minutes", "I'll be right back", "I forgot to tell you",
        "I remember now", "that's interesting", "that's amazing", "that's wonderful",
        "that's awesome", "love that!", "that's so true", "you're right",
        "I agree with you", "I see what you mean", "never mind", "don't worry",
        "it doesn't matter", "no big deal", "let me think about it", "maybe later"
    )

    private data class Entry(val text: String, val words: List<String>, val normalizedWords: List<String>, val key: Char)

    private val wordRegex = Regex("""[\p{L}\p{N}]+""")
    private val sentenceBoundary = Regex("""[.!?؟\n]""")

    private fun entries(list: List<String>): List<Entry> = list
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { KeyboardTextNormalizer.normalize(it) }
        .map { phrase ->
            val words = wordRegex.findAll(phrase).map { it.value }.toList()
            val normalized = words.map { KeyboardTextNormalizer.normalize(it) }
            Entry(phrase, words, normalized, normalized.firstOrNull()?.firstOrNull() ?: ' ')
        }

    private val arabicEntries: List<Entry> by lazy { entries(arabicPhrases) }
    private val englishEntries: List<Entry> by lazy { entries(englishPhrases) }


    /** Session usage counts (frequently tapped phrases rank higher). */
    private val usage: MutableMap<String, Int> = java.util.concurrent.ConcurrentHashMap()

    fun recordUsage(text: String) {
        val key = KeyboardTextNormalizer.normalize(text)
        if (key.isEmpty()) return
        usage.merge(key, 1, Int::plus)
    }

    fun clearUsage() = usage.clear()

    fun size(isArabic: Boolean): Int = if (isArabic) arabicEntries.size else englishEntries.size

    fun all(isArabic: Boolean): List<String> =
        if (isArabic) arabicEntries.map { it.text } else englishEntries.map { it.text }

    /** Warm the lazy indexes so the first match never pays build cost on the IME thread. */
    fun warmUp() {
        arabicEntries.size
        englishEntries.size
    }

    /**
     * Phrases that complete the trailing words of [textBeforeCursor].
     * The returned replaceLength covers exactly the typed span to replace.
     */
    fun suggest(textBeforeCursor: String, isArabic: Boolean, limit: Int = 2): List<PhraseMatch> {
        if (textBeforeCursor.isBlank()) return emptyList()
        val trimmed = textBeforeCursor.trimEnd()
        if (trimmed.isEmpty()) return emptyList()
        // Never match across a sentence boundary.
        val boundary = sentenceBoundary.findAll(trimmed).lastOrNull()?.range?.last
        val tail = if (boundary == null) trimmed else trimmed.substring(boundary + 1).trimStart()
        if (tail.isEmpty()) return emptyList()
        val wordMatches = wordRegex.findAll(tail).toList()
        if (wordMatches.isEmpty()) return emptyList()
        val typedWords = wordMatches.map { KeyboardTextNormalizer.normalize(it.value) }
        if (typedWords.last().isEmpty()) return emptyList()
        // The curated sets are small (a few hundred phrases), so a linear pass
        // over the language's phrases is faster than any lookup structure and
        // still runs off the main thread.
        val pool = if (isArabic) arabicEntries else englishEntries
        if (pool.isEmpty()) return emptyList()
        val singleMinPrefix = if (isArabic) 3 else 4
        val maxTypedWords = minOf(typedWords.size, 4)
        val scored = ArrayList<Triple<Entry, Int, Int>>() // entry, matchedWords, replaceLength
        for (entry in pool) {
            val p = entry.normalizedWords
            if (p.isEmpty()) continue
            var matched = 0
            for (k in maxTypedWords downTo 1) {
                if (k > p.size) continue
                if (k == 1) {
                    val typed = typedWords.last()
                    val target = p[0]
                    if (typed == target) {
                        // Full phrase already typed: nothing to complete.
                        if (k == p.size) continue
                    } else {
                        if (!target.startsWith(typed)) continue
                        if (typed.length < singleMinPrefix) continue
                    }
                } else {
                    var ok = true
                    for (i in 0 until k - 1) {
                        if (p[i] != typedWords[typedWords.size - k + i]) { ok = false; break }
                    }
                    if (!ok) continue
                    val typedLast = typedWords.last()
                    val targetLast = p[k - 1]
                    if (typedLast == targetLast) {
                        // Exact match on the last word completes only when the
                        // phrase still has more words after it.
                        if (k == p.size) continue
                    } else if (!targetLast.startsWith(typedLast)) continue
                }
                matched = k
                break
            }
            if (matched == 0) continue
            // Fully typed phrase: nothing to complete.
            if (matched == p.size && entry.normalizedWords.joinToString(" ") == typedWords.joinToString(" ")) continue
            val spanStart = wordMatches[wordMatches.size - matched].range.first
            val replaceLength = tail.length - spanStart
            if (replaceLength <= 0) continue
            // Also guard the full text offset (tail may be shorter than trimmed).
            val fullSpanStart = trimmed.length - (tail.length - spanStart)
            val fullReplace = trimmed.length - fullSpanStart
            scored.add(Triple(entry, matched, fullReplace))
        }
        if (scored.isEmpty()) return emptyList()
        return scored
            .sortedWith(
                compareByDescending<Triple<Entry, Int, Int>> { it.second }
                    .thenByDescending { usage[KeyboardTextNormalizer.normalize(it.first.text)] ?: 0 }
                    .thenBy { it.first.text.length }
            )
            .map { PhraseMatch(it.first.text, it.third) }
            .distinctBy { KeyboardTextNormalizer.normalize(it.text) }
            .take(limit.coerceIn(1, 3))
    }
}
