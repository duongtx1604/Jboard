package com.jboard.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.core.JboardCore
import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.service.JboardInputMethodService
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.ui.TypingHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 100% behavioral ON-vs-OFF regression matrix covering every user-facing Jboard option
 * across Layout, Appearance, Typing, Languages, and Tools.
 *
 * Grouped into 3 focused category harnesses (31 options total) to keep Robolectric peak
 * memory well within T8's 2048M focused budget while asserting real runtime/layout/IME
 * behavioral changes for every single option.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class JboardOptionsMatrixTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("jboard_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
        ClipboardDatabase(appContext).clearAll()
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
            h.activity.finish()
        }
    }

    private fun live(h: TypingHarness, change: KeyboardPreferences.() -> Unit) {
        h.prefs.change()
        h.settle()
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

    private fun TypingHarness.clearField() {
        field.setText("")
        field.setSelection(0)
        idle(20)
    }

    private fun touchEvent(action: Int, x: Float, y: Float, downTime: Long, eventTime: Long = downTime): MotionEvent =
        MotionEvent.obtain(downTime, eventTime, action, x, y, 0)

    // =========================================================================
    // 1. LAYOUT + APPEARANCE / STRIP CHROME OPTIONS (13 options)
    //    showNumberRow, longPressNumbers, symbolHints, showCommaKey, showPeriodKey,
    //    keysBelowKeyboard, toolsKey, gboardSymbols, oneHandedMode,
    //    custom layout cache invalidation, showMicKey, showClipboardButton,
    //    dictationEnabled
    // =========================================================================

    @Test
    fun layoutAndAppearanceOptionsMatrix_allThirteenTogglesOnVsOff() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            showNumberRow = false
            longPressNumbers = false
            symbolHints = false
            showCommaKey = false
            showPeriodKey = false
            keysBelowKeyboard = true
            toolsKey = false
            gboardSymbols = false
            oneHandedMode = OneHandedMode.NORMAL
            dictationEnabled = true
            showMicKey = true
            showClipboardButton = true
        }) { h ->
            // 1) showNumberRow: OFF (4 rows) vs ON (5 rows with 1..0)
            assertEquals("showNumberRow OFF: 4 rows", 4, h.keyboard.layout!!.rows.size)
            assertEquals("q", h.keyboard.layout!!.rows.first().first().label.lowercase())

            live(h) { showNumberRow = true }
            assertEquals("showNumberRow ON: 5 rows", 5, h.keyboard.layout!!.rows.size)
            assertEquals(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                h.keyboard.layout!!.rows.first().map { it.label }
            )
            live(h) { showNumberRow = false }
            assertEquals("showNumberRow restored OFF: 4 rows", 4, h.keyboard.layout!!.rows.size)

            // 2) longPressNumbers: OFF vs ON (top row digit secondaryLabel & accents)
            assertNull("longPressNumbers OFF: no digit hint on q", h.keyLabeled("q").secondaryLabel)
            live(h) { longPressNumbers = true }
            assertEquals(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                h.keyboard.layout!!.rows.first().map { it.secondaryLabel }
            )
            assertTrue("longPressNumbers ON: q accents contain 1", h.keyLabeled("q").accents.contains("1"))
            live(h) { longPressNumbers = false }
            assertNull("longPressNumbers restored OFF", h.keyLabeled("q").secondaryLabel)

            // 3) symbolHints: OFF vs ON
            assertNull("symbolHints OFF: no hint on a", h.keyLabeled("a").secondaryLabel)
            live(h) { symbolHints = true }
            val aHint = h.keyLabeled("a").secondaryLabel
            assertNotNull("symbolHints ON: a must have symbol secondaryLabel", aHint)
            assertTrue("symbolHints ON: a accents must include hint", h.keyLabeled("a").accents.contains(aHint))
            live(h) { symbolHints = false }
            assertNull("symbolHints restored OFF", h.keyLabeled("a").secondaryLabel)

            // 4) showCommaKey: OFF vs ON
            assertTrue(h.keyboard.layout!!.rows.last().none { it.keyType == KeyType.CHARACTER && it.label == "," })
            live(h) { showCommaKey = true }
            assertNotNull(h.keyboard.layout!!.rows.last().firstOrNull { it.keyType == KeyType.CHARACTER && it.label == "," })
            live(h) { showCommaKey = false }
            assertTrue(h.keyboard.layout!!.rows.last().none { it.keyType == KeyType.CHARACTER && it.label == "," })

            // 5) showPeriodKey: OFF vs ON
            assertTrue(h.keyboard.layout!!.rows.last().none { it.keyType == KeyType.CHARACTER && it.label == "." })
            live(h) { showPeriodKey = true }
            assertNotNull(h.keyboard.layout!!.rows.last().firstOrNull { it.keyType == KeyType.CHARACTER && it.label == "." })
            live(h) { showPeriodKey = false }
            assertTrue(h.keyboard.layout!!.rows.last().none { it.keyType == KeyType.CHARACTER && it.label == "." })

            // 6) keysBelowKeyboard: ON vs OFF
            val barOnHeight = h.keyboard.layout!!.barHeightDp
            assertNotNull("keysBelowKeyboard ON: barLeftKey present", h.keyboard.layout!!.barLeftKey)
            live(h) { keysBelowKeyboard = false }
            assertNull("keysBelowKeyboard OFF: barLeftKey must be null", h.keyboard.layout!!.barLeftKey)
            assertTrue("keysBelowKeyboard OFF: barHeightDp collapses", h.keyboard.layout!!.barHeightDp < barOnHeight)
            assertTrue("keysBelowKeyboard OFF: Globe omitted from bottom row", h.keyboard.layout!!.rows.last().none { it.keyType == KeyType.GLOBE })

            // 7) toolsKey: OFF vs ON (with keysBelowKeyboard=false)
            assertFalse("toolsKey OFF: micIsTools=false", h.keyboard.layout!!.micIsTools)
            assertTrue("toolsKey OFF: bottom row has EMOJI", h.keyboard.layout!!.rows.last().any { it.keyType == KeyType.EMOJI })
            assertTrue("toolsKey OFF: bottom row has no DICTATION", h.keyboard.layout!!.rows.last().none { it.keyType == KeyType.DICTATION })
            live(h) { toolsKey = true }
            assertTrue("toolsKey ON: micIsTools=true", h.keyboard.layout!!.micIsTools)
            assertTrue("toolsKey ON: bottom row has DICTATION (tools)", h.keyboard.layout!!.rows.last().any { it.keyType == KeyType.DICTATION })
            assertTrue("toolsKey ON: bottom row omits EMOJI", h.keyboard.layout!!.rows.last().none { it.keyType == KeyType.EMOJI })
            live(h) { toolsKey = false; keysBelowKeyboard = true }

            // 8) gboardSymbols: OFF ('123' / '#+=') vs ON ('?123' / '=\<')
            assertEquals("gboardSymbols OFF: letters switch is 123", "123", h.keyOf(KeyType.SWITCH_NUMERIC).label)
            h.service.onModeChange(KeyboardMode.NUMERIC)
            h.settle()
            assertEquals("gboardSymbols OFF: numeric switch is #+=", "#+=", h.keyOf(KeyType.SWITCH_SYMBOL).label)
            h.service.onModeChange(KeyboardMode.LOWERCASE)
            live(h) { gboardSymbols = true }
            assertEquals("gboardSymbols ON: letters switch is ?123", "?123", h.keyOf(KeyType.SWITCH_NUMERIC).label)
            h.service.onModeChange(KeyboardMode.NUMERIC)
            h.settle()
            assertEquals("gboardSymbols ON: numeric switch is =\\<", "=\\<", h.keyOf(KeyType.SWITCH_SYMBOL).label)
            h.service.onModeChange(KeyboardMode.LOWERCASE)
            live(h) { gboardSymbols = false }

            // 9) oneHandedMode: NORMAL vs LEFT_DOCKED vs RIGHT_DOCKED
            val normalAreaW = h.keyboard.layout!!.keyArea.width()
            val normalQLeft = h.keyLabeled("q").bounds.left
            val normalPRight = h.keyLabeled("p").bounds.right
            assertTrue("NORMAL: side button bounds empty", h.keyboard.layout!!.oneHandedSideButtonBounds.isEmpty)

            live(h) { oneHandedMode = OneHandedMode.LEFT_DOCKED }
            val leftL = h.keyboard.layout!!
            assertEquals(OneHandedMode.LEFT_DOCKED, leftL.oneHandedMode)
            assertTrue("LEFT_DOCKED narrows keyArea", leftL.keyArea.width() < normalAreaW * 0.90f)
            assertTrue("LEFT_DOCKED shifts p left", h.keyLabeled("p").bounds.right < normalPRight - 20f)
            assertTrue("LEFT_DOCKED side button on right", !leftL.oneHandedSideButtonBounds.isEmpty && leftL.oneHandedSideButtonBounds.left >= leftL.keyArea.right - 1f)

            live(h) { oneHandedMode = OneHandedMode.RIGHT_DOCKED }
            val rightL = h.keyboard.layout!!
            assertEquals(OneHandedMode.RIGHT_DOCKED, rightL.oneHandedMode)
            assertTrue("RIGHT_DOCKED narrows keyArea", rightL.keyArea.width() < normalAreaW * 0.90f)
            assertTrue("RIGHT_DOCKED shifts q right", h.keyLabeled("q").bounds.left > normalQLeft + 20f)
            assertTrue("RIGHT_DOCKED side button on left", !rightL.oneHandedSideButtonBounds.isEmpty && rightL.oneHandedSideButtonBounds.right <= rightL.keyArea.left + 1f)

            live(h) { oneHandedMode = OneHandedMode.NORMAL }
            assertEquals(OneHandedMode.NORMAL, h.keyboard.layout!!.oneHandedMode)

            // 10) custom layout cache invalidation: customLetterRows, customPage, keyRemap
            live(h) { setCustomLetterRows(LanguageLayout.QWERTY, listOf("abcdefghi", "jklmnopqr", "stuvwxyz")) }
            assertEquals("a", h.keyboard.layout!!.rows.first().first().label.lowercase())
            live(h) { setCustomLetterRows(LanguageLayout.QWERTY, null) }
            assertEquals("q", h.keyboard.layout!!.rows.first().first().label.lowercase())

            live(h) { setCustomPage("letters_QWERTY", "z x c v b n m\na s d f g h j\nq w e r t y u") }
            assertEquals("z", h.keyboard.layout!!.rows.first().first().label.lowercase())
            live(h) { setCustomPage("letters_QWERTY", null) }
            assertEquals("q", h.keyboard.layout!!.rows.first().first().label.lowercase())

            live(h) { keyRemap = mapOf("q" to "@") }
            assertEquals("@", h.keyboard.layout!!.rows.first().first().label)
            live(h) { keyRemap = emptyMap() }
            assertEquals("q", h.keyboard.layout!!.rows.first().first().label.lowercase())

            // 11) showMicKey: ON vs OFF (visibility + touch hit-testing)
            val d = appContext.resources.displayMetrics.density
            val micX = 28f * d
            val clipX = h.strip.width - 24f * d
            val midY = h.strip.height / 2f
            var micClicks = 0
            var clipClicks = 0
            h.strip.onMicRequested = { micClicks++ }
            h.strip.onClipboardRequested = { clipClicks++ }

            assertTrue("showMicKey ON: strip shows mic", h.strip.showMicButton)
            val t1 = SystemClock.uptimeMillis()
            h.strip.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN, micX, midY, t1))
            h.strip.onTouchEvent(touchEvent(MotionEvent.ACTION_UP, micX, midY, t1, t1 + 30))
            assertEquals("showMicKey ON: tapping mic triggers callback", 1, micClicks)

            live(h) { showMicKey = false }
            assertFalse("showMicKey OFF: strip hides mic", h.strip.showMicButton)
            val t2 = t1 + 100
            h.strip.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN, micX, midY, t2))
            h.strip.onTouchEvent(touchEvent(MotionEvent.ACTION_UP, micX, midY, t2, t2 + 30))
            assertEquals("showMicKey OFF: hidden mic must not trigger callback", 1, micClicks)

            // 12) dictationEnabled: ON vs OFF (gates strip mic even when showMicKey=true)
            live(h) { showMicKey = true; dictationEnabled = true }
            assertTrue("dictationEnabled ON: strip shows mic", h.strip.showMicButton)
            live(h) { dictationEnabled = false }
            assertFalse("dictationEnabled OFF: strip hides mic", h.strip.showMicButton)
            live(h) { dictationEnabled = true }
            assertTrue("dictationEnabled restored ON", h.strip.showMicButton)

            // 13) showClipboardButton: ON vs OFF (visibility + touch hit-testing)
            assertTrue("showClipboardButton ON: strip shows clipboard", h.strip.showClipboardButton)
            val t3 = t2 + 100
            h.strip.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN, clipX, midY, t3))
            h.strip.onTouchEvent(touchEvent(MotionEvent.ACTION_UP, clipX, midY, t3, t3 + 30))
            assertEquals("showClipboardButton ON: tapping clipboard triggers callback", 1, clipClicks)

            live(h) { showClipboardButton = false }
            assertFalse("showClipboardButton OFF: strip hides clipboard", h.strip.showClipboardButton)
            val t4 = t3 + 100
            h.strip.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN, clipX, midY, t4))
            h.strip.onTouchEvent(touchEvent(MotionEvent.ACTION_UP, clipX, midY, t4, t4 + 30))
            assertEquals("showClipboardButton OFF: hidden clipboard must not trigger callback", 1, clipClicks)
        }
    }

    // =========================================================================
    // 2. TYPING CORE + GESTURE + TOUCH OPTIONS (11 options)
    //    doubleSpacePeriodEnabled, autoCapitalizationEnabled,
    //    autoSpaceAfterPunctuation, predictiveTextEnabled, autocorrectEnabled,
    //    gestureTypingEnabled, spacebarTrackpadEnabled, swipeToDeleteWords,
    //    spaceSwipeCursor, dynamicHitTarget, adaptiveTouchOffset
    // =========================================================================

    @Test
    fun typingCoreGestureAndTouchOptionsMatrix_allElevenTogglesOnVsOff() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = true
            autoSpaceAfterPunctuation = false
            predictiveTextEnabled = true
            autocorrectEnabled = true
            gestureTypingEnabled = true
            spacebarTrackpadEnabled = true
            swipeToDeleteWords = true
            spaceSwipeCursor = true
            dynamicHitTarget = true
            adaptiveTouchOffset = false
        }) { h ->
            // 1) autocorrectEnabled + 2) predictiveTextEnabled: ON vs OFF
            h.type("teh ")
            assertEquals("autocorrectEnabled ON: 'teh ' -> 'The '", "The ", h.text)
            h.type("th")
            assertTrue("predictiveTextEnabled ON: suggestions populated", h.suggestions.any { it.isNotBlank() })
            h.space()

            live(h) { autocorrectEnabled = false; predictiveTextEnabled = false }
            h.clearField()
            h.type("teh ")
            assertEquals("autocorrectEnabled OFF: 'teh ' stays literal", "teh ", h.text.lowercase())
            h.type("th")
            assertTrue("predictiveTextEnabled OFF: suggestions all blank", h.suggestions.all { it.isBlank() })

            // 3) doubleSpacePeriodEnabled: ON vs OFF
            live(h) { doubleSpacePeriodEnabled = true; autoCapitalizationEnabled = true }
            h.clearField()
            h.service.onModeChange(KeyboardMode.UPPERCASE)
            h.type("yes  ")
            assertEquals("doubleSpacePeriodEnabled ON: inserts '. '", "Yes. ", h.text)

            live(h) { doubleSpacePeriodEnabled = false }
            h.type("no  ")
            assertEquals("doubleSpacePeriodEnabled OFF: keeps two spaces", "Yes. No  ", h.text)

            // 4) autoCapitalizationEnabled: ON vs OFF
            live(h) { autoCapitalizationEnabled = true }
            h.clearField()
            h.service.onModeChange(KeyboardMode.UPPERCASE)
            h.type("hi. ok ")
            assertEquals("autoCapitalizationEnabled ON: capitalizes sentence starts", "Hi. Ok ", h.text)

            live(h) { autoCapitalizationEnabled = false }
            h.type("no caps. here ")
            assertEquals("autoCapitalizationEnabled OFF: stays lowercase", "Hi. Ok no caps. here ", h.text)

            // 5) autoSpaceAfterPunctuation: ON vs OFF
            live(h) { autoSpaceAfterPunctuation = true; autoCapitalizationEnabled = true }
            h.clearField()
            h.service.onModeChange(KeyboardMode.UPPERCASE)
            h.type("hello")
            h.raw(",")
            assertEquals("autoSpaceAfterPunctuation ON: comma inserts space", "Hello, ", h.text)
            h.type("world")
            h.raw(".")
            assertEquals("autoSpaceAfterPunctuation ON: period inserts space", "Hello, world. ", h.text)
            assertEquals("autoSpaceAfterPunctuation ON: triggers auto-cap", KeyboardMode.UPPERCASE, h.keyboard.layout!!.mode)

            live(h) { autoSpaceAfterPunctuation = false; autoCapitalizationEnabled = false }
            h.clearField()
            h.service.onModeChange(KeyboardMode.LOWERCASE)
            h.type("hello")
            h.raw(",")
            h.type("world")
            h.raw(".")
            assertEquals("autoSpaceAfterPunctuation OFF: no automatic spaces", "hello,world.", h.text)

            // 6) gestureTypingEnabled: ON vs OFF
            fun swipeWord(word: String) {
                val keys = word.map { h.keyLabeled(it.toString()) }
                val d = h.root.resources.displayMetrics.density
                val start = keys.first().bounds
                val path = ArrayList<Pair<Float, Float>>()
                for (ki in 1 until keys.size) {
                    val a = keys[ki - 1].bounds
                    val b = keys[ki].bounds
                    if (a == b) continue
                    for (i in 1..6) {
                        val x = a.centerX() + (b.centerX() - a.centerX()) * i / 6f
                        val y = a.centerY() + (b.centerY() - a.centerY()) * i / 6f
                        path += ((x - start.centerX()) / d) to ((y - start.centerY()) / d)
                    }
                }
                h.gesture(keys.first(), path)
            }

            h.clearField()
            swipeWord("hello")
            assertTrue("gestureTypingEnabled ON: commits 'hello', got '${h.text}'", h.text.trim().equals("hello", ignoreCase = true))

            live(h) { gestureTypingEnabled = false }
            val beforeGlideOff = h.text
            swipeWord("hello")
            assertTrue("gestureTypingEnabled OFF: does not commit glide word", h.text.length - beforeGlideOff.length <= 1)

            // 7) swipeToDeleteWords: ON vs OFF
            h.clearField()
            h.type("alpha beta")
            assertEquals("alpha beta", h.text)
            h.gesture(h.keyOf(KeyType.DELETE), listOf(-20f to 0f, -28f to 0f))
            assertEquals("swipeToDeleteWords ON: deletes whole word", "alpha ", h.text)

            live(h) { swipeToDeleteWords = false }
            h.type("gamma")
            assertEquals("alpha gamma", h.text)
            h.gesture(h.keyOf(KeyType.DELETE), listOf(-20f to 0f, -28f to 0f))
            assertEquals("swipeToDeleteWords OFF: deletes only 1 character", "alpha gamm", h.text)

            // 8) spaceSwipeCursor: ON (moves cursor) vs OFF (switches language)
            h.clearField()
            h.type("hello")
            val endPos = h.field.selectionStart
            assertEquals(5, endPos)
            h.gesture(h.keyOf(KeyType.SPACE), listOf(-20f to 0f, -45f to 0f, -70f to 0f))
            assertEquals("spaceSwipeCursor ON: stays on QWERTY", LanguageLayout.QWERTY, h.service.activeLanguageForTest())
            assertTrue("spaceSwipeCursor ON: moves cursor left", h.field.selectionStart < endPos)

            live(h) { spaceSwipeCursor = false }
            h.gesture(h.keyOf(KeyType.SPACE), listOf(20f to 0f, 50f to 0f))
            assertNotEquals("spaceSwipeCursor OFF: horizontal space swipe switches language", LanguageLayout.QWERTY, h.service.activeLanguageForTest())
            h.service.onLanguageSelected(LanguageLayout.QWERTY)
            h.settle()

            // 9) spacebarTrackpadEnabled: ON vs OFF (with spaceSwipeCursor=false)
            h.clearField()
            h.type("abc")
            h.gesture(h.keyOf(KeyType.SPACE), emptyList(), holdMs = 700)
            assertEquals("spacebarTrackpadEnabled ON: long-press enters trackpad, no space", "abc", h.text)

            live(h) { spacebarTrackpadEnabled = false }
            h.gesture(h.keyOf(KeyType.SPACE), emptyList(), holdMs = 700)
            assertEquals("spacebarTrackpadEnabled OFF: long-press inserts space", "abc ", h.text)

            // 10) dynamicHitTarget: ON vs OFF (with adaptiveTouchOffset=false)
            h.clearField()
            var resolverCalls = 0
            var seenDynamic = false
            var seenAdaptive = true
            h.keyboard.touchResolver = { _, _, _, dynOn, adpOn ->
                resolverCalls++
                seenDynamic = dynOn
                seenAdaptive = adpOn
                'e'
            }
            h.tapKey(h.keyLabeled("r"), jitterPx = 0f)
            assertEquals("dynamicHitTarget ON: resolver called once", 1, resolverCalls)
            assertTrue("dynamicHitTarget ON: dynamicOn=true", seenDynamic)
            assertFalse("dynamicHitTarget ON: adaptiveOn=false", seenAdaptive)
            assertEquals("dynamicHitTarget ON: commits nudged 'e'", "e", h.text)

            live(h) { dynamicHitTarget = false }
            h.tapKey(h.keyLabeled("r"), jitterPx = 0f)
            assertEquals("dynamicHitTarget OFF: resolver bypassed", 1, resolverCalls)
            assertEquals("dynamicHitTarget OFF: commits raw 'r'", "er", h.text)

            // 11) adaptiveTouchOffset: ON vs OFF (with dynamicHitTarget=false)
            h.clearField()
            resolverCalls = 0
            live(h) { adaptiveTouchOffset = true }
            h.tapKey(h.keyLabeled("s"), jitterPx = 0f)
            assertEquals("adaptiveTouchOffset ON: resolver called once", 1, resolverCalls)
            assertFalse("adaptiveTouchOffset ON: dynamicOn=false", seenDynamic)
            assertTrue("adaptiveTouchOffset ON: adaptiveOn=true", seenAdaptive)
            h.space()
            val touchesAfterOn = readFallbackTouchCount(h.service, JboardCore.LANG_EN)
            if (!JboardCore.isNativeLoaded) {
                assertTrue("adaptiveTouchOffset ON: records accepted touches on commit", touchesAfterOn > 0)
            }

            live(h) { adaptiveTouchOffset = false }
            h.tapKey(h.keyLabeled("s"), jitterPx = 0f)
            assertEquals("adaptiveTouchOffset OFF: resolver bypassed", 1, resolverCalls)
            h.space()
            val touchesAfterOff = readFallbackTouchCount(h.service, JboardCore.LANG_EN)
            if (!JboardCore.isNativeLoaded) {
                assertEquals("adaptiveTouchOffset OFF: no accepted touches recorded", touchesAfterOn, touchesAfterOff)
            }
        }
    }

    // =========================================================================
    // 3. LANGUAGE + TOOLS / PRIVACY OPTIONS (7 options)
    //    viModernIosTone, koreanLongPressTense, koreanDoubleTapTense,
    //    globalInstantExpand, clipboardHistoryEnabled, clipboardExpiryMinutes,
    //    incognitoMode
    // =========================================================================

    @Test
    fun languageAndToolsOptionsMatrix_allSevenTogglesOnVsOff() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("brb", "be right back", instant = false, lang = "en")

        val sevenKorean = mapOf(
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
            activeLanguage = LanguageLayout.VIETNAMESE
            viModernIosTone = true
            koreanLongPressTense = true
            koreanDoubleTapTense = true
            longPressNumbers = false
            symbolHints = false
            globalInstantExpand = false
            clipboardHistoryEnabled = true
            incognitoMode = false
            autocorrectEnabled = false
            autoCapitalizationEnabled = false
        }) { h ->
            // 1) viModernIosTone: ON vs OFF
            if (JboardCore.isNativeLoaded) {
                h.raw("hoaf")
                assertEquals("viModernIosTone ON: hoà", "hoà", h.text)
                h.space()
                live(h) { viModernIosTone = false }
                h.raw("hoaf")
                assertEquals("viModernIosTone OFF: hòa", "hoà hòa", h.text)
            } else {
                assertEquals(true, readFallbackViModernIosTone(h.service))
                live(h) { viModernIosTone = false }
                assertEquals(false, readFallbackViModernIosTone(h.service))
                live(h) { viModernIosTone = true }
                assertEquals(true, readFallbackViModernIosTone(h.service))
            }

            // Switch to Korean
            h.service.onLanguageSelected(LanguageLayout.KOREAN)
            h.settle()
            h.clearField()

            // 2) koreanLongPressTense: ON vs OFF
            val onKeys = h.keyboard.layout!!.rows.flatten()
                .filter { it.keyType == KeyType.CHARACTER }
                .associateBy { it.label }
            for ((plain, tense) in sevenKorean) {
                assertEquals("koreanLongPressTense ON: $plain hint", tense, onKeys[plain]?.secondaryLabel)
                assertEquals("koreanLongPressTense ON: $plain accents", listOf(tense, plain), onKeys[plain]?.accents)
            }

            live(h) { koreanLongPressTense = false }
            val offKeys = h.keyboard.layout!!.rows.flatten()
                .filter { it.keyType == KeyType.CHARACTER }
                .associateBy { it.label }
            for (plain in sevenKorean.keys) {
                assertNull("koreanLongPressTense OFF: $plain hint null", offKeys[plain]?.secondaryLabel)
                assertTrue("koreanLongPressTense OFF: $plain accents empty", offKeys[plain]?.accents?.isEmpty() == true)
            }

            // 3) koreanDoubleTapTense: ON vs OFF
            h.service.onText("ㅅ", -1f, -1f)
            h.idle(50)
            h.service.onText("ㅅ", -1f, -1f)
            h.idle(50)
            h.service.onText("ㅏ", -1f, -1f)
            h.idle(50)
            assertEquals("koreanDoubleTapTense ON: ㅅ+ㅅ+ㅏ -> 싸", "싸", h.text)

            live(h) { koreanDoubleTapTense = false }
            h.space()
            h.service.onText("ㅅ", -1f, -1f)
            h.idle(50)
            h.service.onText("ㅅ", -1f, -1f)
            h.idle(50)
            assertEquals("koreanDoubleTapTense OFF: ㅅ+ㅅ -> ㅅㅅ", "싸 ㅅㅅ", h.text)

            // Switch to QWERTY for Tools & Privacy options
            h.service.onLanguageSelected(LanguageLayout.QWERTY)
            h.settle()
            h.clearField()

            // 4) globalInstantExpand: OFF vs ON
            h.service.syncCoreShortcutsForTest()
            h.raw("brb")
            assertEquals("globalInstantExpand OFF: stays 'brb' until Space", "brb", h.text)
            h.space()
            assertEquals("globalInstantExpand OFF: expands on Space", "be right back ", h.text)

            live(h) { globalInstantExpand = true }
            h.service.syncCoreShortcutsForTest()
            h.raw("brb")
            assertEquals(
                "globalInstantExpand ON: expands immediately without Space",
                "be right back be right back",
                h.text
            )

            // 5) clipboardHistoryEnabled: ON vs OFF
            val cm = h.service.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val db = ClipboardDatabase(h.service)
            db.clearAll()

            cm.setPrimaryClip(ClipData.newPlainText("label", "saved-when-on"))
            h.idle(100)
            assertTrue("clipboardHistoryEnabled ON: clip saved", db.getAllClips().any { it.text == "saved-when-on" })

            live(h) { clipboardHistoryEnabled = false }
            cm.setPrimaryClip(ClipData.newPlainText("label", "skipped-when-off"))
            h.idle(100)
            assertTrue("clipboardHistoryEnabled OFF: clip not saved", db.getAllClips().none { it.text == "skipped-when-off" })

            // 6) clipboardExpiryMinutes: 0 (keep) vs 60 (prune unpinned older than 60m)
            db.clearAll()
            val oldId = db.addClip("old-unpinned-clip")
            val pinnedId = db.addClip("old-pinned-clip")
            db.setPinned(pinnedId, true)
            db.addClip("fresh-unpinned-clip")

            val twoHoursAgo = System.currentTimeMillis() - 120L * 60_000L
            db.writableDatabase.update(
                "clips",
                ContentValues().apply { put("timestamp", twoHoursAgo) },
                "id IN (?, ?)",
                arrayOf(oldId.toString(), pinnedId.toString())
            )

            h.prefs.clipboardExpiryMinutes = 0
            val keptAll = db.getAllClips().map { it.text }
            assertTrue("clipboardExpiryMinutes=0 retains old unpinned", "old-unpinned-clip" in keptAll)
            assertTrue("clipboardExpiryMinutes=0 retains pinned", "old-pinned-clip" in keptAll)

            h.prefs.clipboardExpiryMinutes = 60
            val afterPrune = db.getAllClips().map { it.text }
            assertFalse("clipboardExpiryMinutes=60 prunes 2h-old unpinned", "old-unpinned-clip" in afterPrune)
            assertTrue("clipboardExpiryMinutes=60 preserves old pinned", "old-pinned-clip" in afterPrune)
            assertTrue("clipboardExpiryMinutes=60 preserves fresh clip", "fresh-unpinned-clip" in afterPrune)

            // 7) incognitoMode: OFF (learns words) vs ON (incognito UI + blocks learning)
            val userDb = UserDictionaryDb.getInstance(appContext)
            assertFalse("incognitoMode OFF: service.isIncognito()=false", h.service.isIncognito())
            assertFalse("incognitoMode OFF: strip.incognito=false", h.strip.incognito)

            h.clearField()
            h.raw("zylophone")
            h.space()
            val learnedOff = userDb.getAllWordsForLanguage(LanguageLayout.QWERTY.name).map { it.first }
            assertTrue("incognitoMode OFF: word learned", "zylophone" in learnedOff)

            live(h) { incognitoMode = true }
            assertTrue("incognitoMode ON: service.isIncognito()=true", h.service.isIncognito())
            assertTrue("incognitoMode ON: strip.incognito=true", h.strip.incognito)

            h.raw("secretwordxyz")
            h.space()
            val learnedOn = userDb.getAllWordsForLanguage(LanguageLayout.QWERTY.name).map { it.first }
            assertFalse("incognitoMode ON: word NOT learned", "secretwordxyz" in learnedOn)
        }
    }

    @Test
    fun viKoSpatialAutocorrectEnabled_defaultTrueAndRoundTripToggle() {
        val rawPrefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val prefs = KeyboardPreferences(appContext)

        assertTrue("viKoSpatialAutocorrectEnabled defaults to true", prefs.viKoSpatialAutocorrectEnabled)
        assertFalse("pref key not yet written before toggle", rawPrefs.contains("vi_ko_spatial_autocorrect"))

        prefs.viKoSpatialAutocorrectEnabled = false
        assertFalse("viKoSpatialAutocorrectEnabled reads back false", prefs.viKoSpatialAutocorrectEnabled)
        assertFalse("raw pref key stores false", rawPrefs.getBoolean("vi_ko_spatial_autocorrect", true))
        assertFalse(
            "fresh KeyboardPreferences instance reads false",
            KeyboardPreferences(appContext).viKoSpatialAutocorrectEnabled
        )

        prefs.viKoSpatialAutocorrectEnabled = true
        assertTrue("viKoSpatialAutocorrectEnabled reads back true", prefs.viKoSpatialAutocorrectEnabled)
        assertTrue("raw pref key stores true", rawPrefs.getBoolean("vi_ko_spatial_autocorrect", false))
        assertTrue(
            "fresh KeyboardPreferences instance reads true",
            KeyboardPreferences(appContext).viKoSpatialAutocorrectEnabled
        )
    }

    @Test
    fun v2LanguageAndInputMethodPreferences_defaultsAndRoundTrips() {
        val rawPrefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val prefs = KeyboardPreferences(appContext)

        // 1) bilingualEnViEnabled: default false, toggles cleanly and persists across instances
        assertFalse("bilingualEnViEnabled defaults to false", prefs.bilingualEnViEnabled)
        assertFalse("bilingual_en_vi_enabled not yet written before toggle", rawPrefs.contains("bilingual_en_vi_enabled"))

        prefs.bilingualEnViEnabled = true
        assertTrue("bilingualEnViEnabled reads back true", prefs.bilingualEnViEnabled)
        assertTrue("raw pref stores true", rawPrefs.getBoolean("bilingual_en_vi_enabled", false))
        assertTrue(
            "fresh KeyboardPreferences instance reads true",
            KeyboardPreferences(appContext).bilingualEnViEnabled
        )

        prefs.bilingualEnViEnabled = false
        assertFalse("bilingualEnViEnabled reads back false", prefs.bilingualEnViEnabled)
        assertFalse(
            "fresh KeyboardPreferences instance reads false",
            KeyboardPreferences(appContext).bilingualEnViEnabled
        )

        // 2) viInputMethod: default "telex", switches to "vni" and back, normalizes unknown values to "telex"
        assertEquals("viInputMethod defaults to telex", KeyboardPreferences.VI_INPUT_TELEX, prefs.viInputMethod)
        prefs.viInputMethod = KeyboardPreferences.VI_INPUT_VNI
        assertEquals("viInputMethod reads back vni", "vni", prefs.viInputMethod)
        assertEquals("raw pref stores vni", "vni", rawPrefs.getString("vi_input_method", null))
        assertEquals(
            "fresh KeyboardPreferences instance reads vni",
            "vni",
            KeyboardPreferences(appContext).viInputMethod
        )

        prefs.viInputMethod = "invalid_method"
        assertEquals("invalid viInputMethod normalizes to telex", "telex", prefs.viInputMethod)
        assertEquals(
            "fresh KeyboardPreferences instance reads normalized telex",
            "telex",
            KeyboardPreferences(appContext).viInputMethod
        )

        // 3) koLayoutStyle: default "2beolsik", switches to "cheonjiin" and back, normalizes unknown values to "2beolsik"
        assertEquals("koLayoutStyle defaults to 2beolsik", KeyboardPreferences.KO_LAYOUT_2BEOLSIK, prefs.koLayoutStyle)
        prefs.koLayoutStyle = KeyboardPreferences.KO_LAYOUT_CHEONJIIN
        assertEquals("koLayoutStyle reads back cheonjiin", "cheonjiin", prefs.koLayoutStyle)
        assertEquals("raw pref stores cheonjiin", "cheonjiin", rawPrefs.getString("ko_layout_style", null))
        assertEquals(
            "fresh KeyboardPreferences instance reads cheonjiin",
            "cheonjiin",
            KeyboardPreferences(appContext).koLayoutStyle
        )

        prefs.koLayoutStyle = "unknown_layout"
        assertEquals("invalid koLayoutStyle normalizes to 2beolsik", "2beolsik", prefs.koLayoutStyle)
        assertEquals(
            "fresh KeyboardPreferences instance reads normalized 2beolsik",
            "2beolsik",
            KeyboardPreferences(appContext).koLayoutStyle
        )
    }

    @Test
    fun autoUpdateDefaultsFalseAndNotifyPersonalNgramsChangedUpdatesTimestamp() {
        val rawPrefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val prefs = KeyboardPreferences(appContext)

        assertFalse("autoUpdateEnabled defaults to false", prefs.autoUpdateEnabled)
        assertFalse("auto_update_enabled not written before toggle", rawPrefs.contains("auto_update_enabled"))
        assertEquals("personal_ngrams_reload_at absent initially", 0L, rawPrefs.getLong("personal_ngrams_reload_at", 0L))

        val before = System.currentTimeMillis()
        prefs.notifyPersonalNgramsChanged()
        val after = System.currentTimeMillis()
        val firstTs = rawPrefs.getLong("personal_ngrams_reload_at", 0L)
        assertTrue("first timestamp >= before ($firstTs >= $before)", firstTs >= before)
        assertTrue("first timestamp <= after ($firstTs <= $after)", firstTs <= after)

        rawPrefs.edit().putLong("personal_ngrams_reload_at", 1L).commit()
        val beforeSecond = System.currentTimeMillis()
        prefs.notifyPersonalNgramsChanged()
        val secondTs = rawPrefs.getLong("personal_ngrams_reload_at", 0L)
        assertTrue("second call updates timestamp beyond stale value ($secondTs >= $beforeSecond)", secondTs >= beforeSecond && secondTs > 1L)
    }

    @Test
    fun topBarSlotPreferences_defaultsRoundTripNormalizationAndSwap() {
        val rawPrefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val prefs = KeyboardPreferences(appContext)

        // 1) Defaults match TopBarSlotCatalog across all 4 properties and aggregate list
        assertEquals(TopBarSlotCatalog.ACTION_DICTATION, prefs.topBarSlotLeftOuter)
        assertEquals(TopBarSlotCatalog.ACTION_NONE, prefs.topBarSlotLeftInner)
        assertEquals(TopBarSlotCatalog.ACTION_NONE, prefs.topBarSlotRightInner)
        assertEquals(TopBarSlotCatalog.ACTION_CLIPBOARD, prefs.topBarSlotRightOuter)
        assertEquals(TopBarSlotCatalog.DEFAULT_SLOTS, prefs.topBarSlots)

        // 2) Round-trip all 4 individual topBarSlot* prefs and verify fresh instance persistence
        prefs.topBarSlotLeftOuter = TopBarSlotCatalog.ACTION_EMOJI
        prefs.topBarSlotLeftInner = TopBarSlotCatalog.ACTION_UNDO
        prefs.topBarSlotRightInner = TopBarSlotCatalog.ACTION_REDO
        prefs.topBarSlotRightOuter = TopBarSlotCatalog.ACTION_SETTINGS

        assertEquals(TopBarSlotCatalog.ACTION_EMOJI, rawPrefs.getString("top_bar_slot_left_outer", null))
        assertEquals(TopBarSlotCatalog.ACTION_UNDO, rawPrefs.getString("top_bar_slot_left_inner", null))
        assertEquals(TopBarSlotCatalog.ACTION_REDO, rawPrefs.getString("top_bar_slot_right_inner", null))
        assertEquals(TopBarSlotCatalog.ACTION_SETTINGS, rawPrefs.getString("top_bar_slot_right_outer", null))

        val reloaded = KeyboardPreferences(appContext)
        assertEquals(TopBarSlotCatalog.ACTION_EMOJI, reloaded.topBarSlotLeftOuter)
        assertEquals(TopBarSlotCatalog.ACTION_UNDO, reloaded.topBarSlotLeftInner)
        assertEquals(TopBarSlotCatalog.ACTION_REDO, reloaded.topBarSlotRightInner)
        assertEquals(TopBarSlotCatalog.ACTION_SETTINGS, reloaded.topBarSlotRightOuter)
        assertEquals(
            listOf(
                TopBarSlotCatalog.ACTION_EMOJI,
                TopBarSlotCatalog.ACTION_UNDO,
                TopBarSlotCatalog.ACTION_REDO,
                TopBarSlotCatalog.ACTION_SETTINGS
            ),
            reloaded.topBarSlots
        )

        // 3) Unknown/invalid values normalize cleanly to "none"
        reloaded.topBarSlotLeftInner = "not_a_real_action"
        assertEquals(TopBarSlotCatalog.ACTION_NONE, reloaded.topBarSlotLeftInner)
        assertEquals(TopBarSlotCatalog.ACTION_NONE, KeyboardPreferences(appContext).topBarSlotLeftInner)

        // 4) Bulk setter persists & normalizes
        reloaded.topBarSlots = listOf(
            TopBarSlotCatalog.ACTION_COPY,
            "bogus_id",
            TopBarSlotCatalog.ACTION_PASTE,
            TopBarSlotCatalog.ACTION_HIDE
        )
        assertEquals(
            listOf(
                TopBarSlotCatalog.ACTION_COPY,
                TopBarSlotCatalog.ACTION_NONE,
                TopBarSlotCatalog.ACTION_PASTE,
                TopBarSlotCatalog.ACTION_HIDE
            ),
            KeyboardPreferences(appContext).topBarSlots
        )

        // 5) Swap semantics: placing an action already in another slot swaps the two slots cleanly
        val afterSwap1 = reloaded.setTopBarSlotWithSwap(TopBarSlotCatalog.LEFT_OUTER, TopBarSlotCatalog.ACTION_PASTE)
        assertEquals(
            listOf(
                TopBarSlotCatalog.ACTION_PASTE,
                TopBarSlotCatalog.ACTION_NONE,
                TopBarSlotCatalog.ACTION_COPY,
                TopBarSlotCatalog.ACTION_HIDE
            ),
            afterSwap1
        )
        assertEquals(afterSwap1, KeyboardPreferences(appContext).topBarSlots)

        // Moving an action into an empty ("none") slot swaps "none" back to the origin slot
        val afterSwap2 = reloaded.setTopBarSlotWithSwap(TopBarSlotCatalog.LEFT_INNER, TopBarSlotCatalog.ACTION_HIDE)
        assertEquals(
            listOf(
                TopBarSlotCatalog.ACTION_PASTE,
                TopBarSlotCatalog.ACTION_HIDE,
                TopBarSlotCatalog.ACTION_COPY,
                TopBarSlotCatalog.ACTION_NONE
            ),
            afterSwap2
        )

        // Setting the same action is a no-op; out-of-range index leaves slots untouched; setting "none" clears only target slot
        assertEquals(afterSwap2, reloaded.setTopBarSlotWithSwap(TopBarSlotCatalog.LEFT_OUTER, TopBarSlotCatalog.ACTION_PASTE))
        assertEquals(afterSwap2, reloaded.setTopBarSlotWithSwap(-1, TopBarSlotCatalog.ACTION_SETTINGS))
        assertEquals(afterSwap2, reloaded.setTopBarSlotWithSwap(4, TopBarSlotCatalog.ACTION_SETTINGS))
        val afterClear = reloaded.setTopBarSlotWithSwap(TopBarSlotCatalog.LEFT_INNER, TopBarSlotCatalog.ACTION_NONE)
        assertEquals(
            listOf(
                TopBarSlotCatalog.ACTION_PASTE,
                TopBarSlotCatalog.ACTION_NONE,
                TopBarSlotCatalog.ACTION_COPY,
                TopBarSlotCatalog.ACTION_NONE
            ),
            afterClear
        )
        assertEquals(afterClear, KeyboardPreferences(appContext).topBarSlots)
        val nonNone = afterClear.filter { it != TopBarSlotCatalog.ACTION_NONE }
        assertEquals("non-none actions must remain unique after swaps", nonNone.toSet().size, nonNone.size)
    }

    // =========================================================================
    // Reflection helpers for JVM fallback verification
    // =========================================================================

    private fun readCoreHandle(service: JboardInputMethodService): Long {
        val f = JboardInputMethodService::class.java.getDeclaredField("coreHandle")
        f.isAccessible = true
        return f.getLong(service)
    }

    private fun readFallbackState(service: JboardInputMethodService): Any? {
        val handle = readCoreHandle(service)
        if (handle == 0L) return null
        val mapField = JboardCore::class.java.getDeclaredField("fallbackStates")
        mapField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val map = mapField.get(JboardCore) as Map<Long, Any>
        return map[handle]
    }

    private fun readFallbackViModernIosTone(service: JboardInputMethodService): Boolean {
        val state = readFallbackState(service) ?: error("Expected active FallbackState")
        val field = state.javaClass.getDeclaredField("viModernIosTone")
        field.isAccessible = true
        return field.getBoolean(state)
    }

    private fun readFallbackTouchCount(service: JboardInputMethodService, langCode: Int): Int {
        val state = readFallbackState(service) ?: return 0
        val field = state.javaClass.getDeclaredField("touchCounts")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val counts = field.get(state) as Map<Int, Int>
        return counts[langCode] ?: 0
    }
}
