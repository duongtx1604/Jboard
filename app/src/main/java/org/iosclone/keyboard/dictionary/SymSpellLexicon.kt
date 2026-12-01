package org.iosclone.keyboard.dictionary

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.abs
import kotlin.math.min

/**
 * Word list + spelling correction based on SymSpell by Wolf Garbe
 * (https://github.com/wolfgarbe/SymSpell, MIT licence): Symmetric Delete
 * candidates, prefix-length cut-off and Damerau-Levenshtein (optimal string
 * alignment) verification, ranked by edit distance then word frequency.
 *
 * Memory-lean port for a keyboard: instead of a HashMap of delete strings, every
 * delete is stored as a 32-bit hash packed with its word index in one sorted
 * LongArray (~7 MB for 40k indexed words) and candidates are verified against
 * the real word, so hash collisions can never produce wrong suggestions.
 */
class SymSpellLexicon private constructor(
    /** Words, most frequent first (index = rank). */
    val words: Array<String>,
    val counts: LongArray,
    indexedWords: Int,
    private val maxEditDistance: Int,
    private val prefixLength: Int
) {
    private val sortedIdx: IntArray
    private val deletes: LongArray

    init {
        sortedIdx = words.indices.sortedWith { a, b -> words[a].compareTo(words[b]) }.toIntArray()
        val n = minOf(indexedWords, words.size)
        val buf = LongArrayBuilder(n * 16)
        val seen = HashSet<String>(64)
        for (i in 0 until n) {
            seen.clear()
            val key = words[i].let { if (it.length > prefixLength) it.substring(0, prefixLength) else it }
            collectDeletes(key, 0, seen)
            for (dl in seen) buf.add((dl.hashCode().toLong() shl 32) or i.toLong())
        }
        deletes = buf.toSortedArray()
    }

    val size: Int get() = words.size

    /** Rank (index) of [word], or -1. Binary search: no per-word hash map in memory. */
    fun rankOf(word: String): Int {
        var lo = 0; var hi = sortedIdx.size - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            val c = words[sortedIdx[m]].compareTo(word)
            if (c == 0) return sortedIdx[m]
            if (c < 0) lo = m + 1 else hi = m - 1
        }
        return -1
    }

    fun contains(word: String) = rankOf(word) >= 0
    fun count(word: String): Long = rankOf(word).let { if (it >= 0) counts[it] else 0L }

    data class Suggestion(val term: String, val distance: Int, val count: Long)

    /**
     * SymSpell lookup (Verbosity.ALL): every word within [maxDistance] edits,
     * sorted by distance, then frequency.
     */
    fun lookup(input: String, maxDistance: Int = maxEditDistance, limit: Int = 8): List<Suggestion> {
        val maxD = min(maxDistance, maxEditDistance)
        if (input.isEmpty()) return emptyList()
        val out = HashMap<Int, Suggestion>()
        rankOf(input).let { if (it >= 0) out[it] = Suggestion(input, 0, counts[it]) }
        if (maxD == 0) return out.values.toList()

        val key = if (input.length > prefixLength) input.substring(0, prefixLength) else input
        val probes = HashSet<String>(32)
        collectDeletes(key, 0, probes, maxD)
        for (p in probes) {
            val h = p.hashCode().toLong() shl 32
            var i = lowerBound(h)
            while (i < deletes.size && (deletes[i] and HASH_MASK) == h) {
                val idx = (deletes[i] and 0xffffffffL).toInt()
                i++
                if (out.containsKey(idx)) continue
                val cand = words[idx]
                if (abs(cand.length - input.length) > maxD) continue
                val dist = damerauOsa(input, cand, maxD)
                if (dist in 0..maxD) out[idx] = Suggestion(cand, dist, counts[idx])
            }
        }
        return out.values.sortedWith(compareBy<Suggestion> { it.distance }.thenByDescending { it.count }).take(limit)
    }

    /** Most frequent words starting with [prefix] (excluding the prefix itself). */
    fun completions(prefix: String, limit: Int = 3, maxScan: Int = 6000): List<Suggestion> {
        if (prefix.isEmpty()) return emptyList()
        var lo = 0; var hi = sortedIdx.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (words[sortedIdx[m]] < prefix) lo = m + 1 else hi = m }
        val best = ArrayList<Int>(limit + 1)
        var i = lo
        var scanned = 0
        while (i < sortedIdx.size && scanned < maxScan) {
            val idx = sortedIdx[i]
            if (!words[idx].startsWith(prefix)) break
            if (words[idx].length > prefix.length) {
                // keep the [limit] lowest ranks (= most frequent)
                if (best.size < limit) best.add(idx) else if (idx < best.max()) { best.remove(best.max()); best.add(idx) }
            }
            i++; scanned++
        }
        return best.sorted().map { Suggestion(words[it], 0, counts[it]) }
    }

    private fun lowerBound(h: Long): Int {
        var lo = 0; var hi = deletes.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if ((deletes[m] and HASH_MASK) < h) lo = m + 1 else hi = m }
        // Signed comparison of the hash half matches the sort order of the packed longs.
        return lo
    }

    private fun collectDeletes(word: String, depth: Int, out: MutableSet<String>, maxD: Int = maxEditDistance) {
        out.add(word)
        if (depth >= maxD || word.length <= 1) return
        for (i in word.indices) collectDeletes(word.removeRange(i, i + 1), depth + 1, out, maxD)
    }

    companion object {
        private const val HASH_MASK = -0x100000000L // upper 32 bits

        /**
         * Reads "word<TAB or space>count" lines (most frequent first).
         * [indexedWords] most frequent words get spelling-correction entries.
         */
        fun load(
            input: InputStream,
            maxWords: Int = 200_000,
            indexedWords: Int = 40_000,
            maxEditDistance: Int = 2,
            prefixLength: Int = 6,
            extra: Map<String, Long> = emptyMap()
        ): SymSpellLexicon {
            val ws = ArrayList<String>(maxWords)
            val cs = ArrayList<Long>(maxWords)
            BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024).useLines { lines ->
                for (line in lines) {
                    if (ws.size >= maxWords) break
                    val tab = line.indexOfFirst { it == '\t' || it == ' ' }
                    if (tab <= 0) continue
                    ws.add(line.substring(0, tab).lowercase())
                    cs.add(line.substring(tab + 1).trim().toLongOrNull() ?: 1L)
                }
            }
            return fromWords(ws, cs, indexedWords, maxEditDistance, prefixLength, extra)
        }

        fun fromWords(
            ws: List<String>, cs: List<Long>, indexedWords: Int = 40_000,
            maxEditDistance: Int = 2, prefixLength: Int = 6, extra: Map<String, Long> = emptyMap()
        ): SymSpellLexicon {
            // Learned words join the list with their own (small) counts.
            val pairs = ws.indices.map { ws[it] to cs[it] }.toMutableList()
            val known = ws.toHashSet()
            for ((w, c) in extra) if (w !in known) pairs.add(w to c)
            pairs.sortByDescending { it.second }
            return SymSpellLexicon(
                pairs.map { it.first }.toTypedArray(), LongArray(pairs.size) { pairs[it].second },
                indexedWords, maxEditDistance, prefixLength
            )
        }

        /** Damerau-Levenshtein (optimal string alignment); returns -1 when above [max]. */
        fun damerauOsa(a: String, b: String, max: Int): Int {
            if (a == b) return 0
            val n = a.length; val m = b.length
            if (abs(n - m) > max) return -1
            var prev2 = IntArray(m + 1)
            var prev = IntArray(m + 1) { it }
            var cur = IntArray(m + 1)
            for (i in 1..n) {
                cur[0] = i
                var rowMin = cur[0]
                for (j in 1..m) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                    if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = min(v, prev2[j - 2] + 1)
                    cur[j] = v
                    if (v < rowMin) rowMin = v
                }
                if (rowMin > max) return -1
                val t = prev2; prev2 = prev; prev = cur; cur = t
            }
            return if (prev[m] <= max) prev[m] else -1
        }
    }

    private class LongArrayBuilder(initial: Int) {
        private var a = LongArray(maxOf(16, initial))
        private var n = 0
        fun add(v: Long) { if (n == a.size) a = a.copyOf(a.size * 2); a[n++] = v }
        fun toSortedArray(): LongArray = a.copyOf(n).also { it.sort() }
    }
}

