package org.iosclone.keyboard.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import org.iosclone.keyboard.service.IOSInputMethodService
import org.iosclone.keyboard.view.IOSKeyboardView
import org.iosclone.keyboard.view.KeyPopupOverlayView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** Hold space → the glass loupe floats right above the app's caret (from CursorAnchorInfo). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class CursorLoupeTest {

    private fun <T : View> findOf(cls: Class<T>, v: View): T? {
        if (cls.isInstance(v)) return cls.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) findOf(cls, v.getChildAt(i))?.let { return it }
        return null
    }

    @Test fun loupeFloatsAboveTheCaret() {
        val service = Robolectric.setupService(IOSInputMethodService::class.java)
        val root = service.onCreateInputView()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        host.addView(root, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        activity.setContentView(host)
        service.onStartInputView(EditorInfo(), false)
        val d = root.resources.displayMetrics.density
        val w = (393 * d).toInt(); val h = (852 * d).toInt()
        fun settle() {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            host.layout(0, 0, w, h)
        }
        settle()
        val kb = findOf(IOSKeyboardView::class.java, root)!!
        val overlay = findOf(KeyPopupOverlayView::class.java, root)!!

        // Hold the space bar → trackpad
        val space = kb.layout!!.rows.last().first { it.label == "space" }.bounds
        kb.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, space.centerX(), space.centerY(), 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertTrue(kb.isTrackpadMode)

        // The app reports its caret at (600, 900–960) in its own coordinates, offset by its window position.
        val loc = IntArray(2); overlay.getLocationOnScreen(loc)
        val info = CursorAnchorInfo.Builder()
            .setSelectionRange(10, 10)
            .setInsertionMarkerLocation(600f, 900f, 950f, 960f, CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION)
            .setMatrix(Matrix().apply { setTranslate(loc[0].toFloat(), loc[1].toFloat()) })
            .build()
        service.onUpdateCursorAnchorInfo(info)
        settle()
        val loupe = overlay.cursorLoupe
        assertTrue("loupe visible", loupe.visible)
        overlay.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        assertTrue("above the caret line: ${loupe.bounds}", loupe.bounds.bottom <= 900f && loupe.bounds.bottom > 900f - 40 * d)
        assertTrue("centred on the caret", loupe.bounds.left < 600f && loupe.bounds.right > 600f)

        // Releasing the space bar hides it
        kb.dispatchTouchEvent(MotionEvent.obtain(0, 600, MotionEvent.ACTION_UP, space.centerX(), space.centerY(), 0))
        assertTrue(!loupe.visible)
    }

    @Test fun screenshotOverAppText() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val d = ctx.resources.displayMetrics.density
        val w = (393 * d).toInt(); val h = (330 * d).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 17 * d; color = 0xFF1C1C1E.toInt() }
        val lines = listOf("Crystallized Intelligence", "- Encompasses acquired knowledge,", "  skills, and culturally transmitted", "- Examples include semantic memory and", "  social information sustained by lifelong", "  learning")
        lines.forEachIndexed { i, s -> c.drawText(s, 20 * d, (150 + i * 28) * d, p) }
        // caret in "life|long" on line 5
        val lineTop = (150 + 4 * 28) * d - 17 * d
        val caretX = 20 * d + p.measureText("  social information sustained by life")
        p.color = 0xFF007AFF.toInt(); c.drawRect(caretX - 1.2f * d, lineTop, caretX + 1.2f * d, lineTop + 22 * d, p)
        val loupe = org.iosclone.keyboard.view.CursorLoupe(d)
        loupe.show(caretX, lineTop, 22 * d, "information sustained by life", "long learning")
        loupe.draw(c, org.iosclone.keyboard.theme.ThemeEngine.apply(org.iosclone.keyboard.theme.ThemeColors.Light,
            org.iosclone.keyboard.theme.AppearanceConfig()), w.toFloat())
        Shots.save("26_cursor_loupe", bmp)
    }
}
