package org.iosclone.keyboard.ui

import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Prediction quality on held-out everyday messages (src/test/resources/messages_en.txt):
 * how often the next word is in the bar, and the share of keystrokes the bar saves.
 * Run with -Dpred.report=true (build/prediction-report.txt).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PredictionReport {
    @Test fun report() {
        Assume.assumeTrue(System.getProperty("pred.report") == "true")
        val e = AutocorrectReport.engine()
        val sb = StringBuilder()
        if (System.getProperty("pred.tune") == "true") {
            // Tune on the Tatoeba hold-out (never counted), report on the messages.
            var best = e.predictionTuning; var bestV = -1.0
            for (l3 in listOf(0.3, 0.45, 0.6, 0.75, 0.9)) for (cl in listOf(0.2, 0.35, 0.5, 0.7, 0.85, 0.95)) {
                e.predictionTuning = best.copy(trigramWeight = l3, completionLambda = cl)
                val r = measure(e, holdout)
                val v = r.nextRate + r.ksr
                if (v > bestV) { bestV = v; best = e.predictionTuning }
            }
            e.predictionTuning = best
            sb.append("tuned=$best\n")
        }
        sb.append("Tatoeba hold-out: ${measure(e, holdout)}\n")
        val r = measure(e)
        sb.append("messages: $r\nnext-word misses: ${r.misses.take(60)}")
        File("build/prediction-report.txt").writeText(sb.toString())
    }

    class Result(val nextHit: Int, val nextN: Int, val saved: Int, val total: Int, val firstHit: Int, val misses: List<String>) {
        val nextRate get() = nextHit * 1000 / nextN / 10.0
        val ksr get() = saved * 1000 / total / 10.0
        override fun toString() = "next word in bar: $nextRate% (n=$nextN)  middle slot right: ${firstHit * 1000 / nextN / 10.0}%  keystrokes saved: $ksr%"
    }

    companion object {
        val sentences: List<List<String>> by lazy {
            File("src/test/resources/messages_en.txt").readLines().filter { it.isNotBlank() }.map { it.trim().split(' ') }
        }

        /** 300 Tatoeba sentences the build left out (id % 50 == 0). */
        val holdout: List<List<String>> by lazy {
            val f = File("/tmp/tatoeba-holdout.txt")
            if (!f.exists()) emptyList() else f.readLines().filter { it.isNotBlank() }.map { it.trim().split(' ') }
        }

        fun measure(e: DictionaryEngine, set: List<List<String>> = sentences): Result {
            var hit = 0; var n = 0; var saved = 0; var total = 0; var first = 0
            val miss = ArrayList<String>()
            for (s in set) for (i in s.indices) {
                val w = s[i]; val prev = s.subList(0, i)
                val next = e.getSuggestions("", prev)
                val slots = listOf(next.leftCandidate, next.centerCandidate, next.rightCandidate).map { it.lowercase() }
                n++
                if (w in slots) hit++ else if (miss.size < 200) miss += "${prev.lastOrNull() ?: "^"}→$w ${slots}"
                if (next.centerCandidate.equals(w, true)) first++
                // Keystrokes: type letters until the word shows up in the bar, then tap it (adds the space).
                total += w.length + 1
                for (k in 0..w.length) {
                    val r = if (k == 0) next else e.getSuggestions(w.substring(0, k), prev)
                    val sl = (if (k == 0) slots else listOf(r.centerCandidate, r.rightCandidate).map { it.lowercase() } +
                        (if (r.isAutocorrectCandidate) emptyList() else listOf(r.leftCandidate.lowercase())))
                    if (k < w.length && w in sl) { saved += w.length + 1 - (k + 1); break }
                }
            }
            return Result(hit, n, saved, total, first, miss)
        }
    }
}
