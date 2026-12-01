package org.iosclone.keyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.DictionaryEngine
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

/** Autocorrect accuracy on synthetic typos (build/autocorrect-report.txt). Run with -Dac.report=true. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutocorrectReport {
    @Test fun report() {
        Assume.assumeTrue(System.getProperty("ac.report") == "true")
        File("build/autocorrect-report.txt").writeText(Companion.run())
    }

    companion object {
        class Score(val fixed: Int, val inBar: Int, val wrong: Int, val n: Int, val misses: List<String>) {
            override fun toString() = "fixed=${fixed * 1000 / n / 10.0}% inBar=${inBar * 1000 / n / 10.0}% wrongFix=${wrong * 1000 / n / 10.0}% (n=$n)"
        }

        fun engine(): DictionaryEngine {
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            val e = DictionaryEngine(ctx).apply { setLanguage(LanguageLayout.QWERTY) }
            val t = System.currentTimeMillis() + 30_000
            while (!e.isReady && System.currentTimeMillis() < t) Thread.sleep(50)
            return e
        }

        fun typos(seed: Long, n: Int): List<TypoBenchmark.Typo> {
            val l = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
            val kw = l.rows[0][0].bounds.width()
            val rnd = Random(seed)
            val out = ArrayList<TypoBenchmark.Typo>()
            for (w in TypoBenchmark.sampleWords(rnd, n * 3)) {
                TypoBenchmark.makeTypo(w, l.keyMatrix, kw, rnd)?.let { out += it }
                if (out.size >= n) break
            }
            return out
        }

        fun splitTypos(seed: Long, n: Int): List<TypoBenchmark.Typo> {
            val l = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
            val kw = l.rows[0][0].bounds.width()
            val rnd = Random(seed)
            val pairs = File("src/main/assets/dictionaries/en_ngrams.txt").readLines().filter { val c = it.substringBefore('\t'); ' ' !in c && c != "<s>" }.take(3000).flatMap { line ->
                val a = line.substringBefore('\t'); line.substringAfter('\t').split(' ').take(2).map { a to it.substringBeforeLast(':') }
            }.filter { (a, b) -> a.length >= 2 && b.length >= 2 && a.all { it in 'a'..'z' } && b.all { it in 'a'..'z' } }.shuffled(rnd)
            return pairs.mapNotNull { (a, b) -> TypoBenchmark.makeTypo(a, l.keyMatrix, kw, rnd, allowSplit = true, second = b) }
                .filter { !TypoBenchmark.realWords.contains(it.typed) }.take(n)
        }

        fun score(e: DictionaryEngine, typos: List<TypoBenchmark.Typo>, touches: Boolean): Score {
            val l = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
            var fixed = 0; var bar = 0; var wrong = 0
            val miss = ArrayList<String>()
            for (t in typos) {
                val r = e.getSuggestions(t.typed, emptyList(), true, if (touches) t.touches else null, if (touches) l.keyMatrix else null)
                val slots = listOf(r.leftCandidate, r.centerCandidate, r.rightCandidate).map { it.lowercase() }
                if (r.isAutocorrectCandidate && r.centerCandidate.equals(t.intended, true)) fixed++
                else {
                    if (r.isAutocorrectCandidate) wrong++
                    if (miss.size < 40) miss += "${t.typed}→${if (r.isAutocorrectCandidate) r.centerCandidate else "(kept)"} want ${t.intended} [${t.kind}]"
                }
                if (t.intended in slots) bar++
            }
            return Score(fixed, bar, wrong, typos.size, miss)
        }

        fun run(): String {
            val e = engine()
            val sb = StringBuilder()
            if (System.getProperty("ac.tune") == "true") {
                val train = typos(77, 500); val trainSplit = splitTypos(8, 100)
                fun obj(): Double {
                    val a = score(e, train, true); val a2 = score(e, train, false); val b = score(e, trainSplit, true)
                    val vu = TypoBenchmark.validUnknown.count { w -> e.getSuggestions(w).let { it.isAutocorrectCandidate && !it.centerCandidate.equals(w, true) } }
                    return (a.fixed - 3.0 * a.wrong + 0.3 * a.inBar) / a.n + 0.3 * (a2.fixed - 3.0 * a2.wrong) / a2.n + 0.3 * (b.fixed - 3.0 * b.wrong) / b.n - 0.03 * vu
                }
                var best = e.autocorrectTuning; var bestObj = obj()
                val grids: List<Pair<String, (org.iosclone.keyboard.dictionary.DictionaryEngine.AutocorrectTuning, Double) -> org.iosclone.keyboard.dictionary.DictionaryEngine.AutocorrectTuning>> = listOf(
                    "novel" to { t, v -> t.copy(novelWord = v) }, "perLetter" to { t, v -> t.copy(novelPerLetter = v) },
                    "junk" to { t, v -> t.copy(junkPenalty = v) }, "margin" to { t, v -> t.copy(margin = v) },
                    "runner" to { t, v -> t.copy(runnerUpMargin = v) }, "split" to { t, v -> t.copy(splitCost = v) },
                    "slip" to { t, v -> t.copy(slipSplitCost = v) }, "lmw" to { t, v -> t.copy(lmWeight = v) },
                    "del" to { t, v -> t.copy(channel = t.channel.copy(delete = v)) }, "ins" to { t, v -> t.copy(channel = t.channel.copy(insert = v)) },
                    "insN" to { t, v -> t.copy(channel = t.channel.copy(insertNeighbour = v)) }, "tr" to { t, v -> t.copy(channel = t.channel.copy(transpose = v)) },
                    "sub" to { t, v -> t.copy(channel = t.channel.copy(subBase = v)) }, "touch" to { t, v -> t.copy(channel = t.channel.copy(touchScale = v)) },
                    "delD" to { t, v -> t.copy(channel = t.channel.copy(deleteDouble = v)) }, "insD" to { t, v -> t.copy(channel = t.channel.copy(insertDouble = v)) }
                )
                val values = mapOf(
                    "novel" to listOf(-14.0, -12.0, -10.0, -9.0, -8.0, -7.0, -6.0, -4.0), "perLetter" to listOf(0.4, 0.7, 0.9, 1.1, 1.3, 1.6, 2.0, 2.5),
                    "junk" to listOf(1.0, 2.0, 2.5, 3.5, 5.0, 8.0), "margin" to listOf(0.0, 0.5, 1.0, 1.5, 2.5),
                    "runner" to listOf(0.0, 0.1, 0.25, 0.5, 1.0), "split" to listOf(1.0, 2.0, 2.6, 3.5, 5.0), "slip" to listOf(0.5, 1.0, 2.0, 3.0, 4.0),
                    "lmw" to listOf(0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0), "del" to listOf(1.5, 2.0, 2.5, 3.2, 4.0), "ins" to listOf(1.5, 2.0, 2.5, 3.2, 4.0),
                    "insN" to listOf(1.0, 1.5, 2.3, 3.0), "tr" to listOf(1.0, 1.5, 2.0, 2.4, 3.0), "sub" to listOf(0.3, 0.6, 1.0, 1.5, 2.0), "touch" to listOf(1.5, 2.0, 3.0, 4.0, 5.0), "delD" to listOf(0.2, 0.5, 0.8, 1.0, 1.5), "insD" to listOf(0.2, 0.5, 0.8, 1.0, 1.5)
                )
                repeat(3) { for ((name, f) in grids) for (v in values[name]!!) {
                    e.autocorrectTuning = f(best, v); val o = obj()
                    if (o > bestObj) { bestObj = o; best = e.autocorrectTuning }
                } }
                e.autocorrectTuning = best
                sb.append("tuned=$best obj=$bestObj\n")
            }
            val set = typos(21, 600)
            val t0 = System.nanoTime()
            val withTouch = score(e, set, true)
            val ms = (System.nanoTime() - t0) / 1e6 / set.size
            sb.append("typos with touches: $withTouch avg=${"%.2f".format(ms)}ms\n")
            sb.append("typos, letters only: ${score(e, set, false)}\n")
            val byKind = set.groupBy { it.kind }
            for ((k, v) in byKind) sb.append("  $k: ${score(e, v, true)}\n")
            sb.append("missed-space / space-slip: ${score(e, splitTypos(5, 150), true)}\n")
            // Real words must never change.
            val real = TypoBenchmark.sampleWords(Random(3), 800, 2)
            val changed = real.filter { w -> e.getSuggestions(w).let { it.isAutocorrectCandidate && !it.centerCandidate.equals(w, true) } }
            sb.append("real words changed: ${changed.size}/${real.size} ${changed.take(20)}\n")
            val vu = TypoBenchmark.validUnknown.filter { w -> e.getSuggestions(w).let { it.isAutocorrectCandidate && !it.centerCandidate.equals(w, true) } }
            sb.append("valid slang/brand words changed: ${vu.size}/${TypoBenchmark.validUnknown.size} ${vu.map { "$it→${e.getSuggestions(it).centerCandidate}" }}\n")
            sb.append("misses: ${withTouch.misses}\n")
            return sb.toString()
        }
    }
}
