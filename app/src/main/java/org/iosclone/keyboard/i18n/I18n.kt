package org.iosclone.keyboard.i18n

import android.content.Context
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * App language (Settings › App Language): every piece of text in the app and on the
 * keyboard's own panels goes through [tr]. Translations live in assets/i18n/<code>.json
 * as { "English text": "translation" }; keys with {0}, {1}… are templates for text with
 * numbers or names in it ("{0} MB download"). Anything missing falls back to English.
 */
object I18n {
    /** Languages the app can be shown in (code → name in that language). */
    val LANGUAGES: List<Pair<String, String>> = listOf(
        "en" to "English", "vi" to "Tiếng Việt", "ko" to "한국어",
        "fr" to "Français", "es" to "Español", "de" to "Deutsch", "it" to "Italiano",
        "pt" to "Português", "nl" to "Nederlands", "pl" to "Polski", "sv" to "Svenska", "nb" to "Norsk",
        "da" to "Dansk", "tr" to "Türkçe", "id" to "Bahasa Indonesia", "ru" to "Русский", "uk" to "Українська",
        "ar" to "العربية", "hi" to "हिन्दी", "th" to "ไทย", "ja" to "日本語", "zh" to "中文"
    )
    private val CODES = LANGUAGES.map { it.first }.toSet()

    /** The language shown now ("en", "fr", …). */
    @Volatile var current: String = "en"
        private set

    @Volatile private var table: Map<String, String> = emptyMap()
    @Volatile private var templates: List<Pair<Regex, String>> = emptyList()
    @Volatile private var translated: Set<String> = emptySet()

    /** Tests: English text shown without a translation while a non-English language is on. */
    val missing: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @JvmStatic var recordMissing = false
    /** Tests: text already translated once (lower-case), so a second pass isn't counted as missing. */
    private val outputs: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private fun noteOutput(s: String) { if (recordMissing) { outputs += s.lowercase(); outputs += upper(s).lowercase() } }

    /** The app language's locale (Turkish dotted İ, German ß rules when upper-casing headers). */
    val locale: java.util.Locale get() = java.util.Locale.forLanguageTag(if (current == "nb") "no" else current)

    /** Upper-case text the way the app language does it ("Gizlilik" → "GİZLİLİK" in Turkish). */
    fun upper(s: String): String = s.uppercase(locale)

    /** The language to use for a saved choice ("system" or a code). */
    fun resolve(choice: String?): String {
        if (choice != null && choice != "system" && choice in CODES) return choice
        val sys = Locale.getDefault().language.let { if (it == "no" || it == "nn") "nb" else if (it == "in") "id" else it }
        return if (sys in CODES) sys else "en"
    }

    /** Loads the saved choice (call from every entry point: activities, keyboard, services). */
    fun init(context: Context) {
        val choice = context.applicationContext.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)
            .getString("app_language", "system")
        load(context, resolve(choice))
    }

    @Synchronized
    fun load(context: Context, code: String) {
        if (code == current && (code == "en" || table.isNotEmpty())) return
        current = code
        if (code == "en") { table = emptyMap(); templates = emptyList(); return }
        val map = HashMap<String, String>()
        try {
            val json = context.applicationContext.assets.open("i18n/$code.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val o = JSONObject(json)
            for (k in o.keys()) map[k] = o.getString(k)
        } catch (_: Exception) {}
        table = map
        translated = map.values.toHashSet()
        templates = map.filterKeys { it.contains("{0}") }.map { (k, v) -> templateRegex(k) to v }
    }

    private fun templateRegex(key: String): Regex {
        val sb = StringBuilder("^")
        var i = 0
        val m = Regex("""\{(\d)\}""")
        for (hit in m.findAll(key)) {
            sb.append(Regex.escape(key.substring(i, hit.range.first)))
            sb.append("(.+?)")
            i = hit.range.last + 1
        }
        sb.append(Regex.escape(key.substring(i))).append("$")
        return Regex(sb.toString(), RegexOption.DOT_MATCHES_ALL)
    }

    /** [text] in the current app language (English when there's no translation). */
    fun tr(text: String): String {
        if (current == "en" || text.isBlank()) return text
        table[text]?.let { return it.also(::noteOutput) }
        for ((re, out) in templates) {
            val m = re.matchEntire(text) ?: continue
            var r = out
            m.groupValues.drop(1).forEachIndexed { i, v -> r = r.replace("{$i}", tr(v)) }
            return r.also(::noteOutput)
        }
        if (recordMissing && text.any { it.isLetter() } && text !in translated && text.lowercase() !in outputs) missing += text
        return text
    }

    /** Right-to-left languages (Arabic). */
    val isRtl: Boolean get() = current == "ar"
}

/** Shorthand: the string in the app language. */
fun tr(text: String): String = I18n.tr(text)
