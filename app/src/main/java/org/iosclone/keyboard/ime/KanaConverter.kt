package org.iosclone.keyboard.ime

/**
 * Romaji → hiragana, as typed on the iOS Japanese Romaji keyboard: "konnichiha" →
 * こんにちは, double consonants become っ ("kitte" → きって), "nn" / "n'" → ん, "-" → ー.
 * Letters that don't make a kana yet stay as they are at the end ("ky" while typing "kyo").
 */
object KanaConverter {
    private val table: Map<String, String> = buildMap {
        val rows = mapOf(
            "" to "あいうえお", "k" to "かきくけこ", "s" to "さしすせそ", "t" to "たちつてと", "n" to "なにぬねの",
            "h" to "はひふへほ", "m" to "まみむめも", "y" to "や-ゆ-よ", "r" to "らりるれろ", "w" to "わゐ-ゑを",
            "g" to "がぎぐげご", "z" to "ざじずぜぞ", "d" to "だぢづでど", "b" to "ばびぶべぼ", "p" to "ぱぴぷぺぽ"
        )
        val vowels = "aiueo"
        for ((c, kana) in rows) for (i in 0 until 5) if (kana[i] != '-') put(c + vowels[i], kana[i].toString())
        putAll(mapOf("shi" to "し", "chi" to "ち", "tsu" to "つ", "fu" to "ふ", "ji" to "じ", "wo" to "を", "n'" to "ん", "nn" to "ん",
            "fa" to "ふぁ", "fi" to "ふぃ", "fe" to "ふぇ", "fo" to "ふぉ", "va" to "ゔぁ", "vi" to "ゔぃ", "vu" to "ゔ", "ve" to "ゔぇ", "vo" to "ゔぉ",
            "ja" to "じゃ", "ju" to "じゅ", "jo" to "じょ", "je" to "じぇ", "sha" to "しゃ", "shu" to "しゅ", "sho" to "しょ", "she" to "しぇ",
            "cha" to "ちゃ", "chu" to "ちゅ", "cho" to "ちょ", "che" to "ちぇ", "tsa" to "つぁ", "thi" to "てぃ", "dhi" to "でぃ",
            "xa" to "ぁ", "xi" to "ぃ", "xu" to "ぅ", "xe" to "ぇ", "xo" to "ぉ", "xtu" to "っ", "xya" to "ゃ", "xyu" to "ゅ", "xyo" to "ょ",
            "la" to "ぁ", "li" to "ぃ", "lu" to "ぅ", "le" to "ぇ", "lo" to "ぉ", "ltu" to "っ", "-" to "ー"))
        for ((c, k) in mapOf("ky" to "き", "sy" to "し", "ty" to "ち", "ny" to "に", "hy" to "ひ", "my" to "み", "ry" to "り",
            "gy" to "ぎ", "zy" to "じ", "jy" to "じ", "dy" to "ぢ", "by" to "び", "py" to "ぴ")) {
            put(c + "a", k + "ゃ"); put(c + "u", k + "ゅ"); put(c + "o", k + "ょ")
        }
    }

    /** Converts as much of [romaji] as possible; unfinished letters stay at the end. */
    /** [finish]: the word is done (converting / committing), so a last "n" is ん. */
    fun toHiragana(romaji: String, finish: Boolean = false): String {
        val s = romaji.lowercase().let { if (finish && it.endsWith("n") && !it.endsWith("nn")) it + "n" else it }
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            // Double consonant → っ (not for n).
            if (i + 1 < s.length && c == s[i + 1] && c.isLetter() && c !in "aiueon") { out.append('っ'); i++; continue }
            // "n" before a consonant (not y) → ん; "nn" → ん, but "nni" is ん + に.
            if (c == 'n' && i + 1 < s.length) {
                val next = s[i + 1]
                if (next == 'n') {
                    val after = s.getOrNull(i + 2)
                    if (after != null && (after in "aiueoy")) { out.append('ん'); i++; continue }
                    out.append('ん'); i += 2; continue
                }
                if (next !in "aiueoy'") { out.append('ん'); i++; continue }
            }
            var matched = false
            for (len in 3 downTo 1) {
                if (i + len > s.length) continue
                table[s.substring(i, i + len)]?.let { out.append(it); i += len; matched = true }
                if (matched) break
            }
            if (!matched) { out.append(c); i++ }
        }
        return out.toString()
    }

    fun toKatakana(hiragana: String): String =
        hiragana.map { if (it in 'ぁ'..'ゖ') (it + 0x60) else it }.joinToString("")
}
