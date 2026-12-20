package com.jboard.keyboard.translate

import java.util.Locale

/** Translation used by the keyboard's Translate mode (swappable for tests). */
interface KeyboardTranslator {
    /** Makes sure both languages are on the phone (downloads them once if needed). */
    suspend fun prepare(from: String, to: String)
    suspend fun translate(text: String, from: String, to: String): String
    fun close() {}
    /** False when this build has no translation engine: Translate is then hidden everywhere. */
    val isAvailable: Boolean get() = true
}

/** Languages offered in Translate (ML Kit's on-device set, most-used first). */
object TranslateLanguages {
    val codes = listOf(
        "en", "es", "fr", "de", "it", "pt", "nl", "pl", "sv", "no", "da", "fi", "tr", "ru", "uk", "ar", "hi", "bn",
        "ur", "zh", "ja", "ko", "th", "vi", "id", "ms", "tl", "el", "cs", "ro", "hu", "he", "fa", "sw"
    )

    /** The language's name in the app language ("Spanish", "espagnol", "スペイン語"…). */
    fun name(code: String): String {
        val app = com.jboard.keyboard.i18n.I18n.current.let { if (it == "nb") "no" else it }
        val shown = Locale.forLanguageTag(code).getDisplayLanguage(Locale.forLanguageTag(app))
        return shown.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.forLanguageTag(app)) else it.toString() }
            .ifBlank { code.uppercase() }
    }

    /**
     * Where Translate starts: the app language when it's one Translate has, otherwise
     * (app in English) the language the keyboard is typing in.
     */
    fun startLanguage(appLanguage: String, keyboardLocale: String): String {
        val app = fromLocale(appLanguage)
        return if (app != "en" && app in codes) app else fromLocale(keyboardLocale).takeIf { it in codes } ?: "en"
    }

    /**
     * Where Translate starts (1.6.0). [sourcePref]: "auto" or a code. [targetPref]: a code,
     * "app" (follow the App Language) or null when never chosen. [globalLanguage]: the App
     * Language code when the user set one (null = following the phone).
     * With a global language: From = the language being typed, To = the global language
     * (and it follows when the App Language changes). Otherwise as before: From = app or
     * keyboard language, To = the saved choice (Spanish if none).
     */
    fun defaults(sourcePref: String, targetPref: String?, globalLanguage: String?, appUi: String, keyboardLocale: String): Pair<String, String> {
        val global = globalLanguage?.let { fromLocale(it) }?.takeIf { it in codes }
        val keyboard = fromLocale(keyboardLocale).takeIf { it in codes } ?: "en"
        val from = when {
            sourcePref != "auto" && sourcePref in codes -> sourcePref
            global != null -> keyboard
            else -> startLanguage(appUi, keyboardLocale)
        }
        var to = when {
            targetPref == null -> global ?: "es"
            targetPref == "app" -> global ?: fromLocale(appUi).takeIf { it != "en" && it in codes } ?: "es"
            else -> targetPref
        }
        if (to == from) to = if (from == "en") (global?.takeIf { it != "en" } ?: "es") else "en"
        return from to to
    }

    /** The keyboard's locale ("pt_BR", "nb_NO") → a Translate code ("pt", "no"). */
    fun fromLocale(locale: String): String = when (val c = locale.substringBefore('_').substringBefore('-').lowercase()) {
        "nb", "nn" -> "no"
        "fil" -> "tl"
        else -> c
    }
}

/**
 * This build ships no translation engine (the 16.4 MB ML Kit model was removed to keep the
 * APK lean and 100% offline). [isAvailable] is false, so the keyboard never offers Translate.
 */
class UnavailableTranslator : KeyboardTranslator {
    override val isAvailable: Boolean get() = false
    override suspend fun prepare(from: String, to: String) {
        throw UnsupportedOperationException("Translation is not included in this offline build")
    }
    override suspend fun translate(text: String, from: String, to: String): String {
        if (text.isBlank() || from == to) return text
        throw UnsupportedOperationException("Translation is not included in this offline build")
    }
}

/** Splits text for translation: pieces of whole sentences, each with the spacing that followed it. */
object TranslateChunks {
    const val MAX_CHARS = 400
    /** After . ! ? … (spaces), or any line break with the spaces around it. */
    private val GAP = Regex("""(?<=[.!?…])[ \t]+|[ \t]*\n\s*""")

    fun split(text: String): List<Pair<String, String>> {
        if (text.length <= MAX_CHARS && '\n' !in text) return listOf(text to "")
        // Sentences with the gap after each (the last one's gap is the text's own ending).
        val sentences = ArrayList<Pair<String, String>>()
        var start = 0
        for (m in GAP.findAll(text)) {
            sentences += text.substring(start, m.range.first) to m.value
            start = m.range.last + 1
        }
        sentences += text.substring(start) to ""
        // A sentence over the limit is cut at spaces.
        val pieces = ArrayList<Pair<String, String>>()
        for ((body, gap) in sentences) {
            var rest = body
            while (rest.length > MAX_CHARS) {
                val cut = rest.lastIndexOf(' ', MAX_CHARS).takeIf { it > 0 } ?: MAX_CHARS
                pieces += rest.substring(0, cut) to " "
                rest = rest.substring(cut).trimStart()
            }
            pieces += rest to gap
        }
        // Group sentences into chunks up to the limit; a line break always ends a chunk.
        val out = ArrayList<Pair<String, String>>()
        val cur = StringBuilder(); var curGap = ""
        for ((body, gap) in pieces) {
            if (cur.isNotEmpty() && cur.length + curGap.length + body.length > MAX_CHARS) { out += cur.toString() to curGap; cur.setLength(0); curGap = "" }
            if (cur.isNotEmpty()) cur.append(curGap)
            cur.append(body); curGap = gap
            if ('\n' in gap) { out += cur.toString() to curGap; cur.setLength(0); curGap = "" }
        }
        if (cur.isNotEmpty() || curGap.isNotEmpty()) out += cur.toString() to curGap
        return out
    }
}
