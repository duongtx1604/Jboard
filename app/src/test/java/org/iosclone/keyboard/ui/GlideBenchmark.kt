package org.iosclone.keyboard.ui

import org.iosclone.keyboard.dictionary.KeyCenter
import java.util.Random
import kotlin.math.hypot

/**
 * Realistic synthetic swipes for measuring glide typing:
 * each key is aimed at imprecisely (Gaussian around the key centre), the finger
 * moves along a smooth Catmull-Rom curve through those targets (so corners get
 * cut), with a little hand jitter, and touch samples come at an uneven rate.
 * Double letters cannot be seen in a swipe, so they are collapsed.
 */
object GlideBenchmark {
    fun swipe(word: String, keys: Map<Char, KeyCenter>, keyWidth: Float, rnd: Random, aim: Float): Pair<FloatArray, FloatArray> {
        val targets = ArrayList<Pair<Float, Float>>()
        var prev = ' '
        for (ch in word) {
            if (ch == prev) continue
            prev = ch
            val c = keys[ch] ?: continue
            targets += (c.x + (rnd.nextGaussian() * keyWidth * aim).toFloat()) to (c.y + (rnd.nextGaussian() * keyWidth * aim * 0.8).toFloat())
        }
        if (targets.size == 1) targets += (targets[0].first + keyWidth * 0.15f) to targets[0].second
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        fun p(i: Int) = targets[i.coerceIn(0, targets.lastIndex)]
        for (i in 0 until targets.lastIndex) {
            val p0 = p(i - 1); val p1 = p(i); val p2 = p(i + 1); val p3 = p(i + 2)
            val seg = hypot(p2.first - p1.first, p2.second - p1.second)
            val steps = maxOf(3, (seg / (keyWidth * (0.10f + rnd.nextFloat() * 0.25f))).toInt())
            for (s in 0 until steps) {
                val t = s / steps.toFloat(); val t2 = t * t; val t3 = t2 * t
                fun cr(a: Float, b: Float, c: Float, d: Float) =
                    0.5f * ((2 * b) + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3)
                xs += cr(p0.first, p1.first, p2.first, p3.first) + (rnd.nextGaussian() * keyWidth * 0.04).toFloat()
                ys += cr(p0.second, p1.second, p2.second, p3.second) + (rnd.nextGaussian() * keyWidth * 0.04).toFloat()
            }
        }
        xs += targets.last().first; ys += targets.last().second
        return xs.toFloatArray() to ys.toFloatArray()
    }

    /** Deterministic test words across frequency ranks (common → mid-frequency). */
    /** Real words (the curated glide list), so OCR noise like "caa" isn't a test target. */
    val realWords: Set<String> by lazy {
        java.io.File("src/main/assets/dictionaries/en_glide.txt").readLines().map { it.substringBefore('\t') }.toHashSet()
    }

    fun words(lexicon: Array<String>, rnd: Random): List<String> {
        fun pick(from: Int, to: Int, n: Int): List<String> {
            val pool = (from until minOf(to, lexicon.size)).map { lexicon[it] }
                .filter { it.length >= 2 && it.all { c -> c in 'a'..'z' } && it in realWords }
            return pool.shuffled(rnd).take(n)
        }
        return pick(0, 1000, 150) + pick(1000, 10_000, 150) + pick(10_000, 30_000, 100)
    }
}
