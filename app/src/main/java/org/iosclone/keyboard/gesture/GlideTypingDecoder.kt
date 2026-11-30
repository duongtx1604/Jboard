package org.iosclone.keyboard.gesture

import org.iosclone.keyboard.dictionary.KeyCenter
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max

/**
 * Glide (swipe) typing decoder using the SHARK² approach (Kristensson & Zhai, 2004),
 * the same design as FlorisBoard's StatisticalGlideTypingClassifier (Apache 2.0):
 *
 *  1. Prune: only words whose first/last letters lie under the start/end of the swipe.
 *  2. Compare the swipe with each word's ideal path through the key centres, both
 *     resampled to the same number of points:
 *       - location: how far apart the two paths are, in key widths,
 *       - shape: the same after normalising position and size.
 *  3. Combine both with the word's frequency and return the best words.
 *
 * Works on any layout (key centres come from the measured keyboard). The word index
 * is built once per dictionary; decoding takes a few milliseconds.
 */
class GlideTypingDecoder(private val words: Array<String>, private val counts: LongArray) {

    /** (first char, last char) → word indices, built lazily. */
    private var index: Map<Long, IntArray>? = null

    private fun pairKey(a: Char, b: Char) = (a.code.toLong() shl 32) or b.code.toLong()

    private fun buildIndex(): Map<Long, IntArray> {
        val tmp = HashMap<Long, MutableList<Int>>()
        for (i in words.indices) {
            val w = words[i]
            if (w.length < 2 || !w.all { it.isLetter() }) continue
            tmp.getOrPut(pairKey(w.first(), w.last())) { ArrayList() }.add(i)
        }
        return tmp.mapValues { it.value.toIntArray() }
    }

    /**
     * @param xs/ys the swipe in view pixels
     * @param keys letter → key centre (from the measured layout)
     * @param keyWidth width of a letter key in pixels
     */
    fun decode(xs: FloatArray, ys: FloatArray, keys: Map<Char, KeyCenter>, keyWidth: Float, limit: Int = 3): List<String> {
        if (xs.size < 2 || keys.isEmpty() || keyWidth <= 0f) return emptyList()
        val idx = index ?: buildIndex().also { index = it }

        val gx = FloatArray(N); val gy = FloatArray(N)
        resample(xs, ys, gx, gy)
        val gesturePathLen = pathLength(xs, ys)

        // Candidate first/last letters: keys near the start / end of the swipe.
        val radius = keyWidth * 1.15f
        fun near(x: Float, y: Float) = keys.filter { (_, c) -> hypot(c.x - x, c.y - y) <= radius }.keys
            .ifEmpty { setOf(keys.minByOrNull { (_, c) -> hypot(c.x - x, c.y - y) }!!.key) }
        val starts = near(xs.first(), ys.first())
        val ends = near(xs.last(), ys.last())

        val (gsx, gsy) = normalise(gx, gy)
        val ix = FloatArray(N); val iy = FloatArray(N)
        val best = ArrayList<Pair<String, Double>>()
        val px = FloatArray(MAX_WORD); val py = FloatArray(MAX_WORD)

        for (s in starts) for (e in ends) {
            val list = idx[pairKey(s, e)] ?: continue
            for (wi in list) {
                val w = words[wi]
                // Ideal path: centres of the word's keys, repeated letters collapsed.
                var n = 0
                var prev = ' '
                var ok = true
                for (ch in w) {
                    if (ch == prev) continue
                    val c = keys[ch]
                    if (c == null) { ok = false; break }
                    if (n < MAX_WORD) { px[n] = c.x; py[n] = c.y; n++ }
                    prev = ch
                }
                if (!ok || n == 0) continue
                // Quick length check: the swipe should be about as long as the word's path.
                val idealLen = pathLength(px, py, n)
                if (idealLen > 0 && (gesturePathLen < idealLen * 0.35f || gesturePathLen > idealLen * 3.2f + keyWidth * 2)) continue
                if (n == 1) { for (k in 0 until N) { ix[k] = px[0]; iy[k] = py[0] } } else resample(px, py, ix, iy, n)

                var loc = 0.0
                for (k in 0 until N) loc += hypot((gx[k] - ix[k]).toDouble(), (gy[k] - iy[k]).toDouble())
                loc /= N * keyWidth
                val (isx, isy) = normalise(ix, iy)
                var shape = 0.0
                for (k in 0 until N) shape += hypot((gsx[k] - isx[k]).toDouble(), (gsy[k] - isy[k]).toDouble())
                shape /= N

                val score = -(loc * loc) / (2 * SIGMA_LOC * SIGMA_LOC) -
                    (shape * shape) / (2 * SIGMA_SHAPE * SIGMA_SHAPE) +
                    FREQ_WEIGHT * ln(counts[wi].toDouble() + 1)
                insertTop(best, w to score, limit * 3)
            }
        }
        return best.sortedByDescending { it.second }.map { it.first }.distinct().take(limit)
    }

    private fun insertTop(list: ArrayList<Pair<String, Double>>, item: Pair<String, Double>, cap: Int) {
        if (list.size < cap) { list.add(item); return }
        var minI = 0
        for (i in 1 until list.size) if (list[i].second < list[minI].second) minI = i
        if (item.second > list[minI].second) list[minI] = item
    }

    companion object {
        const val N = 48
        private const val MAX_WORD = 40
        private const val SIGMA_LOC = 0.55
        private const val SIGMA_SHAPE = 0.12
        private const val FREQ_WEIGHT = 0.35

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
