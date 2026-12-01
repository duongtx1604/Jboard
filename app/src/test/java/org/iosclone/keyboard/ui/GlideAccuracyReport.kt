package org.iosclone.keyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.gesture.GlideTypingDecoder
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Random

/**
 * Glide accuracy on 400 synthetic swipes at two levels of sloppiness, written to
 * build/glide-report.txt (run with -Dglide.report=true). With -Dglide.tune=true it also grid-searches the score
 * weights on one word set and reports them on a separate one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GlideAccuracyReport {
    @Test fun report() {
        Assume.assumeTrue("run with -Dglide.report=true", System.getProperty("glide.report") == "true" || System.getProperty("glide.tune") == "true")
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val e = DictionaryEngine(ctx).apply { setLanguage(LanguageLayout.QWERTY) }
        val t = System.currentTimeMillis() + 30_000
        while (!e.isReady && System.currentTimeMillis() < t) Thread.sleep(50)
        val l = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
        val kw = l.rows[0][0].bounds.width()
        val dec = e.glideDecoder()!!
        val lexWords = e.lexiconWordsForTest()
        val sb = StringBuilder()

        fun sample(seed: Long, aim: Float): List<Pair<String, List<GlideTypingDecoder.Features>>> {
            val words = GlideBenchmark.words(lexWords, Random(seed))
            val rnd = Random(seed + 4)
            return words.map { w ->
                val (xs, ys) = GlideBenchmark.swipe(w, l.keyMatrix, kw, rnd, aim)
                w to dec.features(xs, ys, l.keyMatrix, kw)
            }
        }
        fun acc(set: List<Pair<String, List<GlideTypingDecoder.Features>>>, tu: GlideTypingDecoder.Tuning): Pair<Int, Int> {
            var t1 = 0; var t3 = 0
            for ((w, fs) in set) {
                val r = fs.sortedByDescending { dec.score(it, tu) }.map { it.word }.distinct().take(3)
                if (r.firstOrNull() == w) t1++
                if (w in r) t3++
            }
            return t1 * 1000 / set.size to t3 * 1000 / set.size
        }

        if (System.getProperty("glide.tune") == "true") {
            val train = sample(7, 0.22f) + sample(8, 0.35f)
            val test = sample(99, 0.22f) + sample(100, 0.35f)
            var best = dec.tuning; var bestAcc = acc(train, best)
            // Coordinate descent over each weight.
            repeat(3) {
                val fields = listOf<(GlideTypingDecoder.Tuning, Double) -> GlideTypingDecoder.Tuning>(
                    { tu, v -> tu.copy(sigmaLoc = v) }, { tu, v -> tu.copy(sigmaShape = v) },
                    { tu, v -> tu.copy(sigmaAlign = v) }, { tu, v -> tu.copy(sigmaEnd = v) },
                    { tu, v -> tu.copy(freqWeight = v) }
                )
                val grids = listOf(
                    listOf(0.1, 0.13, 0.16, 0.2, 0.25, 0.3, 0.4, 0.55, 99.0), listOf(0.05, 0.08, 0.12, 0.16, 0.22, 0.3, 99.0),
                    listOf(0.1, 0.15, 0.2, 0.25, 0.3, 0.38, 0.45, 0.6, 0.8, 99.0), listOf(0.15, 0.2, 0.25, 0.3, 0.35, 0.45, 0.55, 99.0),
                    listOf(0.05, 0.1, 0.15, 0.2, 0.25, 0.3, 0.35, 0.45, 0.55, 0.7, 0.9)
                )
                for (fi in fields.indices) for (v in grids[fi]) {
                    val c = fields[fi](best, v); val a = acc(train, c)
                    if (a.first * 3 + a.second > bestAcc.first * 3 + bestAcc.second) { best = c; bestAcc = a }
                }
            }
            sb.append("tuned=$best train=$bestAcc test=${acc(test, best)} defaultTest=${acc(test, dec.tuning)}\n")
        }

        for (aim in listOf(0.22f, 0.35f)) {
            val words = GlideBenchmark.words(lexWords, Random(7))
            val rnd = Random(11)
            var top1 = 0; var top3 = 0; var ms = 0.0
            val miss = ArrayList<String>()
            for (w in words) {
                val (xs, ys) = GlideBenchmark.swipe(w, l.keyMatrix, kw, rnd, aim)
                val t0 = System.nanoTime()
                val r = dec.decode(xs, ys, l.keyMatrix, kw)
                ms += (System.nanoTime() - t0) / 1e6
                if (r.firstOrNull() == w) top1++ else if (miss.size < 30) {
                    miss += "$w→${r.firstOrNull()}"
                    if (System.getProperty("glide.tune") == "true" && miss.size <= 8) {
                        val fs = dec.features(xs, ys, l.keyMatrix, kw)
                        for (f in fs.filter { it.word == w || it.word == r.firstOrNull() })
                            sb.append("    ${f.word} loc=%.2f shape=%.3f align=%.2f ends=%.2f lf=%.1f score=%.2f\n".format(f.loc, f.shape, f.align, f.ends, f.logFreq, dec.score(f)))
                        if (fs.none { it.word == w }) sb.append("    $w pruned\n")
                    }
                }
                if (w in r) top3++
            }
            sb.append("aim=$aim top1=${top1 * 100 / words.size}% top3=${top3 * 100 / words.size}% avg=${"%.1f".format(ms / words.size)}ms\n  misses: $miss\n")
        }
        // With the previous word known (as when swiping mid-sentence).
        val prevOf = HashMap<String, MutableList<Pair<String, Long>>>()
        File("src/main/assets/dictionaries/en_bigrams.txt").forEachLine { line ->
            val prev = line.substringBefore('\t')
            for (it in line.substringAfter('\t').split(' ')) {
                val k = it.lastIndexOf(':'); if (k > 0) prevOf.getOrPut(it.substring(0, k)) { ArrayList() } += prev to it.substring(k + 1).toLong()
            }
        }
        for (cw in listOf(0.0, 0.15, 0.3, 0.5)) {
            dec.tuning = dec.tuning.copy(contextWeight = cw)
            val words = GlideBenchmark.words(lexWords, Random(7)).filter { prevOf.containsKey(it) }
            val rnd = Random(11)
            var top1 = 0
            for (w in words) {
                val cands = prevOf[w]!!
                val prev = cands[rnd.nextInt(cands.size)].first
                val (xs, ys) = GlideBenchmark.swipe(w, l.keyMatrix, kw, rnd, 0.35f)
                val r = dec.decode(xs, ys, l.keyMatrix, kw, context = e.glideContext(prev))
                if (r.firstOrNull() == w) top1++
            }
            sb.append("aim=0.35 with previous word, contextWeight=$cw: top1=${top1 * 100 / words.size}% (n=${words.size})\n")
        }
        dec.tuning = GlideTypingDecoder.Tuning()
        run {
            // Previous word that does NOT predict the target: context must not hurt.
            val commons = lexWords.take(300).filter { it.length > 1 }
            val words = GlideBenchmark.words(lexWords, Random(7))
            val rnd = Random(11)
            var top1 = 0
            for (w in words) {
                val prev = commons.filter { p -> prevOf[w]?.none { it.first == p } ?: true }.let { it[rnd.nextInt(it.size)] }
                val (xs, ys) = GlideBenchmark.swipe(w, l.keyMatrix, kw, rnd, 0.35f)
                if (dec.decode(xs, ys, l.keyMatrix, kw, context = e.glideContext(prev)).firstOrNull() == w) top1++
            }
            sb.append("aim=0.35 with an unrelated previous word: top1=${top1 * 100 / words.size}%\n")
        }
        File("build/glide-report.txt").writeText(sb.toString())
        println(sb)
    }
}
