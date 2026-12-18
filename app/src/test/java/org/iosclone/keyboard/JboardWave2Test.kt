package org.iosclone.keyboard

import android.content.Context
import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.dictionary.TextReplacementManager
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.RowIcon
import org.iosclone.keyboard.settings.ui.SettingsTab
import org.iosclone.keyboard.settings.ui.rowIconFor
import org.iosclone.keyboard.settings.ui.tabOfSection
import org.iosclone.keyboard.ui.TypingHarness
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        inputType: Int = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES,
        block: (TypingHarness) -> Unit
    ) {
        val h = TypingHarness(inputType = inputType, configure = configure)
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

    @Test
    fun koreanLongPressTensePopulatesAccentsAndHintsOnAllSevenKeys() {
        val prefs = KeyboardPreferences(appContext)
        assertTrue(prefs.koreanLongPressTense)
        assertFalse(prefs.koreanDoubleTapTense)

        val expected = mapOf(
            "ㅂ" to "ㅃ",
            "ㅈ" to "ㅉ",
            "ㄷ" to "ㄸ",
            "ㄱ" to "ㄲ",
            "ㅅ" to "ㅆ",
            "ㅐ" to "ㅒ",
            "ㅔ" to "ㅖ"
        )

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
        }) { h ->
            val layout = h.keyboard.layout!!
            assertEquals(KeyboardMode.LOWERCASE, layout.mode)
            val keysByLabel = layout.rows.flatten()
                .filter { it.keyType == KeyType.CHARACTER }
                .associateBy { it.label }

            for ((plain, tense) in expected) {
                val key = keysByLabel[plain] ?: error("Missing Korean key $plain")
                assertEquals("accents for $plain", listOf(tense, plain), key.accents)
                assertEquals("secondaryLabel for $plain", tense, key.secondaryLabel)
            }

            // Non-tense Korean keys should not get tense hints
            val other = keysByLabel["ㅁ"] ?: error("Missing Korean key ㅁ")
            assertTrue(other.accents.isEmpty())
            assertNull(other.secondaryLabel)
        }

        // Shifted Korean layer should not add unshifted tense accents/secondaryLabel
        val shifted = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.KOREAN,
            mode = KeyboardMode.UPPERCASE,
            koreanLongPressTense = true
        )
        val shiftedS = shifted.rows.flatten().first { it.label == "ㅆ" }
        assertTrue(shiftedS.accents.isEmpty())
        assertNull(shiftedS.secondaryLabel)

        // Number hints take precedence over tense secondaryLabel on top row
        val withNumbers = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.KOREAN,
            mode = KeyboardMode.LOWERCASE,
            numberHints = true,
            koreanLongPressTense = true
        )
        val topS = withNumbers.rows.flatten().first { it.label == "ㅅ" }
        assertEquals("5", topS.secondaryLabel)
        assertEquals("5", topS.accents.first())
    }

    @Test
    fun koreanLongPressTenseCanBeToggledOff() {
        val seven = listOf("ㅂ", "ㅈ", "ㄷ", "ㄱ", "ㅅ", "ㅐ", "ㅔ")
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koreanLongPressTense = true
        }) { h ->
            // Initially enabled
            val sOn = h.keyboard.layout!!.rows.flatten().first { it.label == "ㅅ" }
            assertEquals("ㅆ", sOn.secondaryLabel)
            assertEquals(listOf("ㅆ", "ㅅ"), sOn.accents)

            // Toggle off and verify layout cache updates cleanly
            h.prefs.koreanLongPressTense = false
            h.idle(250)

            val keysByLabel = h.keyboard.layout!!.rows.flatten()
                .filter { it.keyType == KeyType.CHARACTER }
                .associateBy { it.label }
            for (plain in seven) {
                val key = keysByLabel[plain] ?: error("Missing Korean key $plain")
                assertTrue("accents should be empty when disabled for $plain", key.accents.isEmpty())
                assertNull("secondaryLabel should be null when disabled for $plain", key.secondaryLabel)
            }
        }
    }

    @Test
    fun koreanDoubleTapTenseConvertsBareConsonantWithin320Ms() {
        // Enabled: bare ㅅ + ㅅ within 320ms -> ㅆ, followed by ㅏ -> 싸
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koreanDoubleTapTense = true
        }) { h ->
            h.service.onText("ㅅ", -1f, -1f)
            h.idle(50)
            assertEquals("ㅅ", h.text)

            h.service.onText("ㅅ", -1f, -1f)
            h.idle(50)
            assertEquals("ㅆ", h.text)

            h.service.onText("ㅏ", -1f, -1f)
            h.idle(50)
            assertEquals("싸", h.text)

            // Space then verify slow double-tap (> 320ms) stays two bare consonants
            h.space()
            h.service.onText("ㅅ", -1f, -1f)
            h.idle(400)
            h.service.onText("ㅅ", -1f, -1f)
            h.idle(50)
            assertEquals("싸 ㅅㅅ", h.text)
        }

        // Disabled (default): bare ㅅ + ㅅ within 50ms stays ㅅㅅ
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koreanDoubleTapTense = false
        }) { h ->
            h.service.onText("ㅅ", -1f, -1f)
            h.idle(50)
            h.service.onText("ㅅ", -1f, -1f)
            h.idle(50)
            assertEquals("ㅅㅅ", h.text)
        }
    }

    @Test
    fun autoSpaceAfterPunctuationInsertsSpaceAfterLettersAndTriggersAutoCap() {
        val prefs = KeyboardPreferences(appContext)
        assertFalse(prefs.autoSpaceAfterPunctuation)
        prefs.autoSpaceAfterPunctuation = true
        assertTrue(appContext.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)
            .getBoolean("auto_space_after_punctuation", false))

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autoSpaceAfterPunctuation = true
            autoCapitalizationEnabled = true
            autocorrectEnabled = false
        }) { h ->
            h.type("hello")
            h.raw(",")
            assertEquals("Hello, ", h.text)
            assertEquals(KeyboardMode.LOWERCASE, h.keyboard.layout!!.mode)

            h.type("world")
            h.raw(".")
            assertEquals("Hello, world. ", h.text)
            assertEquals(KeyboardMode.UPPERCASE, h.keyboard.layout!!.mode)

            h.type("ok")
            h.raw("!")
            assertEquals("Hello, world. Ok! ", h.text)
            assertEquals(KeyboardMode.UPPERCASE, h.keyboard.layout!!.mode)

            h.type("really")
            h.raw("?")
            assertEquals("Hello, world. Ok! Really? ", h.text)
            assertEquals(KeyboardMode.UPPERCASE, h.keyboard.layout!!.mode)

            h.type("yes")
            h.raw(";")
            assertEquals("Hello, world. Ok! Really? Yes; ", h.text)
            assertEquals(KeyboardMode.LOWERCASE, h.keyboard.layout!!.mode)

            h.type("note")
            h.raw(":")
            assertEquals("Hello, world. Ok! Really? Yes; note: ", h.text)
            assertEquals(KeyboardMode.LOWERCASE, h.keyboard.layout!!.mode)
        }

        // Disabled (default): no auto-space after punctuation
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autoSpaceAfterPunctuation = false
            autocorrectEnabled = false
        }) { h ->
            h.raw("hello,world")
            assertEquals("hello,world", h.text)
        }
    }

    @Test
    fun autoSpaceAfterPunctuationSkipsDigitsWhitespaceRepeatedPunctAndSpecialFields() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autoSpaceAfterPunctuation = true
            autocorrectEnabled = false
        }) { h ->
            // Digits: 3.14 must NOT get a space after '.'
            h.raw("3.14")
            assertEquals("3.14", h.text)

            // Punctuation right after whitespace (colon does not space-hug): no auto-space
            h.raw(" ")
            h.raw(":")
            assertEquals("3.14 :", h.text)

            // Repeated punctuation right after punctuation: no auto-space
            h.raw("...")
            assertEquals("3.14 :...", h.text)
        }

        // URL field: no auto-space after '.'
        withHarness(
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI,
            configure = {
                activeLanguage = LanguageLayout.QWERTY
                autoSpaceAfterPunctuation = true
                autocorrectEnabled = false
            }
        ) { h ->
            h.raw("example.com")
            assertEquals("example.com", h.text)
        }

        // EMAIL field: no auto-space after '.'
        withHarness(
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            configure = {
                activeLanguage = LanguageLayout.QWERTY
                autoSpaceAfterPunctuation = true
                autocorrectEnabled = false
            }
        ) { h ->
            h.raw("jack.duong@example.com")
            assertEquals("jack.duong@example.com", h.text)
        }

        // PASSWORD field: no auto-space after '.'
        withHarness(
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD,
            configure = {
                activeLanguage = LanguageLayout.QWERTY
                autoSpaceAfterPunctuation = true
                autocorrectEnabled = false
            }
        ) { h ->
            h.raw("abc.def")
            assertEquals("abc.def", h.text)
        }
    }

    @Test
    fun periodKeyOffersQuickPunctuationAccentsInTextFieldAndWebEndingsInUrlEmailFields() {
        val expectedQuick = listOf(".", ",", "?", "!", "'", "\"", "-", ":", ";", "(", ")", "/", "@", "~")

        val textLayout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            showPeriodKey = true,
            fieldKind = KeyboardLayoutFactory.FIELD_TEXT
        )
        val textDot = textLayout.rows.last().first { it.keyType == KeyType.CHARACTER && it.label == "." }
        assertEquals(expectedQuick, textDot.accents)

        val urlLayout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            showPeriodKey = true,
            fieldKind = KeyboardLayoutFactory.FIELD_URL
        )
        val urlDot = urlLayout.rows.last().first { it.keyType == KeyType.CHARACTER && it.label == "." }
        assertEquals(KeyboardLayoutFactory.WEB_ENDINGS, urlDot.accents)

        val emailLayout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            showPeriodKey = true,
            fieldKind = KeyboardLayoutFactory.FIELD_EMAIL
        )
        val emailDot = emailLayout.rows.last().first { it.keyType == KeyType.CHARACTER && it.label == "." }
        assertEquals(KeyboardLayoutFactory.WEB_ENDINGS, emailDot.accents)
    }

    @Test
    fun symbolHintsApplyOnTopLetterRowWhenNumberRowIsShownEvenWithNumberHintsEnabled() {
        // showNumberRow = true + numberHints = true + symbolHints = true -> top letter row gets symbol hints
        val withNumRow = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            showNumberRow = true,
            numberHints = true,
            symbolHints = true
        )
        val topLetterRow = withNumRow.rows[1]
        val expectedTopSymbols = "%^~|[]<>{}"
        for (i in expectedTopSymbols.indices) {
            val key = topLetterRow[i]
            val expectedSym = expectedTopSymbols[i].toString()
            assertEquals("secondaryLabel for ${key.label}", expectedSym, key.secondaryLabel)
            assertEquals("first accent for ${key.label}", expectedSym, key.accents.first())
        }

        // showNumberRow = false + numberHints = true + symbolHints = true -> top letter row keeps number hints
        val withoutNumRow = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            showNumberRow = false,
            numberHints = true,
            symbolHints = true
        )
        val qWithoutNumRow = withoutNumRow.rows[0].first { it.label == "q" }
        assertEquals("1", qWithoutNumRow.secondaryLabel)
        assertEquals("1", qWithoutNumRow.accents.first())
    }

    @Test
    fun wave2SettingsI18nAndTabIconMappingsAreComplete() {
        val newKeys = listOf(
            "Long-Press for Symbols",
            "Hold letter keys for symbols, with small hints on the keys",
            "Auto-Space After Punctuation",
            "Automatically insert a space after punctuation like , . ! ? ; :",
            "Korean (2-Beolsik)",
            "Long-Press for Tense Consonants",
            "Hold ㅂ ㅈ ㄷ ㄱ ㅅ ㅐ ㅔ to type ㅃ ㅉ ㄸ ㄲ ㅆ ㅒ ㅖ",
            "Double-Tap for Tense Consonants",
            "Tap ㅂ ㅈ ㄷ ㄱ ㅅ twice quickly to type ㅃ ㅉ ㄸ ㄲ ㅆ"
        )

        val keysTxt = appContext.assets.open("i18n/keys.txt")
            .bufferedReader()
            .useLines { seq -> seq.filter { it.isNotEmpty() }.toSet() }
        val viJson = JSONObject(
            appContext.assets.open("i18n/vi.json")
                .bufferedReader()
                .use { it.readText() }
        )

        for (key in newKeys) {
            assertTrue("keys.txt missing key: $key", key in keysTxt)
            assertTrue("vi.json missing key: $key", viJson.has(key))
            val vi = viJson.optString(key, "").trim()
            assertTrue("vi.json has blank translation for: $key", vi.isNotEmpty())
            assertTrue("vi.json translation should be localized for: $key", vi != key)
        }

        assertEquals(SettingsTab.LANGUAGES, tabOfSection("Korean (2-Beolsik)"))
        assertEquals(RowIcon.Res(R.drawable.ic_number), rowIconFor("Long-Press for Symbols"))
        assertEquals(RowIcon.Res(R.drawable.ic_kb_full), rowIconFor("Auto-Space After Punctuation"))
        assertEquals(RowIcon.Res(R.drawable.ic_globe), rowIconFor("Long-Press for Tense Consonants"))
        assertEquals(RowIcon.Res(R.drawable.ic_globe), rowIconFor("Double-Tap for Tense Consonants"))
    }
}
