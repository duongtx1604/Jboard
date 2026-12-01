package org.iosclone.keyboard.ime

import java.io.InputStream

/**
 * Reading → words table for Japanese (hiragana → kanji) and Chinese (pinyin → hanzi):
 * exact matches first, else the longest prefix that has words (so "nihaoma" offers 你好
 * and leaves "ma" to convert next), else the most common completion.
 */
class CjkConverter private constructor(private val keys: Array<String>, private val values: Array<String>) {

    data class Candidate(val text: String, val consumes: Int)

    private fun exact(key: String): List<String> {
        val i = keys.binarySearch(key)
        return if (i >= 0) values[i].split(' ') else emptyList()
    }

    /** Words for [reading]; each says how many characters of the reading it converts. */
    fun candidates(reading: String, limit: Int = 12): List<Candidate> {
        if (reading.isEmpty()) return emptyList()
        val out = ArrayList<Candidate>()
        fun add(text: String, consumes: Int) { if (out.none { it.text == text }) out += Candidate(text, consumes) }
        exact(reading).forEach { add(it, reading.length) }
        // A reading still being typed ("nih" → 你好): whole-word completions come first.
        if (out.isEmpty()) {
            var i = keys.binarySearch(reading).let { if (it < 0) -it - 1 else it + 1 }
            val found = ArrayList<String>()
            var scanned = 0
            while (i < keys.size && keys[i].startsWith(reading) && scanned < 400) { found += keys[i]; i++; scanned++ }
            for (k in found.sortedBy { it.length }.take(6)) values[keys.binarySearch(k)].split(' ').firstOrNull()?.let { add(it, reading.length) }
        }
        // Then the longest prefixes with words ("nihaoma" → 你好, leaving "ma").
        var n = reading.length - 1
        while (n > 0 && out.size < limit) {
            exact(reading.substring(0, n)).forEach { add(it, n) }
            n--
        }
        return out.take(limit)
    }

    companion object {
        fun load(input: InputStream): CjkConverter {
            val k = ArrayList<String>(30_000); val v = ArrayList<String>(30_000)
            input.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (l in lines) { val t = l.indexOf('\t'); if (t > 0) { k += l.substring(0, t); v += l.substring(t + 1) } }
            }
            // File is sorted by key already; keep that order for binary search.
            val order = k.indices.sortedBy { k[it] }
            return CjkConverter(Array(order.size) { k[order[it]] }, Array(order.size) { v[order[it]] })
        }
    }
}
