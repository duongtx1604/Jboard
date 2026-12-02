package org.iosclone.keyboard.ui

import android.view.MotionEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.service.FloatHandleView
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Settings screen used the way a person does: scroll to a row, tap it, pick from the
 * sheet. Each tap must change the setting the keyboard reads. (Own Android 15 sandbox,
 * like DialogFitTest, so other Compose tests can't leave state behind.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsTapTest {
    @get:Rule val compose = createComposeRule()
    private val ctx get() = org.robolectric.RuntimeEnvironment.getApplication()
    private lateinit var prefs: KeyboardPreferences

    private fun open() {
        ctx.getSharedPreferences("ios_keyboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KeyboardPreferences(ctx)
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
        compose.setContent { IOSSettingsTheme { IOSSettingsScreen(prefs) } }
        compose.waitForIdle()
    }

    private fun tap(text: String, substring: Boolean = false) {
        compose.onNodeWithText(text, substring = substring).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @After fun english() { org.iosclone.keyboard.i18n.I18n.load(ctx, "en") }

    @Test fun everyNewToggleFlipsItsSetting() {
        open()
        val toggles: List<Pair<String, () -> Boolean>> = listOf(
            "Comma Key (,) Near Spacebar" to { prefs.showCommaKey },
            "Period Key (.) Near Spacebar" to { prefs.showPeriodKey },
            "Floating Keyboard" to { prefs.floatingKeyboard },
            "Show Swipe Trail" to { prefs.showGlideTrail },
            "Multilingual Typing" to { prefs.multilingualTyping },
            "Swipe Left on ⌫ to Delete Words" to { prefs.swipeToDeleteWords },
            "Keys Below the Keyboard" to { prefs.keysBelowKeyboard },
        )
        for ((title, read) in toggles) {
            val before = read()
            tap(title)
            assertEquals("$title flips", !before, read())
            tap(title)
            assertEquals("$title flips back", before, read())
        }
    }

    @Test fun appLanguageChangesTheAppAndTheKeyboard() {
        open()
        tap("App Language", substring = true)
        tap("Français")
        assertEquals("fr", prefs.appLanguage)
        assertEquals("fr", org.iosclone.keyboard.i18n.I18n.current)
        assertEquals(LanguageLayout.AZERTY, prefs.activeLanguage)
        // The screen is French now.
        compose.onNodeWithText("Langue de l'app", substring = true).assertExists()
        compose.onNodeWithText("Clavier flottant").performScrollTo()
    }

    @Test fun pickingAnAiServiceFillsItIn() {
        open()
        tap("AI Service")
        tap("Groq")
        assertEquals("custom", prefs.aiProvider)
        assertEquals("groq", prefs.aiPreset)
        assertEquals("https://api.groq.com/openai/v1", prefs.customAiBaseUrl)
        assertTrue(prefs.customAiModel.isNotBlank())
        compose.onNodeWithText("Server Address").performScrollTo()
        compose.onNodeWithText("API Key").performScrollTo()
        // Back to Gemini.
        tap("AI Service")
        tap("Google Gemini")
        assertEquals("gemini", prefs.aiProvider)
    }

    @Test fun soundVibrationAndAnimationPickers() {
        open()
        tap("Sound")
        tap("Typewriter")
        assertEquals("typewriter", prefs.soundPack)
        tap("Vibration Pattern")
        tap("Double Tap")
        assertEquals("double", prefs.hapticPattern)
        tap("Typing Animation")
        tap("Bounce")
        assertEquals("bounce", prefs.keyPressAnimation)
        tap("Blue Accents")
        assertTrue(prefs.blueAccents)
    }

    @Test fun resetKeyboardDictionaryWipesLearnedWords() {
        val db = org.iosclone.keyboard.dictionary.UserDictionaryDb.getInstance(ctx)
        repeat(4) { db.insertOrIncrementWord("zorblax", "QWERTY") }
        assertTrue(db.learnedWordCount() > 0)
        open()
        tap("Reset Keyboard Dictionary")
        compose.onNodeWithText("Reset Dictionary").performClick()
        compose.waitForIdle()
        assertEquals(0, db.learnedWordCount())
    }
}

/** The keyboard used with real touches: finger down, move, up on the actual views. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class KeyboardTouchTest {
    private fun <T> find(v: android.view.View, cls: Class<T>): T? {
        if (cls.isInstance(v)) return cls.cast(v)
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), cls)?.let { return it }
        return null
    }

    @Test fun commaKeyTogglesLiveAndTypes() {
        val h = TypingHarness()
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        assertTrue(h.keyboard.layout!!.rows.flatten().none { it.label == "," })
        h.prefs.showCommaKey = true; h.idle(300); h.settle()
        val comma = h.keyboard.layout!!.rows.last().first { it.label == "," }
        h.forceCase = true
        h.tapType("hi")
        h.tapKey(comma)
        assertTrue(h.text, h.text.endsWith(","))
        // Left of the space bar, on the letters page only.
        val bottom = h.keyboard.layout!!.rows.last()
        assertTrue(bottom.indexOfFirst { it.label == "," } < bottom.indexOfFirst { it.keyType == KeyType.SPACE })
        h.service.onModeChange(KeyboardMode.NUMERIC); h.settle()
        assertTrue(h.keyboard.layout!!.rows.last().none { it.label == "," })
        h.prefs.showCommaKey = false; h.idle(300)
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        assertTrue(h.keyboard.layout!!.rows.flatten().none { it.label == "," })
    }

    @Test fun floatingKeyboardDragsByTouchAndTypes() {
        val h = TypingHarness { floatingKeyboard = true; floatingBottomDp = 60; floatingX = 0.5f }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val root = (h.root as android.widget.FrameLayout).getChildAt(0)
        val sw = h.root.resources.displayMetrics.widthPixels
        assertEquals("92% wide by default", (sw * 0.92f).toInt(), root.layoutParams.width)
        val handle = find(h.root, FloatHandleView::class.java)!!
        assertTrue("handle is a real grab area", handle.layoutParams.height >= (24 * h.root.resources.displayMetrics.density).toInt())
        val lp0 = root.layoutParams as android.widget.FrameLayout.LayoutParams
        val left0 = lp0.leftMargin; val bottom0 = lp0.bottomMargin
        // A finger on the handle, dragged up-left in small steps, then lifted.
        var t = 0L
        fun ev(a: Int, x: Float, y: Float) { handle.dispatchTouchEvent(MotionEvent.obtain(0, t, a, x, y, 0)); t += 16 }
        ev(MotionEvent.ACTION_DOWN, 300f, 20f)
        for (i in 1..20) ev(MotionEvent.ACTION_MOVE, 300f - i * 2f, 20f - i * 15f)
        ev(MotionEvent.ACTION_UP, 260f, -280f)
        h.idle(100)
        val lp = root.layoutParams as android.widget.FrameLayout.LayoutParams
        if (sw - root.layoutParams.width > 40) assertEquals("moved left", left0 - 40, lp.leftMargin)
        assertEquals("moved up", bottom0 + 300, lp.bottomMargin)
        assertTrue("position saved", h.prefs.floatingBottomDp > 60)
        // Typing still works by tapping the moved keys.
        h.settle()
        h.forceCase = true
        h.tapType("hello")
        assertEquals("hello", h.text.lowercase())
    }

    @Test fun soundPackIsLoadedByTheKeyboard() {
        val h = TypingHarness { soundEnabled = true; soundPack = "typewriter" }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val fb = h.keyboard.audioHapticFeedback!!
        assertTrue(fb.packSoundIdForTest(org.iosclone.keyboard.audio.SoundType.STANDARD) != 0)
        // Switching live loads the new pack.
        h.prefs.soundPack = "bubble"; h.idle(300)
        assertTrue(fb.packSoundIdForTest(org.iosclone.keyboard.audio.SoundType.RETURN_SPACE) != 0)
        h.forceCase = true
        h.tapType("ok")   // and typing with it doesn't crash
        assertEquals("ok", h.text.lowercase())
    }

    @Test fun eachVibrationPatternVibratesDifferently() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        @Suppress("DEPRECATION")
        val vib = ctx.getSystemService(android.content.Context.VIBRATOR_SERVICE) as android.os.Vibrator
        val shadow = org.robolectric.Shadows.shadowOf(vib)
        val seen = HashMap<String, String>()
        for (pattern in listOf("ios", "crisp", "soft", "strong", "double")) {
            val h = TypingHarness { hapticsEnabled = true; hapticsIntensity = 70; hapticPattern = pattern }
            h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
            h.tapKey(h.keyLabeled("a"))
            assertTrue("$pattern vibrated", shadow.isVibrating || shadow.milliseconds > 0 || shadow.pattern != null)
            seen[pattern] = "${shadow.milliseconds}/${shadow.pattern?.joinToString(",")}"
        }
        assertEquals("all five feel different: $seen", 5, seen.values.toSet().size)
    }

    @Test fun bounceAndGlowAnimations() {
        val h = TypingHarness { keyPressAnimation = "bounce" }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val k = h.keyLabeled("g")
        var t = 0L
        fun ev(a: Int) { h.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, t, a, k.bounds.centerX(), k.bounds.centerY(), 0)); t += 16 }
        ev(MotionEvent.ACTION_DOWN); h.idle(16)
        val bmp = android.graphics.Bitmap.createBitmap(h.keyboard.width, h.keyboard.height, android.graphics.Bitmap.Config.ARGB_8888)
        h.keyboard.draw(android.graphics.Canvas(bmp))
        assertEquals("pressed key dips", 0.88f, h.keyboard.keyScaleForTest(k), 0.001f)
        ev(MotionEvent.ACTION_UP)
        h.keyboard.draw(android.graphics.Canvas(bmp))
        h.idle(500); h.keyboard.draw(android.graphics.Canvas(bmp))
        assertEquals("springs back", 1f, h.keyboard.keyScaleForTest(k), 0.001f)
        assertEquals("g", h.text.lowercase())
        // Glow draws fine while typing.
        h.prefs.keyPressAnimation = "glow"; h.idle(300)
        h.forceCase = true
        h.tapType("lo")
        h.keyboard.draw(android.graphics.Canvas(bmp))
        assertEquals("glo", h.text.lowercase())
    }

    @Test fun blueAccentsSwitchLive() {
        val h = TypingHarness()
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val graphite = h.keyboard.currentTheme.returnKeyBlue
        assertTrue(graphite != 0xFF007AFF.toInt())
        h.prefs.blueAccents = true; h.idle(300); h.settle()
        assertEquals(0xFF007AFF.toInt(), h.keyboard.currentTheme.returnKeyBlue)
        assertEquals(0xFFFFFFFF.toInt(), h.keyboard.currentTheme.returnKeyText)
        h.forceCase = true
        h.tapType("blue")
        assertEquals("blue", h.text.lowercase())
        h.prefs.blueAccents = false; h.idle(300); h.settle()
        assertEquals(graphite, h.keyboard.currentTheme.returnKeyBlue)
    }

    @Test fun germanUmlautsTypeWithRealTaps() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.QWERTZ); activeLanguage = LanguageLayout.QWERTZ; autocorrectEnabled = false }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        h.forceCase = true
        h.tapType("schön übel ärger")
        assertEquals("schön übel ärger", h.text.lowercase())
    }

    @Test fun spaceBelowTheKeysSliderLive() {
        org.iosclone.keyboard.service.IOSInputMethodService.gestureNavigationForTest = true
        try {
            val h = TypingHarness()
            h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
            val before = h.keyboard.height
            h.prefs.spaceBelowPercent = 0; h.idle(300); h.settle()
            assertTrue("shrinks live: $before → ${h.keyboard.height}", h.keyboard.height < before)
            h.forceCase = true
            h.tapType("ok")
            assertEquals("ok", h.text.lowercase())
        } finally { org.iosclone.keyboard.service.IOSInputMethodService.gestureNavigationForTest = null }
    }
}

/** A foldable / tablet: Auto narrows, and the Width slider at 100% is really full width. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w840dp-h900dp-xxhdpi")
class WideScreenTouchTest {
    @Test fun fullWidthWhenChosen() {
        val h = TypingHarness()
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val autoW = h.keyboard.layout!!.keyArea.width()
        val w = h.keyboard.width.toFloat()
        assertTrue("auto narrows ($autoW of $w)", autoW < w * 0.9f)
        // Drag Width to the end (100%): really full width, live.
        h.prefs.keyboardWidthPercent = 100; h.idle(300); h.settle()
        val fullW = h.keyboard.layout!!.keyArea.width()
        assertTrue("full width ($fullW of ${h.keyboard.width})", fullW > h.keyboard.width * 0.97f)
        h.forceCase = true
        h.tapType("wide")
        assertEquals("wide", h.text.lowercase())
        // Automatic Width brings Auto back.
        h.prefs.resetKeyboardWidth(); h.idle(300); h.settle()
        assertTrue(h.keyboard.layout!!.keyArea.width() < h.keyboard.width * 0.9f)
    }
}
