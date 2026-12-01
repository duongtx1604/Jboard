package org.iosclone.keyboard.spell

import android.service.textservice.SpellCheckerService
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import org.iosclone.keyboard.dictionary.DictionaryEngine

/**
 * System spell checker (Settings › Spell checker): apps underline misspelled words in
 * red and offer the keyboard's own fixes, like iOS. Uses the same dictionary as the
 * keyboard (shared in memory, never a second copy).
 */
class IOSSpellCheckerService : SpellCheckerService() {
    override fun createSession(): Session = IOSSession()

    private inner class IOSSession : Session() {
        private lateinit var engine: DictionaryEngine

        override fun onCreate() {
            engine = DictionaryEngine.shared(this@IOSSpellCheckerService)
        }

        override fun onGetSuggestions(textInfo: TextInfo?, suggestionsLimit: Int): SuggestionsInfo =
            check(textInfo?.text.orEmpty(), suggestionsLimit, textInfo?.cookie ?: 0, textInfo?.sequence ?: 0)

        override fun onGetSentenceSuggestionsMultiple(textInfos: Array<out TextInfo>?, suggestionsLimit: Int): Array<SentenceSuggestionsInfo> =
            (textInfos ?: emptyArray()).map { ti ->
                val text = ti.text.orEmpty()
                val infos = ArrayList<SuggestionsInfo>(); val offsets = ArrayList<Int>(); val lengths = ArrayList<Int>()
                for (m in WORD.findAll(text)) {
                    infos += check(m.value, suggestionsLimit, ti.cookie, ti.sequence); offsets += m.range.first; lengths += m.value.length
                }
                SentenceSuggestionsInfo(infos.toTypedArray(), offsets.toIntArray(), lengths.toIntArray())
            }.toTypedArray()

        fun check(word: String, limit: Int, cookie: Int, seq: Int): SuggestionsInfo {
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
        private val WORD = Regex("""[\p{L}']+""")
    }
}
