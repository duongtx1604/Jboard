package org.iosclone.keyboard.layout

enum class LanguageLayout(val displayName: String, val localeCode: String) {
    QWERTY("English (US)", "en_US"),
    SPANISH("Spanish (Español)", "es_ES"),
    AZERTY("French (Français)", "fr_FR"),
    QWERTZ("German (Deutsch)", "de_DE"),
    CYRILLIC("Russian (Русский)", "ru_RU"),
    ARABIC("Arabic (العربية)", "ar"),
    HINDI("Hindi (हिन्दी)", "hi_IN"),
    CHINESE_PINYIN("Chinese (Pinyin)", "zh_CN"),
    JAPANESE("Japanese (Romaji)", "ja_JP"),
    KOREAN("Korean (한국어)", "ko_KR"),
    THAI("Thai (ไทย)", "th_TH"),
    ITALIAN("Italian (Italiano)", "it_IT"),
    PORTUGUESE("Portuguese (Português)", "pt_BR"),
    DUTCH("Dutch (Nederlands)", "nl_NL"),
    POLISH("Polish (Polski)", "pl_PL"),
    SWEDISH("Swedish (Svenska)", "sv_SE"),
    NORWEGIAN("Norwegian (Norsk)", "nb_NO"),
    DANISH("Danish (Dansk)", "da_DK"),
    TURKISH("Turkish (Türkçe)", "tr_TR"),
    INDONESIAN("Indonesian (Bahasa Indonesia)", "id_ID"),
    UKRAINIAN("Ukrainian (Українська)", "uk_UA");

    /** Latin-alphabet languages typed on a QWERTY-style keyboard (multilingual typing mixes these). */
    val isLatin: Boolean get() = this !in setOf(CYRILLIC, UKRAINIAN, ARABIC, HINDI, CHINESE_PINYIN, JAPANESE, KOREAN, THAI)

    /** Upper-case a key label the way this language does (Turkish i → İ, ı → I). */
    fun upper(c: Char): String = if (this == TURKISH) c.toString().uppercase(java.util.Locale("tr")) else c.uppercase()

    companion object {
        fun fromLocale(code: String): LanguageLayout {
            // Exact locale match first ("de_DE"), then language-only match ("de", "en_GB").
            val language = code.substringBefore('_').substringBefore('-').lowercase()
            return entries.firstOrNull { it.localeCode.equals(code, ignoreCase = true) }
                ?: entries.firstOrNull {
                    it.localeCode.substringBefore('_').substringBefore('-').equals(language, ignoreCase = true)
                }
                ?: QWERTY
        }
    }
}
