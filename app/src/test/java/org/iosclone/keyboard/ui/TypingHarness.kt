package org.iosclone.keyboard.ui

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.service.IOSInputMethodService
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.view.IOSKeyboardView
import org.iosclone.keyboard.view.SuggestionStripView
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * The real keyboard service bound to a real text field: types by tapping key centres
 * (so touch positions reach autocorrect like on a phone) and reads the field back.
 */
class TypingHarness(inputType: Int = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES, configure: KeyboardPreferences.() -> Unit = {}) {
    val service: IOSInputMethodService = Robolectric.setupService(IOSInputMethodService::class.java)
    val prefs = KeyboardPreferences(service).apply(configure)
    val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    val field = EditText(activity)
    val root: View = service.onCreateInputView()
    val info = EditorInfo().apply { this.inputType = inputType; imeOptions = EditorInfo.IME_ACTION_NONE }
    val ic: InputConnection

    init {
        activity.setContentView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(root, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        })
        field.inputType = inputType
        field.requestFocus()
        ic = field.onCreateInputConnection(info)!!
        val m = android.inputmethodservice.InputMethodService::class.java.getDeclaredMethod(
            "doStartInput", InputConnection::class.java, EditorInfo::class.java, Boolean::class.javaPrimitiveType)
        m.isAccessible = true
        m.invoke(service, ic, info, false)
        service.onStartInputView(info, false)
        settle()
        val t = System.currentTimeMillis() + 30_000
        while (!service.dictionaryReadyForTest() && System.currentTimeMillis() < t) { Thread.sleep(30); idle() }
        settle()
    }

    fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    fun settle() {
        repeat(3) { idle(250) }
        val w = (393 * root.resources.displayMetrics.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, w, root.measuredHeight)
        idle()
    }

    private fun <T : View> findOf(cls: Class<T>, v: View = root): T? {
        if (cls.isInstance(v)) return cls.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) findOf(cls, v.getChildAt(i))?.let { return it }
        return null
    }

    val keyboard get() = findOf(IOSKeyboardView::class.java)!!
    val strip get() = findOf(SuggestionStripView::class.java)!!
    val text get() = field.text.toString()
    val suggestions get() = strip.visibleSuggestionsForTest()

    private fun key(type: KeyType) = keyboard.layout!!.rows.flatten().first { it.keyType == type }

    /** Types like a person: letters are taps on the key centre, space / return / delete are keys. */
    fun type(s: String) {
        for (c in s) {
            when (c) {
                ' ' -> service.onKey(key(KeyType.SPACE))
                '\n' -> service.onKey(key(KeyType.RETURN))
                '\b' -> service.onDelete()
                else -> {
                    // What the key shows right now (auto-capitalisation / shift decide the case).
                    val l = keyboard.layout!!
                    val k = l.rows.flatten().firstOrNull { it.keyType == KeyType.CHARACTER && it.label.lowercase() == c.lowercase() }
                    val shifted = l.mode != org.iosclone.keyboard.layout.KeyboardMode.LOWERCASE
                    if (k != null && c.isLetter() && c.isUpperCase() && !shifted) service.onShiftToggle()
                    val label = if (k != null && c.isLetter()) {
                        val now = keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.CHARACTER && it.label.lowercase() == c.lowercase() }
                        if (c.isLowerCase() && now.label != c.toString()) now.label.lowercase().let { if (forceCase) c.toString() else now.label } else now.label
                    } else c.toString()
                    val centre = l.keyMatrix[c.lowercaseChar()]
                    service.onText(label, centre?.x ?: -1f, centre?.y ?: -1f)
                }
            }
            idle(5)
        }
        idle(60)
    }

    /** true: type exactly the given case (ignore auto-capitalisation). */
    var forceCase = false

    private var t = 0L
    /** A real finger gesture on the keyboard: down on [from], moves through [path] (dx, dy in dp), up. */
    fun gesture(from: org.iosclone.keyboard.layout.KeyDefinition, path: List<Pair<Float, Float>>, holdMs: Long = 0) {
        val d = root.resources.displayMetrics.density
        val x0 = from.bounds.centerX(); val y0 = from.bounds.centerY()
        fun ev(a: Int, x: Float, y: Float) { keyboard.dispatchTouchEvent(android.view.MotionEvent.obtain(0, t, a, x, y, 0)); t += 16 }
        ev(android.view.MotionEvent.ACTION_DOWN, x0, y0)
        if (holdMs > 0) idle(holdMs)
        var last = x0 to y0
        for ((dx, dy) in path) { last = (x0 + dx * d) to (y0 + dy * d); ev(android.view.MotionEvent.ACTION_MOVE, last.first, last.second); idle(16) }
        ev(android.view.MotionEvent.ACTION_UP, last.first, last.second)
        idle(60)
    }

    fun keyOf(type: KeyType) = key(type)
    fun keyLabeled(label: String) = keyboard.layout!!.rows.flatten().first { it.label.equals(label, true) }

    fun tap(word: String) { service.tapSuggestionForTest(word); idle(60) }
}
