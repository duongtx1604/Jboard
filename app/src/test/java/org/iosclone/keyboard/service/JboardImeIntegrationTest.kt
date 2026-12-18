package org.iosclone.keyboard.service

import android.content.Context
import org.iosclone.keyboard.core.JboardCore
import org.iosclone.keyboard.dictionary.TextReplacementManager
import org.iosclone.keyboard.dictionary.UserDictionaryDb
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.TouchOffsetResetter
import org.iosclone.keyboard.ui.TypingHarness
import org.junit.Assert.assertEquals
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

            val logs = ShadowLog.getLogsForTag("IOSInputMethodService")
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
        val db = org.iosclone.keyboard.clipboard.ClipboardDatabase(appContext)
        val id = db.addClip("hello world")
        assertTrue(id > 0)
        assertTrue(db.updateClipText(id, "edited clipboard text"))
        val updated = db.getAllClips().first { it.id == id }
        assertEquals("edited clipboard text", updated.text)

        val helper = org.iosclone.keyboard.clipboard.ClipboardManagerHelper(appContext)
        var offered: String? = null
        helper.onNewClipAvailable = { offered = it }
        helper.copyToClipboard("fresh samsung style clip")
        helper.checkCurrentClip()
        assertEquals("fresh samsung style clip", offered)
    }
}
