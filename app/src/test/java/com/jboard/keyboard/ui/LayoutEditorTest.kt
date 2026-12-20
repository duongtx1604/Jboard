package com.jboard.keyboard.ui

import android.content.Context
import android.view.MotionEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.LayoutPresets
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ui.JboardSettingsScreen
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.view.JboardKeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 1.6.0 Layout Editor: drag letters to swap them, ready-made layouts, the keyboard follows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class LayoutEditorTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before fun clean() {
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        com.jboard.keyboard.i18n.I18n.load(ctx, "en")
    }

    @Test fun dragOnPreview_swapsTwoLetters() {
        val kv = JboardKeyboardView(ctx).apply {
            previewMode = true
            preferences = KeyboardPreferences(ctx)
            layout = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE)
        }
        var swapped: Pair<String, String>? = null
        kv.onKeySwap = { a, b -> swapped = a.label to b.label }
        val w = (393 * ctx.resources.displayMetrics.density).toInt()
        kv.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED))
        kv.layout(0, 0, w, kv.measuredHeight)
        val keys = kv.layout!!.rows.flatten()
        val q = keys.first { it.label == "q" }.bounds; val m = keys.first { it.label == "m" }.bounds
        kv.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, q.centerX(), q.centerY(), 0))
        assertEquals("q", kv.dragForTest.first)
        kv.dispatchTouchEvent(MotionEvent.obtain(0, 40, MotionEvent.ACTION_MOVE, (q.centerX() + m.centerX()) / 2, (q.centerY() + m.centerY()) / 2, 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(0, 80, MotionEvent.ACTION_MOVE, m.centerX(), m.centerY(), 0))
        assertEquals("m", kv.dragForTest.second)
        kv.draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(w, kv.measuredHeight, android.graphics.Bitmap.Config.ARGB_8888)))
        kv.dispatchTouchEvent(MotionEvent.obtain(0, 120, MotionEvent.ACTION_UP, m.centerX(), m.centerY(), 0))
        assertEquals("q" to "m", swapped)
        assertNull("drag over", kv.dragForTest.first)
        // Dropping back on itself, or on a non-letter, does nothing.
        swapped = null
        val shift = keys.first { it.label == "⇧" }.bounds
        kv.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, q.centerX(), q.centerY(), 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(0, 50, MotionEvent.ACTION_MOVE, shift.centerX(), shift.centerY(), 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(0, 90, MotionEvent.ACTION_UP, shift.centerX(), shift.centerY(), 0))
        assertNull(swapped)
    }

    @Test fun arrangementRules() {
        val en = LanguageLayout.QWERTY
        assertTrue(KeyboardLayoutFactory.isValidArrangement(en, LayoutPresets.swap(KeyboardLayoutFactory.baseLetterRows(en), 'q', 'm')))
        assertFalse("a letter lost", KeyboardLayoutFactory.isValidArrangement(en, listOf("qwertyuiop", "asdfghjkl", "zxcvbn")))
        assertFalse("a letter twice", KeyboardLayoutFactory.isValidArrangement(en, listOf("qwertyuiop", "asdfghjkl", "zxcvbnq")))
        for (p in LayoutPresets.forLanguage(en)) p.rows?.let { assertTrue(p.name, KeyboardLayoutFactory.isValidArrangement(en, it)) }
        assertTrue(LayoutPresets.forLanguage(en).map { it.name }.containsAll(listOf("Standard", "Colemak", "Dvorak", "Workman", "AZERTY")))
        assertFalse("English QWERTY preset is the standard", LayoutPresets.forLanguage(en).any { it.name == "QWERTY" })
        // A broken saved value never breaks the keyboard: standard rows are used.
        val l = KeyboardLayoutFactory.createLayout(en, KeyboardMode.LOWERCASE, customRows = listOf("abc"))
        assertEquals("q", l.rows[0][0].label)
        assertFalse("Korean has a Shift layer", KeyboardLayoutFactory.isEditable(LanguageLayout.KOREAN))
    }

    @Test fun keyboardTypesFromTheNewPlaces_andUppercaseFollows() {
        KeyboardPreferences(ctx).setCustomLetterRows(LanguageLayout.QWERTY, LayoutPresets.forLanguage(LanguageLayout.QWERTY).first { it.name == "Colemak" }.rows)
        val h = TypingHarness {}
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val row0 = h.keyboard.layout!!.rows[0].map { it.label }
        assertEquals("qwfpgjluy".map { it.toString() }, row0)
        // Tap the third key of the top row (where 'e' is on QWERTY): Colemak types 'f'.
        h.tapKey(h.keyboard.layout!!.rows[0][2]); h.idle(100)
        assertTrue(h.text, h.text.endsWith("f"))
        h.service.onModeChange(KeyboardMode.UPPERCASE); h.settle()
        assertEquals("F", h.keyboard.layout!!.rows[0][2].label)
        // Typing real words still autocorrects with the new layout (touches are on the real keys).
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        h.tapType(" hello "); h.idle(200)
        assertTrue(h.text, h.text.endsWith("hello "))
    }

    @Test fun settings_layoutEditor_presetAndReset() {
        val prefs = KeyboardPreferences(ctx)
        compose.setContent { IOSSettingsTheme { JboardSettingsScreen(prefs) } }
        compose.waitForIdle()
        // Settings v3 (2.3.0): Layout Editor lives in the "Keys, Symbols & Custom Layouts" studio.
        compose.inTabs("Keys, Symbols & Custom Layouts").scrollAndTap(); compose.waitForIdle()
        compose.onNodeWithText("Layout Editor").scrollAndTap()
        compose.waitForIdle()
        compose.onNodeWithTag("layoutPreview").assertExists()
        compose.onNodeWithTag("chip_Dvorak").performScrollTo().performClick(); compose.waitForIdle()
        assertEquals(listOf("pyfgcrl", "aoeuidhtns", "qjkxbmwvz"), prefs.customLetterRows(LanguageLayout.QWERTY))
        compose.onNodeWithTag("chip_Standard").performScrollTo().performClick(); compose.waitForIdle()
        assertNull("Standard = nothing saved", prefs.customLetterRows(LanguageLayout.QWERTY))
        compose.onNodeWithTag("chip_Colemak").performScrollTo().performClick(); compose.waitForIdle()
        compose.onNodeWithText("Reset").performClick(); compose.waitForIdle()
        assertNull(prefs.customLetterRows(LanguageLayout.QWERTY))
        // The studio behind has its own Done: tap the one on the sheet on top (last in the tree).
        compose.onAllNodesWithText("Done").onLast().performClick(); compose.waitForIdle()
        compose.onNodeWithTag("layoutPreview").assertDoesNotExist()
    }
}
