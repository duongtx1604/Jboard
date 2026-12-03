package org.iosclone.keyboard.ui

import android.view.MotionEvent
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 1.6.0 editing gestures, driven with real (multi-)touch events on the keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class GestureEditTest {
    @Before fun clean() {
        RuntimeEnvironment.getApplication().getSharedPreferences("ios_keyboard_prefs", 0).edit().clear().commit()
    }

    private var t = 0L
    private fun ev(h: TypingHarness, action: Int, pts: List<Pair<Float, Float>>, index: Int = 0) {
        val props = Array(pts.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(pts.size) { i -> MotionEvent.PointerCoords().apply { x = pts[i].first; y = pts[i].second; pressure = 1f; size = 1f } }
        val a = if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP)
            action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT) else action
        h.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, t, a, pts.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0))
        t += 16
        h.idle(16)
    }

    /** Holds the space bar (trackpad), optionally rests a second finger, then slides [dxDp]. */
    private fun trackpad(h: TypingHarness, dxDp: Float, secondFinger: Boolean) {
        val d = h.root.resources.displayMetrics.density
        val sp = h.keyOf(KeyType.SPACE).bounds
        val x0 = sp.centerX(); val y0 = sp.centerY()
        val rest = h.keyLabeled("q").bounds.let { it.centerX() to it.centerY() }
        ev(h, MotionEvent.ACTION_DOWN, listOf(x0 to y0)); h.idle(700)
        assertTrue("trackpad on", h.keyboard.isTrackpadMode)
        var x = x0
        if (secondFinger) ev(h, MotionEvent.ACTION_POINTER_DOWN, listOf(x to y0, rest), 1)
        val steps = 12
        repeat(steps) {
            x += dxDp * d / steps
            ev(h, MotionEvent.ACTION_MOVE, if (secondFinger) listOf(x to y0, rest) else listOf(x to y0))
        }
        if (secondFinger) ev(h, MotionEvent.ACTION_POINTER_UP, listOf(x to y0, rest), 1)
        ev(h, MotionEvent.ACTION_UP, listOf(x to y0))
        h.idle(100)
    }

    private fun harness(cfg: org.iosclone.keyboard.settings.KeyboardPreferences.() -> Unit = {}) =
        TypingHarness(configure = cfg).also { it.service.onModeChange(KeyboardMode.LOWERCASE); it.settle() }

    @Test fun twoFingerTrackpad_selectsText() {
        val h = harness()
        h.field.setText("hello world"); h.field.setSelection(11); h.idle(50)
        trackpad(h, dxDp = -50f, secondFinger = true)
        val a = h.field.selectionStart; val b = h.field.selectionEnd
        assertTrue("selected ${a}..$b", b == 11 && a in 3..10)
        assertEquals("world".takeLast(11 - a), h.field.text.substring(a, b).takeLast(5).takeLast(11 - a))
    }

    @Test fun oneFingerTrackpad_stillJustMovesCursor() {
        val h = harness()
        h.field.setText("hello world"); h.field.setSelection(11); h.idle(50)
        trackpad(h, dxDp = -50f, secondFinger = false)
        assertEquals(h.field.selectionStart, h.field.selectionEnd)
        assertTrue(h.field.selectionStart < 11)
    }

    @Test fun dragSelectedText_movesWithoutClipboard() {
        val h = harness { dragSelectedText = true }
        val cm = h.activity.getSystemService(android.content.ClipboardManager::class.java)
        cm.setPrimaryClip(android.content.ClipData.newPlainText("x", "untouched"))
        h.field.setText("one two three"); h.field.setSelection(4, 8); h.idle(50)  // "two "
        trackpad(h, dxDp = 60f, secondFinger = false)
        val s = h.field.text.toString()
        assertEquals(13, s.length)
        assertTrue("moved: '$s'", s.startsWith("one t") && s != "one two three" && "two " in s)
        assertEquals("two ", s.substring(h.field.selectionStart, h.field.selectionEnd))
        assertEquals("untouched", cm.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test fun dragSelectedText_aWordKeepsTidySpaces() {
        val h = harness { dragSelectedText = true }
        h.field.setText("Hi there friend"); h.field.setSelection(3, 8); h.idle(50)  // "there"
        trackpad(h, dxDp = 200f, secondFinger = false)
        assertEquals("Hi friend there", h.field.text.toString())
        assertEquals("there", h.field.text.substring(h.field.selectionStart, h.field.selectionEnd))
    }

    @Test fun dragSelectedText_offByDefault() {
        val h = harness()
        h.field.setText("one two three"); h.field.setSelection(4, 8); h.idle(50)
        trackpad(h, dxDp = 60f, secondFinger = false)
        assertEquals("one two three", h.field.text.toString())
    }

    @Test fun swipeOnPredictionBar_undoRedo() {
        val h = harness { swipeUndoRedo = true }
        h.reportSelectionChanges()
        h.tapType("good morning "); h.idle(200)
        val typed = h.text
        val strip = h.strip
        val d = h.root.resources.displayMetrics.density
        fun swipe(dx: Float) {
            val y = strip.height / 2f; val x0 = strip.width / 2f
            fun e(a: Int, x: Float) { strip.dispatchTouchEvent(MotionEvent.obtain(0, t, a, x, y, 0)); t += 16; h.idle(16) }
            e(MotionEvent.ACTION_DOWN, x0)
            for (i in 1..8) e(MotionEvent.ACTION_MOVE, x0 + dx * d * i / 8)
            e(MotionEvent.ACTION_UP, x0 + dx * d); h.idle(100)
        }
        swipe(-120f)
        assertTrue("undo changed '$typed' -> '${h.text}'", h.text != typed && typed.startsWith(h.text))
        swipe(120f)
        assertEquals(typed, h.text)
    }

    @Test fun redoRightAfterAWord_barShowsThatWordsSuggestions() {
        val h = harness { swipeUndoRedo = true }
        h.reportSelectionChanges()
        h.tapType("good morning frien"); h.idle(200)
        val typed = h.text
        val strip = h.strip
        val d = h.root.resources.displayMetrics.density
        fun swipe(dx: Float) {
            val y = strip.height / 2f; val x0 = strip.width / 2f
            fun e(a: Int, x: Float) { strip.dispatchTouchEvent(MotionEvent.obtain(0, t, a, x, y, 0)); t += 16; h.idle(16) }
            e(MotionEvent.ACTION_DOWN, x0)
            for (i in 1..8) e(MotionEvent.ACTION_MOVE, x0 + dx * d * i / 8)
            e(MotionEvent.ACTION_UP, x0 + dx * d); h.idle(100)
        }
        swipe(-120f); swipe(120f)
        assertEquals(typed, h.text)
        assertTrue("bar after redo: ${h.suggestions}", h.suggestions.any { it.startsWith("frien", ignoreCase = true) || it.contains("friend", true) })
    }
}
