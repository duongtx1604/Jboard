package org.iosclone.keyboard.translate

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Translation used by the keyboard's Translate mode (swappable for tests). */
interface KeyboardTranslator {
    /** Makes sure both languages are on the phone (downloads them once if needed). */
    suspend fun prepare(from: String, to: String)
    suspend fun translate(text: String, from: String, to: String): String
    fun close() {}
}

/** Languages offered in Translate (ML Kit's on-device set, most-used first). */
object TranslateLanguages {
    val codes = listOf(
        "en", "es", "fr", "de", "it", "pt", "nl", "pl", "sv", "no", "da", "fi", "tr", "ru", "uk", "ar", "hi", "bn",
        "ur", "zh", "ja", "ko", "th", "vi", "id", "ms", "tl", "el", "cs", "ro", "hu", "he", "fa", "sw"
    )

    /** The language's name in the app language ("Spanish", "espagnol", "スペイン語"…). */
    fun name(code: String): String {
        val app = org.iosclone.keyboard.i18n.I18n.current.let { if (it == "nb") "no" else it }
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
 * Google ML Kit on-device translation (free; each language is a ~30 MB pack downloaded
 * once, after which translation works offline and nothing leaves the phone).
 */
class MlKitTranslator : KeyboardTranslator {
    private val clients = HashMap<String, com.google.mlkit.nl.translate.Translator>()

    private fun client(from: String, to: String): com.google.mlkit.nl.translate.Translator {
        val src = TranslateLanguage.fromLanguageTag(from) ?: throw IllegalArgumentException("${TranslateLanguages.name(from)} isn't supported")
        val dst = TranslateLanguage.fromLanguageTag(to) ?: throw IllegalArgumentException("${TranslateLanguages.name(to)} isn't supported")
        return synchronized(clients) {
            clients.getOrPut("$src>$dst") { Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(dst).build()) }
        }
    }

    override suspend fun prepare(from: String, to: String) {
        client(from, to).downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
    }

    override suspend fun translate(text: String, from: String, to: String): String =
        if (text.isBlank() || from == to) text else client(from, to).translate(text).await()

    override fun close() = synchronized(clients) { clients.values.forEach { it.close() }; clients.clear() }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
