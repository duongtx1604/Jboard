package com.jboard.keyboard.ui

import android.graphics.PointF
import android.view.MotionEvent
import com.jboard.keyboard.layout.LanguageLayout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Random thumbs on the real keyboard, every language: taps, overlapping two-finger taps,
 * holds (accents / numbers / trackpad), slides, cancelled touches. Nothing may crash,
 * and the keyboard must still type normally afterwards.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class MonkeyTest {
    @Test fun randomTouchesInEveryLanguage() {
        val failures = ArrayList<String>()
        for (lang in LanguageLayout.entries) {
            val h = TypingHarness {
                gestureTypingEnabled = true; swipeToDeleteWords = true; longPressNumbers = lang.ordinal % 2 == 0
                enabledLanguages = listOf(lang, LanguageLayout.QWERTY).distinct(); activeLanguage = lang
            }
            h.service.onLanguageSelected(lang); h.settle()
            val r = java.util.Random(lang.ordinal * 7919L)
            var t = 10_000L
            val kb = h.keyboard
            fun pt(): PointF = PointF(r.nextFloat() * kb.width, r.nextFloat() * kb.height)
            fun ev(action: Int, pts: List<Pair<Int, PointF>>): MotionEvent {
                val props = pts.map { (id, _) -> MotionEvent.PointerProperties().apply { this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
                val coords = pts.map { (_, p) -> MotionEvent.PointerCoords().apply { x = p.x; y = p.y; pressure = 1f; size = 1f } }.toTypedArray()
                return MotionEvent.obtain(t, t, action, pts.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
            }
            fun send(e: MotionEvent, ms: Long) { kb.dispatchTouchEvent(e); t += ms; h.idle(ms) }
            try {
                repeat(220) { step ->
                    val a = 0 to pt()
                    when (r.nextInt(7)) {
                        0, 1, 2 -> { send(ev(MotionEvent.ACTION_DOWN, listOf(a)), 50); send(ev(MotionEvent.ACTION_UP, listOf(a)), 60) }
                        3 -> {
                            val b = 1 to pt()
                            send(ev(MotionEvent.ACTION_DOWN, listOf(a)), 30)
                            send(ev(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(a, b)), 30)
                            val first = r.nextBoolean()
                            send(ev(MotionEvent.ACTION_POINTER_UP or ((if (first) 0 else 1) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(a, b)), 30)
                            send(ev(MotionEvent.ACTION_UP, listOf(if (first) b else a)), 40)
                        }
                        4 -> {
                            send(ev(MotionEvent.ACTION_DOWN, listOf(a)), 600)
                            val p = PointF(a.second.x + (r.nextFloat() - 0.5f) * 300, a.second.y + (r.nextFloat() - 0.5f) * 60)
                            send(ev(MotionEvent.ACTION_MOVE, listOf(0 to p)), 50)
                            send(ev(MotionEvent.ACTION_UP, listOf(0 to p)), 60)
                        }
                        5 -> {
                            send(ev(MotionEvent.ACTION_DOWN, listOf(a)), 20)
                            var p = a.second
                            repeat(1 + r.nextInt(12)) {
                                p = PointF((p.x + (r.nextFloat() - 0.5f) * 200).coerceIn(0f, kb.width.toFloat()),
                                    (p.y + (r.nextFloat() - 0.5f) * 120).coerceIn(0f, kb.height.toFloat()))
                                send(ev(MotionEvent.ACTION_MOVE, listOf(0 to p)), 16)
                            }
                            send(ev(MotionEvent.ACTION_UP, listOf(0 to p)), 60)
                        }
                        else -> { send(ev(MotionEvent.ACTION_DOWN, listOf(a)), 30); send(ev(MotionEvent.ACTION_CANCEL, listOf(a)), 30) }
                    }
                    // Panels (emoji, clipboard, translate…) may have opened: back to letters now and then.
                    if (step % 25 == 24) { h.service.onModeChange(com.jboard.keyboard.layout.KeyboardMode.LOWERCASE); h.settle() }
                }
            } catch (e: Throwable) {
                failures += "$lang: ${e.javaClass.simpleName}: ${e.message}\n" + e.stackTrace.take(8).joinToString("\n") { "    at $it" }
            }
        }
        assertTrue(failures.joinToString("\n\n"), failures.isEmpty())
        // After all that, English still types normally.
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.QWERTY); activeLanguage = LanguageLayout.QWERTY }
        h.service.onLanguageSelected(LanguageLayout.QWERTY); h.settle()
        h.tapType("teh ")
        val p = com.jboard.keyboard.settings.KeyboardPreferences(h.service)
        val db = com.jboard.keyboard.dictionary.UserDictionaryDb.getInstance(h.service)
        assertTrue("${h.text} | autocorrect=${p.autocorrectEnabled} incognito=${p.incognitoMode} predictive=${p.predictiveTextEnabled} " +
            "ignored=${db.getAllIgnoredWords().filter { it.startsWith("t") }} learnedTeh=${db.getAllWordsForLanguage("QWERTY").filter { it.first.equals("teh", true) }}",
            h.text == "The ")
    }
}
