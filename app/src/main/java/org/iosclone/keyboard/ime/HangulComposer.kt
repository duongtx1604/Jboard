package org.iosclone.keyboard.ime

/**
 * Korean 2-beolsik (두벌식) composition, like the iOS Korean keyboard: jamo typed one by
 * one combine into syllables (ㅎ ㅏ ㄴ → 한), compound vowels and final consonants
 * combine (ㅗ+ㅏ → ㅘ, ㄹ+ㄱ → ㄺ), and a final consonant moves to the next syllable when
 * a vowel follows (한+ㅏ → 하나).
 */
class HangulComposer {
    private val choJamo = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private val jungJamo = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    private val jongJamo = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

    private val vowelPairs = mapOf("ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ')
    private val jongPairs = mapOf("ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ',
        "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ', "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ')
    private val splitVowel = vowelPairs.entries.associate { it.value to it.key }
    private val splitJong = jongPairs.entries.associate { it.value to it.key }

    private var cho: Char? = null
    private var jung: Char? = null
    private var jong: Char? = null

    fun isVowel(c: Char) = c in jungJamo
    fun isConsonant(c: Char) = c in choJamo || (c in jongJamo && c != ' ')
    fun handles(c: Char) = isVowel(c) || isConsonant(c)

    /** The syllable (or lone jamo) being composed. */
    val composing: String get() = when {
        cho != null && jung != null -> {
            val ci = choJamo.indexOf(cho!!); val vi = jungJamo.indexOf(jung!!)
            val ti = jong?.let { jongJamo.indexOf(it) } ?: 0
            (0xAC00 + (ci * 21 + vi) * 28 + ti).toChar().toString()
        }
        cho != null -> cho.toString()
        jung != null -> jung.toString()
        else -> ""
    }

    val isEmpty get() = cho == null && jung == null && jong == null

    /** Adds a jamo; returns text that is now finished (to commit before the composing part). */
    fun input(c: Char): String {
        if (isVowel(c)) {
            if (jong != null) {
                // The final consonant (or the second half of a compound one) starts the next syllable.
                val pair = splitJong[jong!!]
                val (keep, move) = if (pair != null) pair[0] to pair[1] else null to jong!!
                jong = keep
                val done = composing
                cho = move; jung = c; jong = null
                return done
            }
            if (jung != null) {
                vowelPairs["${jung}$c"]?.let { jung = it; return "" }
                val done = composing
                cho = null; jung = c; jong = null
                return done
            }
            jung = c
            return ""
        }
        // consonant
        if (cho != null && jung != null) {
            if (jong == null) {
                if (c in jongJamo && c != 'ㄸ' && c != 'ㅃ' && c != 'ㅉ') { jong = c; return "" }
            } else {
                jongPairs["${jong}$c"]?.let { jong = it; return "" }
            }
        }
        val done = composing
        cho = if (c in choJamo) c else null
        jung = null; jong = null
        if (cho == null) { jong = null; return done + c }
        return done
    }

    /** Removes the last jamo; false when there was nothing to remove. */
    fun backspace(): Boolean {
        when {
            jong != null -> jong = splitJong[jong!!]?.get(0)
            jung != null -> jung = splitVowel[jung!!]?.get(0)
            cho != null -> cho = null
            else -> return false
        }
        return true
    }

    /** Finishes the current syllable and returns it. */
    fun flush(): String = composing.also { reset() }

    fun reset() { cho = null; jung = null; jong = null }
}
