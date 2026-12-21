package com.jboard.keyboard.ui

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.service.JboardInputMethodService
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.AppearanceStore
import com.jboard.keyboard.view.JboardKeyboardView
import com.jboard.keyboard.view.SuggestionStripView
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
    private lateinit var service: JboardInputMethodService
    private lateinit var prefs: KeyboardPreferences
    private lateinit var root: View
    private val d get() = root.resources.displayMetrics.density

    @Before fun setUp() {
        service = Robolectric.setupService(JboardInputMethodService::class.java)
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

    private val kb get() = find<JboardKeyboardView>()!!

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
        liveChange { prefs.oneHandedMode = OneHandedMode.RIGHT_DOCKED }
        assertEquals(OneHandedMode.RIGHT_DOCKED, kb.layout!!.oneHandedMode)
        assertTrue(kb.layout!!.rows.flatten().minOf { it.bounds.left } > kb.width * 0.14f)
    }

    @Test fun rowAndKeyTogglesApply() {
        liveChange { prefs.showNumberRow = true; prefs.showPeriodKey = true }
        assertEquals(5, kb.layout!!.rows.size)
        assertTrue(kb.layout!!.rows.last().any { it.label == "." })
        liveChange { prefs.dictationEnabled = false }
        assertTrue(kb.layout!!.dictationButtonBounds.isEmpty)
        liveChange { prefs.enabledLanguages = listOf(com.jboard.keyboard.layout.LanguageLayout.QWERTY, com.jboard.keyboard.layout.LanguageLayout.SPANISH) }
        assertEquals(KeyType.GLOBE, kb.layout!!.barLeftKey)
        assertTrue(kb.layout!!.rows.last().any { it.keyType == KeyType.EMOJI })
    }

    @Test fun predictionBarButtonsApply() {
        liveChange { prefs.showClipboardButton = false; prefs.writingToolsEnabled = false }
        val strip = find<SuggestionStripView>()!!
        assertTrue(!strip.showClipboardButton && !strip.showOrb)
    }

    @Test fun liquidGlassAndThemeApply() {
        val store = AppearanceStore(service)
        val glassBg = kb.currentTheme.keyboardBackground
        reopenChange { store.save(AppearanceConfig(glassBackground = false)) }
        assertTrue("solid when glass is off", kb.currentTheme.keyboardBackground != glassBg)
        liveChange { store.save(AppearanceConfig(customEnabled = true, preset = com.jboard.keyboard.theme.ThemePreset.SUNSET)) }
        assertTrue(kb.currentTheme.keyBackground != com.jboard.keyboard.theme.ThemeColors.Light.keyBackground)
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
        service.checkBlurWindowSize(kbH + (48 * d).toInt(), kbH, wrapRequested = true)
        assertTrue(service.isWindowBlurActive())

        // Another device whose window is the whole screen: blur off, and stays off.
        val other = Robolectric.setupService(JboardInputMethodService::class.java)
        other.crossWindowBlurForTest = true
        other.onCreateInputView()
        other.checkBlurWindowSize((852 * d).toInt(), kbH, wrapRequested = true)
        assertTrue(!other.isWindowBlurActive())
        other.checkBlurWindowSize(kbH, kbH, wrapRequested = true)
        assertTrue(!other.isWindowBlurActive())
    }

    @Test fun blurFitsOnlyKeyboardSizedWindows() {
        assertTrue(JboardInputMethodService.blurFitsWindow(1100, 1000, 3f))
        assertTrue(!JboardInputMethodService.blurFitsWindow(2400, 1000, 3f))
    }

    /** Reddit/HyperOS: the Transparency slider must visibly change the glass even without blur. */
    @Test fun transparencySliderAppliesLiveWithoutBlur() {
        service.crossWindowBlurForTest = false
        val store = AppearanceStore(service)
        liveChange { store.save(AppearanceConfig(glassBackground = true, glassTransparency = 0.1f)) }
        val opaque = com.jboard.keyboard.theme.ColorMath.alpha(service.panelFillForTest())
        liveChange { store.save(AppearanceConfig(glassBackground = true, glassTransparency = 0.9f)) }
        val clear = com.jboard.keyboard.theme.ColorMath.alpha(service.panelFillForTest())
        assertTrue("alpha at 10% = $opaque, at 90% = $clear", opaque - clear > 80)
        assertEquals("none", service.blurModeForTest())
        // Default stays as frosted as before.
        assertTrue(JboardInputMethodService.frostedAlpha(0.45f) in 0xD0..0xE0)
    }

    /**
     * S24 / Reddit: "blur is just transparency". Blur allowed by Android but not running
     * yet (window not measured) must keep the glass frosted, never ~clear; and with no blur
     * at all even 100% Transparency can't make sharp text behind readable.
     */
    @Test fun glassIsNeverClearWithoutARealBlur() {
        service.crossWindowBlurForTest = true
        liveChange { AppearanceStore(service).save(AppearanceConfig(glassBackground = true, glassBlur = true, glassTransparency = 1f)) }
        assertTrue(!service.isWindowBlurActive())
        assertEquals(JboardInputMethodService.BlurStatus.WAITING, service.blurStatus())
        val waiting = com.jboard.keyboard.theme.ColorMath.alpha(service.panelFillForTest())
        assertTrue("panel alpha while blur isn't running: $waiting", waiting >= 0x94)
        // Once the window is measured keyboard-sized, the blur runs and the glass may clear up.
        val kbH = (300 * d).toInt()
        service.checkBlurWindowSize(kbH + (48 * d).toInt(), kbH, wrapRequested = true); settle()
        assertEquals(JboardInputMethodService.BlurStatus.WORKING, service.blurStatus())
        val blurred = com.jboard.keyboard.theme.ColorMath.alpha(service.panelFillForTest())
        assertTrue("with blur: $blurred (never invisible)", blurred < waiting && blurred >= 0x3C)
        // Android switches blur off (Power Saving …): frosted again, and Settings says why.
        service.crossWindowBlurForTest = false
        liveChange { AppearanceStore(service).save(AppearanceConfig(glassBackground = true, glassBlur = true, glassTransparency = 0.99f)) }
        assertEquals(JboardInputMethodService.BlurStatus.OFF_BY_ANDROID, service.blurStatus())
        assertTrue(com.jboard.keyboard.theme.ColorMath.alpha(service.panelFillForTest()) >= 0x94)
    }

    /** Phones that keep the keyboard window full-screen get the keyboard-sized backdrop blur. */
    @Test fun fullScreenWindowPhonesUseBackdropBlur() {
        service.crossWindowBlurForTest = true
        liveChange { AppearanceStore(service).save(AppearanceConfig(glassBackground = true, glassBlur = true)) }
        assertEquals("window", service.blurModeForTest())
        service.checkBlurWindowSize((852 * d).toInt(), (300 * d).toInt(), wrapRequested = true) // a HyperOS-style full-screen window
        settle()
        assertEquals("backdrop", service.blurModeForTest())
        assertTrue(!service.isWindowBlurActive())
        // Turning blur off in Settings turns the backdrop off too.
        liveChange { AppearanceStore(service).save(AppearanceConfig(glassBackground = true, glassBlur = false)) }
        assertEquals("none", service.blurModeForTest())
    }

    @Test fun predictionToggleAppliesLive() {
        liveChange { prefs.predictiveTextEnabled = false }
        val strip = find<SuggestionStripView>()!!
        assertTrue(strip.visibleSuggestionsForTest().all { it.isBlank() })
    }

    /** Reddit request: hide the mic key; emoji key inside the keyboard, applied live. */
    @Test fun micKeyAndEmojiInRowApplyLive() {
        // The mic lives in the Top Bar (Left 1) since 52dce65; the bar under the keys has none.
        val strip = find<SuggestionStripView>()!!
        assertTrue(com.jboard.keyboard.settings.TopBarSlotCatalog.ACTION_DICTATION in strip.topBarSlotsForTest())
        assertTrue(kb.layout!!.dictationButtonBounds.isEmpty)
        liveChange { prefs.showMicKey = false }
        assertTrue(com.jboard.keyboard.settings.TopBarSlotCatalog.ACTION_DICTATION !in strip.topBarSlotsForTest())
        val tall = kb.height
        liveChange { prefs.emojiKeyInRow = true }
        assertTrue(kb.layout!!.rows.last().any { it.keyType == KeyType.EMOJI })
        // Emoji moved into the row: the globe keeps the corner under the keys.
        assertEquals(KeyType.GLOBE, kb.layout!!.barLeftKey)
        assertTrue("bar keeps the globe: ${kb.height} vs $tall", kb.height == tall)
        // No bar at all: Keys Below the Keyboard off (the globe joins the row).
        liveChange { prefs.keysBelowKeyboard = false }
        assertTrue("bar collapses: ${kb.height} vs $tall", kb.height < tall - 20 * d)
        liveChange { prefs.keysBelowKeyboard = true }
        liveChange { prefs.emojiKeyInRow = false; prefs.showMicKey = true }
        assertEquals(KeyType.EMOJI, kb.layout!!.barLeftKey)
        assertTrue(com.jboard.keyboard.settings.TopBarSlotCatalog.ACTION_DICTATION in strip.topBarSlotsForTest())
        // Settings › Bottom Bar Buttons can put the mic under the keys too.
        liveChange { prefs.bottomBarSlots = listOf(com.jboard.keyboard.settings.BottomBarSlotCatalog.ACTION_AUTO, com.jboard.keyboard.settings.TopBarSlotCatalog.ACTION_DICTATION) }
        assertTrue(!kb.layout!!.dictationButtonBounds.isEmpty)
    }

    /** Fake on-device translator: "upper-cases" text, optionally slow to "download". */
    private class FakeTranslator(var downloadMs: Long = 0) : com.jboard.keyboard.translate.KeyboardTranslator {
        var prepared = mutableListOf<String>()
        override suspend fun prepare(from: String, to: String) { kotlinx.coroutines.delay(downloadMs); prepared += "$from>$to" }
        override suspend fun translate(text: String, from: String, to: String) = "[$to] " + text.uppercase()
    }

    @Test fun translateIsHiddenUntilUsedAndTranslatesLive() {
        val fake = FakeTranslator()
        service.translator = fake
        liveChange { prefs.translationEnabled = true; prefs.translationTargetLang = "es" }
        // Nothing changes on the keyboard until Translate is opened.
        assertTrue(service.translatePanelForTest() == null || service.translatePanelForTest()!!.visibility != View.VISIBLE)
        val stripBefore = find<SuggestionStripView>()!!
        assertEquals(View.VISIBLE, stripBefore.visibility)

        service.startTranslate(); settle()
        val panel = service.translatePanelForTest()!!
        assertEquals(View.VISIBLE, panel.visibility)
        assertEquals(View.GONE, stripBefore.visibility)
        assertEquals(listOf("en>es"), fake.prepared)
        for (c in "hello") service.onText(c.toString(), -1f, -1f)
        service.onKey(kb.layout!!.rows.flatten().first { it.keyType == KeyType.SPACE })
        for (c in "there") service.onText(c.toString(), -1f, -1f)
        settle()
        assertEquals("hello there", panel.sourceText)
        assertEquals("[es] HELLO THERE", panel.translationText)
        service.onDelete(); settle()
        assertEquals("hello ther", panel.sourceText)
        assertEquals("insert", kb.layout!!.returnKeyLabel)

        service.endTranslate(); settle()
        assertEquals(View.GONE, panel.visibility)
        assertEquals(View.VISIBLE, stripBefore.visibility)
    }

    @Test fun translateShowsDownloadingThenWorks() {
        val fake = FakeTranslator(downloadMs = 2_000)
        service.translator = fake
        liveChange { prefs.translationEnabled = true; prefs.translationTargetLang = "de" }
        service.startTranslate()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        val texts = ArrayList<String>()
        fun collect(v: View) { if (v is android.widget.TextView) texts += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i)) }
        collect(service.translatePanelForTest()!!)
        assertTrue(texts.toString(), texts.any { it.startsWith("Downloading German") })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_000))
        for (c in "hi") service.onText(c.toString(), -1f, -1f)
        settle()
        assertEquals("[de] HI", service.translatePanelForTest()!!.translationText)
    }

    @Test fun turningTranslateOffClosesIt() {
        service.translator = FakeTranslator()
        liveChange { prefs.translationEnabled = true }
        service.startTranslate(); settle()
        assertTrue(service.isTranslateActive())
        liveChange { prefs.translationEnabled = false }
        assertTrue(!service.isTranslateActive())
    }

    /** The 1.5.4 bug: a measurement of the old full-height window must not switch blur off. */
    @Test fun earlyFullHeightMeasurementDoesNotKillBlur() {
        service.crossWindowBlurForTest = true
        liveChange { AppearanceStore(service).save(AppearanceConfig(glassBackground = true, glassBlur = true)) }
        val kbH = (300 * d).toInt()
        service.checkBlurWindowSize((852 * d).toInt(), kbH, wrapRequested = false) // before the window shrank
        assertEquals("window", service.blurModeForTest())
        service.checkBlurWindowSize(kbH + (40 * d).toInt(), kbH, wrapRequested = true)
        assertTrue(service.isWindowBlurActive())
        // A flag stored by 1.5.4 is ignored.
        service.getSharedPreferences("keyboard_runtime", android.content.Context.MODE_PRIVATE).edit().putBoolean("window_blur_unsupported", true).commit()
        val fresh = Robolectric.setupService(JboardInputMethodService::class.java)
        fresh.crossWindowBlurForTest = true
        fresh.onCreateInputView()
        assertEquals("window", fresh.blurModeForTest())
    }

    /** Reddit: "frequently used emoji doesn't show up". */
    @Test fun frequentlyUsedEmojiShowUp() {
        service.onEmojiPickerRequested(); settle()
        val picker = find<com.jboard.keyboard.view.EmojiPickerView>()!!
        assertTrue(picker.frequentlyUsedForTest().isEmpty())
        fun use(e: String) { picker.onRecentsChanged!!(listOf(e)); picker.onEmojiSelected?.invoke(e) }
        use("🙏"); repeat(3) { use("😂") }; use("🔥")
        service.onKey(kb.layout?.rows?.flatten()?.firstOrNull() ?: return) // back to letters is fine either way
        service.onEmojiPickerRequested(); settle()
        val shown = picker.frequentlyUsedForTest()
        assertEquals("😂", shown.first())
        assertTrue(shown.containsAll(listOf("🙏", "🔥")))
        // Kept across restarts.
        assertEquals("😂", KeyboardPreferences(service).recentEmojis.first())
    }
}
