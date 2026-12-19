package com.jboard.keyboard.ui

import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.view.JboardContextMenu
import com.jboard.keyboard.view.Motion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 1.6.0: globe quick menu, Gboard-style symbols (opt-in), animation speed and key font. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class QuickMenuAndLayoutTest {
    @Before fun clean() {
        RuntimeEnvironment.getApplication().getSharedPreferences("jboard_prefs", 0).edit().clear().commit()
        JboardContextMenu.dismissAll() // a menu another test left open must not be read here
    }
    @After fun reset() { Motion.apply("normal", "system") }

    private fun labels(h: TypingHarness) = h.keyboard.layout!!.rows.map { r -> r.filter { it.keyType == KeyType.CHARACTER }.joinToString("") { it.label } }

    @Test fun globeHeld_inRow_opensQuickMenu() {
        val h = TypingHarness {
            keysBelowKeyboard = true
            emojiKeyInRow = false
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.SPANISH)
            globeMenuItems = listOf("languages", "settings", "emoji", "floating")
        }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        h.gesture(h.keyOf(KeyType.GLOBE), emptyList(), holdMs = 700)
        val titles = JboardContextMenu.lastForTest()!!.titlesForTest()
        for (t in listOf(LanguageLayout.QWERTY.localName, LanguageLayout.SPANISH.localName, "Keyboard Settings…", "Emoji", "Floating Keyboard")) {
            assertTrue("$t in $titles", t in titles)
        }
        // A tap still switches language (the globe's normal job).
        JboardContextMenu.lastForTest()!!.popupForTest()!!.dismiss()
        h.tapKey(h.keyOf(KeyType.GLOBE)); h.settle()
        assertEquals(LanguageLayout.SPANISH, h.keyboard.layout!!.language)
    }

    @Test fun globeHeld_underKeys_opensQuickMenu() {
        val h = TypingHarness { emojiKeyInRow = true }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val bar = h.keyboard.layout!!.barLeftKeyDefinition!!
        assertEquals(KeyType.GLOBE, bar.keyType)
        h.gesture(bar, emptyList(), holdMs = 700)
        val titles = JboardContextMenu.lastForTest()!!.titlesForTest()
        assertTrue("Keyboard Settings…" in titles)
        assertTrue(LanguageLayout.QWERTY.localName in titles)
    }

    @Test fun iosSymbolsByDefault() {
        val h = TypingHarness { }
        h.service.onModeChange(KeyboardMode.NUMERIC); h.settle()
        assertEquals(listOf("1234567890", "-/:;()$&@\"", ".,?!'", ""), labels(h))
        assertTrue(h.keyboard.layout!!.rows.flatten().any { it.label == "#+=" })
    }

    @Test fun gboardSymbols_pageOneAndTwo() {
        val h = TypingHarness { gboardSymbols = true }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        assertEquals("?123", h.keyOf(KeyType.SWITCH_NUMERIC).label)
        h.service.onModeChange(KeyboardMode.NUMERIC); h.settle()
        assertEquals(listOf("1234567890", "@#₹_&-+()/", "*\"':;!?", ",."), labels(h))
        assertEquals("=\\<", h.keyOf(KeyType.SWITCH_SYMBOL).label)
        h.tapKey(h.keyOf(KeyType.SWITCH_SYMBOL)); h.settle()
        assertEquals(KeyboardMode.SYMBOL, h.keyboard.layout!!.mode)
        assertEquals(listOf("~`|•√π÷×§Δ", "€¥$¢^°={}\\", "%©®™✓[]", ",."), labels(h))
        assertEquals("?123", h.keyOf(KeyType.SWITCH_NUMERIC).label)
        // Every key types its own character.
        h.tapKey(h.keyLabeled("π")); h.tapKey(h.keyLabeled("✓"))
        assertTrue(h.text, h.text.endsWith("π✓"))
    }

    /** 1.6.1: with Period Key off (the default) the Gboard pages had no full stop at all. */
    @Test fun gboardSymbols_alwaysHaveCommaAndPeriod_periodKeySettingOnlyAffectsLetters() {
        for (period in listOf(false, true)) {
            val h = TypingHarness { gboardSymbols = true; showPeriodKey = period; showCommaKey = false }
            h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
            assertEquals("letters page follows the setting", period, h.keyboard.layout!!.rows.last().any { it.label == "." })
            for (mode in listOf(KeyboardMode.NUMERIC, KeyboardMode.SYMBOL)) {
                h.service.onModeChange(mode); h.settle()
                val bottom = h.keyboard.layout!!.rows.last()
                assertEquals("$mode period=$period: ${bottom.map { it.label }}", 1, bottom.count { it.label == "." })
                assertEquals(1, bottom.count { it.label == "," })
            }
            h.service.onModeChange(KeyboardMode.NUMERIC); h.settle()
            h.tapKey(h.keyLabeled(".")); h.tapKey(h.keyLabeled(","))
            assertTrue(h.text, h.text.endsWith(".,"))
        }
        // The iOS pages are unchanged: "." and "," sit in the third row, not by the space bar.
        val i = TypingHarness { gboardSymbols = false; showPeriodKey = false }
        i.service.onModeChange(KeyboardMode.NUMERIC); i.settle()
        assertTrue(i.keyboard.layout!!.rows.last().none { it.label == "." || it.label == "," })
    }

    @Test fun animationSpeedAndFont() {
        val h = TypingHarness { animationSpeed = "off"; keyFont = "serif"; keyPressAnimation = "bounce" }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        assertEquals(0f, Motion.speed)
        assertEquals(Motion.typefaceFor("serif"), Motion.keyTypeface)
        // Motion off: a released key is back to full size straight away.
        val q = h.keyLabeled("q"); h.tapKey(q); h.idle(16)
        assertEquals(1f, h.keyboard.keyScaleForTest(q))
        assertEquals(0.6f, Motion.speedFor("slow")); assertEquals(1f, Motion.speedFor("normal"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class TranslateKeyTest {
    @Before fun clean() {
        RuntimeEnvironment.getApplication().getSharedPreferences("jboard_prefs", 0).edit().clear().commit()
    }

    @Test fun offByDefault_micStaysMic() {
        val h = TypingHarness { translationEnabled = true; dictationEnabled = true }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        assertEquals(false, h.keyboard.layout!!.micIsTranslate)
    }

    @Test fun translateKey_replacesMic_andOpensTranslate() {
        val h = TypingHarness { translationEnabled = true; translateKey = true; dictationEnabled = false; keysBelowKeyboard = false }
        h.service.translator = FakeTranslator() // Translate is only offered with an engine
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val l = h.keyboard.layout!!
        assertTrue(l.micIsTranslate)
        val key = h.keyOf(KeyType.DICTATION)
        h.tapKey(key); h.settle()
        assertEquals(android.view.View.VISIBLE, h.service.translatePanelForTest()?.visibility)
        h.tapKey(h.keyOf(KeyType.DICTATION)); h.settle()
        assertTrue(h.service.translatePanelForTest()?.visibility != android.view.View.VISIBLE)
    }

    @Test fun translateKey_needsTranslateOn() {
        val h = TypingHarness { translationEnabled = false; translateKey = true; dictationEnabled = true }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        assertEquals(false, h.keyboard.layout!!.micIsTranslate)
    }
}
