package com.liquidglass.keyboard

/**
 * Built-in keyboard language profiles. Regional Arabic profiles intentionally share
 * the Arabic 101 letter layout while keeping locale and default digit behavior per country.
 */
data class KeyboardLanguage(
    val id: String,
    val name: String,
    val localeTag: String,
    val rows: List<List<String>>,
    val isArabic: Boolean = false,
    val useWesternDigitsByDefault: Boolean = true
)

object KeyboardLanguages {
    // Standard Arabic phone / Gboard layout. Rows1-2 follow the Arabic101
    // letter rows; row3 follows the on-screen (Gboard) order where dhāl
    // (ذ) sits leftmost and dāl (د) rightmost — confirmed against the
    // Arabic101 references, a Gboard screenshot and user feedback
    // (2026-12-23: "row3 must match Gboard"). Entries are stored in the
    // physical left-to-right child order because the IME row is LTR.
    // Do not reverse them again during rendering.
    private val arabicRows = listOf(
        listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح", "ج"),
        listOf("ش", "س", "ي", "ب", "ل", "ا", "ت", "ن", "م", "ك", "ط"),
        listOf("ذ", "ء", "ؤ", "ر", "ى", "ة", "و", "ز", "ظ", "د")
    )
    private val qwerty = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
        listOf("z", "x", "c", "v", "b", "n", "m")
    )
    private val azerty = listOf(
        listOf("a", "z", "e", "r", "t", "y", "u", "i", "o", "p"),
        listOf("q", "s", "d", "f", "g", "h", "j", "k", "l", "m"),
        listOf("w", "x", "c", "v", "b", "n")
    )
    private val qwertz = listOf(
        listOf("q", "w", "e", "r", "t", "z", "u", "i", "o", "p"),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
        listOf("y", "x", "c", "v", "b", "n", "m")
    )
    private val russian = listOf(
        listOf("й", "ц", "у", "к", "е", "н", "г", "ш", "щ", "з"),
        listOf("ф", "ы", "в", "а", "п", "р", "о", "л", "д", "ж", "э"),
        listOf("я", "ч", "с", "м", "и", "т", "ь", "б", "ю")
    )
    private val ukrainian = listOf(
        listOf("й", "ц", "у", "к", "е", "н", "г", "ш", "щ", "з"),
        listOf("ф", "і", "в", "а", "п", "р", "о", "л", "д", "ж", "є"),
        listOf("я", "ч", "с", "м", "и", "т", "ь", "б", "ю")
    )
    private val persian = listOf(
        listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح", "ج"),
        listOf("ش", "س", "ی", "ب", "ل", "ا", "ت", "ن", "م", "ک", "گ"),
        listOf("ظ", "ط", "ز", "ر", "ذ", "د", "پ", "و")
    )
    private val urdu = listOf(
        listOf("ٹ", "ث", "ئ", "ڑ", "ف", "غ", "ع", "ہ", "خ", "ح", "ج"),
        listOf("ش", "س", "ی", "ب", "ل", "ا", "ت", "ن", "م", "ک", "گ"),
        listOf("ظ", "ط", "ز", "ر", "ذ", "د", "و")
    )
    private val hindi = listOf(
        listOf("ौ", "ै", "ा", "ी", "ू", "ब", "ह", "ग", "द", "ज", "ड"),
        listOf("ो", "े", "्", "ि", "ु", "प", "र", "क", "त", "च"),
        listOf("ं", "म", "न", "व", "ल", "स", "य")
    )
    private val bengali = listOf(
        listOf("ৌ", "ৈ", "া", "ী", "ূ", "ব", "হ", "গ", "দ", "জ"),
        listOf("ো", "ে", "্", "ি", "ু", "প", "র", "ক", "ত", "চ"),
        listOf("ং", "ম", "ন", "ল", "স", "য", "য়")
    )

    private fun ar(id: String, name: String, locale: String, western: Boolean = false) =
        KeyboardLanguage(id, name, locale, arabicRows, true, western)

    private fun latin(id: String, name: String, locale: String, rows: List<List<String>> = qwerty) =
        KeyboardLanguage(id, name, locale, rows)

    val all: List<KeyboardLanguage> = listOf(
        ar("ar-EG", "العربية — مصر", "ar-EG", false),
        ar("ar-SA", "العربية — السعودية", "ar-SA"),
        ar("ar-AE", "العربية — الإمارات", "ar-AE"),
        ar("ar-MA", "العربية — المغرب", "ar-MA", true),
        ar("ar-DZ", "العربية — الجزائر", "ar-DZ"),
        ar("ar-TN", "العربية — تونس", "ar-TN"),
        ar("ar-LY", "العربية — ليبيا", "ar-LY"),
        ar("ar-SD", "العربية — السودان", "ar-SD"),
        ar("ar-IQ", "العربية — العراق", "ar-IQ"),
        ar("ar-JO", "العربية — الأردن", "ar-JO"),
        ar("ar-PS", "العربية — فلسطين", "ar-PS"),
        ar("ar-SY", "العربية — سوريا", "ar-SY"),
        ar("ar-LB", "العربية — لبنان", "ar-LB"),
        ar("ar-YE", "العربية — اليمن", "ar-YE"),
        ar("ar-OM", "العربية — عُمان", "ar-OM"),
        ar("ar-QA", "العربية — قطر", "ar-QA"),
        ar("ar-BH", "العربية — البحرين", "ar-BH"),
        ar("ar-KW", "العربية — الكويت", "ar-KW"),
        ar("ar-MR", "العربية — موريتانيا", "ar-MR"),
        latin("en-US", "English — US", "en-US"),
        latin("en-GB", "English — UK", "en-GB"),
        latin("fr-FR", "Français", "fr-FR", azerty),
        latin("de-DE", "Deutsch", "de-DE", qwertz),
        latin("es-ES", "Español — España", "es-ES"),
        latin("es-MX", "Español — Latinoamérica", "es-MX"),
        latin("pt-BR", "Português — Brasil", "pt-BR"),
        latin("pt-PT", "Português — Portugal", "pt-PT"),
        latin("it-IT", "Italiano", "it-IT"),
        latin("tr-TR", "Türkçe", "tr-TR"),
        latin("id-ID", "Bahasa Indonesia", "id-ID"),
        latin("nl-NL", "Nederlands", "nl-NL"),
        latin("pl-PL", "Polski", "pl-PL"),
        KeyboardLanguage("ru-RU", "Русский", "ru-RU", russian),
        KeyboardLanguage("uk-UA", "Українська", "uk-UA", ukrainian),
        KeyboardLanguage("fa-IR", "فارسی", "fa-IR", persian, true),
        KeyboardLanguage("ur-PK", "اردو", "ur-PK", urdu, true),
        KeyboardLanguage("hi-IN", "हिन्दी", "hi-IN", hindi),
        KeyboardLanguage("bn-BD", "বাংলা", "bn-BD", bengali)
    )

    /**
     * One dependable Arabic layout instead of cosmetic profile variants —
     * the standard Arabic101/Gboard arrangement (rows verified against the
     * reference diagram and a Gboard screenshot on2026-12-23).
     */
    fun rowsForStyle(language: KeyboardLanguage, style: String): List<List<String>> =
        language.rows

    /**
     * Rows are drawn in physical left-to-right child order by the IME.
     * Arabic row data is already stored in that order and must not be mirrored.
     */
    fun visualKeysForDisplay(
        language: KeyboardLanguage,
        rowIndex: Int,
        row: List<String>
    ): List<String> = row

    fun find(id: String?): KeyboardLanguage =
        all.firstOrNull { it.id == id } ?: all.first()
}
