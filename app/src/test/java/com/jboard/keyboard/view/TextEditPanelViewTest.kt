package com.jboard.keyboard.view

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.theme.ThemeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TextEditPanelViewTest {

    private lateinit var context: Context

    private val allButtonTags = listOf(
        TextEditPanelView.TAG_CLOSE,
        TextEditPanelView.TAG_HOME,
        TextEditPanelView.TAG_ARROW_UP,
        TextEditPanelView.TAG_END,
        TextEditPanelView.TAG_ARROW_LEFT,
        TextEditPanelView.TAG_SELECT,
        TextEditPanelView.TAG_ARROW_RIGHT,
        TextEditPanelView.TAG_SELECT_ALL,
        TextEditPanelView.TAG_ARROW_DOWN,
        TextEditPanelView.TAG_BACKSPACE,
        TextEditPanelView.TAG_CUT,
        TextEditPanelView.TAG_COPY,
        TextEditPanelView.TAG_PASTE
    )

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
    }

    private fun dp(value: Float): Int = (value * context.resources.displayMetrics.density).toInt()

    private fun layoutView(v: View, w: Int = 1080, h: Int = 720) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, w, h)
    }

    private fun dispatchTouch(target: View, action: Int, downTime: Long, eventTime: Long = downTime) {
        val ev = MotionEvent.obtain(downTime, eventTime, action, 10f, 10f, 0)
        target.dispatchTouchEvent(ev)
        ev.recycle()
    }

    @Test
    fun paddingPreservedAfterSetPaddingWithBottomInset() {
        val panel = TextEditPanelView(context, ThemeColors.Light)
        val baseLeft = dp(10f)
        val baseTop = dp(8f)
        val baseRight = dp(10f)
        val baseBottom = dp(10f)

        assertEquals(baseLeft, panel.paddingLeft)
        assertEquals(baseTop, panel.paddingTop)
        assertEquals(baseRight, panel.paddingRight)
        assertEquals(baseBottom, panel.paddingBottom)

        panel.setPadding(0, 0, 0, 48)
        assertEquals(baseLeft, panel.paddingLeft)
        assertEquals(baseTop, panel.paddingTop)
        assertEquals(baseRight, panel.paddingRight)
        assertEquals(baseBottom + 48, panel.paddingBottom)

        // Repeated calls with the same inset must not accumulate base padding.
        panel.setPadding(0, 0, 0, 48)
        assertEquals(baseBottom + 48, panel.paddingBottom)

        panel.setPadding(0, 0, 0, 0)
        assertEquals(baseBottom, panel.paddingBottom)
    }

    @Test
    fun applyThemeIsIdempotentOnSameTheme() {
        val panel = TextEditPanelView(context, ThemeColors.Light)
        val initialBackgrounds = allButtonTags.associateWith { tag ->
            panel.findViewWithTag<View>(tag).background
        }

        panel.applyTheme(ThemeColors.Light)
        panel.applyTheme(ThemeColors.Light.copy())
        for (tag in allButtonTags) {
            assertSame(
                "Expected background for '$tag' not to be rebuilt when theme is unchanged",
                initialBackgrounds[tag],
                panel.findViewWithTag<View>(tag).background
            )
        }

        panel.applyTheme(ThemeColors.Dark)
        assertEquals(ThemeColors.Dark, panel.currentTheme())
        val darkBackgrounds = allButtonTags.associateWith { tag ->
            val bg = panel.findViewWithTag<View>(tag).background
            assertNotSame(
                "Expected background for '$tag' to be rebuilt when theme changes",
                initialBackgrounds[tag],
                bg
            )
            bg
        }

        panel.applyTheme(ThemeColors.Dark)
        for (tag in allButtonTags) {
            assertSame(darkBackgrounds[tag], panel.findViewWithTag<View>(tag).background)
        }
    }

    @Test
    fun selectButtonAndActionButtonsAccessibilityMetadata() {
        val panel = TextEditPanelView(context, ThemeColors.Light)
        val selectBtn = panel.findViewWithTag<TextView>(TextEditPanelView.TAG_SELECT)

        fun nodeCompat(v: View): AccessibilityNodeInfoCompat =
            AccessibilityNodeInfoCompat.wrap(v.createAccessibilityNodeInfo())

        val initialInfo = nodeCompat(selectBtn)
        assertEquals("android.widget.ToggleButton", initialInfo.className)
        assertTrue("selectButton must be checkable", initialInfo.isCheckable)
        assertFalse("selectButton must initially be unchecked", initialInfo.isChecked)

        panel.setSelecting(true)
        val checkedInfo = nodeCompat(selectBtn)
        assertEquals("android.widget.ToggleButton", checkedInfo.className)
        assertTrue(checkedInfo.isCheckable)
        assertTrue("selectButton must report checked when selecting", checkedInfo.isChecked)

        selectBtn.performClick()
        val uncheckedInfo = nodeCompat(selectBtn)
        assertFalse("selectButton must report unchecked after toggling off", uncheckedInfo.isChecked)

        val actionTags = listOf(
            TextEditPanelView.TAG_ARROW_LEFT,
            TextEditPanelView.TAG_ARROW_RIGHT,
            TextEditPanelView.TAG_ARROW_UP,
            TextEditPanelView.TAG_ARROW_DOWN,
            TextEditPanelView.TAG_BACKSPACE,
            TextEditPanelView.TAG_HOME,
            TextEditPanelView.TAG_END,
            TextEditPanelView.TAG_SELECT_ALL,
            TextEditPanelView.TAG_CUT,
            TextEditPanelView.TAG_COPY,
            TextEditPanelView.TAG_PASTE,
            TextEditPanelView.TAG_CLOSE
        )
        for (tag in actionTags) {
            val info = nodeCompat(panel.findViewWithTag(tag))
            assertEquals("Expected Button role for '$tag'", "android.widget.Button", info.className)
        }
    }

    @Test
    fun closeButtonTouchTargetAndSingleLineEllipsize() {
        val panel = TextEditPanelView(context, ThemeColors.Light)
        layoutView(panel)

        val closeBtn = panel.findViewWithTag<View>(TextEditPanelView.TAG_CLOSE)
        assertTrue("closeButton width (${closeBtn.width}) must be >= 44dp", closeBtn.width >= dp(44f))
        assertTrue("closeButton height (${closeBtn.height}) must be >= 44dp", closeBtn.height >= dp(44f))

        val textButtons = listOf(
            TextEditPanelView.TAG_SELECT,
            TextEditPanelView.TAG_SELECT_ALL,
            TextEditPanelView.TAG_CUT,
            TextEditPanelView.TAG_COPY,
            TextEditPanelView.TAG_PASTE
        )
        for (tag in textButtons) {
            val tv = panel.findViewWithTag<TextView>(tag)
            assertEquals("Expected maxLines=1 for '$tag'", 1, tv.maxLines)
            assertEquals("Expected END ellipsize for '$tag'", TextUtils.TruncateAt.END, tv.ellipsize)
            assertTrue("Expected positive horizontal padding for '$tag'", tv.paddingLeft > 0 && tv.paddingRight > 0)
        }
    }

    @Test
    fun holdToRepeatFiresAtExpectedIntervalsAndCancelsOnActionUp() {
        val panel = TextEditPanelView(context, ThemeColors.Light)
        layoutView(panel)
        val looper = shadowOf(Looper.getMainLooper())

        var leftCount = 0
        panel.onMoveCursor = { dir, _ -> if (dir == TextEditPanelView.Direction.LEFT) leftCount++ }

        val leftBtn = panel.findViewWithTag<View>(TextEditPanelView.TAG_ARROW_LEFT)
        val t0 = SystemClock.uptimeMillis()
        dispatchTouch(leftBtn, MotionEvent.ACTION_DOWN, t0)
        assertEquals(1, leftCount)

        looper.idleFor(390, TimeUnit.MILLISECONDS)
        assertEquals("Must not repeat before 400ms initial delay", 1, leftCount)

        looper.idleFor(20, TimeUnit.MILLISECONDS)
        assertEquals("Must repeat once 400ms initial delay elapses", 2, leftCount)

        looper.idleFor(120, TimeUnit.MILLISECONDS)
        assertEquals("Must repeat every 60ms after initial delay", 4, leftCount)

        dispatchTouch(leftBtn, MotionEvent.ACTION_UP, t0, t0 + 530L)
        looper.idleFor(500, TimeUnit.MILLISECONDS)
        assertEquals("Repeat must stop after ACTION_UP", 4, leftCount)
    }

    @Test
    fun holdToRepeatCancelsOnActionCancel() {
        val panel = TextEditPanelView(context, ThemeColors.Light)
        layoutView(panel)
        val looper = shadowOf(Looper.getMainLooper())

        var backspaceCount = 0
        panel.onBackspace = { backspaceCount++ }

        val bsBtn = panel.findViewWithTag<View>(TextEditPanelView.TAG_BACKSPACE)
        val t0 = SystemClock.uptimeMillis()
        dispatchTouch(bsBtn, MotionEvent.ACTION_DOWN, t0)
        looper.idleFor(470, TimeUnit.MILLISECONDS)
        val countBeforeCancel = backspaceCount
        assertTrue("Expected initial fire plus repeats before cancel", countBeforeCancel >= 3)

        dispatchTouch(bsBtn, MotionEvent.ACTION_CANCEL, t0, t0 + 470L)
        assertFalse(bsBtn.isPressed)
        looper.idleFor(500, TimeUnit.MILLISECONDS)
        assertEquals("Repeat must stop after ACTION_CANCEL", countBeforeCancel, backspaceCount)
    }

    @Test
    fun holdToRepeatCancelsOnDetach() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().start().resume().visible().get()
        val container = FrameLayout(activity)
        activity.setContentView(container)

        val panel = TextEditPanelView(activity, ThemeColors.Light)
        container.addView(panel, FrameLayout.LayoutParams(1080, 720))
        layoutView(panel)
        assertTrue("Panel should be attached to window", panel.isAttachedToWindow)

        val looper = shadowOf(Looper.getMainLooper())
        var rightCount = 0
        panel.onMoveCursor = { dir, _ -> if (dir == TextEditPanelView.Direction.RIGHT) rightCount++ }

        val rightBtn = panel.findViewWithTag<View>(TextEditPanelView.TAG_ARROW_RIGHT)
        val t0 = SystemClock.uptimeMillis()
        dispatchTouch(rightBtn, MotionEvent.ACTION_DOWN, t0)
        looper.idleFor(470, TimeUnit.MILLISECONDS)
        val countBeforeDetach = rightCount
        assertTrue("Expected repeats before detach", countBeforeDetach >= 3)

        container.removeView(panel)
        assertFalse("Panel should be detached from window", panel.isAttachedToWindow)

        looper.idleFor(500, TimeUnit.MILLISECONDS)
        assertEquals("Repeat must stop after detach", countBeforeDetach, rightCount)
    }

    @Test
    fun nonBottomRowSpaceKeyDrawsLabelOnCheonjiinAndNumpad() {
        val cheonjiin = KeyboardLayoutFactory.createCheonjiinLayout()
        val kbView = JboardKeyboardView(context)
        kbView.layout = cheonjiin
        layoutView(kbView, 1080, 720)

        val spaceKey = cheonjiin.rows.flatten().first { it.keyType == KeyType.SPACE }
        val t0 = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, spaceKey.bounds.centerX(), spaceKey.bounds.centerY(), 0)
        kbView.onTouchEvent(down)
        down.recycle()

        val drawnTexts = mutableListOf<String>()
        val recordingCanvas = object : Canvas() {
            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                drawnTexts.add(text)
            }

            override fun drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, paint: Paint) {
                drawnTexts.add(text.subSequence(start, end).toString())
            }
        }
        kbView.draw(recordingCanvas)
        assertTrue(
            "Expected Cheonjiin row-2 SPACE key label 'space' to be drawn, got: $drawnTexts",
            "space" in drawnTexts
        )

        // Also verify QWERTY bottom-row SPACE with custom spaceText draws via pre-allocated spaceTextPaint.
        val qwerty = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE)
        qwerty.spaceText = "Jboard"
        kbView.layout = qwerty
        layoutView(kbView, 1080, 720)
        val qwertySpace = qwerty.rows.flatten().first { it.keyType == KeyType.SPACE }
        drawnTexts.clear()
        val downQ = MotionEvent.obtain(t0 + 100L, t0 + 100L, MotionEvent.ACTION_DOWN, qwertySpace.bounds.centerX(), qwertySpace.bounds.centerY(), 0)
        kbView.onTouchEvent(downQ)
        downQ.recycle()
        kbView.draw(recordingCanvas)
        assertTrue(
            "Expected QWERTY SPACE custom text 'Jboard' to be drawn, got: $drawnTexts",
            drawnTexts.any { it.contains("Jboard") }
        )
    }
}
