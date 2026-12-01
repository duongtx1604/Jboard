package org.iosclone.keyboard.ui

import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.AutocorrectResult
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayout
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.layout.OneHandedMode
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.view.EmojiPickerView
import org.iosclone.keyboard.view.SuggestionStripView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Drives the real key view with touch events and checks what reaches the IME. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class KeyboardInteractionTest {
    private lateinit var ctx: Context
    private var t = 0L

    @Before fun setUp() { ctx = ApplicationProvider.getApplicationContext() }

    private fun scene(layout: KeyboardLayout = defaultLayout(), width: Int = 1179): KeyboardScene =
        KeyboardScene(ctx, ThemeColors.Light, layout).also {
            it.keyboard.preferences.keyPopupsEnabled = false
            it.layoutAt(width)
        }

    private fun defaultLayout() = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply {
        barLeftKey = KeyType.GLOBE
        barShowsMic = true
    }

    private fun ev(s: KeyboardScene, action: Int, x: Float, y: Float) {
        val e = MotionEvent.obtain(0L, t, action, x, y, 0)
        s.keyboard.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun idle(ms: Long) { t += ms; shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)) }

    private fun tap(s: KeyboardScene, x: Float, y: Float) {
        ev(s, MotionEvent.ACTION_DOWN, x, y); idle(40); ev(s, MotionEvent.ACTION_UP, x, y); idle(10)
    }

    private fun tapKey(s: KeyboardScene, label: String) { val (x, y) = s.keyCenter(label); tap(s, x, y) }

    @Test fun tapLetterTypesIt() {
        val s = scene()
        tapKey(s, "q"); tapKey(s, "m")
        assertEquals(listOf("text:q", "text:m"), s.listener.events.filter { it.startsWith("text") })
    }

    @Test fun functionKeys() {
        val s = scene()
        tapKey(s, "⇧"); tapKey(s, "123"); tapKey(s, "↵"); tapKey(s, "space")
        assertTrue(s.listener.events.containsAll(listOf("shift", "mode:NUMERIC", "key:RETURN", "key:SPACE")))
    }

    @Test fun deleteRepeatsWhileHeld() {
        val s = scene()
        val (x, y) = s.keyCenter("⌫")
        ev(s, MotionEvent.ACTION_DOWN, x, y)
        idle(1200)
        ev(s, MotionEvent.ACTION_UP, x, y)
        assertTrue("repeats: ${s.listener.events}", s.listener.events.count { it == "delete" } >= 5)
    }

    @Test fun longPressShowsAccentBarAndSlidingPicksAccent() {
        val s = scene()
        val (x, y) = s.keyCenter("e")
        ev(s, MotionEvent.ACTION_DOWN, x, y)
        idle(500)
        assertEquals("accent:e", s.listener.events.last())
        val step = 30f * ctx.resources.displayMetrics.density
        ev(s, MotionEvent.ACTION_MOVE, x - step, y)       // one slot left = é
        assertEquals("accent:é", s.listener.events.last())
        ev(s, MotionEvent.ACTION_UP, x - step, y)
        assertTrue(s.listener.events.contains("text:é"))
        assertTrue(s.listener.events.contains("accent:hide"))
    }

    /** Reddit report: "ä" couldn't be picked. Sliding to where a letter is drawn must pick that letter. */
    @Test fun slidingToADrawnAccentPicksIt() {
        for ((key, want) in listOf("a" to "ä", "a" to "à", "a" to "ā", "e" to "ê", "o" to "ö", "u" to "ü")) {
            val s = scene()
            val (x, y) = s.keyCenter(key)
            ev(s, MotionEvent.ACTION_DOWN, x, y); idle(500)
            val items = s.strip.let { st -> s.keyboard.layout!!.rows.flatten().first { it.label == key }.accents }
            val i = items.indexOf(want)
            // Screen x of that letter's cell in the bar → keyboard-local x.
            val sl = IntArray(2); s.strip.getLocationOnScreen(sl)
            val kl = IntArray(2); s.keyboard.getLocationOnScreen(kl)
            var target = -1f
            for (px in 0 until s.strip.width) if (s.strip.accentIndexAtScreenX((sl[0] + px).toFloat()) == i) { target = sl[0] + px + 6f; break }
            assertTrue("$want drawn", target >= 0)
            ev(s, MotionEvent.ACTION_MOVE, target - kl[0], y - 40f)
            ev(s, MotionEvent.ACTION_UP, target - kl[0], y - 40f)
            assertEquals("$key → $want", "text:$want", s.listener.events.last { it.startsWith("text") })
        }
    }

    @Test fun releasingWithoutSlidingKeepsBaseLetter() {
        val s = scene()
        val (x, y) = s.keyCenter("a")
        ev(s, MotionEvent.ACTION_DOWN, x, y); idle(500); ev(s, MotionEvent.ACTION_UP, x, y)
        assertEquals("text:a", s.listener.events.last { it.startsWith("text") })
    }

    @Test fun spaceHoldTurnsKeyboardIntoTrackpad() {
        val s = scene()
        val (x, y) = s.keyCenter("space")
        val d = ctx.resources.displayMetrics.density
        ev(s, MotionEvent.ACTION_DOWN, x, y); idle(450)
        assertTrue(s.listener.events.contains("trackpad:true"))
        assertTrue(s.keyboard.isTrackpadMode)
        ev(s, MotionEvent.ACTION_MOVE, x + 40 * d, y)
        ev(s, MotionEvent.ACTION_MOVE, x + 40 * d, y - 50 * d)
        ev(s, MotionEvent.ACTION_UP, x + 40 * d, y - 50 * d)
        assertTrue(s.listener.events.any { it.startsWith("cursor:") && it.removePrefix("cursor:").toInt() > 0 })
        assertTrue(s.listener.events.any { it.startsWith("lines:-") })
        assertTrue(s.listener.events.contains("trackpad:false"))
    }

    @Test fun globeTapSwitchesAndHoldOpensMenu() {
        val s = scene()
        val g = s.keyboard.layout!!.globeButtonBounds
        tap(s, g.centerX(), g.centerY())
        assertTrue(s.listener.events.contains("globe"))
        ev(s, MotionEvent.ACTION_DOWN, g.centerX(), g.centerY()); idle(500); ev(s, MotionEvent.ACTION_UP, g.centerX(), g.centerY())
        assertTrue(s.listener.events.contains("globeMenu"))
    }

    @Test fun barEmojiAndMic() {
        val s = scene(KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply { barLeftKey = KeyType.EMOJI })
        val l = s.keyboard.layout!!
        tap(s, l.globeButtonBounds.centerX(), l.globeButtonBounds.centerY())
        tap(s, l.dictationButtonBounds.centerX(), l.dictationButtonBounds.centerY())
        assertTrue(s.listener.events.containsAll(listOf("emoji", "key:DICTATION")))
    }

    @Test fun hidingMicRemovesItsButton() {
        val s = scene(defaultLayout().apply { barShowsMic = false })
        assertTrue(s.keyboard.layout!!.dictationButtonBounds.isEmpty)
    }

    @Test fun oneHandedSideTapRecentres() {
        val s = scene(defaultLayout().apply { oneHandedMode = OneHandedMode.LEFT_DOCKED })
        val side = s.keyboard.layout!!.oneHandedSideButtonBounds
        assertTrue(!side.isEmpty)
        tap(s, side.centerX(), side.centerY())
        assertEquals("onehand:NORMAL", s.listener.events.last())
    }

    @Test fun previewModePicksKeysInsteadOfTyping() {
        val s = scene()
        var picked: String? = null
        s.keyboard.previewMode = true
        s.keyboard.onKeyPicked = { picked = org.iosclone.keyboard.theme.KeyIds.idFor(it) }
        tapKey(s, "k")
        assertEquals("k", picked)
        assertTrue(s.listener.events.none { it.startsWith("text") })
    }

    @Test fun layoutMenuButtonOnWideScreens() {
        val s = scene(defaultLayout().apply { barShowsLayoutMenu = true })
        val b = s.keyboard.layout!!.layoutMenuButtonBounds
        tap(s, b.centerX(), b.centerY())
        assertTrue(s.listener.events.contains("layoutMenu"))
    }

    @Test fun predictionBarTapsReportTheWord() {
        val strip = SuggestionStripView(ctx)
        var chosen: String? = null
        var clip = false
        strip.onCandidateSelected = { chosen = it }
        strip.onClipboardRequested = { clip = true }
        strip.measure(android.view.View.MeasureSpec.makeMeasureSpec(1179, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(138, android.view.View.MeasureSpec.EXACTLY))
        strip.layout(0, 0, 1179, 138)
        strip.setSuggestions(AutocorrectResult("the", "teh", "then", false, "teh", isAutocorrectCandidate = true))
        fun touch(x: Float) {
            strip.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, 69f, 0))
            strip.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, x, 69f, 0))
        }
        touch(1179 / 2f)
        assertEquals("the", chosen)
        touch(1150f)
        assertTrue(clip)
    }

    @Test fun emojiSearchFindsResults() {
        val picker = EmojiPickerView(ctx)
        assertTrue(picker.itemCount() > 100)
        picker.beginSearch()
        picker.appendSearch("heart")
        assertTrue(picker.itemCount() > 0)
        picker.deleteSearchChar(); picker.setSearchQuery("zzzzqqq")
        assertEquals(0, picker.itemCount())
        picker.endSearch()
        assertTrue(picker.itemCount() > 100)
    }
}
