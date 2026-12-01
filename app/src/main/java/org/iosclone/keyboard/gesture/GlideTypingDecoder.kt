package org.iosclone.keyboard.gesture

import org.iosclone.keyboard.dictionary.KeyCenter
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Glide (swipe) typing decoder, SHARK²-style (Kristensson & Zhai, 2004; the same family
 * as FlorisBoard's StatisticalGlideTypingClassifier, Apache 2.0), with extra channels:
 *
 *  1. **Prune** to words whose first/last letters lie under the start/end of the swipe
 *     and whose every key is passed near, in order ("tunnel" check).
 *  2. Score each candidate on
 *     - location: distance between the swipe and the word's ideal key-to-key path,
 *       weighted towards both ends (where people aim most carefully);
 *     - shape: the same after normalising position and size;
 *     - alignment: how close the swipe passes each of the word's keys, in order;
 *     - endpoints: distance of the first/last touch to the first/last key;
 *     - language: word frequency, plus how likely it follows the previous word.
 *
 * Weights were tuned on synthetic swipes (see GlideAccuracyReport) and checked on a
 * separate word set. The word list is built once per dictionary; a swipe decodes in a
 * few milliseconds.
 */
class GlideTypingDecoder(words: Array<String>, counts: LongArray, curated: Boolean = false) {

    /** Score weights (Gaussian widths in key widths, plus the frequency weight). */
    data class Tuning(
        val sigmaLoc: Double = 0.25,
        val sigmaShape: Double = 0.12,
        val sigmaAlign: Double = 0.45,
        val sigmaEnd: Double = 0.55,
        val freqWeight: Double = 0.35,
        val contextWeight: Double = 0.30
    )

    var tuning = Tuning()

    private val words: Array<String>
    private val counts: LongArray

    init {
        // Glide-friendly word list: real words only. Frequency lists contain plenty of
        // vowel-less abbreviations ("adsl", "ms", "pol") that otherwise steal swipes.
        // A curated list (en_glide.txt) is used as is, slang like "ngl" included.
        val keep = words.indices.filter { if (curated) words[it].length >= 2 else isGlideWord(words[it]) }
        this.words = Array(keep.size) { words[keep[it]] }
        this.counts = LongArray(keep.size) { counts[keep[it]] }
    }

    /** Words the user has typed that the list lacks (names, slang), scanned on every swipe. */
    private val extraWords = ArrayList<String>()
    private val extraCounts = ArrayList<Long>()

    @Synchronized fun addWord(word: String, count: Long) {
        val w = word.lowercase()
        if (w.length < 2 || !w.all { it.isLetter() || it == '\'' } || extraWords.size >= 3000) return
        val i = extraWords.indexOf(w)
        if (i >= 0) extraCounts[i] = extraCounts[i] + count else { extraWords += w; extraCounts += count }
    }

    /** (first char, last char) → word indices, built lazily. */
    private var index: Map<Long, IntArray>? = null

    private fun pairKey(a: Char, b: Char) = (a.code.toLong() shl 32) or b.code.toLong()

    private fun buildIndex(): Map<Long, IntArray> {
        val tmp = HashMap<Long, MutableList<Int>>()
        for (i in words.indices) tmp.getOrPut(pairKey(baseLetter(words[i].first()), baseLetter(words[i].last()))) { ArrayList() }.add(i)
        return tmp.mapValues { it.value.toIntArray() }
    }

    /** Raw per-candidate measurements (exposed for tuning / tests). */
    class Features(
        val word: String,
        val loc: Double, val shape: Double, val align: Double, val ends: Double,
        val logFreq: Double, val logContext: Double
    )

    fun score(f: Features, t: Tuning = tuning): Double =
        -(f.loc * f.loc) / (2 * t.sigmaLoc * t.sigmaLoc) -
            (f.shape * f.shape) / (2 * t.sigmaShape * t.sigmaShape) -
            (f.align * f.align) / (2 * t.sigmaAlign * t.sigmaAlign) -
            (f.ends * f.ends) / (2 * t.sigmaEnd * t.sigmaEnd) +
            t.freqWeight * f.logFreq + t.contextWeight * f.logContext

    /**
     * @param xs/ys the swipe in view pixels
     * @param keys letter → key centre (from the measured layout)
     * @param keyWidth width of a letter key in pixels
     * @param context returns how often a word follows the previous word (0 = unknown)
     */
    fun decode(
        xs: FloatArray, ys: FloatArray, keys: Map<Char, KeyCenter>, keyWidth: Float,
        limit: Int = 3, context: ((String) -> Long)? = null
    ): List<String> = features(xs, ys, keys, keyWidth, context)
        .map { it.word to score(it) }
        .sortedByDescending { it.second }
        .map { it.first }.distinct().take(limit)

    fun features(
        xs: FloatArray, ys: FloatArray, keys: Map<Char, KeyCenter>, keyWidth: Float,
        context: ((String) -> Long)? = null
    ): List<Features> {
        if (xs.size < 2 || keys.isEmpty() || keyWidth <= 0f) return emptyList()
        val idx = index ?: buildIndex().also { index = it }
        val kw = keyWidth.toDouble()

        val gx = FloatArray(N); val gy = FloatArray(N)
        resample(xs, ys, gx, gy)
        val gesturePathLen = pathLength(xs, ys)
        val (gsx, gsy) = normalise(gx, gy)

        // Candidate first/last letters: keys near the start / end of the swipe.
        val radius = keyWidth * 1.25f
        fun near(x: Float, y: Float) = keys.filter { (ch, c) -> ch.isLetter() && hypot(c.x - x, c.y - y) <= radius }.keys
            .ifEmpty { setOf(keys.minByOrNull { (_, c) -> hypot(c.x - x, c.y - y) }!!.key) }
        val starts = near(xs.first(), ys.first())
        val ends = near(xs.last(), ys.last())

        val ix = FloatArray(N); val iy = FloatArray(N)
        val px = FloatArray(MAX_WORD); val py = FloatArray(MAX_WORD)
        val out = ArrayList<Features>()
        val tunnel = keyWidth * 1.35
        val dpCost = DoubleArray(N); val dpWorst = DoubleArray(N); val nxCost = DoubleArray(N); val nxWorst = DoubleArray(N)

        val extras: List<Pair<String, Long>> = synchronized(this) {
            extraWords.indices.filter { baseLetter(extraWords[it].first()) in starts && baseLetter(extraWords[it].last()) in ends }.map { extraWords[it] to extraCounts[it] }
        }
        val lists = ArrayList<IntArray>()
        for (s in starts) for (e in ends) idx[pairKey(s, e)]?.let { lists += it }
        val total = lists.sumOf { it.size } + extras.size
        var li = 0; var pos = 0
        for (c in 0 until total) {
            val w: String; val count: Long
            if (li < lists.size) {
                val wi = lists[li][pos]
                w = words[wi]; count = counts[wi]
                if (++pos >= lists[li].size) { li++; pos = 0 }
            } else { val ex = extras[c - (total - extras.size)]; w = ex.first; count = ex.second }
            run {
                // Ideal path: centres of the word's keys, repeated letters collapsed.
                var n = 0
                var prev = ' '
                var ok = true
                for (ch in w) {
                    if (ch == prev || ch == '\'') continue
                    val c = keys[ch] ?: keys[baseLetter(ch)]
                    if (c == null) { ok = false; break }
                    if (n < MAX_WORD) { px[n] = c.x; py[n] = c.y; n++ }
                    prev = ch
                }
                if (!ok || n == 0) return@run
                val idealLen = pathLength(px, py, n)
                if (idealLen > 0 && (gesturePathLen < idealLen * 0.4f || gesturePathLen > idealLen * 3f + keyWidth * 2)) return@run

                // Tunnel / alignment: best in-order matching of the word's keys to swipe
                // points (DP), first key near the start and last key near the end.
                for (g in 0 until N) {
                    val d = if (g < EDGE) hypot((gx[g] - px[0]).toDouble(), (gy[g] - py[0]).toDouble()) else INF
                    dpCost[g] = d; dpWorst[g] = d
                }
                for (k in 1 until n) {
                    var runCost = INF; var runWorst = INF
                    for (g in 0 until N) {
                        if (g > 0 && dpCost[g - 1] < runCost) { runCost = dpCost[g - 1]; runWorst = dpWorst[g - 1] }
                        val allowed = k < n - 1 || g >= N - EDGE
                        if (!allowed || runCost >= INF) { nxCost[g] = INF; nxWorst[g] = INF; continue }
                        val d = hypot((gx[g] - px[k]).toDouble(), (gy[g] - py[k]).toDouble())
                        nxCost[g] = runCost + d; nxWorst[g] = max(runWorst, d)
                    }
                    System.arraycopy(nxCost, 0, dpCost, 0, N); System.arraycopy(nxWorst, 0, dpWorst, 0, N)
                }
                var alignSum = INF; var worst = INF
                val lastFrom = if (n == 1) 0 else N - EDGE
                for (g in lastFrom until N) if (dpCost[g] < alignSum) { alignSum = dpCost[g]; worst = dpWorst[g] }
                if (worst > tunnel) return@run
                val align = (alignSum / n + worst * 0.5) / kw

                if (n == 1) { for (k in 0 until N) { ix[k] = px[0]; iy[k] = py[0] } } else resample(px, py, ix, iy, n)

                var loc = 0.0; var wsum = 0.0
                for (k in 0 until N) {
                    val wgt = LOC_WEIGHTS[k]
                    loc += wgt * hypot((gx[k] - ix[k]).toDouble(), (gy[k] - iy[k]).toDouble())
                    wsum += wgt
                }
                loc /= wsum * kw
                val (isx, isy) = normalise(ix, iy)
                var shape = 0.0
                for (k in 0 until N) shape += hypot((gsx[k] - isx[k]).toDouble(), (gsy[k] - isy[k]).toDouble())
                shape /= N
                val endD = (hypot((xs.first() - px[0]).toDouble(), (ys.first() - py[0]).toDouble()) +
                    hypot((xs.last() - px[n - 1]).toDouble(), (ys.last() - py[n - 1]).toDouble())) / (2 * kw)
                val ctx = context?.invoke(w) ?: 0L
                out += Features(w, loc, shape, align, endD, ln(count.toDouble() + 1), if (ctx > 0) ln(ctx.toDouble()) else 0.0)
            }
        }
        return out
    }

    companion object {
        const val N = 64
        private const val MAX_WORD = 40
        private const val EDGE = 6
        private const val INF = Double.MAX_VALUE

        /** Heavier weight at both ends of the swipe, where people aim most carefully. */
        private val LOC_WEIGHTS = DoubleArray(N) { k -> 1.0 + 2.0 * exp(-k / 5.0) + 2.0 * exp(-(N - 1 - k) / 5.0) }

        private val COMMON_VOWELLESS = setOf("my", "by", "why", "try", "fly", "dry", "sky", "shy", "cry", "gym", "hmm", "nth", "psst", "rhythm", "rhythms", "myth", "myths", "lynx", "tryst", "crypt", "lynch", "spry", "sly", "ply", "pry", "wry", "thy", "brr", "shh", "tsk", "pfft", "hmmm")

        /**
         * Real-looking words only: letters (any alphabet), and for plain a–z words a vowel
         * or a known exception (frequency lists are full of "adsl", "ms", "pol").
         */
        fun isGlideWord(w: String): Boolean {
            if (w.length < 2 || !w.all { it.isLetter() || it == '\'' }) return false
            val ascii = w.all { it in 'a'..'z' || it == '\'' }
            if (ascii && w.none { it in "aeiouy" } && w !in COMMON_VOWELLESS) return false
            return true
        }

        /** "é" → 'e': letters without their own key are swiped through the base letter. */
        fun baseLetter(c: Char): Char =
            java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).firstOrNull() ?: c

        fun pathLength(xs: FloatArray, ys: FloatArray, n: Int = xs.size): Float {
            var l = 0f
            for (i in 1 until n) l += hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
            return l
        }

        /** Resamples a polyline to [N] points evenly spaced along its length. */
        fun resample(xs: FloatArray, ys: FloatArray, ox: FloatArray, oy: FloatArray, n: Int = xs.size) {
            val total = pathLength(xs, ys, n)
            if (total <= 0f || n < 2) { for (k in 0 until N) { ox[k] = xs[0]; oy[k] = ys[0] }; return }
            val step = total / (N - 1)
            ox[0] = xs[0]; oy[0] = ys[0]
            var out = 1
            var acc = 0f
            var cx = xs[0]; var cy = ys[0]
            var i = 1
            while (i < n && out < N) {
                val seg = hypot(xs[i] - cx, ys[i] - cy)
                if (acc + seg >= step && seg > 0f) {
                    val t = (step - acc) / seg
                    cx += t * (xs[i] - cx); cy += t * (ys[i] - cy)
                    ox[out] = cx; oy[out] = cy; out++
                    acc = 0f
                } else {
                    acc += seg; cx = xs[i]; cy = ys[i]; i++
                }
            }
            while (out < N) { ox[out] = xs[n - 1]; oy[out] = ys[n - 1]; out++ }
        }

        /** Centres on the centroid and scales the larger bounding-box side to 1. */
        fun normalise(xs: FloatArray, ys: FloatArray): Pair<FloatArray, FloatArray> {
            var mx = 0f; var my = 0f
            for (k in xs.indices) { mx += xs[k]; my += ys[k] }
            mx /= xs.size; my /= ys.size
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            for (k in xs.indices) { minX = minOf(minX, xs[k]); maxX = maxOf(maxX, xs[k]); minY = minOf(minY, ys[k]); maxY = maxOf(maxY, ys[k]) }
            val s = max(max(maxX - minX, maxY - minY), 1e-3f)
            return FloatArray(xs.size) { (xs[it] - mx) / s } to FloatArray(ys.size) { (ys[it] - my) / s }
        }
    }
}
