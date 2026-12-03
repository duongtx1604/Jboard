package org.iosclone.keyboard.ui

import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.layout.KeyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Bug (video, 1.5.8): after Return made a new line the prediction bar stayed empty. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class ReturnPredictionTest {
    @Before fun clean() {
        RuntimeEnvironment.getApplication().getSharedPreferences("ios_keyboard_prefs", 0).edit().clear().commit()
    }

    @Test fun newLine_showsSentenceStartPredictions() {
        val h = TypingHarness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES)
        h.reportSelectionChanges()
        val empty = h.suggestions
        assertTrue("empty field predicts: $empty", empty.any { it.isNotBlank() })
        h.tapType("Hi there"); h.idle(200)
        repeat(3) { n ->
            h.tapKey(h.keyOf(KeyType.RETURN)); h.idle(300)
            assertTrue("newline ${n + 1}: '${h.text}'", h.text.endsWith("\n"))
            assertTrue("bar empty after Return ${n + 1}: ${h.suggestions}", h.suggestions.any { it.isNotBlank() })
        }
        // And the first letter on the new line is a capital.
        h.tapType("o"); h.idle(100)
        assertEquals('O', h.text.last())
    }
}

/** Bug (video, 1.5.8): a dark shade flashed over the glass keyboard on every Return (backdrop blur). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class ReturnNoFlickerTest {
    @Before fun clean() {
        RuntimeEnvironment.getApplication().getSharedPreferences("ios_keyboard_prefs", 0).edit().clear().commit()
    }

    @Test fun returnAndRelayout_keepBlurAndGlassSteady() {
        val h = TypingHarness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES)
        h.reportSelectionChanges()
        val s = h.service
        s.crossWindowBlurForTest = true
        s.backdropTokenForTest = android.os.Binder(); s.inputViewShownForTest = true
        org.iosclone.keyboard.theme.AppearanceStore(s).save(org.iosclone.keyboard.theme.AppearanceConfig(glassBackground = true, glassBlur = true))
        h.idle(300); h.settle()
        val d = h.root.resources.displayMetrics.density
        s.checkBlurWindowSize((852 * d).toInt(), (300 * d).toInt(), wrapRequested = true) // HyperOS-style window
        h.idle(300); h.settle()
        assertEquals("backdrop", s.blurModeForTest())
        val (showing, created) = s.backdropForTest()
        assertTrue("backdrop shows", showing)
        val fill = s.panelFillForTest()
        repeat(4) {
            h.tapType("Hi"); h.idle(100)
            h.tapKey(h.keyOf(KeyType.RETURN)); h.idle(16)
            // A half-laid-out frame (the app resizing its text box), then the real layout.
            val panel = IOSInputMethodServiceAccess.rootLayout(s)
            panel.layout(panel.left, panel.top, panel.right, panel.top); h.idle(16)
            assertEquals("glass colour changed mid-layout", fill, s.panelFillForTest())
            h.settle(); h.idle(100)
            val (on, made) = s.backdropForTest()
            assertTrue("blur dropped after Return ${it + 1}", on)
            assertEquals("blur window rebuilt after Return ${it + 1}", created, made)
            assertEquals("glass colour changed after Return ${it + 1}", fill, s.panelFillForTest())
        }
    }
}

object IOSInputMethodServiceAccess {
    fun rootLayout(s: org.iosclone.keyboard.service.IOSInputMethodService): android.view.View =
        org.iosclone.keyboard.service.IOSInputMethodService::class.java.getDeclaredField("rootLayout")
            .apply { isAccessible = true }.get(s) as android.view.View
}
