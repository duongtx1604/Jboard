package com.jboard.keyboard.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import com.jboard.keyboard.dictionary.Trie
import com.jboard.keyboard.layout.KeyDefinition
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.KeyboardModel
import com.jboard.keyboard.ui.TypingHarness
import com.jboard.keyboard.view.JboardKeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class VerticalNumpadIntegrationTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("jboard_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private inline fun withHarness(
        inputType: Int,
        noinline configure: KeyboardPreferences.() -> Unit = {},
        block: (TypingHarness) -> Unit
    ) {
        val h = TypingHarness(inputType = inputType, configure = configure)
        try {
            block(h)
        } finally {
            h.service.onDestroy()
        }
    }

    private fun TypingHarness.space() {
        val sp = keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.SPACE }
        service.onKey(sp)
        idle(20)
    }

    @Test
    fun numericPhoneAndDatetimeFieldsOpenVerticalTenKeyNumpadWithGuards() {
        val cases = listOf(
            Triple(EditorInfo.TYPE_CLASS_NUMBER, listOf("-", ",", ".", "0"), "1234567890"),
            Triple(EditorInfo.TYPE_CLASS_NUMBER or EditorInfo.TYPE_NUMBER_FLAG_DECIMAL, listOf("-", ",", ".", "0"), "12.5"),
            Triple(EditorInfo.TYPE_CLASS_NUMBER or EditorInfo.TYPE_NUMBER_FLAG_SIGNED, listOf("-", ",", ".", "0"), "-42"),
            Triple(EditorInfo.TYPE_CLASS_NUMBER or EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD, listOf("-", ",", ".", "0"), "123456"),
            Triple(EditorInfo.TYPE_CLASS_PHONE, listOf("-", "*", "#", "0"), "0912-345*6#"),
            Triple(EditorInfo.TYPE_CLASS_DATETIME or EditorInfo.TYPE_DATETIME_VARIATION_DATE, listOf("/", "-", ".", "0"), "29/12/2026"),
            Triple(EditorInfo.TYPE_CLASS_DATETIME or EditorInfo.TYPE_DATETIME_VARIATION_TIME, listOf(":", "-", ".", "0"), "09:30"),
            Triple(EditorInfo.TYPE_CLASS_DATETIME or EditorInfo.TYPE_DATETIME_VARIATION_NORMAL, listOf("/", "-", ":", "0"), "29/12 09:30")
        )

        for ((inputType, expectedLabels, sampleInput) in cases) {
            withHarness(inputType = inputType, configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.QWERTY
                webKeys = false
                doubleSpacePeriodEnabled = true
                predictiveTextEnabled = true
                autoCapitalizationEnabled = false
            }) { h ->
                h.forceCase = true
                assertEquals("inputType=$inputType must open NUMPAD", KeyboardMode.NUMPAD, h.service.currentModeForTest())
                val layout = h.keyboard.layout!!
                assertEquals("inputType=$inputType must have 4 rows", 4, layout.rows.size)
                assertTrue("inputType=$inputType must have 4x4 grid", layout.rows.all { it.size == 4 })
                val labels = layout.rows.flatten().map { it.label }
                assertTrue(
                    "inputType=$inputType missing expected keys $expectedLabels in $labels",
                    expectedLabels.all { it in labels }
                )
                assertTrue(
                    "inputType=$inputType suggestions must stay empty, got ${h.strip.visibleSuggestionsForTest()}",
                    h.strip.visibleSuggestionsForTest().all { it.isEmpty() }
                )

                for (ch in sampleInput) {
                    if (ch == ' ') {
                        h.space()
                    } else {
                        val key = layout.rows.flatten().first { it.label == ch.toString() }
                        h.tapKey(key)
                    }
                }
                h.idle(20)
                assertEquals("inputType=$inputType literal typing", sampleInput, h.text)

                h.space()
                h.space()
                h.idle(20)
                assertFalse("inputType=$inputType double space must not insert '. ', got '${h.text}'", h.text.endsWith(". "))
                if (inputType == EditorInfo.TYPE_CLASS_PHONE) {
                    assertEquals("Phone double space must preserve literal spaces", "0912-345*6#  ", h.text)
                }
            }
        }

        // Manual NUMPAD in a plain text field keeps suggestions empty and suppresses double-space period
        withHarness(inputType = EditorInfo.TYPE_CLASS_TEXT, configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY)
            activeLanguage = LanguageLayout.QWERTY
            doubleSpacePeriodEnabled = true
            predictiveTextEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.service.toggleNumpad()
            h.idle(20)
            assertEquals(KeyboardMode.NUMPAD, h.service.currentModeForTest())
            val layout = h.keyboard.layout!!
            for (ch in "123") {
                val key = layout.rows.flatten().first { it.label == ch.toString() }
                h.tapKey(key)
            }
            h.space()
            h.space()
            h.idle(20)
            assertEquals("Manual NUMPAD double space must keep two spaces", "123  ", h.text)
            assertTrue(
                "Manual NUMPAD suggestions must stay empty, got ${h.strip.visibleSuggestionsForTest()}",
                h.strip.visibleSuggestionsForTest().all { it.isEmpty() }
            )
        }
    }

    @Test
    fun phoneZeroLongPressAndNumpadRenderPlusAccentPopups() {
        // Long-press '0' on Phone pad selects '+' by default and commits '+'
        withHarness(inputType = EditorInfo.TYPE_CLASS_PHONE, configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY)
            activeLanguage = LanguageLayout.QWERTY
            autoCapitalizationEnabled = false
        }) { h ->
            val zeroKey = h.keyboard.layout!!.rows.flatten().first { it.label == "0" }
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, zeroKey.bounds.centerX(), zeroKey.bounds.centerY(), 0)
            h.keyboard.onTouchEvent(down)
            down.recycle()
            h.idle(h.prefs.longPressDelayMs.toLong() + 60L)
            val up = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, zeroKey.bounds.centerX(), zeroKey.bounds.centerY(), 0)
            h.keyboard.onTouchEvent(up)
            up.recycle()
            h.idle(20)
            assertEquals("Holding '0' on phone pad must commit '+'", "+", h.text)
        }

        // Direct JboardKeyboardView rendering, tap emission, and long-press guards
        val view = JboardKeyboardView(appContext, null)
        view.preferences = KeyboardPreferences(appContext).apply { longPressDelayMs = 250 }
        val emittedTexts = mutableListOf<String>()
        var emojiRequests = 0
        var periodMenuRequests = 0
        var lastNonNullAccents: List<String>? = null
        view.actionListener = object : KeyboardActionListener {
            override fun onKey(key: KeyDefinition) {}
            override fun onText(text: String, touchX: Float, touchY: Float) { emittedTexts += text }
            override fun onDelete() {}
            override fun onShiftToggle() {}
            override fun onModeChange(mode: KeyboardMode) {}
            override fun onLanguageSwitch() {}
            override fun onLanguageSelected(language: LanguageLayout) {}
            override fun onOneHandedModeChange(oneHandedMode: OneHandedMode) {}
            override fun onEmojiPickerRequested() { emojiRequests++ }
            override fun onCursorMoved(deltaSteps: Int) {}
            override fun onGlideTypingCompleted(candidates: List<String>) {}
            override fun getDictionaryTrie(): Trie? = null
            override fun onPeriodLongPress(anchor: RectF) { periodMenuRequests++ }
            override fun onAccentBar(items: List<String>?, selectedIndex: Int) {
                if (items != null) lastNonNullAccents = items
            }
        }
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)

        val bmp = Bitmap.createBitmap(1080, 720, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        try {
            for (model in listOf(null, KeyboardModel.CLASSIC, KeyboardModel.ROUNDED)) {
                view.layout = KeyboardLayoutFactory.createLayout(
                    language = LanguageLayout.QWERTY,
                    mode = KeyboardMode.NUMPAD,
                    fieldKind = KeyboardLayoutFactory.FIELD_NUMBER,
                    model = model
                )
                view.draw(canvas)

                view.layout = KeyboardLayoutFactory.createLayout(
                    language = LanguageLayout.QWERTY,
                    mode = KeyboardMode.NUMPAD,
                    fieldKind = KeyboardLayoutFactory.FIELD_PHONE,
                    model = model
                )
                view.draw(canvas)
            }
        } finally {
            bmp.recycle()
        }

        // Verify tapping '-', ',', '.', '0' on FIELD_NUMBER emits verbatim characters
        val roundedNumberLayout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.NUMPAD,
            fieldKind = KeyboardLayoutFactory.FIELD_NUMBER,
            model = KeyboardModel.ROUNDED
        )
        view.layout = roundedNumberLayout
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)

        fun tap(k: KeyDefinition) {
            val t = SystemClock.uptimeMillis()
            val d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, k.bounds.centerX(), k.bounds.centerY(), 0)
            view.onTouchEvent(d)
            d.recycle()
            val u = MotionEvent.obtain(t, t + 40L, MotionEvent.ACTION_UP, k.bounds.centerX(), k.bounds.centerY(), 0)
            view.onTouchEvent(u)
            u.recycle()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30))
        }

        fun hold(k: KeyDefinition) {
            val t = SystemClock.uptimeMillis()
            val d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, k.bounds.centerX(), k.bounds.centerY(), 0)
            view.onTouchEvent(d)
            d.recycle()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
            val u = MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, k.bounds.centerX(), k.bounds.centerY(), 0)
            view.onTouchEvent(u)
            u.recycle()
        }

        val numKeys = roundedNumberLayout.rows.flatten().associateBy { it.label }
        for (sym in listOf("-", ",", ".", "0")) {
            tap(numKeys.getValue(sym))
        }
        assertEquals(listOf("-", ",", ".", "0"), emittedTexts)

        lastNonNullAccents = null
        hold(numKeys.getValue(","))
        assertEquals("Holding ',' on numpad must NOT open emoji picker", 0, emojiRequests)
        assertTrue("Holding ',' on numpad must open numeric accents", lastNonNullAccents?.contains("+") == true)

        lastNonNullAccents = null
        hold(numKeys.getValue("."))
        assertEquals("Holding '.' on numpad must NOT open period context menu", 0, periodMenuRequests)
        assertTrue("Holding '.' on numpad must open numeric accents", lastNonNullAccents?.contains(":") == true)
    }
}
