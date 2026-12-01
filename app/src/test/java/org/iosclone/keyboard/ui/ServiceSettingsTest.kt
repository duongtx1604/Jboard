package org.iosclone.keyboard.ui

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.OneHandedMode
import org.iosclone.keyboard.service.IOSInputMethodService
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.AppearanceStore
import org.iosclone.keyboard.view.IOSKeyboardView
import org.iosclone.keyboard.view.SuggestionStripView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Runs the real input method service, shows its keyboard in a window and changes the
 * settings like the Settings app does (while the keyboard is open, and between uses).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class ServiceSettingsTest {
    private lateinit var service: IOSInputMethodService
    private lateinit var prefs: KeyboardPreferences
    private lateinit var root: View
    private val d get() = root.resources.displayMetrics.density

    @Before fun setUp() {
        service = Robolectric.setupService(IOSInputMethodService::class.java)
        prefs = KeyboardPreferences(service)
        root = service.onCreateInputView()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(FrameLayout(activity).apply {
            addView(root, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        })
        service.onStartInputView(EditorInfo(), false)
        settle()
    }

    private fun settle() {
        repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300)) }
        val w = (393 * d).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, w, root.measuredHeight)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun <T : View> findOf(cls: Class<T>, v: View = root): T? {
        if (cls.isInstance(v)) return cls.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) findOf(cls, v.getChildAt(i))?.let { return it }
        return null
    }
    private inline fun <reified T : View> find(): T? = findOf(T::class.java)

    private val kb get() = find<IOSKeyboardView>()!!

    /** Change a setting while the keyboard is showing (Settings preview / split screen). */
    private fun liveChange(block: () -> Unit) { block(); settle() }

    /** Change a setting, then open the keyboard again (the usual case). */
    private fun reopenChange(block: () -> Unit) {
        service.onFinishInputView(true)
        block()
        service.onStartInputView(EditorInfo(), false)
        settle()
    }

    @Test fun keyboardHeightApplies() {
        val h0 = kb.measuredHeight
        reopenChange { prefs.keyboardHeightFactor = 1.3f }
        val h1 = kb.measuredHeight
        assertTrue("taller: $h0 -> $h1", h1 > h0 + 30 * d)
        liveChange { prefs.keyboardHeightFactor = 0.8f }
        assertTrue("shorter live: ${kb.measuredHeight}", kb.measuredHeight < h0 - 20 * d)
        // key rows really change size, not just the view
        val rowH = kb.layout!!.rows[0][0].bounds.height()
        liveChange { prefs.keyboardHeightFactor = 1.2f }
        assertTrue(kb.layout!!.rows[0][0].bounds.height() > rowH * 1.3f)
    }

    @Test fun bottomOffsetApplies() {
        val h0 = kb.measuredHeight
        val bottomRow0 = kb.layout!!.rows.last()[0].bounds.bottom
        reopenChange { prefs.bottomSpacingDp = 30 }
        assertEquals((h0 + 30 * d).toDouble(), kb.measuredHeight.toDouble(), 2.0)
        assertEquals("keys keep their place relative to the top", bottomRow0, kb.layout!!.rows.last()[0].bounds.bottom, 2f)
    }

    @Test fun widthAndPositionApply() {
        reopenChange { prefs.keyboardWidthPercent = 70; prefs.keyboardHorizontalBias = -100 }
        val keys = kb.layout!!.rows.flatten()
        assertTrue(keys.maxOf { it.bounds.right } < kb.width * 0.72f)
        liveChange { prefs.keyboardHorizontalBias = 100 }
        assertTrue(kb.layout!!.rows.flatten().minOf { it.bounds.left } > kb.width * 0.28f)
        liveChange { prefs.keyboardWidthPercent = 100 }
        assertTrue(kb.layout!!.rows.flatten().maxOf { it.bounds.right } > kb.width * 0.97f)
    }

    @Test fun oneHandedApplies() {
        reopenChange { prefs.oneHandedMode = OneHandedMode.RIGHT_DOCKED }
        assertEquals(OneHandedMode.RIGHT_DOCKED, kb.layout!!.oneHandedMode)
        assertTrue(kb.layout!!.rows.flatten().minOf { it.bounds.left } > kb.width * 0.14f)
    }

    @Test fun rowAndKeyTogglesApply() {
        reopenChange { prefs.showNumberRow = true; prefs.showPeriodKey = true }
        assertEquals(5, kb.layout!!.rows.size)
        assertTrue(kb.layout!!.rows.last().any { it.label == "." })
        reopenChange { prefs.dictationEnabled = false }
        assertTrue(kb.layout!!.dictationButtonBounds.isEmpty)
        reopenChange { prefs.enabledLanguages = listOf(org.iosclone.keyboard.layout.LanguageLayout.QWERTY, org.iosclone.keyboard.layout.LanguageLayout.SPANISH) }
        assertEquals(KeyType.GLOBE, kb.layout!!.barLeftKey)
        assertTrue(kb.layout!!.rows.last().any { it.keyType == KeyType.EMOJI })
    }

    @Test fun predictionBarButtonsApply() {
        reopenChange { prefs.showClipboardButton = false; prefs.writingToolsEnabled = false }
        val strip = find<SuggestionStripView>()!!
        assertTrue(!strip.showClipboardButton && !strip.showOrb)
    }

    @Test fun liquidGlassAndThemeApply() {
        val store = AppearanceStore(service)
        val glassBg = kb.currentTheme.keyboardBackground
        reopenChange { store.save(AppearanceConfig(glassBackground = false)) }
        assertTrue("solid when glass is off", kb.currentTheme.keyboardBackground != glassBg)
        liveChange { store.save(AppearanceConfig(customEnabled = true, preset = org.iosclone.keyboard.theme.ThemePreset.SUNSET)) }
        assertTrue(kb.currentTheme.keyBackground != org.iosclone.keyboard.theme.ThemeColors.Light.keyBackground)
    }

    /** Xiaomi HyperOS keeps the IME window full-screen: blur would cover the whole app. */
    @Test fun windowBlurNeverCoversTheWholeScreen() {
        service.crossWindowBlurForTest = true
        AppearanceStore(service).save(AppearanceConfig(glassBackground = true, glassBlur = true))
        settle()
        val kbH = (300 * d).toInt()
        // Not verified yet: no blur until the window size is known.
        assertTrue(!service.isWindowBlurActive())
        // Keyboard-sized window (plus a navigation bar): blur on.
        service.checkBlurWindowSize(kbH + (48 * d).toInt(), kbH)
        assertTrue(service.isWindowBlurActive())

        // Another device whose window is the whole screen: blur off, and stays off.
        val other = Robolectric.setupService(IOSInputMethodService::class.java)
        other.crossWindowBlurForTest = true
        other.onCreateInputView()
        other.checkBlurWindowSize((852 * d).toInt(), kbH)
        assertTrue(!other.isWindowBlurActive())
        other.checkBlurWindowSize(kbH, kbH)
        assertTrue(!other.isWindowBlurActive())
    }

    @Test fun blurFitsOnlyKeyboardSizedWindows() {
        assertTrue(IOSInputMethodService.blurFitsWindow(1100, 1000, 3f))
        assertTrue(!IOSInputMethodService.blurFitsWindow(2400, 1000, 3f))
    }
}
