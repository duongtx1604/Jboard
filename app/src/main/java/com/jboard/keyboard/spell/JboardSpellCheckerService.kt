package com.jboard.keyboard.spell

import android.service.textservice.SpellCheckerService
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import com.jboard.keyboard.dictionary.DictionaryEngine

/**
 * System spell checker (Settings › Spell checker): apps underline misspelled words in
 * red and offer the keyboard's own fixes, like iOS. Uses the same dictionary as the
 * keyboard (shared in memory, never a second copy).
 */
class JboardSpellCheckerService : SpellCheckerService() {
    override fun createSession(): Session = IOSSession()

    private inner class IOSSession : Session() {
        private var own: DictionaryEngine? = null
        private var wanted = com.jboard.keyboard.layout.LanguageLayout.QWERTY

        override fun onClose() { own = null }

        override fun onCreate() {
            // The language the app asks for (its text's locale), not the keyboard's current one.
            wanted = try {
                com.jboard.keyboard.layout.LanguageLayout.fromLocale(locale ?: "en").takeIf { it.isLatin } ?: com.jboard.keyboard.layout.LanguageLayout.QWERTY
            } catch (_: Throwable) { com.jboard.keyboard.layout.LanguageLayout.QWERTY }
        }

        /**
         * The keyboard's dictionary when it is on the same language (no second copy in
         * memory); otherwise one of our own for this language. Waits (on this background
         * thread) for it to load: answering "correct" while loading would be remembered by
         * the app, and those typos would never be underlined.
         */
        private val engine: DictionaryEngine get() = resolveEngine(loadWaitMs)

        private fun resolveEngine(waitMs: Long): DictionaryEngine {
            val shared = DictionaryEngine.shared(this@JboardSpellCheckerService)
            val e = if (shared.currentLanguage == wanted) shared
                else own ?: DictionaryEngine(this@JboardSpellCheckerService).also { it.setLanguage(wanted); own = it }
            if (e.isReady) return e
            val wordList = DictionaryEngine.wordListFor(wanted) ?: return e
            if (!com.jboard.keyboard.settings.Packs.isAvailable(this@JboardSpellCheckerService, "dictionaries/$wordList")) {
                return e
            }
            val until = System.currentTimeMillis() + waitMs
            while (!e.isReady && System.currentTimeMillis() < until) Thread.sleep(25)
            return e
        }

        override fun onGetSuggestions(textInfo: TextInfo?, suggestionsLimit: Int): SuggestionsInfo =
            check(textInfo?.text.orEmpty(), suggestionsLimit, textInfo?.cookie ?: 0, textInfo?.sequence ?: 0)

        override fun onGetSentenceSuggestionsMultiple(textInfos: Array<out TextInfo>?, suggestionsLimit: Int): Array<SentenceSuggestionsInfo> {
            val items = textInfos ?: return emptyArray()
            if (items.isEmpty()) return emptyArray()
            val resolved = resolveEngine(sentenceLoadWaitMs.coerceAtMost(loadWaitMs))
            return items.map { ti ->
                val text = ti.text.orEmpty()
                val infos = ArrayList<SuggestionsInfo>(); val offsets = ArrayList<Int>(); val lengths = ArrayList<Int>()
                for (m in WORD.findAll(text)) {
                    infos += checkWithEngine(m.value, suggestionsLimit, ti.cookie, ti.sequence, resolved)
                    offsets += m.range.first; lengths += m.value.length
                }
                SentenceSuggestionsInfo(infos.toTypedArray(), offsets.toIntArray(), lengths.toIntArray())
            }.toTypedArray()
        }

        fun check(word: String, limit: Int, cookie: Int, seq: Int): SuggestionsInfo =
            checkWithEngine(word, limit, cookie, seq, engine)

        private fun checkWithEngine(word: String, limit: Int, cookie: Int, seq: Int, engine: DictionaryEngine): SuggestionsInfo {
            val w = word.trim()
            // Not loaded yet, numbers, very short words, names written with a capital: don't flag.
            if (!engine.isReady || w.length < 2 || w.any { it.isDigit() } || !w.all { it.isLetter() || it == '\'' } ||
                engine.isKnownWord(w) || engine.properForm(w) != null || (w[0].isUpperCase() && w.drop(1).any { it.isLowerCase() } && engine.isKnownWord(w.lowercase()))
            ) return SuggestionsInfo(SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY, emptyArray(), cookie, seq)
            val fixes = engine.getFuzzySuggestions(w, limit.coerceIn(1, 5)).toTypedArray()
            val attrs = SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or (if (fixes.isNotEmpty()) SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS else 0)
            return SuggestionsInfo(attrs, fixes, cookie, seq)
        }
    }

    companion object {
        /** How long a check may wait for the dictionary to load (tests on a busy machine wait longer). */
        @Volatile var loadWaitMs = 10_000L
        /** Short per-call wait budget for sentence checks when the dictionary is not yet ready. */
        @Volatile var sentenceLoadWaitMs = 500L
        private val WORD = Regex("""[\p{L}']+""")
    }
}
