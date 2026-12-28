package com.jboard.keyboard.service

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import com.jboard.keyboard.core.JboardCore
import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ui.TouchOffsetResetter
import com.jboard.keyboard.ui.TypingHarness
import com.jboard.keyboard.view.TextEditPanelView
import com.jboard.keyboard.view.ToolCatalog
import com.jboard.keyboard.view.ToolsBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class JboardImeIntegrationTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("jboard_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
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

    private fun TypingHarness.enter() {
        val ret = keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.RETURN }
        service.onKey(ret)
        idle(20)
    }

    private fun TypingHarness.backspace() {
        service.onDelete()
        idle(20)
    }

    @Test
    fun vietnameseLayoutMetadataQwertyRowsAndCompleteAccents() {
        assertEquals("Tiếng Việt (Telex)", LanguageLayout.VIETNAMESE.displayName)
        assertEquals("vi_VN", LanguageLayout.VIETNAMESE.localeCode)
        assertEquals(LanguageLayout.VIETNAMESE, LanguageLayout.fromLocale("vi_VN"))
        assertEquals(LanguageLayout.VIETNAMESE, LanguageLayout.fromLocale("vi"))

        assertEquals(
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"),
            KeyboardLayoutFactory.baseLetterRows(LanguageLayout.VIETNAMESE)
        )

        val lower = KeyboardLayoutFactory.createLayout(LanguageLayout.VIETNAMESE, KeyboardMode.LOWERCASE)
        val keysByLabel = lower.rows.flatten().associateBy { it.label }
        assertTrue(keysByLabel["a"]!!.accents.containsAll(listOf("a", "ă", "â", "à", "á", "ả", "ã", "ạ", "ằ", "ắ", "ẳ", "ẵ", "ặ", "ầ", "ấ", "ẩ", "ẫ", "ậ")))
        assertTrue(keysByLabel["e"]!!.accents.containsAll(listOf("e", "ê", "è", "é", "ẻ", "ẽ", "ẹ", "ề", "ế", "ể", "ễ", "ệ")))
        assertTrue(keysByLabel["i"]!!.accents.containsAll(listOf("i", "ì", "í", "ỉ", "ĩ", "ị")))
        assertTrue(keysByLabel["o"]!!.accents.containsAll(listOf("o", "ô", "ơ", "ò", "ó", "ỏ", "õ", "ọ", "ồ", "ố", "ổ", "ỗ", "ộ", "ờ", "ớ", "ở", "ỡ", "ợ")))
        assertTrue(keysByLabel["u"]!!.accents.containsAll(listOf("u", "ư", "ù", "ú", "ủ", "ũ", "ụ", "ừ", "ứ", "ử", "ữ", "ự")))
        assertTrue(keysByLabel["y"]!!.accents.containsAll(listOf("y", "ỳ", "ý", "ỷ", "ỹ", "ỵ")))
        assertTrue(keysByLabel["d"]!!.accents.containsAll(listOf("d", "đ")))

        val upper = KeyboardLayoutFactory.createLayout(LanguageLayout.VIETNAMESE, KeyboardMode.UPPERCASE)
        val upperKeys = upper.rows.flatten().associateBy { it.label }
        assertTrue(upperKeys["D"]!!.accents.containsAll(listOf("D", "Đ")))
        assertTrue(upperKeys["U"]!!.accents.containsAll(listOf("U", "Ư", "Ự")))
    }

    @Test
    fun defaultEnabledLanguagesAndGlobeCyclingWithVoiceLocaleMapping() {
        val prefs = KeyboardPreferences(appContext)
        assertEquals(
            listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN),
            prefs.enabledLanguages
        )

        withHarness { h ->
            assertEquals(LanguageLayout.QWERTY, h.service.activeLanguageForTest())
            assertEquals("en-US", h.service.voiceLocaleForTest())

            h.service.onLanguageSwitch()
            h.idle(20)
            assertEquals(LanguageLayout.VIETNAMESE, h.service.activeLanguageForTest())
            assertEquals("vi-VN", h.service.voiceLocaleForTest())

            h.service.onLanguageSwitch()
            h.idle(20)
            assertEquals(LanguageLayout.KOREAN, h.service.activeLanguageForTest())
            assertEquals("ko-KR", h.service.voiceLocaleForTest())

            h.service.onLanguageSwitch()
            h.idle(20)
            assertEquals(LanguageLayout.QWERTY, h.service.activeLanguageForTest())
            assertEquals("en-US", h.service.voiceLocaleForTest())
        }
    }

    @Test
    fun vietnameseTelexWToUAndNoAutocorrectOnSpace() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autocorrectEnabled = true
        }) { h ->
            assertEquals(LanguageLayout.VIETNAMESE, h.service.activeLanguageForTest())

            h.raw("w")
            assertEquals("ư", h.text)
            assertEquals("ư" to "w", h.service.viStateForTest())

            h.space()
            assertEquals("ư ", h.text)

            h.raw("W")
            assertEquals("ư Ư", h.text)
            h.space()
            assertEquals("ư Ư ", h.text)

            // ww -> w
            h.raw("ww")
            assertEquals("ư Ư w", h.text)
            h.space()
            assertEquals("ư Ư w ", h.text)
        }
    }

    @Test
    fun vietnameseWfhTextReplacementAndBackspaceUndo() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("wfh", "Work from home", instant = false)

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
        }) { h ->
            h.service.syncCoreShortcutsForTest()

            h.raw("wfh")
            // Raw buffer preserves "wfh" even while Telex transforms leading 'w' into 'ư'
            assertEquals("wfh", h.service.viStateForTest().second)

            h.space()
            assertEquals("Work from home ", h.text)

            // 1-tap Backspace Undo restores original shortcut "wfh"
            h.backspace()
            assertEquals("wfh", h.text)
        }
    }

    @Test
    fun vietnameseBackspaceReopensWordViaViRebuildAndShowsPersonalSuggestions() {
        val userDb = UserDictionaryDb.getInstance(appContext)
        userDb.insertOrIncrementWord("jboardvn", LanguageLayout.VIETNAMESE.name)

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            predictiveTextEnabled = true
        }) { h ->
            h.service.syncCoreShortcutsForTest()

            h.raw("jboard")
            assertTrue(
                "Expected personal VI word in suggestion strip, got: ${h.suggestions}",
                h.suggestions.any { it.equals("jboardvn", ignoreCase = true) }
            )

            // Space commits exact typed text WITHOUT autocorrecting to jboardvn
            h.space()
            assertEquals("jboard ", h.text)

            // Backspace across the space reopens "jboard" into VI composing state via viRebuild
            h.backspace()
            assertEquals("jboard", h.text)
            assertEquals("jboard", h.service.viStateForTest().first)
        }
    }

    @Test
    fun englishTypingTextReplacementInstantExpandAndUndo() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("wfh", "Work from home", instant = false)
        trm.addOrUpdateShortcut(";mail", "jack@example.com", instant = true)

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()

            // Space trigger + Backspace Undo
            h.raw("wfh")
            h.space()
            assertEquals("Work from home ", h.text)

            h.backspace()
            assertEquals("wfh", h.text)

            // Space right after Undo keeps "wfh " literal; then Instant Expand + Backspace Undo
            h.space()
            h.raw(";mail")
            assertEquals("wfh jack@example.com", h.text)

            h.backspace()
            assertEquals("wfh ;mail", h.text)
        }
    }

    @Test
    fun koreanTwoBeolsikMultiSyllableBufferTextReplacementAndUndo() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("안녕", "안녕하세요!", instant = false)

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
        }) { h ->
            h.service.syncCoreShortcutsForTest()

            h.raw("ㅇㅏㄴㄴㅕㅇ")
            assertEquals("안녕", h.text)
            assertEquals("안녕", h.service.koWordBufferForTest())

            // Space expands multi-syllable Korean shortcut
            h.space()
            assertEquals("안녕하세요! ", h.text)

            // 1-tap Backspace Undo restores "안녕"
            h.backspace()
            assertEquals("안녕", h.text)

            // Jamo-level backspace on compound batchim ㄷㅏㄹㄱ -> 달
            h.space()
            h.raw("ㄷㅏㄹㄱ")
            h.backspace()
            h.space()
            assertEquals("안녕 달 ", h.text)
        }
    }

    @Test
    fun keyboardViewWiresDynamicHitTargetAndKeyGridHooks() {
        withHarness { h ->
            assertNotNull("onKeyGridMeasured should be wired to JboardCore", h.keyboard.onKeyGridMeasured)
            assertNotNull("touchResolver should be wired to JboardCore", h.keyboard.touchResolver)
            assertNotNull("KeyGridSnapshot should be exportable after layout", h.keyboard.exportKeyGrid())
        }
    }

    @Test
    fun touchOffsetResetterTriggersCoreResetAndOnCreateLogsCoreStatus() {
        ShadowLog.clear()
        withHarness { h ->
            val handle = h.service.coreHandleForTest()
            assertTrue("coreHandle should be initialized", handle != 0L)

            val logs = ShadowLog.getLogsForTag("JboardInputMethodService")
            assertTrue(
                "onCreate() must log JboardCore native load/handle status, got: ${logs.map { it.msg }}",
                logs.any { it.msg.contains("JboardCore") && it.msg.contains("handle=$handle") }
            )

            assertEquals(0, h.service.touchOffsetResetCountForTest)
            TouchOffsetResetter.reset(appContext)
            assertEquals(
                "TouchOffsetResetter.PREF_RESET_AT must trigger immediate JboardCore.resetTouchOffsets()",
                1,
                h.service.touchOffsetResetCountForTest
            )
        }
    }

    @Test
    fun syncCoreShortcutsPreservesLangScopeForCoreAndImeMatching() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("ko", "không", instant = false, lang = "vi")
        trm.addOrUpdateShortcut("omw", "On my way!", instant = false, lang = "en")
        trm.addOrUpdateShortcut("wfh", "Work from home", instant = false, lang = "all")

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = false
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()
            val handle = h.service.coreHandleForTest()

            // Verify synced JSON in JboardCore preserves `lang` scoping.
            assertEquals("không", JboardCore.matchShortcut(handle, "ko", "ko", true, "vi"))
            assertNull("VI-scoped shortcut must not match in EN", JboardCore.matchShortcut(handle, "ko", "ko", true, "en"))
            assertEquals("On my way!", JboardCore.matchShortcut(handle, "omw", "omw", true, "en"))
            assertNull("EN-scoped shortcut must not match in VI", JboardCore.matchShortcut(handle, "omw", "omw", true, "vi"))
            assertEquals("Work from home", JboardCore.matchShortcut(handle, "wfh", "ừh", true, "vi"))

            // End-to-end IME typing in EN: "ko" stays literal, "omw" expands.
            h.raw("ko")
            h.space()
            assertEquals("ko ", h.text)

            h.raw("omw")
            h.space()
            assertEquals("ko On my way! ", h.text)

            // Switch to VI: "ko" expands to "không".
            h.service.onLanguageSelected(LanguageLayout.VIETNAMESE)
            h.idle(20)
            h.raw("ko")
            h.space()
            assertEquals("ko On my way! không ", h.text)
        }
    }

    @Test
    fun vietnameseInlineToneEditOnCommittedWordAndAfterBackspace() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            // 1. Type "sữa " directly into field (simulating already-committed Vietnamese word).
            h.field.setText("sữa ")
            h.field.setSelection(4)
            h.service.onUpdateSelection(0, 0, 4, 4, -1, -1)

            // 2. Backspace deletes space and reopens "sữa"; simulate async onUpdateSelection from EditText.
            h.backspace()
            h.service.onUpdateSelection(4, 4, 3, 3, -1, -1)
            assertEquals("sữa", h.text)
            assertEquals("reopenVietnameseWord must survive stale onUpdateSelection", "sữa", h.service.viStateForTest().first)

            // 3. Typing 'r' feeds into the reopened composing word (native Rust turns "sữa"+'r' -> "sửa"; JVM fallback appends).
            h.raw("r")
            val expectedAfterR = if (JboardCore.isNativeLoaded) "sửa" else "sữar"
            assertEquals(expectedAfterR, h.text)

            // 4. Commit and simulate moving cursor back to the end of an already-committed word (viComposing == "").
            h.space()
            h.field.setText("sửa sữa ")
            h.field.setSelection(7)
            h.service.onUpdateSelection(8, 8, 7, 7, -1, -1)
            assertEquals("", h.service.viStateForTest().first)

            // Typing 'r' at "sữa|" must auto-reattach "sữa" before pushing 'r'!
            h.raw("r")
            val expectedInline = if (JboardCore.isNativeLoaded) "sửa sửa " else "sửa sữar "
            assertEquals(expectedInline, h.text)
            assertEquals(expectedAfterR, h.service.viStateForTest().first)
        }
    }

    @Test
    fun vietnameseShortcutUndoSurvivesSelectionCallbackAndSuppressesReExpansion() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("v", "vậy", instant = false, lang = "vi")

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()

            // Type "v " -> expands to "vậy ".
            h.raw("v")
            h.space()
            assertEquals("vậy ", h.text)

            // Simulate Android firing async onUpdateSelection right after expansion (previously wiped pendingShortcutUndo!).
            h.service.onUpdateSelection(1, 1, 4, 4, -1, -1)

            // Press Backspace -> undoes to literal "v" and suppresses re-expansion once.
            h.backspace()
            assertEquals("v", h.text)

            // Press Space -> MUST keep literal "v " instead of re-expanding to "vậy "!
            h.space()
            assertEquals("v ", h.text)

            // Next word: "v " expands normally again!
            h.raw("v")
            h.space()
            assertEquals("v vậy ", h.text)
        }
    }

    @Test
    fun clipboardUpdateClipTextAndQuickPasteTimestampOffer() {
        val db = com.jboard.keyboard.clipboard.ClipboardDatabase(appContext)
        val id = db.addClip("hello world")
        assertTrue(id > 0)
        assertTrue(db.updateClipText(id, "edited clipboard text"))
        val updated = db.getAllClips().first { it.id == id }
        assertEquals("edited clipboard text", updated.text)

        val helper = com.jboard.keyboard.clipboard.ClipboardManagerHelper(appContext)
        var offered: String? = null
        helper.onNewClipAvailable = { offered = it }
        helper.copyToClipboard("fresh samsung style clip")
        helper.checkCurrentClip()
        assertEquals("fresh samsung style clip", offered)
    }

    @Test
    fun spatialAutocorrectViKoEnOnSpaceAndPunctuationAndSurfacedInStrip() {
        // Vietnamese: Space + punctuation + strip surfacing
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = true
            predictiveTextEnabled = true
            autoCapitalizationEnabled = false
            autoSpaceAfterPunctuation = false
        }) { h ->
            h.forceCase = true
            h.raw("khômg")
            assertTrue(
                "Expected VI spatial fix 'không' in suggestion strip, got: ${h.suggestions}",
                h.suggestions.any { it.equals("không", ignoreCase = true) }
            )
            h.space()
            assertEquals("không ", h.text)

            h.raw("khômg")
            h.raw(",")
            assertEquals("không không,", h.text)
        }

        // Korean: Space + punctuation + strip surfacing
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = true
            predictiveTextEnabled = true
            autoSpaceAfterPunctuation = false
        }) { h ->
            h.raw("ㅇㅏㄴㄴㅓㅇ")
            assertEquals("안넝", h.text)
            assertTrue(
                "Expected KO spatial fix '안녕' in suggestion strip, got: ${h.suggestions}",
                h.suggestions.any { it == "안녕" }
            )
            h.space()
            assertEquals("안녕 ", h.text)

            h.raw("ㅇㅏㄴㄴㅓㅇ")
            h.raw(",")
            assertEquals("안녕 안녕,", h.text)
        }

        // English: Space + punctuation
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            autoCapitalizationEnabled = false
            autoSpaceAfterPunctuation = false
        }) { h ->
            h.forceCase = true
            h.raw("teh")
            h.space()
            assertEquals("the ", h.text)

            h.raw("teh")
            h.raw(",")
            assertEquals("the the,", h.text)
        }
    }

    @Test
    fun backspaceAfterAutocorrectDeletesOnCorrectedWordAcrossViKoEn() {
        // Vietnamese: Backspace after autocorrect deletes space then characters of "không" (NOT reverting to "khômg")
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("khômg")
            h.space()
            assertEquals("không ", h.text)

            h.backspace()
            h.service.onUpdateSelection(6, 6, 5, 5, -1, -1)
            assertEquals("không", h.text)
            h.backspace()
            assertEquals("khôn", h.text)
            h.backspace()
            assertEquals("khô", h.text)
        }

        // Korean: Backspace after autocorrect deletes space then jamo of "안녕" (NOT reverting to "안넝")
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = true
            doubleSpacePeriodEnabled = true
        }) { h ->
            h.raw("ㅇㅏㄴㄴㅓㅇ")
            h.space()
            assertEquals("안녕 ", h.text)

            h.backspace()
            h.service.onUpdateSelection(3, 3, 2, 2, -1, -1)
            assertEquals("안녕", h.text)
            h.backspace()
            assertEquals("안녀", h.text)
            h.backspace()
            assertEquals("안ㄴ", h.text)
        }

        // English: Backspace after autocorrect deletes space then characters of "the" (NOT reverting to "teh")
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("teh")
            h.space()
            assertEquals("the ", h.text)

            h.backspace()
            h.service.onUpdateSelection(4, 4, 3, 3, -1, -1)
            assertEquals("the", h.text)
            h.backspace()
            assertEquals("th", h.text)
            h.backspace()
            assertEquals("t", h.text)
        }
    }

    @Test
    fun manualEditLockPreservesBackspacedWordWhileKeepingSuggestionsOnStrip() {
        // Vietnamese: backspace into committed word sets manualEditNoAutocorrect, keeps strip suggestions, preserves verbatim on Space
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = true
            predictiveTextEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.field.setText("khômg ")
            h.field.setSelection(6)
            h.service.onUpdateSelection(0, 0, 6, 6, -1, -1)

            // Backspace across space reopens "khômg"
            h.backspace()
            assertEquals("khômg", h.text)
            assertTrue("Reopening existing VI word must set manualEditNoAutocorrect", h.service.isManualEditNoAutocorrectForTest())
            assertTrue(
                "Suggestions must still appear on strip during manual edit lock, got: ${h.suggestions}",
                h.suggestions.any { it.equals("không", ignoreCase = true) }
            )

            // Space preserves the manual edit verbatim
            h.space()
            assertEquals("khômg ", h.text)
            assertFalse("Committing Space must clear manualEditNoAutocorrect", h.service.isManualEditNoAutocorrectForTest())

            // Next fresh word autocorrects normally
            h.raw("khômg")
            h.space()
            assertEquals("khômg không ", h.text)
        }

        // English: backspace into committed word sets manualEditNoAutocorrect and preserves verbatim on punctuation
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            predictiveTextEnabled = true
            autoCapitalizationEnabled = false
            autoSpaceAfterPunctuation = false
        }) { h ->
            h.forceCase = true
            h.field.setText("teh ")
            h.field.setSelection(4)
            h.service.onUpdateSelection(0, 0, 4, 4, -1, -1)

            h.backspace()
            assertEquals("teh", h.text)
            assertTrue("Reopening existing EN word must set manualEditNoAutocorrect", h.service.isManualEditNoAutocorrectForTest())

            h.raw(",")
            assertEquals("teh,", h.text)
            assertFalse(h.service.isManualEditNoAutocorrectForTest())
        }
    }

    @Test
    fun spatialAutocorrectRespectsPreferencesFieldGuardrailsAndTextReplacementPriority() {
        // 1. viKoSpatialAutocorrectEnabled = false disables VI/KO spatial autocorrect while EN still works
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = false
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("khômg")
            h.space()
            assertEquals("khômg ", h.text)

            h.service.onLanguageSelected(LanguageLayout.KOREAN)
            h.idle(20)
            h.raw("ㅇㅏㄴㄴㅓㅇ")
            h.space()
            assertEquals("khômg 안넝 ", h.text)

            h.service.onLanguageSelected(LanguageLayout.QWERTY)
            h.idle(20)
            h.raw("teh")
            h.space()
            assertEquals("khômg 안넝 the ", h.text)
        }

        // 2. autocorrectEnabled = false disables all autocorrect
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = false
            viKoSpatialAutocorrectEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("teh")
            h.space()
            assertEquals("teh ", h.text)
        }

        // 3. Email / Password field guardrails block autocorrect
        val restrictedInputTypes = listOf(
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD
        )
        for (restrictedType in restrictedInputTypes) {
            withHarness(inputType = restrictedType, configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.VIETNAMESE
                autocorrectEnabled = true
                viKoSpatialAutocorrectEnabled = true
                autoCapitalizationEnabled = false
            }) { h ->
                h.forceCase = true
                h.raw("khômg")
                h.space()
                assertEquals("Guardrail failed for inputType=$restrictedType", "khômg ", h.text)

                h.service.onLanguageSelected(LanguageLayout.QWERTY)
                h.idle(20)
                h.raw("teh")
                h.space()
                assertEquals("Guardrail failed for EN inputType=$restrictedType", "khômg teh ", h.text)
            }
        }

        // 4. Text Replacement priority beats spatial autocorrect
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("khômg", "CUSTOM_PHRASE", instant = false, lang = "vi")
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()
            h.raw("khômg")
            h.space()
            assertEquals("CUSTOM_PHRASE ", h.text)
        }
    }

    @Test
    fun vietnameseTelexPausesOnInlineHandlesPathsUrlsAndDigits() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            // After '@', 'w' must NOT turn into 'ư'
            h.field.setText("@")
            h.field.setSelection(1)
            h.raw("w")
            assertEquals("@w", h.text)

            // After "google.", 'w' must NOT turn into 'ư'
            h.field.setText("google.")
            h.field.setSelection(7)
            h.raw("w")
            assertEquals("google.w", h.text)

            // After digit "2", 'w' must NOT turn into 'ư'
            h.field.setText("2")
            h.field.setSelection(1)
            h.raw("w")
            assertEquals("2w", h.text)

            // Normal Vietnamese word after space still converts 'w' -> 'ư'
            h.field.setText("2w ")
            h.field.setSelection(3)
            h.raw("w")
            assertEquals("2w ư", h.text)
        }
    }

    private fun findTextViewByText(root: View, text: String): TextView? {
        if (root is TextView && root.text?.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextViewByText(root.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }

    @Test
    fun textEditPanelActionsCursorSelectionClipboardAndMenus() {
        assertNotNull("text_edit must be registered in ToolCatalog.ALL", ToolCatalog.byId("text_edit"))
        assertTrue("text_edit must be in KeyboardPreferences.ALL_GLOBE_MENU_ITEMS", "text_edit" in KeyboardPreferences.ALL_GLOBE_MENU_ITEMS)

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            globeMenuItems = listOf("languages", "text_edit", "settings")
            toolbarTools = listOf("text_edit", "numpad", "clipboard")
        }) { h ->
            // Emoji/Globe menu retains "text_edit", displays "Text Editing", and opens TextEditPanelView
            assertTrue("globeMenuItems must retain text_edit", "text_edit" in h.prefs.globeMenuItems)
            assertTrue("Emoji/Globe menu must offer Text Editing", "Text Editing" in h.service.globeMenuLabelsForTest())
            val globeContent = h.service.buildGlobeContextMenuForTest().buildContent()
            val globeTextEditRow = findTextViewByText(globeContent, "Text Editing")
            assertNotNull("Text Editing row must exist in Emoji/Globe menu", globeTextEditRow)
            globeTextEditRow!!.performClick()
            h.idle(20)
            val panelFromGlobe = h.service.textEditPanelForTest()
            assertNotNull("TextEditPanelView must open from Emoji/Globe menu", panelFromGlobe)
            assertEquals(View.VISIBLE, panelFromGlobe!!.visibility)
            panelFromGlobe.findViewWithTag<View>(TextEditPanelView.TAG_CLOSE).performClick()
            h.idle(10)
            assertEquals(View.GONE, panelFromGlobe.visibility)

            // Period menu exposes Text Editing trigger
            val periodMenu = h.service.buildPeriodContextMenuForTest()
            assertTrue("Period menu must offer Text Editing", "Text Editing" in periodMenu.titlesForTest())

            // Tools bar exposes Text Editing trigger when configured
            h.service.showToolsBar(null)
            h.idle(20)
            val bar = ToolsBar.lastForTest()
            assertNotNull("ToolsBar should be visible", bar)
            assertTrue("ToolsBar should include Text Editing", "Text Editing" in bar!!.descriptionsForTest())
            bar.tapForTest("Text Editing")
            h.idle(20)
            ToolsBar.dismissAll()

            val panel = h.service.textEditPanelForTest()
            assertNotNull("TextEditPanelView must be created", panel)
            assertEquals(View.VISIBLE, panel!!.visibility)

            h.field.setText("hello world")
            h.field.setSelection(5) // "hello| world"

            // Left / Right cursor movement
            panel.findViewWithTag<View>(TextEditPanelView.TAG_ARROW_LEFT).performClick()
            h.idle(10)
            assertEquals(4, h.field.selectionStart)
            assertEquals(4, h.field.selectionEnd)

            panel.findViewWithTag<View>(TextEditPanelView.TAG_ARROW_RIGHT).performClick()
            h.idle(10)
            assertEquals(5, h.field.selectionStart)

            // Home / End line edges
            panel.findViewWithTag<View>(TextEditPanelView.TAG_HOME).performClick()
            h.idle(10)
            assertEquals(0, h.field.selectionStart)

            panel.findViewWithTag<View>(TextEditPanelView.TAG_END).performClick()
            h.idle(10)
            assertEquals(11, h.field.selectionStart)

            // Select toggle + Left extends selection
            panel.findViewWithTag<View>(TextEditPanelView.TAG_SELECT).performClick()
            assertTrue(panel.isSelecting)
            repeat(5) {
                panel.findViewWithTag<View>(TextEditPanelView.TAG_ARROW_LEFT).performClick()
            }
            h.idle(10)
            assertEquals(6, h.field.selectionStart)
            assertEquals(11, h.field.selectionEnd)

            // Select All selects entire field
            panel.findViewWithTag<View>(TextEditPanelView.TAG_SELECT_ALL).performClick()
            h.idle(10)
            assertEquals(0, h.field.selectionStart)
            assertEquals(11, h.field.selectionEnd)

            // Up / Down / Copy / Cut / Paste do not crash and reset selecting state on Cut/Copy/Paste
            panel.findViewWithTag<View>(TextEditPanelView.TAG_ARROW_UP).performClick()
            panel.findViewWithTag<View>(TextEditPanelView.TAG_ARROW_DOWN).performClick()
            panel.findViewWithTag<View>(TextEditPanelView.TAG_COPY).performClick()
            assertFalse(panel.isSelecting)
            panel.findViewWithTag<View>(TextEditPanelView.TAG_PASTE).performClick()
            panel.findViewWithTag<View>(TextEditPanelView.TAG_CUT).performClick()

            // Close returns to main keyboard
            panel.findViewWithTag<View>(TextEditPanelView.TAG_CLOSE).performClick()
            h.idle(10)
            assertEquals(View.GONE, panel.visibility)
        }
    }

    @Test
    fun numpadToggleFrom123PeriodMenuAndToolsBar() {
        assertNotNull("numpad must be registered in ToolCatalog.ALL", ToolCatalog.byId("numpad"))

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            toolbarTools = listOf("numpad", "clipboard")
        }) { h ->
            assertEquals(KeyboardMode.UPPERCASE, h.service.currentModeForTest())

            // Real UI trigger: long-pressing the 123 (KeyType.SWITCH_NUMERIC) key on JboardKeyboardView toggles NUMPAD
            val key123 = h.keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.SWITCH_NUMERIC }
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, key123.bounds.centerX(), key123.bounds.centerY(), 0)
            h.keyboard.onTouchEvent(down)
            down.recycle()
            h.idle(h.prefs.longPressDelayMs.toLong() + 60L)
            val up = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, key123.bounds.centerX(), key123.bounds.centerY(), 0)
            h.keyboard.onTouchEvent(up)
            up.recycle()
            h.idle(20)
            assertEquals(KeyboardMode.NUMPAD, h.service.currentModeForTest())

            val labels = h.keyboard.layout!!.rows.flatten().map { it.label }
            assertTrue("Numpad must contain digits 0..9", listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").all { it in labels })
            assertTrue("Numpad must contain ABC and 123 keys", "ABC" in labels && "123" in labels)

            // Typing digits in Numpad stays in Numpad and commits digits
            h.raw("1234")
            assertEquals("1234", h.text)
            assertEquals(KeyboardMode.NUMPAD, h.service.currentModeForTest())

            // ABC returns to LOWERCASE
            h.service.onModeChange(KeyboardMode.LOWERCASE)
            h.idle(10)
            assertEquals(KeyboardMode.LOWERCASE, h.service.currentModeForTest())

            // Period menu exposes Numpad
            val periodMenu = h.service.buildPeriodContextMenuForTest()
            assertTrue("Period menu must offer Numpad", "Numpad" in periodMenu.titlesForTest())

            // Tools bar toggles Numpad
            h.service.showToolsBar(null)
            h.idle(20)
            val bar = ToolsBar.lastForTest()!!
            assertTrue("ToolsBar should include Numpad", "Numpad" in bar.descriptionsForTest())
            bar.tapForTest("Numpad")
            h.idle(10)
            ToolsBar.dismissAll()
            assertEquals(KeyboardMode.NUMPAD, h.service.currentModeForTest())
        }
    }

    @Test
    fun cheonjiinKoreanLayoutTypingAndBackspace() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koLayoutStyle = KeyboardPreferences.KO_LAYOUT_CHEONJIIN
            autoCapitalizationEnabled = false
        }) { h ->
            assertEquals(LanguageLayout.KOREAN, h.service.activeLanguageForTest())
            val layout = h.keyboard.layout!!
            assertEquals(4, layout.rows.size)
            val labels = layout.rows.flatten().map { it.label }
            assertTrue("Cheonjiin layout must have ㅣ ㆍ ㅡ", listOf("ㅣ", "ㆍ", "ㅡ").all { it in labels })
            assertTrue("Cheonjiin layout must have consonant groups", listOf("ㄱㅋ", "ㄴㄹ", "ㄷㅌ", "ㅂㅍ", "ㅅㅎ", "ㅈㅊ", "ㅇㅁ").all { it in labels })

            // Type "한글" via Cheonjiin key labels:
            // ㅎ = ㅅㅎ x2, ㅏ = ㅣ + ㆍ, ㄴ = ㄴㄹ
            // ㄱ = ㄱㅋ, ㅡ = ㅡ, ㄹ = ㄴㄹ x2
            for (keyLabel in listOf("ㅅㅎ", "ㅅㅎ", "ㅣ", "ㆍ", "ㄴㄹ", "ㄱㅋ", "ㅡ", "ㄴㄹ", "ㄴㄹ")) {
                h.service.onText(keyLabel, -1f, -1f)
                h.idle(5)
            }
            assertEquals("한글", h.text)
            h.space()
            assertEquals("한글", h.text) // 1st Space breaks consonant cycle on ㄹ
            h.space()
            assertEquals("한글 ", h.text) // 2nd Space emits literal space

            // Jamo-level Backspace: ㅎ + ㅣ + ㆍ = "하" -> BS -> "히" -> BS -> "ㅎ"
            for (keyLabel in listOf("ㅅㅎ", "ㅅㅎ", "ㅣ", "ㆍ")) {
                h.service.onText(keyLabel, -1f, -1f)
                h.idle(5)
            }
            assertEquals("한글 하", h.text)
            h.backspace()
            assertEquals("한글 히", h.text)
            h.backspace()
            assertEquals("한글 ㅎ", h.text)
        }
    }

    @Test
    fun vietnameseVniConfigAndBilingualSync() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            viInputMethod = KeyboardPreferences.VI_INPUT_VNI
            bilingualEnViEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            // In VNI mode, 'w' stays 'w' (not Telex 'ư')
            h.raw("w")
            assertEquals("w", h.text)
            h.space()
            assertEquals("w ", h.text)

            // In VNI mode, 'd' + '9' -> 'đ'
            h.raw("d9")
            assertEquals("w đ", h.text)
            h.space()
            assertEquals("w đ ", h.text)

            // Bilingual EN+VI allows EN autocorrect in VI mode
            val handle = h.service.coreHandleForTest()
            assertEquals("the", JboardCore.autocorrectWord(handle, JboardCore.LANG_VI, "", "", "teh"))

            // Switching preference back to Telex immediately re-enables w -> ư
            h.prefs.viInputMethod = KeyboardPreferences.VI_INPUT_TELEX
            h.idle(150)
            h.raw("w")
            assertEquals("w đ ư", h.text)
        }
    }

    @Test
    fun vietnameseAndKoreanOfflineEmojiPredictionsAndNativeGlide() {
        // 1. Vietnamese single-word and 2-word phrase emoji prediction in right slot
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            predictiveTextEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            // "yêu" -> ❤️
            h.raw("yêu")
            assertTrue("Expected ❤️ in VI suggestions for 'yêu', got: ${h.suggestions}", "❤️" in h.suggestions)
            h.space()
            assertTrue("Expected ❤️ in VI next-word suggestions after 'yêu ', got: ${h.suggestions}", "❤️" in h.suggestions)

            // 2-word phrase "cà phê" -> ☕
            h.raw("cà")
            h.space()
            h.raw("phê")
            assertTrue("Expected ☕ in VI suggestions for 'cà phê', got: ${h.suggestions}", "☕" in h.suggestions)

            // VI native glide decoding via JboardCore.decodeGlide
            val handle = h.service.coreHandleForTest()
            JboardCore.updateKeyGrid(
                handle,
                JboardCore.LANG_VI,
                chars = charArrayOf('x', 'i', 'n'),
                cx = floatArrayOf(100f, 200f, 300f),
                cy = floatArrayOf(50f, 50f, 50f),
                kw = 90f,
                kh = 90f
            )
            val glideCandidates = h.service.decodeNativeGlide(
                floatArrayOf(100f, 200f, 300f),
                floatArrayOf(50f, 50f, 50f),
                3
            )
            assertEquals(listOf("xin"), glideCandidates)
            h.service.onGlideTypingCompleted(glideCandidates)
            h.idle(10)
            assertTrue("Glided VI word 'xin' must be committed", h.text.endsWith("xin "))
        }

        // 2. Korean Hangul emoji prediction in right slot
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koLayoutStyle = KeyboardPreferences.KO_LAYOUT_2BEOLSIK
            predictiveTextEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.raw("ㅅㅏㄹㅏㅇ")
            assertEquals("사랑", h.text)
            assertTrue("Expected ❤️ in KO suggestions for '사랑', got: ${h.suggestions}", "❤️" in h.suggestions)
            h.space()
            assertTrue("Expected ❤️ in KO next-word suggestions after '사랑 ', got: ${h.suggestions}", "❤️" in h.suggestions)
        }
    }

    @Test
    fun onCreateInputViewResetsTextEditPanelView() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            globeMenuItems = listOf("languages", "text_edit", "settings")
        }) { h ->
            assertNull("textEditPanelView should start null", h.service.textEditPanelForTest())
            val globeContent = h.service.buildGlobeContextMenuForTest().buildContent()
            findTextViewByText(globeContent, "Text Editing")!!.performClick()
            h.idle(20)
            assertNotNull("textEditPanelView should be initialized after opening", h.service.textEditPanelForTest())

            h.service.onCreateInputView()
            assertNull("onCreateInputView() must reset textEditPanelView to null", h.service.textEditPanelForTest())
        }
    }

    @Test
    fun passwordFieldBlocksClipboardHistoryAndLearning() {
        val passwordTypes = listOf(
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD,
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            EditorInfo.TYPE_CLASS_NUMBER or EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD
        )
        val userDb = UserDictionaryDb.getInstance(appContext)
        val clipDb = com.jboard.keyboard.clipboard.ClipboardDatabase(appContext)
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager

        for ((idx, pwType) in passwordTypes.withIndex()) {
            clipDb.clearAll()
            withHarness(inputType = pwType, configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.VIETNAMESE
                clipboardHistoryEnabled = true
                incognitoMode = false
                autoCapitalizationEnabled = false
            }) { h ->
                h.forceCase = true
                assertTrue("Expected isPasswordField=true for inputType=$pwType", h.service.isPasswordFieldForTest())
                assertTrue(
                    "DictionaryEngine.incognito must be true in password field",
                    com.jboard.keyboard.dictionary.DictionaryEngine.shared(appContext).incognito
                )
                assertFalse("Clipboard history must be disabled in password field", h.service.clipboardHistoryEnabledForTest())

                val secretClip = "pwSecretClip_$idx"
                cm.setPrimaryClip(android.content.ClipData.newPlainText("pw", secretClip))
                h.idle(50)
                assertTrue(
                    "Clipboard clip must not be persisted in password field",
                    clipDb.getAllClips().none { it.text == secretClip }
                )

                val secretWord = "pwtokenvi$idx"
                h.raw(secretWord)
                assertEquals("wordBuffer must stay empty in password field", "", h.service.wordBufferForTest())
                h.space()
                val viWords = userDb.getAllWordsForLanguage(LanguageLayout.VIETNAMESE.name).map { it.first }
                assertFalse("Password token must not be learned into VI dictionary", secretWord in viWords)
            }
        }

        // Also exercise Korean in a password field to directly cover recordViKoCommittedWord gating
        withHarness(
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD,
            configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.KOREAN
                koLayoutStyle = KeyboardPreferences.KO_LAYOUT_2BEOLSIK
                incognitoMode = false
            }
        ) { h ->
            h.raw("ㅂㅣㅁㅣㄹ")
            h.space()
            val koWords = userDb.getAllWordsForLanguage(LanguageLayout.KOREAN.name).map { it.first }
            assertFalse("Korean password token must not be learned into KO dictionary", "비밀" in koWords)
        }
    }

    @Test
    fun decodeNativeGlideReturnsEmptyInCheonjiinMode() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koLayoutStyle = KeyboardPreferences.KO_LAYOUT_CHEONJIIN
        }) { h ->
            val handle = h.service.coreHandleForTest()
            JboardCore.updateKeyGrid(
                handle,
                JboardCore.LANG_KO,
                chars = charArrayOf('ㅅ', 'ㅏ', 'ㄹ', 'ㅇ'),
                cx = floatArrayOf(100f, 200f, 300f, 400f),
                cy = floatArrayOf(50f, 50f, 50f, 50f),
                kw = 90f,
                kh = 90f
            )
            // Trace valid path ㅅ -> ㅏ -> ㄹ -> ㅏ -> ㅇ and verify core itself decodes "사랑"
            val xs = floatArrayOf(100f, 200f, 300f, 200f, 400f)
            val ys = floatArrayOf(50f, 50f, 50f, 50f, 50f)
            assertEquals(listOf("사랑"), JboardCore.decodeGlide(handle, JboardCore.LANG_KO, xs, ys, 3))

            val candidates = h.service.decodeNativeGlide(xs, ys, 3)
            assertTrue("decodeNativeGlide must return empty in Cheonjiin mode, got: $candidates", candidates.isEmpty())
        }
    }

    @Test
    fun switchingKoreanLayoutFlushesActiveComposingSpan() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koLayoutStyle = KeyboardPreferences.KO_LAYOUT_2BEOLSIK
        }) { h ->
            // Compose "하" in 2-beolsik, then switch ko_layout_style to Cheonjiin
            h.raw("ㅎㅏ")
            assertEquals("하", h.text)
            h.prefs.koLayoutStyle = KeyboardPreferences.KO_LAYOUT_CHEONJIIN
            h.idle(200)

            // Next Cheonjiin input must append after "하" without overwriting the 2-beolsik syllable
            h.service.onText("ㄱㅋ", -1f, -1f)
            h.idle(5)
            assertEquals("하ㄱ", h.text)

            // Switch back from Cheonjiin to 2-beolsik while composing "ㄱ"
            h.prefs.koLayoutStyle = KeyboardPreferences.KO_LAYOUT_2BEOLSIK
            h.idle(200)

            // Next 2-beolsik input must append after "하ㄱ" without overwriting "ㄱ"
            h.raw("ㄴ")
            assertEquals("하ㄱㄴ", h.text)
        }
    }

    @Test
    fun cheonjiinFirstSpaceBreaksConsonantCycleWithoutEmittingSpace() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koLayoutStyle = KeyboardPreferences.KO_LAYOUT_CHEONJIIN
            autoCapitalizationEnabled = false
        }) { h ->
            // Tap ㄱㅋ once -> "ㄱ" (consonant cycle is active)
            h.service.onText("ㄱㅋ", -1f, -1f)
            h.idle(5)
            assertEquals("ㄱ", h.text)

            // 1st Space breaks consonant cycle without emitting a literal space
            h.space()
            assertEquals("ㄱ", h.text)

            // Tapping ㄱㅋ again starts a new consonant "ㄱ" instead of cycling to "ㅋ"
            h.service.onText("ㄱㅋ", -1f, -1f)
            h.idle(5)
            assertEquals("ㄱㄱ", h.text)

            // 1st Space breaks cycle on 2nd ㄱ; 2nd Space emits literal space
            h.space()
            assertEquals("ㄱㄱ", h.text)
            h.space()
            assertEquals("ㄱㄱ ", h.text)
        }
    }

    @Test
    fun fullBackupRestoredAtTriggersReloadWithoutCrash() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
        }) { h ->
            val trm = TextReplacementManager(appContext)
            trm.addOrUpdateShortcut("bkp", "backup restored", instant = false, lang = "en")

            val prefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
            prefs.edit().putLong("full_backup_restored_at", System.currentTimeMillis()).commit()
            prefs.edit().putLong("personal_ngrams_reload_at", System.currentTimeMillis() + 1L).commit()
            h.idle(200)

            val handle = h.service.coreHandleForTest()
            assertTrue("coreHandle should remain valid after reload", handle != 0L)
            assertEquals(
                "Shortcut added before full_backup_restored_at should be synced to core",
                "backup restored",
                JboardCore.matchShortcut(handle, "bkp", "bkp", true, "en")
            )
        }
    }

    @Test
    fun allLayoutsAndEmojiPanelStayLockedToKeyboardHeightSetting() {
        val density = appContext.resources.displayMetrics.density

        // 1. Top bar ON + number row ON: Alpha (5 rows), Numpad (4 rows), Emoji, TextEdit all match exact setting height.
        withHarness(configure = {
            showTopBar = true
            showNumberRow = true
            keyboardHeightFactor = 1.0f
            topSpacingDp = 8
        }) { h ->
            val kv = h.service.keyboardViewForTest()!!
            val alphaKeysH = kv.computeFixedKeyboardHeightPx()
            val expectedTotalWithBar = (46 * density).toInt() + alphaKeysH

            // Switch to 4-row NUMPAD (long-press 123): keyboard height stays locked to the 5-row setting!
            val key123 = h.keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.SWITCH_NUMERIC }
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, key123.bounds.centerX(), key123.bounds.centerY(), 0)
            h.keyboard.onTouchEvent(down)
            down.recycle()
            h.idle(h.prefs.longPressDelayMs.toLong() + 60L)
            val up = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, key123.bounds.centerX(), key123.bounds.centerY(), 0)
            h.keyboard.onTouchEvent(up)
            up.recycle()
            h.idle(20)
            assertEquals(KeyboardMode.NUMPAD, h.service.currentModeForTest())
            assertEquals(4, h.keyboard.layout!!.rows.size)
            assertEquals(
                "4-row NUMPAD height must match 5-row alpha height when showNumberRow is enabled",
                alphaKeysH,
                kv.computeFixedKeyboardHeightPx()
            )

            // Open Emoji panel: height must equal typing total height and contentContainer top padding must be 0.
            val emoji = h.service.openEmojiPickerForTest()
            assertEquals(
                "Emoji panel height must match typing total height (top bar ON)",
                expectedTotalWithBar,
                emoji.layoutParams.height
            )
            assertEquals(0, h.service.contentContainerTopPaddingForTest())

            // Open TextEdit panel: height must also match exactly.
            h.service.showTextEditPanel()
            val textEdit = h.service.textEditPanelForTest()!!
            assertEquals(expectedTotalWithBar, textEdit.layoutParams.height)
        }

        // 2. Top bar OFF: Emoji panel must NOT add phantom 46dp strip height and must match topSpacingDp + keys height.
        withHarness(configure = {
            showTopBar = false
            showNumberRow = false
            keyboardHeightFactor = 0.85f
            topSpacingDp = 10
        }) { h ->
            val kv = h.service.keyboardViewForTest()!!
            val shortKeysH = kv.computeFixedKeyboardHeightPx()
            val expectedShortTotal = (10 * density).toInt() + shortKeysH

            assertEquals((10 * density).toInt(), h.service.contentContainerTopPaddingForTest())
            val emoji = h.service.openEmojiPickerForTest()
            assertEquals(
                "Emoji panel must match typing total height when Top Bar is OFF (no phantom 46dp)",
                expectedShortTotal,
                emoji.layoutParams.height
            )
            assertEquals(0, h.service.contentContainerTopPaddingForTest())

            // Return to main keyboard -> topSpacingDp padding restored.
            h.service.openMainKeyboardForTest()
            assertEquals((10 * density).toInt(), h.service.contentContainerTopPaddingForTest())

            // Increase Keyboard Height setting -> both typing height and Emoji panel height scale identically!
            val prefs = KeyboardPreferences(appContext)
            prefs.keyboardHeightFactor = 1.20f
            val tallKeysH = kv.computeFixedKeyboardHeightPx()
            assertTrue("Increasing keyboardHeightFactor must increase height", tallKeysH > shortKeysH)
            val emojiTall = h.service.openEmojiPickerForTest()
            assertEquals((10 * density).toInt() + tallKeysH, emojiTall.layoutParams.height)
        }
    }

    @Test
    fun liveShortcutAddedFromSettingsSyncsImmediatelyToRunningImeWithLanguageScope() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true

            // Simulate SettingsActivity adding "h = giờ" (lang = "vi") AFTER IME is already running!
            val settingsManager = TextReplacementManager(appContext)
            settingsManager.addOrUpdateShortcut("h", "giờ", instant = false, lang = "vi")
            h.idle(50)

            // Typing "h" + Space in Vietnamese MUST immediately expand to "giờ " without restarting IME!
            h.raw("h")
            h.space()
            assertEquals("giờ ", h.text)

            // Switching to English: "h" + Space MUST NOT expand to "giờ " because lang="vi"!
            h.service.onLanguageSelected(LanguageLayout.QWERTY)
            h.raw("h")
            h.space()
            assertEquals("giờ h ", h.text)
        }
    }

    @Test
    fun multiWordShortcutsEnViKoUndoAndNoReExpand() {
        val trm = TextReplacementManager(appContext)
        val longKey = "super long multi word trigger phrase that definitely exceeds sixty four characters total"
        assertTrue(longKey.length > 64)
        trm.addOrUpdateShortcut("my addr", "123 Main Street", instant = false, lang = "en")
        trm.addOrUpdateShortcut(longKey, "LONG_EXPANDED", instant = false, lang = "en")
        trm.addOrUpdateShortcut("cam on", "Cảm ơn bạn rất nhiều", instant = false, lang = "vi")
        trm.addOrUpdateShortcut("안녕 하세요", "안녕하세요 반갑습니다", instant = false, lang = "ko")

        // 1. English multi-word + Undo + no re-expand + >64-char multi-word key
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autoCapitalizationEnabled = false
            autocorrectEnabled = false
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()

            h.raw("my")
            h.space()
            h.raw("addr")
            h.space()
            assertEquals("123 Main Street ", h.text)

            // Undo restores "my addr" and suppresses immediate re-expansion on Space
            h.backspace()
            assertEquals("my addr", h.text)
            h.space()
            assertEquals("my addr ", h.text)

            // Next fresh typing expands normally again
            h.raw("my")
            h.space()
            h.raw("addr")
            h.space()
            assertEquals("my addr 123 Main Street ", h.text)

            // >64-char multi-word key still expands (not truncated at 64)
            h.field.setText(longKey)
            h.field.setSelection(longKey.length)
            h.space()
            assertEquals("LONG_EXPANDED ", h.text)
        }

        // 2. Vietnamese multi-word (Space + Punctuation) + Undo + no re-expand
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autoCapitalizationEnabled = false
            autoSpaceAfterPunctuation = false
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()

            h.raw("cam")
            h.space()
            h.raw("on")
            h.space()
            assertEquals("Cảm ơn bạn rất nhiều ", h.text)

            h.backspace()
            assertEquals("cam on", h.text)
            h.space()
            assertEquals("cam on ", h.text)

            // Punctuation trigger in Vietnamese
            h.raw("cam")
            h.space()
            h.raw("on")
            h.raw(",")
            assertEquals("cam on Cảm ơn bạn rất nhiều,", h.text)
        }

        // 3. Korean multi-word (Space + Punctuation) + Undo + no re-expand
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koLayoutStyle = KeyboardPreferences.KO_LAYOUT_2BEOLSIK
            autoSpaceAfterPunctuation = false
        }) { h ->
            h.service.syncCoreShortcutsForTest()

            h.raw("ㅇㅏㄴㄴㅕㅇ")
            h.space()
            h.raw("ㅎㅏㅅㅔㅇㅛ")
            h.space()
            assertEquals("안녕하세요 반갑습니다 ", h.text)

            h.backspace()
            assertEquals("안녕 하세요", h.text)
            h.space()
            assertEquals("안녕 하세요 ", h.text)

            // Punctuation trigger in Korean
            h.raw("ㅇㅏㄴㄴㅕㅇ")
            h.space()
            h.raw("ㅎㅏㅅㅔㅇㅛ")
            h.raw(",")
            assertEquals("안녕 하세요 안녕하세요 반갑습니다,", h.text)
        }
    }

    @Test
    fun cursorMarkerPlacementUndoSeparatorReturnStripPreviewAndNullExtractedText() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("bq", "「\$|\$」", instant = false, lang = "all")
        trm.addOrUpdateShortcut(";tag", "<\$|\$>", instant = true, lang = "en")
        trm.addOrUpdateShortcut("괄", "「\$|\$」", instant = true, lang = "ko")

        withHarness(
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE,
            configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.QWERTY
                predictiveTextEnabled = true
                autoCapitalizationEnabled = false
                autoSpaceAfterPunctuation = false
            }
        ) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()

            // Suggestion strip preview strips $|$
            h.raw("bq")
            assertTrue(
                "Suggestion strip must strip \$|\$ marker, got: ${h.suggestions}",
                h.suggestions.none { it.contains("\$|\$") }
            )

            // Space trigger places cursor inside 「|」
            h.space()
            assertEquals("「」", h.text)
            assertEquals(1, h.field.selectionStart)
            assertEquals(1, h.field.selectionEnd)

            // Backspace Undo deletes BOTH 「 and 」 with zero orphan trailing char
            h.backspace()
            assertEquals("bq", h.text)
            assertEquals(2, h.field.selectionStart)

            // Space keeps literal "bq "
            h.space()
            assertEquals("bq ", h.text)

            // Non-space punctuation separator preserved after afterMarker: 「|」,
            h.raw("bq")
            h.raw(",")
            assertEquals("bq 「」,", h.text)
            assertEquals("bq 「".length, h.field.selectionStart)

            // Undo removes 「 and 」, cleanly
            h.backspace()
            assertEquals("bq bq", h.text)
            h.space()
            assertEquals("bq bq ", h.text)

            // Return suppresses extra KEYCODE_ENTER when $|$ expands (multi-line field must NOT become "「\n」")
            h.field.setText("")
            h.field.setSelection(0)
            h.raw("bq")
            h.enter()
            assertEquals("「」", h.text)
            assertEquals(1, h.field.selectionStart)

            // Instant expand with $|$ in EN
            h.field.setText("")
            h.field.setSelection(0)
            h.raw(";tag")
            assertEquals("<>", h.text)
            assertEquals(1, h.field.selectionStart)
            h.backspace()
            assertEquals(";tag", h.text)

            // Instant expand with $|$ in KO 2-beolsik
            h.service.onLanguageSelected(LanguageLayout.KOREAN)
            h.idle(20)
            h.field.setText("")
            h.field.setSelection(0)
            h.raw("ㄱㅗㅏㄹ")
            assertEquals("「」", h.text)
            assertEquals(1, h.field.selectionStart)
            h.backspace()
            assertEquals("괄", h.text)

            // Null getExtractedText() in a long (>100-char) document must NOT teleport cursor!
            h.service.onLanguageSelected(LanguageLayout.QWERTY)
            h.idle(20)
            val longPrefix = "a".repeat(120) + " "
            h.field.setText(longPrefix)
            h.field.setSelection(longPrefix.length)
            val nullExtractedIc = object : android.view.inputmethod.InputConnectionWrapper(h.ic, true) {
                override fun getExtractedText(
                    request: android.view.inputmethod.ExtractedTextRequest?,
                    flags: Int
                ): android.view.inputmethod.ExtractedText? = null
            }
            val doStart = android.inputmethodservice.InputMethodService::class.java.getDeclaredMethod(
                "doStartInput",
                android.view.inputmethod.InputConnection::class.java,
                EditorInfo::class.java,
                Boolean::class.javaPrimitiveType
            )
            doStart.isAccessible = true
            doStart.invoke(h.service, nullExtractedIc, h.info, false)

            h.raw("bq")
            h.space()
            assertEquals(longPrefix + "「」", h.text)
            assertEquals(
                "Null getExtractedText() must move cursor left via DPAD_LEFT, NOT teleport to truncated offset",
                longPrefix.length + 1,
                h.field.selectionStart
            )
        }
    }

    @Test
    fun shortcutFieldGateBlocksNullNumberPhoneDatetimeFilterAndEmailMultiWord() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("omw", "On my way!", instant = false, lang = "all")
        trm.addOrUpdateShortcut("123", "ONE_TWO_THREE", instant = false, lang = "all")
        trm.addOrUpdateShortcut("my addr", "123 Main St", instant = false, lang = "all")
        trm.addOrUpdateShortcut("@@", "jack@example.com", instant = false, lang = "all")

        // Numeric / Phone / Datetime fields: EditText accepts digits, shortcuts MUST be blocked
        val numericBlockedTypes = listOf(
            EditorInfo.TYPE_CLASS_NUMBER,
            EditorInfo.TYPE_CLASS_PHONE,
            EditorInfo.TYPE_CLASS_DATETIME
        )
        for (blockedType in numericBlockedTypes) {
            withHarness(inputType = blockedType, configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.QWERTY
                autoCapitalizationEnabled = false
                autocorrectEnabled = false
            }) { h ->
                h.forceCase = true
                h.service.syncCoreShortcutsForTest()
                h.raw("123")
                h.space()
                assertFalse(
                    "Shortcuts must be blocked for inputType=$blockedType, got '${h.text}'",
                    h.text.contains("ONE_TWO_THREE")
                )
                assertTrue(
                    "Typed digits must remain literal for inputType=$blockedType, got '${h.text}'",
                    h.text.startsWith("123")
                )
            }
        }

        // TYPE_TEXT_VARIATION_FILTER blocks shortcuts
        withHarness(
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_FILTER,
            configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.QWERTY
                autoCapitalizationEnabled = false
                autocorrectEnabled = false
            }
        ) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()
            h.raw("omw")
            h.space()
            assertEquals("Shortcuts must be blocked for TYPE_TEXT_VARIATION_FILTER", "omw ", h.text)
        }

        // EditorInfo.TYPE_NULL (inputType == 0) must also block shortcuts
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autoCapitalizationEnabled = false
            autocorrectEnabled = false
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()
            val nullInfo = EditorInfo().apply { inputType = EditorInfo.TYPE_NULL; imeOptions = EditorInfo.IME_ACTION_NONE }
            h.service.onStartInput(nullInfo, false)
            h.service.onStartInputView(nullInfo, false)
            h.idle(20)
            h.raw("omw")
            h.space()
            assertEquals("Shortcuts must be blocked for TYPE_NULL", "omw ", h.text)
        }

        // Email field blocks multi-word and plain alphanumeric shortcuts, but still allows "@@"
        withHarness(
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.QWERTY
                autoCapitalizationEnabled = false
                autocorrectEnabled = false
            }
        ) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()

            h.raw("my")
            h.space()
            h.raw("addr")
            h.space()
            assertEquals("Multi-word shortcut must be blocked in email field", "my addr ", h.text)

            h.raw("@@")
            h.space()
            assertEquals("Symbol trigger @@ must still expand in email field", "my addr jack@example.com ", h.text)
        }
    }

    @Test
    fun englishAutocorrectBoundaryGuardContractionsAndContextFixUndo() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true

            // Digit-glued token "200teh " must NOT be autocorrected
            h.raw("200teh")
            h.space()
            assertEquals("200teh ", h.text)

            // Underscore-glued token "foo_teh " must NOT be autocorrected
            h.raw("foo_teh")
            h.space()
            assertEquals("200teh foo_teh ", h.text)

            // Mid-word cursor "teh|ing" must NOT be autocorrected
            h.field.setText("ing")
            h.field.setSelection(0)
            h.raw("teh")
            h.space()
            assertEquals("teh ing", h.text)

            // Standalone "teh " IS autocorrected to "the "
            h.field.setText("")
            h.field.setSelection(0)
            h.raw("teh")
            h.space()
            assertEquals("the ", h.text)

            // Contraction "dont " -> "don't "
            h.raw("dont")
            h.space()
            assertEquals("the don't ", h.text)

            // Context fix "your welcome " -> "you're welcome ", Backspace deletes from the corrected text
            h.field.setText("")
            h.field.setSelection(0)
            h.raw("your")
            h.space()
            h.raw("welcome")
            h.space()
            assertEquals("you're welcome ", h.text)

            h.backspace()
            assertEquals("you're welcome", h.text)
            h.backspace()
            assertEquals("you're welcom", h.text)

            // Punctuation-triggered context fix "to much!" -> "too much!":
            // Backspace deletes from the corrected text ("too much" -> "too muc").
            h.prefs.autoSpaceAfterPunctuation = false
            h.field.setText("")
            h.field.setSelection(0)
            h.raw("to")
            h.space()
            h.raw("much")
            h.raw("!")
            assertEquals("too much!", h.text)

            h.backspace()
            assertEquals("too much", h.text)
            h.backspace()
            assertEquals("too muc", h.text)
        }
    }

    @Test
    fun postUndoBackspaceGuardAllowsRapidManualTapsAndThrottlesHoldRepeat() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("omw", "On my way!", instant = false, lang = "en")

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            autoCapitalizationEnabled = false
            swipeToDeleteWords = false
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()
            val delKey = h.keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.DELETE }
            val cx = delKey.bounds.centerX()
            val cy = delKey.bounds.centerY()

            // 1. Rapid manual Backspace taps (<50ms apart) with swipeToDeleteWords=false must NEVER be swallowed
            h.raw("omw")
            h.space()
            assertEquals("On my way! ", h.text)

            // Tap 1: undoes "On my way! " -> "omw" on ACTION_DOWN (backspaceRepeatCount == 0)
            val t1 = SystemClock.uptimeMillis()
            val down1 = MotionEvent.obtain(t1, t1, MotionEvent.ACTION_DOWN, cx, cy, 0)
            h.keyboard.onTouchEvent(down1)
            down1.recycle()
            h.idle(15)
            val up1 = MotionEvent.obtain(t1, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, cx, cy, 0)
            h.keyboard.onTouchEvent(up1)
            up1.recycle()
            assertEquals("omw", h.text)
            assertFalse("Manual tap must not report isBackspaceRepeating", h.keyboard.isBackspaceRepeating)

            // Tap 2 just 30ms later (<90ms & <240ms): MUST delete 'w' -> "om" (NOT swallowed!)
            h.idle(30)
            val t2 = SystemClock.uptimeMillis()
            val down2 = MotionEvent.obtain(t2, t2, MotionEvent.ACTION_DOWN, cx, cy, 0)
            h.keyboard.onTouchEvent(down2)
            down2.recycle()
            h.idle(15)
            val up2 = MotionEvent.obtain(t2, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, cx, cy, 0)
            h.keyboard.onTouchEvent(up2)
            up2.recycle()
            assertEquals("Rapid manual tap right after undo must NOT be swallowed", "om", h.text)
        }

        // 2. Hold-repeat right after shortcut undo IS throttled so held Backspace does not chew restored shortcut
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            autoCapitalizationEnabled = false
            swipeToDeleteWords = false
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()
            val delKey = h.keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.DELETE }
            val cx = delKey.bounds.centerX()
            val cy = delKey.bounds.centerY()

            h.raw("omw")
            h.space()
            assertEquals("On my way! ", h.text)

            // Append 'x' so ACTION_DOWN deletes 'x', repeat tick #1 (+450ms) undoes "On my way! " -> "omw",
            // and repeat tick #2 (+75ms) is throttled while isBackspaceRepeating == true!
            h.field.append("x")
            h.field.setSelection(h.text.length)
            assertEquals("On my way! x", h.text)

            val tHold = SystemClock.uptimeMillis()
            val downHold = MotionEvent.obtain(tHold, tHold, MotionEvent.ACTION_DOWN, cx, cy, 0)
            h.keyboard.onTouchEvent(downHold)
            downHold.recycle()
            // ACTION_DOWN deleted 'x' -> "On my way! "
            assertEquals("On my way! ", h.text)

            // Advance 460ms: repeat tick #1 fires -> undoes "On my way! " -> "omw"
            h.idle(460)
            assertTrue("Hold-repeat must report isBackspaceRepeating=true", h.keyboard.isBackspaceRepeating)
            assertEquals("Hold-repeat #1 should undo shortcut to 'omw'", "omw", h.text)

            // Advance 75ms: repeat tick #2 fires (<240ms since undo, <130ms since tick #1) -> THROTTLED!
            h.idle(75)
            assertEquals("Hold-repeat #2 right after undo must be throttled", "omw", h.text)

            val upHold = MotionEvent.obtain(tHold, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, cx, cy, 0)
            h.keyboard.onTouchEvent(upHold)
            upHold.recycle()
            assertFalse(h.keyboard.isBackspaceRepeating)
        }
    }

    @Test
    fun koreanShortcutUndoOneTapRestoreWithoutDuplicationAndPredictiveGate() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("안녕", "안녕하세요!", instant = false, lang = "ko")

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koLayoutStyle = KeyboardPreferences.KO_LAYOUT_2BEOLSIK
            predictiveTextEnabled = true
        }) { h ->
            h.service.syncCoreShortcutsForTest()

            h.raw("ㅇㅏㄴㄴㅕㅇ")
            h.space()
            assertEquals("안녕하세요! ", h.text)

            // Backspace undoes to "안녕" and repopulates koCommittedPrefix + koWordBuffer
            h.backspace()
            assertEquals("안녕", h.text)
            assertEquals("안녕", h.service.koWordBufferForTest())

            // 1-tap restore from strip must replace "안녕" cleanly (NOT "안녕안녕하세요! ")
            h.tap("안녕하세요!")
            assertEquals("안녕하세요! ", h.text)
        }

        // With predictiveTextEnabled = false, undo must not populate suggestion strip
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            koLayoutStyle = KeyboardPreferences.KO_LAYOUT_2BEOLSIK
            predictiveTextEnabled = false
        }) { h ->
            h.service.syncCoreShortcutsForTest()

            h.raw("ㅇㅏㄴㄴㅕㅇ")
            h.space()
            assertEquals("안녕하세요! ", h.text)

            h.backspace()
            assertEquals("안녕", h.text)
            assertTrue(
                "Strip must stay empty when predictiveTextEnabled is false, got: ${h.suggestions}",
                h.suggestions.all { it.isBlank() }
            )
        }
    }

    @Test
    fun clipboardEditActiveResetsOnFinishInputViewAndPeriodMenuFallsBack() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            dictationEnabled = false
            periodMenuItems = listOf("dictation")
        }) { h ->
            // Clipboard inline edit resets on onFinishInputView()
            val clip = com.jboard.keyboard.clipboard.ClipboardEntry(
                id = 1L,
                text = "edit me",
                timestamp = System.currentTimeMillis(),
                isPinned = false
            )
            h.service.startClipboardEditForTest(clip)
            assertTrue("Expected clipboardEditActive=true after startClipboardEdit", h.service.isClipboardEditActiveForTest())

            h.service.onFinishInputView(true)
            assertFalse("onFinishInputView must clear clipboardEditActive", h.service.isClipboardEditActiveForTest())

            // Also clears on showMainKeyboard()
            h.service.startClipboardEditForTest(clip)
            assertTrue(h.service.isClipboardEditActiveForTest())
            h.service.openMainKeyboardForTest()
            assertFalse("showMainKeyboard must clear clipboardEditActive", h.service.isClipboardEditActiveForTest())

            // Period menu falls back to quick punctuation chips when all configured items are filtered out
            val periodMenu = h.service.buildPeriodContextMenuForTest()
            val content = periodMenu.buildContent()
            assertTrue("Period menu must not be empty when dictation-only is filtered out", content.childCount > 0)
        }
    }

    @Test
    fun vniDoesNotMutateAbbreviationsOrMixedCaseAndReopenExcludesHangulCjk() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            viInputMethod = KeyboardPreferences.VI_INPUT_VNI
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true

            // Committed ALL-CAPS abbreviations + VNI digits stay literal
            h.field.setText("CO")
            h.field.setSelection(2)
            h.raw("2")
            assertEquals("CO2", h.text)

            h.field.setText("A")
            h.field.setSelection(1)
            h.raw("4")
            assertEquals("A4", h.text)

            h.field.setText("O")
            h.field.setSelection(1)
            h.raw("2")
            assertEquals("O2", h.text)

            // Committed mixedCase token + VNI digits stay literal
            h.field.setText("iPhone")
            h.field.setSelection(6)
            h.raw("15")
            assertEquals("iPhone15", h.text)

            // Live typing CO2 and A4 in VNI mode also stays literal
            h.field.setText("")
            h.field.setSelection(0)
            h.raw("CO2")
            assertEquals("CO2", h.text)

            h.field.setText("")
            h.field.setSelection(0)
            h.raw("A4")
            assertEquals("A4", h.text)

            // Normal lowercase Vietnamese word in VNI still gets tone
            h.field.setText("hoa")
            h.field.setSelection(3)
            h.raw("2")
            assertEquals("hoà", h.text)
            h.space()
            assertEquals("hoà ", h.text)

            // Hangul / CJK before cursor must NOT be reopened into Vietnamese composing state
            h.field.setText("안녕 ")
            h.field.setSelection(3)
            h.backspace()
            assertEquals("안녕", h.text)
            assertEquals("", h.service.viStateForTest().first)

            h.field.setText("漢字 ")
            h.field.setSelection(3)
            h.backspace()
            assertEquals("漢字", h.text)
            assertEquals("", h.service.viStateForTest().first)
        }
    }

    @Test
    fun topBarFourSlotActionDispatchAndActiveStateSync() {
        val clipboard = appContext.getSystemService(android.content.ClipboardManager::class.java)
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("test", "PASTED"))

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autoCapitalizationEnabled = false
            topBarSlots = listOf("numpad", "incognito", "one_handed", "floating")
        }) { h ->
            h.forceCase = true
            assertEquals(listOf("numpad", "incognito", "one_handed", "floating"), h.strip.topBarSlotsForTest())

            fun tapCornerSlot(index: Int) {
                val rect = h.strip.cornerSlotRectForTest(index)
                assertFalse("Slot $index rect must not be empty", rect.isEmpty)
                val t = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, rect.centerX(), rect.centerY(), 0)
                val up = MotionEvent.obtain(t, t + 25, MotionEvent.ACTION_UP, rect.centerX(), rect.centerY(), 0)
                h.strip.onTouchEvent(down)
                h.strip.onTouchEvent(up)
                down.recycle()
                up.recycle()
                h.idle(30)
            }

            // 1) numpad toggle + active highlight
            assertEquals(KeyboardMode.LOWERCASE, h.service.currentModeForTest())
            assertFalse(h.strip.isCornerSlotHighlightedForTest(0))
            tapCornerSlot(0)
            assertEquals(KeyboardMode.NUMPAD, h.service.currentModeForTest())
            assertTrue("Numpad slot must highlight when in NUMPAD mode", h.strip.isCornerSlotHighlightedForTest(0))
            tapCornerSlot(0)
            assertEquals(KeyboardMode.LOWERCASE, h.service.currentModeForTest())
            assertFalse(h.strip.isCornerSlotHighlightedForTest(0))

            // 2) incognito toggle + active highlight + dedup
            assertFalse(h.service.isIncognito())
            assertTrue("Incognito corner slot must suppress duplicate indicator", h.strip.incognitoRectForTest().isEmpty)
            tapCornerSlot(1)
            assertTrue(h.service.isIncognito())
            assertTrue(h.prefs.incognitoMode)
            assertTrue("Incognito slot must highlight when incognito is active", h.strip.isCornerSlotHighlightedForTest(1))
            assertTrue("Duplicate non-interactive incognito indicator must stay suppressed", h.strip.incognitoRectForTest().isEmpty)
            tapCornerSlot(1)
            assertFalse(h.service.isIncognito())
            assertFalse(h.strip.isCornerSlotHighlightedForTest(1))

            // 3) floating & one_handed toggles + mutual interlock
            assertFalse(h.service.isFloating())
            tapCornerSlot(3)
            assertTrue("Floating slot tap must enable floating mode", h.service.isFloating())
            assertTrue("Floating slot must highlight when floating", h.strip.isCornerSlotHighlightedForTest(3))

            // Tapping one_handed while floating exits floating and enters RIGHT_DOCKED cleanly
            tapCornerSlot(2)
            assertFalse("One-handed interlock must exit floating mode", h.service.isFloating())
            assertEquals(com.jboard.keyboard.layout.OneHandedMode.RIGHT_DOCKED, h.prefs.oneHandedMode)
            assertTrue("One-handed slot must highlight when RIGHT_DOCKED", h.strip.isCornerSlotHighlightedForTest(2))
            assertFalse(h.strip.isCornerSlotHighlightedForTest(3))
            tapCornerSlot(2)
            assertEquals(com.jboard.keyboard.layout.OneHandedMode.NORMAL, h.prefs.oneHandedMode)
            assertFalse(h.strip.isCornerSlotHighlightedForTest(2))

            // 4) Switch slots to test language, paste, undo, text_edit, hide
            h.prefs.topBarSlots = listOf("language", "paste", "undo", "hide")
            h.idle(200)
            h.settle()
            assertEquals(listOf("language", "paste", "undo", "hide"), h.strip.topBarSlotsForTest())

            // language tap switches EN -> VI
            assertEquals(LanguageLayout.QWERTY, h.service.activeLanguageForTest())
            tapCornerSlot(0)
            assertEquals(LanguageLayout.VIETNAMESE, h.service.activeLanguageForTest())
            h.service.onLanguageSelected(LanguageLayout.QWERTY)
            h.idle(20)

            // paste + undo via top bar slots (with system selection updates enabled)
            h.reportSelectionChanges()
            h.idle(20)
            h.raw("hi")
            h.space()
            h.idle(50)
            assertEquals("hi ", h.text)
            tapCornerSlot(1)
            h.idle(60)
            assertEquals("hi PASTED", h.text)

            tapCornerSlot(2)
            h.idle(60)
            assertEquals("Undo slot must restore text before paste", "hi ", h.text)

            // hide slot calls requestHideSelf(0)
            val hideBefore = h.service.hideSelfRequestCountForTest
            tapCornerSlot(3)
            assertEquals("Hide slot must call requestHideSelf(0)", hideBefore + 1, h.service.hideSelfRequestCountForTest)

            // text_edit slot opens TextEditPanelView
            h.service.handleTopBarSlotTap("text_edit")
            h.idle(40)
            val editPanel = h.find(TextEditPanelView::class.java)
            assertNotNull("text_edit slot must show TextEditPanelView", editPanel)
            assertEquals(View.VISIBLE, editPanel!!.visibility)
        }
    }

    @Test
    fun floatingModeIgnoresDockedWidthPercentAndWritingToolsNeverEnablesShowOrb() {
        withHarness(configure = {
            keyboardWidthPercent = 70
            keyboardHorizontalBias = -45
            floatingKeyboard = false
            writingToolsEnabled = true
            showTopBar = false
        }) { h ->
            // Offline build invariant: writingToolsEnabled=true must NEVER enable showOrb
            assertFalse("showOrb must stay false in offline build even when writingToolsEnabled=true", h.strip.showOrb)

            // Docked mode applies keyboardWidthPercent and keyboardHorizontalBias
            val dockedLayout = h.keyboard.layout!!
            assertEquals(0.70f, dockedLayout.widthFraction, 0.001f)
            assertEquals(-0.45f, dockedLayout.horizontalBias, 0.001f)

            // Floating mode must force widthFraction=1f and horizontalBias=0f (no double-shrink)
            h.service.handleTopBarSlotTap("floating")
            h.idle(60)
            assertTrue(h.service.isFloating())
            val floatingLayout = h.keyboard.layout!!
            assertEquals("Floating mode must force widthFraction=1f", 1f, floatingLayout.widthFraction, 0.001f)
            assertEquals("Floating mode must force horizontalBias=0f", 0f, floatingLayout.horizontalBias, 0.001f)
            assertFalse("showOrb must remain false after applyCurrentTheme()", h.strip.showOrb)

            // Spacebar cursor loupe temporarily reveals SuggestionStripView even when showTopBar=false
            assertEquals(View.GONE, h.service.topBarVisibilityForTest())
            h.service.onTrackpadStateChanged(true)
            h.idle(20)
            assertEquals("Cursor loupe must temporarily reveal SuggestionStripView", View.VISIBLE, h.service.topBarVisibilityForTest())
            h.service.onTrackpadStateChanged(false)
            h.idle(20)
            assertEquals("Ending trackpad must hide SuggestionStripView again when showTopBar=false", View.GONE, h.service.topBarVisibilityForTest())
        }
    }

    @Test
    fun doubleSpacePeriodAfterAutocorrectSuggestionAndBackspaceAcrossEnViKo() {
        // 1. Immediate double-space after autocorrect in EN, VI, KO
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("teh")
            h.space()
            h.space()
            assertEquals("the. ", h.text)
        }

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("khômg")
            h.space()
            h.space()
            assertEquals("không. ", h.text)
        }

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = true
            doubleSpacePeriodEnabled = true
        }) { h ->
            h.raw("ㅇㅏㄴㄴㅓㅇ")
            h.space()
            h.space()
            assertEquals("안녕. ", h.text)
        }

        // 2. Delayed (>700ms pause) double-space after autocorrect in EN & VI
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("teh")
            h.space()
            assertEquals("the ", h.text)
            h.idle(900)
            h.space()
            h.space()
            assertEquals("the. ", h.text)
        }

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("khômg")
            h.space()
            assertEquals("không ", h.text)
            h.idle(900)
            h.space()
            h.space()
            assertEquals("không. ", h.text)
        }

        // 3. Double-space after tapping a suggestion/correction in EN & VI (and single space does not double)
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            predictiveTextEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("teh")
            h.tap("the")
            assertEquals("the ", h.text)
            h.space()
            assertEquals("Single space after suggestion tap must not double-space", "the ", h.text)
            h.space()
            assertEquals("the. ", h.text)
        }

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            predictiveTextEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("xin")
            h.space()
            h.raw("lo")
            h.service.tapSuggestionForTest("loi")
            h.idle(20)
            assertEquals("xin loi ", h.text)
            h.space()
            assertEquals("xin loi ", h.text)
            h.space()
            assertEquals("xin loi. ", h.text)
        }

        // 4. Double-space after autocorrect + Backspace (removes trailing space, then double-space -> ". ")
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("teh")
            h.space()
            assertEquals("the ", h.text)
            h.backspace()
            assertEquals("the", h.text)
            h.space()
            h.space()
            assertEquals("the. ", h.text)
        }

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autocorrectEnabled = true
            viKoSpatialAutocorrectEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("khômg")
            h.space()
            assertEquals("không ", h.text)
            h.backspace()
            assertEquals("không", h.text)
            h.space()
            h.space()
            assertEquals("không. ", h.text)
        }

        // 5. Negative guards: disabled toggle and punctuation + spaces never insert '.'
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            doubleSpacePeriodEnabled = false
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("teh")
            h.space()
            h.space()
            assertEquals("the  ", h.text)
            h.idle(900)
            h.space()
            h.space()
            assertEquals("the    ", h.text)
        }

        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            doubleSpacePeriodEnabled = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("ok?")
            h.space()
            h.space()
            h.space()
            assertEquals("ok?   ", h.text)

            h.raw("Yes.")
            h.space()
            h.space()
            h.space()
            assertEquals("ok?   Yes.   ", h.text)
        }
    }

    @Test
    fun urlFieldSmartTypingVietnameseTelexVniSuggestionsAndUrlProtection() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("ddc", "được", instant = false, lang = "vi")
        trm.addOrUpdateShortcut("vn", "Việt Nam", instant = true, lang = "vi")

        val urlInputTypes = listOf(
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI,
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        )

        for (urlType in urlInputTypes) {
            // Vietnamese Telex: smart search query, spatial fix, shortcuts, domain protection & chips
            withHarness(inputType = urlType, configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.VIETNAMESE
                viInputMethod = KeyboardPreferences.VI_INPUT_TELEX
                autocorrectEnabled = true
                viKoSpatialAutocorrectEnabled = true
                predictiveTextEnabled = true
                autoCapitalizationEnabled = true
            }) { h ->
                h.forceCase = true
                h.service.syncCoreShortcutsForTest()
                assertEquals("URL field must stay lowercase", KeyboardMode.LOWERCASE, h.service.currentModeForTest())

                // Vietnamese Telex works in URL search queries (w -> ư in both native and fallback; full words in native)
                h.raw("w")
                h.space()
                assertEquals("VI Telex w->ư in urlType=$urlType", "ư ", h.text)
                if (JboardCore.isNativeLoaded) {
                    h.field.setText("")
                    h.field.setSelection(0)
                    h.raw("thowif")
                    h.space()
                    h.raw("tieets")
                    h.space()
                    h.raw("haf")
                    h.space()
                    h.raw("nooij")
                    h.space()
                    assertEquals("VI Telex search query in urlType=$urlType", "thời tiết hà nội ", h.text)
                }

                // Vietnamese spatial autocorrect on Space
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("khômg")
                h.space()
                assertEquals("VI spatial fix in URL bar", "không ", h.text)

                // Vietnamese shortcut works on Space in search query
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("ddc")
                h.space()
                assertEquals("VI shortcut on Space in URL bar", "được ", h.text)

                // Shortcut must NOT trigger on '.' inside domain ("ddc.com" stays "ddc.com")
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("ddc.com")
                assertEquals("Shortcut must not fire on domain dot", "ddc.com", h.text)

                // Instant shortcut "vn" must NOT expand on first URL token ("vnexpress.net")
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("vnexpress.net")
                assertEquals("Instant shortcut must not fire mid-domain", "vnexpress.net", h.text)

                // Instant shortcut "vn" DOES expand after a space in a search query
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("du lich vn")
                assertEquals("Instant shortcut expands in multi-word query", "du lich Việt Nam", h.text)

                // Vietnamese Telex domain restoration on '.', ':', '/', '.com', '.vn'
                val domains = listOf(
                    "docs.google.com",
                    "www.vnexpress.net",
                    "aws.amazon.com",
                    "maps.google.com",
                    "https://github.com/user"
                )
                for (d in domains) {
                    h.field.setText("")
                    h.field.setSelection(0)
                    h.raw(d)
                    assertEquals("Domain must stay raw ASCII in urlType=$urlType", d, h.text)
                }

                // TLD chip restores raw ASCII composing buffer ("w" + ".com" -> "w.com", "w" + ".vn" -> "w.vn", "docs" + ".com" -> "docs.com")
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("w")
                assertEquals("ư", h.text)
                h.service.onText(".com")
                h.idle(20)
                assertEquals("w.com", h.text)

                h.field.setText("")
                h.field.setSelection(0)
                h.raw("w")
                h.service.onText(".vn")
                h.idle(20)
                assertEquals("w.vn", h.text)

                h.field.setText("")
                h.field.setSelection(0)
                h.raw("docs")
                h.service.onText(".com")
                h.idle(20)
                assertEquals("docs.com", h.text)

                h.field.setText("")
                h.field.setSelection(0)
                h.raw("tinhte")
                h.service.onText(".vn")
                h.idle(20)
                assertEquals("tinhte.vn", h.text)

                // Multi-word Vietnamese text ending with '.' keeps diacritics (does not restore raw ASCII)
                h.field.setText("")
                h.field.setSelection(0)
                if (JboardCore.isNativeLoaded) {
                    h.raw("thowif tieets haf nooij.")
                    assertEquals("thời tiết hà nội.", h.text)
                } else {
                    h.raw("tim w.")
                    assertEquals("tim ư.", h.text)
                }
                assertEquals(KeyboardMode.LOWERCASE, h.service.currentModeForTest())

                // TLD suggestions on strip in Vietnamese mode ("google." -> com, vn, net)
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("google.")
                h.idle(40)
                assertTrue("Expected com/vn/net TLD suggestions, got: ${h.suggestions}", h.suggestions.containsAll(listOf("com", "vn", "net")))
                h.tap("com")
                assertEquals("Tapping TLD must not add trailing space", "google.com", h.text)

                // Partial TLD completion ("google.c" -> tap "com" -> "google.com")
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("google.c")
                h.idle(40)
                assertTrue("Expected 'com' in ${h.suggestions}", "com" in h.suggestions)
                h.tap("com")
                assertEquals("google.com", h.text)

                // "https://" clears prose predictions
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("https://")
                h.idle(40)
                assertTrue("Expected empty suggestions after https://, got ${h.suggestions}", h.suggestions.all { it.isBlank() })

                // Backspace into "google.com" -> "google.co" must NOT reopen Telex ("google.co" + "o" -> "google.coo")
                h.field.setText("google.com")
                h.field.setSelection(10)
                h.backspace()
                assertEquals("google.co", h.text)
                h.raw("o")
                assertEquals("google.coo", h.text)
            }

            // Vietnamese VNI in URL field
            withHarness(inputType = urlType, configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.VIETNAMESE
                viInputMethod = KeyboardPreferences.VI_INPUT_VNI
                autocorrectEnabled = true
                autoCapitalizationEnabled = false
            }) { h ->
                h.forceCase = true
                if (JboardCore.isNativeLoaded) {
                    h.raw("thoi72")
                    h.space()
                    h.raw("tie61t")
                    h.space()
                    assertEquals("VI VNI search query in URL bar", "thời tiết ", h.text)
                } else {
                    h.raw("o7")
                    h.space()
                    h.raw("d9")
                    h.space()
                    assertEquals("VI VNI fallback search query in URL bar", "ơ đ ", h.text)
                }

                h.field.setText("")
                h.field.setSelection(0)
                h.raw("kenh14.vn")
                assertEquals("kenh14.vn", h.text)
            }

            // English smart search query, URL protection, Go/Return guard & chip space-hugging
            withHarness(inputType = urlType, configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.QWERTY
                autocorrectEnabled = true
                predictiveTextEnabled = true
                autoCapitalizationEnabled = true
            }) { h ->
                h.forceCase = true
                h.raw("teh")
                h.space()
                h.raw("weather")
                h.space()
                assertEquals("EN search query in URL bar", "the weather ", h.text)

                for (url in listOf("teh.com", "kapydo.me", "localhost:3000", "example.com/teh ")) {
                    h.field.setText("")
                    h.field.setSelection(0)
                    h.raw(url)
                    assertEquals("EN URL token must stay untouched", url, h.text)
                }

                // Single-token hostname + Return/Go must NOT autocorrect
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("teh")
                h.service.onKey(h.keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.RETURN })
                h.idle(20)
                assertEquals("Single-token Return/Go must keep literal 'teh'", "teh", h.text.trimEnd('\n'))

                // Suggestion tap + ".com" / "/" hugs the word and stays LOWERCASE
                h.field.setText("")
                h.field.setSelection(0)
                h.raw("wea")
                h.tap("weather")
                assertEquals("weather ", h.text)
                h.service.onText(".com")
                h.idle(20)
                assertEquals("weather.com", h.text)
                assertEquals(KeyboardMode.LOWERCASE, h.service.currentModeForTest())

                h.field.setText("")
                h.field.setSelection(0)
                h.raw("wea")
                h.tap("weather")
                assertEquals("weather ", h.text)
                h.service.onText("/")
                h.idle(20)
                assertEquals("weather/", h.text)
            }

            // Korean spatial autocorrect in URL field
            withHarness(inputType = urlType, configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.KOREAN
                autocorrectEnabled = true
                viKoSpatialAutocorrectEnabled = true
            }) { h ->
                h.raw("ㅇㅏㄴㄴㅓㅇ")
                h.space()
                assertEquals("안녕 ", h.text)
            }
        }

        // Email & Password fields must still disable Vietnamese Telex
        for (lockedType in listOf(
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD
        )) {
            withHarness(inputType = lockedType, configure = {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                activeLanguage = LanguageLayout.VIETNAMESE
                viInputMethod = KeyboardPreferences.VI_INPUT_TELEX
                autoCapitalizationEnabled = false
            }) { h ->
                h.forceCase = true
                h.raw("w")
                assertEquals("Telex must stay disabled for inputType=$lockedType", "w", h.text)
            }
        }
    }
}
