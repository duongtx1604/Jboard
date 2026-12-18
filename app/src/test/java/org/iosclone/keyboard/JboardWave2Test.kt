package org.iosclone.keyboard

import android.content.Context
import org.iosclone.keyboard.dictionary.TextReplacementManager
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.ui.TypingHarness
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class JboardWave2Test {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("ios_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private inline fun withHarness(
        noinline configure: KeyboardPreferences.() -> Unit = {},
        block: (TypingHarness) -> Unit
    ) {
        val h = TypingHarness(configure = configure)
        try {
            block(h)
        } finally {
            h.service.onDestroy()
        }
    }

    private fun TypingHarness.raw(s: String) {
        for (c in s) {
            service.onText(c.toString(), -1f, -1f)
            idle(5)
        }
    }

    private fun TypingHarness.space() {
        val sp = keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.SPACE }
        service.onKey(sp)
        idle(20)
    }

    @Test
    fun applyShortcutCaseHelperHandlesTitleAllCapsLowercaseAndPreservation() {
        val vi = Locale.forLanguageTag("vi-VN")
        val en = Locale.US

        // Sentence start / Shift single & multi-letter capitalization
        assertEquals("Không", TextReplacementManager.applyShortcutCase("không", "K", "K", vi))
        assertEquals("Vậy", TextReplacementManager.applyShortcutCase("vậy", "V", "V", vi))
        assertEquals("Không", TextReplacementManager.applyShortcutCase("không", "Kh", "Kh", vi))
        assertEquals("Được", TextReplacementManager.applyShortcutCase("được", "Ddc", "Đc", vi))

        // Mid-sentence lowercase
        assertEquals("không", TextReplacementManager.applyShortcutCase("không", "k", "k", vi))
        assertEquals("vậy", TextReplacementManager.applyShortcutCase("vậy", "v", "v", vi))
        assertEquals("được", TextReplacementManager.applyShortcutCase("được", "ddc", "đc", vi))

        // ALL-CAPS shortcuts (length >= 2, all letters uppercase)
        assertEquals("KHÔNG", TextReplacementManager.applyShortcutCase("không", "KH", "KH", vi))
        assertEquals("ĐƯỢC", TextReplacementManager.applyShortcutCase("được", "DDC", "ĐC", vi))

        // Preserve phrases starting with uppercase, non-letters, mixed-case, or email literals
        assertEquals("On my way!", TextReplacementManager.applyShortcutCase("On my way!", "Omw", "Omw", en))
        assertEquals("On my way!", TextReplacementManager.applyShortcutCase("On my way!", "OMW", "OMW", en))
        assertEquals("jack@example.com", TextReplacementManager.applyShortcutCase("jack@example.com", "Mail", "Mail", en))
        assertEquals("jack@example.com", TextReplacementManager.applyShortcutCase("jack@example.com", "MAIL", "MAIL", en))
        assertEquals("iPhone", TextReplacementManager.applyShortcutCase("iPhone", "Ip", "Ip", en))
        assertEquals("iPhone", TextReplacementManager.applyShortcutCase("iPhone", "IP", "IP", en))
        assertEquals("123 Main St", TextReplacementManager.applyShortcutCase("123 Main St", "Addr", "Addr", en))
    }

    @Test
    fun vietnameseSentenceStartAfterPeriodMidSentenceAndAllCapsShortcuts() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("k", "không", instant = false, lang = "vi")
        trm.addOrUpdateShortcut("kh", "không", instant = false, lang = "vi")
        trm.addOrUpdateShortcut("v", "vậy", instant = false, lang = "vi")
        trm.addOrUpdateShortcut("dc", "được", instant = false, lang = "vi")
        trm.addOrUpdateShortcut("đc", "được", instant = false, lang = "vi")

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autoCapitalizationEnabled = true
            doubleSpacePeriodEnabled = true
        }) { h ->
            h.service.syncCoreShortcutsForTest()
            assertEquals(KeyboardMode.UPPERCASE, h.keyboard.layout!!.mode)

            // Sentence start: auto-cap turns 'k' tap into 'K' -> "Không "
            h.type("k ")
            assertEquals("Không ", h.text)
            assertEquals(KeyboardMode.LOWERCASE, h.keyboard.layout!!.mode)

            // Mid-sentence lowercase: 'k ' -> "không "
            h.type("k ")
            assertEquals("Không không ", h.text)

            // Double-space period triggers auto-cap -> 'v ' becomes 'V ' -> "Vậy "
            h.space()
            assertEquals("Không không. ", h.text)
            assertEquals(KeyboardMode.UPPERCASE, h.keyboard.layout!!.mode)

            h.type("v ")
            assertEquals("Không không. Vậy ", h.text)

            // ALL-CAPS: 'KH ' -> "KHÔNG "
            h.raw("KH")
            h.space()
            assertEquals("Không không. Vậy KHÔNG ", h.text)

            // After period: auto-cap turns 'dc ' into 'Dc ' -> "Được "
            h.space()
            assertEquals("Không không. Vậy KHÔNG. ", h.text)
            assertEquals(KeyboardMode.UPPERCASE, h.keyboard.layout!!.mode)
            h.type("dc ")
            assertEquals("Không không. Vậy KHÔNG. Được ", h.text)

            // Composed 'Đc' shortcut also capitalizes cleanly
            h.raw("Đc")
            h.space()
            assertEquals("Không không. Vậy KHÔNG. Được Được ", h.text)
        }
    }

    @Test
    fun mixedCaseUppercaseAndEmailShortcutsArePreserved() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("omw", "On my way!", instant = false, lang = "en")
        trm.addOrUpdateShortcut("ip", "iPhone", instant = false, lang = "en")
        trm.addOrUpdateShortcut("mail", "jack@example.com", instant = false, lang = "en")
        trm.addOrUpdateShortcut("brb", "be right back", instant = false, lang = "en")

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autoCapitalizationEnabled = true
            autocorrectEnabled = false
        }) { h ->
            h.service.syncCoreShortcutsForTest()

            // Sentence start: 'Omw ' preserves "On my way!"
            h.type("omw ")
            assertEquals("On my way! ", h.text)

            // ALL-CAPS on uppercase-initial phrase still preserves "On my way!"
            h.raw("OMW")
            h.space()
            assertEquals("On my way! On my way! ", h.text)

            // Mixed-case phrase "iPhone" preserved even when Shift/ALL-CAPS
            h.raw("Ip")
            h.space()
            assertEquals("On my way! On my way! iPhone ", h.text)

            // Email phrase preserved even when capitalized
            h.raw("Mail")
            h.space()
            assertEquals("On my way! On my way! iPhone jack@example.com ", h.text)

            // Lowercase phrase uppercases cleanly on ALL-CAPS
            h.raw("BRB")
            h.space()
            assertEquals("On my way! On my way! iPhone jack@example.com BE RIGHT BACK ", h.text)
        }
    }

    @Test
    fun koreanDoubleSpacePeriodStaysInLowercaseMode() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            autoCapitalizationEnabled = true
            doubleSpacePeriodEnabled = true
        }) { h ->
            // Korean (SHIFT_LAYER) must start in LOWERCASE, not tense consonant layer
            assertEquals(KeyboardMode.LOWERCASE, h.keyboard.layout!!.mode)

            h.raw("ㅇㅏㄴㄴㅕㅇ")
            assertEquals("안녕", h.text)

            // First space commits word + space; second space within 700ms converts to ". "
            h.space()
            assertEquals("안녕 ", h.text)
            h.space()
            assertEquals("안녕. ", h.text)

            // Must stay in LOWERCASE (must NOT switch Korean to UPPERCASE/tense layer)
            assertEquals(KeyboardMode.LOWERCASE, h.keyboard.layout!!.mode)

            // Next Korean key tap uses plain consonant, not tense consonant
            h.type("ㄱㅏ")
            assertEquals("안녕. 가", h.text)
        }
    }

    @Test
    fun doubleSpacePeriodRespectsAutoCapDisabledInEnglish() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autoCapitalizationEnabled = false
            doubleSpacePeriodEnabled = true
            autocorrectEnabled = false
        }) { h ->
            assertEquals(KeyboardMode.LOWERCASE, h.keyboard.layout!!.mode)
            h.raw("hello")
            h.space()
            h.space()
            assertEquals("hello. ", h.text)
            assertEquals(KeyboardMode.LOWERCASE, h.keyboard.layout!!.mode)
        }
    }
}