/**
 * Next-word model (en_ngrams.txt, built by tools/build_dictionaries.py): for a context
 * of one word ("thank") or two ("thank you"; "<s>" = start of a sentence), the most
 * likely next words with P(next | context). Mixes conversational counts (Tatoeba) with
 * book counts (Google Books via SymSpell, AOSP).
 */
class NextWordModel private constructor(
    private val table: HashMap<String, Array<String>>,
    private val probs: HashMap<String, ShortArray>
) {
    /** Most likely next words after [context] (one or two words, lowercase). */
    fun next(context: String, limit: Int = 3): List<String> = table[context]?.take(limit) ?: emptyList()

    /** P(word | context), 0 when [word] isn't among the listed followers. */
    fun prob(context: String, word: String): Double {
        val ws = table[context] ?: return 0.0
        val i = ws.indexOf(word)
        return if (i >= 0) probs[context]!![i] / 10_000.0 else 0.0
    }

    fun hasContext(context: String) = table.containsKey(context)

    /** Legacy scale (count-like) for callers that take logs of counts. */
    fun count(prev: String, word: String): Long = (prob(prev, word) * 1e7).toLong()

    companion object {
        val EMPTY = NextWordModel(HashMap(), HashMap())

        /** [intern] lets followers share the lexicon's String objects (saves memory). */
        fun load(input: InputStream, intern: (String) -> String = { it }): NextWordModel {
            val t = HashMap<String, Array<String>>(140_000)
            val c = HashMap<String, ShortArray>(140_000)
            BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024).useLines { lines ->
                for (line in lines) {
                    val tab = line.indexOf('\t')
                    if (tab <= 0) continue
                    val parts = line.substring(tab + 1).split(' ')
                    val ws = ArrayList<String>(parts.size); val ps = ShortArray(parts.size)
                    for (it in parts) {
                        val k = it.lastIndexOf(':')
                        if (k <= 0) continue
                        ps[ws.size] = (it.substring(k + 1).toIntOrNull() ?: 0).coerceIn(0, 10_000).toShort()
                        ws += intern(it.substring(0, k))
                    }
                    val key = intern(line.substring(0, tab))
                    t[key] = ws.toTypedArray()
                    c[key] = ps.copyOf(ws.size)
                }
            }
            return NextWordModel(t, c)
        }
    }
}
