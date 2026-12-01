package org.iosclone.keyboard.ui

import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.gesture.GlideTypingDecoder
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayout
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.theme.ThemeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.Random

/** Glide typing accuracy with the real English dictionary and realistic, noisy swipes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class GlideTypingTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun engine(): DictionaryEngine = DictionaryEngine(ctx).also {
        it.setLanguage(LanguageLayout.QWERTY)
        val t = System.currentTimeMillis() + 30_000
        while (!it.isReady && System.currentTimeMillis() < t) Thread.sleep(50)
    }

    private fun layout(): KeyboardLayout = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply {
        measure(1179f, 900f, 3f, 60f)
    }

    /** A swipe through the word's keys: curved-ish, jittery, not hitting key centres exactly. */
    private fun swipe(word: String, l: KeyboardLayout, rnd: Random, noise: Float): Pair<FloatArray, FloatArray> {
        val kw = l.rows[0][0].bounds.width()
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        val pts = word.map { l.keyMatrix[it]!! }
        val offX = (rnd.nextGaussian() * kw * noise).toFloat(); val offY = (rnd.nextGaussian() * kw * noise).toFloat()
        for (i in pts.indices) {
            val a = pts[i]; val b = pts.getOrElse(i + 1) { pts[i] }
            val steps = if (i == pts.lastIndex) 1 else 8
            for (s in 0 until steps) {
                val t = s / steps.toFloat()
                xs += a.x + (b.x - a.x) * t + offX + (rnd.nextGaussian() * kw * noise * 0.6).toFloat()
                ys += a.y + (b.y - a.y) * t + offY + (rnd.nextGaussian() * kw * noise * 0.6).toFloat()
            }
        }
        return xs.toFloatArray() to ys.toFloatArray()
    }

    private val words = listOf(
        "hello", "the", "and", "you", "that", "have", "with", "this", "from", "they", "would", "there",
        "their", "what", "about", "which", "when", "make", "like", "time", "just", "know", "people",
        "good", "some", "could", "them", "other", "than", "then", "look", "only", "come", "over",
        "think", "also", "back", "after", "work", "first", "well", "even", "want", "because", "these",
        "give", "most", "keyboard", "thanks", "tomorrow", "really", "android", "phone", "morning"
    )

    @Test fun recognisesCommonWords() {
        val e = engine()
        val dec = e.glideDecoder()!!
        val l = layout()
        val kw = l.rows[0][0].bounds.width()
        val rnd = Random(42)
        var top1 = 0; var top3 = 0
        val misses = ArrayList<String>()
        for (w in words) {
            val (xs, ys) = swipe(w, l, rnd, 0.18f)
            val r = dec.decode(xs, ys, l.keyMatrix, kw)
            if (r.firstOrNull() == w) top1++ else misses += "$w→$r"
            if (w in r) top3++
        }
        val n = words.size
        assertTrue("top-1 $top1/$n misses=$misses", top1 >= n * 0.85)
        assertTrue("top-3 $top3/$n misses=$misses", top3 >= n * 0.95)
    }

    /** 400 words across frequency ranks, curved and sloppy swipes (see GlideBenchmark). */
    @Test fun benchmarkAccuracy() {
        val e = engine(); val dec = e.glideDecoder()!!; val l = layout()
        val kw = l.rows[0][0].bounds.width()
        val words = GlideBenchmark.words(e.lexiconWordsForTest(), Random(7))
        for ((aim, min1, min3) in listOf(Triple(0.22f, 0.94, 0.98), Triple(0.35f, 0.87, 0.96))) {
            val rnd = Random(11)
            var top1 = 0; var top3 = 0
            for (w in words) {
                val (xs, ys) = GlideBenchmark.swipe(w, l.keyMatrix, kw, rnd, aim)
                val r = dec.decode(xs, ys, l.keyMatrix, kw)
                if (r.firstOrNull() == w) top1++
                if (w in r) top3++
            }
            assertTrue("aim $aim top-1 $top1/${words.size}", top1 >= words.size * min1)
            assertTrue("aim $aim top-3 $top3/${words.size}", top3 >= words.size * min3)
        }
    }

    /** The previous word breaks ties between look-alike swipes. */
    @Test fun previousWordHelps() {
        val e = engine(); val dec = e.glideDecoder()!!; val l = layout()
        val kw = l.rows[0][0].bounds.width()
        val pairs = listOf("thank" to "you", "of" to "the", "i" to "think", "going" to "to", "a" to "lot",
            "in" to "the", "how" to "are", "see" to "you", "good" to "morning", "right" to "now")
        var plain = 0; var withCtx = 0
        repeat(5) { round ->
            val rnd = Random(100L + round)
            for ((p, w) in pairs) {
                val (xs, ys) = GlideBenchmark.swipe(w, l.keyMatrix, kw, rnd, 0.4f)
                if (dec.decode(xs, ys, l.keyMatrix, kw).firstOrNull() == w) plain++
                if (dec.decode(xs, ys, l.keyMatrix, kw, context = e.glideContext(p)).firstOrNull() == w) withCtx++
            }
        }
        assertTrue("with context $withCtx vs $plain", withCtx >= plain && withCtx >= 48)
    }

    @Test fun contractionsSlangAndNewWords() {
        val e = engine(); val dec = e.glideDecoder()!!; val l = layout()
        val kw = l.rows[0][0].bounds.width()
        fun top3(word: String): List<String> {
            val (xs, ys) = GlideBenchmark.swipe(word.replace("'", ""), l.keyMatrix, kw, Random(5), 0.15f)
            return dec.decode(xs, ys, l.keyMatrix, kw)
        }
        assertEquals("don't", top3("don't").first())
        assertTrue(top3("i'm").toString(), "i'm" in top3("i'm"))
        assertTrue(top3("ngl").toString(), "ngl" in top3("ngl"))
        assertTrue(top3("rizz").toString(), "rizz" in top3("rizz"))
        // A word the keyboard has never seen becomes swipeable once the user has typed it a few times.
        assertTrue("florbix" !in top3("florbix"))
        repeat(org.iosclone.keyboard.dictionary.DictionaryEngine.LEARN_AFTER) { e.onWordCommitted("florbix") }
        assertEquals("florbix", top3("florbix").first())
        // Junk from book scans is gone.
        assertTrue(top3("caa").toString(), "caa" !in top3("caa"))
    }

    @Test fun fastEnough() {
        val e = engine(); val dec = e.glideDecoder()!!; val l = layout()
        val kw = l.rows[0][0].bounds.width(); val rnd = Random(1)
        val swipes = words.take(20).map { swipe(it, l, rnd, 0.15f) }
        swipes.forEach { dec.decode(it.first, it.second, l.keyMatrix, kw) }
        val t0 = System.nanoTime()
        swipes.forEach { dec.decode(it.first, it.second, l.keyMatrix, kw) }
        val avg = (System.nanoTime() - t0) / 1e6 / swipes.size
        assertTrue("avg $avg ms", avg < 40)
    }

    @Test fun swipeOnTheRealKeyViewTypesTheWord() {
        val e = engine()
        val l = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply { barLeftKey = KeyType.EMOJI }
        val scene = KeyboardScene(ctx, ThemeColors.Light, l)
        var glided: List<String> = emptyList()
        scene.keyboard.actionListener = object : org.iosclone.keyboard.service.KeyboardActionListener by scene.listener {
            override fun getGlideDecoder() = e.glideDecoder()
            override fun onGlideTypingCompleted(candidates: List<String>) { glided = candidates }
        }
        scene.keyboard.preferences.gestureTypingEnabled = true
        scene.layoutAt(1179)
        val kl = scene.keyboard.layout!!
        val (xs, ys) = swipe("hello", kl, Random(3), 0.12f)
        var t = 0L
        fun ev(a: Int, i: Int) = scene.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, t, a, xs[i], ys[i], 0)).also { t += 12 }
        ev(MotionEvent.ACTION_DOWN, 0)
        for (i in 1 until xs.size) ev(MotionEvent.ACTION_MOVE, i)
        ev(MotionEvent.ACTION_UP, xs.lastIndex)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        assertEquals("hello", glided.firstOrNull())
    }
}
