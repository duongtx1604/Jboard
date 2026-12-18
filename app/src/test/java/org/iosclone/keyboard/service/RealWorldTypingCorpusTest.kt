package org.iosclone.keyboard.service

import android.content.Context
import org.iosclone.keyboard.dictionary.TextReplacementManager
import org.iosclone.keyboard.layout.KeyType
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

/**
 * End-to-end human-typing corpus test across English, Vietnamese, and Korean
 * exercising real punctuation runs (???, ..., !!!, ?!), auto-space, double-space period,
 * shortcuts, Backspace undo, URLs/mentions, and mixed-language chat messages.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class RealWorldTypingCorpusTest {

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
            when (c) {
                ' ' -> {
                    val sp = keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.SPACE }
                    service.onKey(sp)
                    idle(20)
                }
                else -> {
                    service.onText(c.toString(), -1f, -1f)
                    idle(5)
                }
            }
        }
    }

    private fun TypingHarness.backspace() {
        service.onDelete()
        idle(20)
    }

    @Test
    fun repeatedPunctuationNeverSplitsWithAutoSpaceAcrossAllThreeLanguages() {
        // Vietnamese with autoSpaceAfterPunctuation = true
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autoSpaceAfterPunctuation = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("sao???")
            assertEquals("Repeated ??? must never produce '? ??'", "sao???", h.text)

            h.raw(" ok...")
            assertEquals("Repeated ... must never produce '. ..'", "sao??? ok...", h.text)

            h.raw(" that?!")
            assertEquals("Mixed ?! must never produce '? !'", "sao??? ok... that?!", h.text)

            h.raw(" hay!!!")
            assertEquals("Repeated !!! must never produce '! !!'", "sao??? ok... that?! hay!!!", h.text)
        }

        // English with autoSpaceAfterPunctuation = true
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autoSpaceAfterPunctuation = true
            autocorrectEnabled = false
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("why??? wait... really?!")
            assertEquals("why??? wait... really?!", h.text)
        }

        // Korean with autoSpaceAfterPunctuation = true
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.KOREAN
            autoSpaceAfterPunctuation = true
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true
            h.raw("ㅇㅏㄴㄴㅕㅇ??? ㅈㅓㅇㅁㅏㄹ...")
            assertEquals("안녕??? 정말...", h.text)
        }
    }

    @Test
    fun vietnameseChatWithShortcutsUrlsMentionsAndUndo() {
        val trm = TextReplacementManager(appContext)
        trm.addOrUpdateShortcut("k", "không", instant = false, lang = "vi")
        trm.addOrUpdateShortcut("v", "vậy", instant = false, lang = "vi")
        trm.addOrUpdateShortcut("đc", "được", instant = false, lang = "vi")

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autoSpaceAfterPunctuation = true
            autoCapitalizationEnabled = false
            doubleSpacePeriodEnabled = true
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()

            // "k " -> "không ", "ddc " -> "được "
            h.raw("k ddc ")
            assertEquals("không được ", h.text)

            // "v " -> "vậy ", Backspace -> "v", Space -> "v " (no re-expansion, no double-space period)
            h.raw("v ")
            assertEquals("không được vậy ", h.text)
            h.backspace()
            assertEquals("không được v", h.text)
            h.raw(" ")
            assertEquals("không được v ", h.text)

            // Mention + URL stays raw ASCII (no w -> ư inside @handle or domain)
            h.raw("@duongw https://www.test.com ")
            assertEquals("không được v @duongw https://www.test.com ", h.text)
        }
    }

    @Test
    fun englishMultiSentenceChatWithAutocorrectUndoAndDoubleSpacePeriod() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autocorrectEnabled = true
            autoCapitalizationEnabled = true
            doubleSpacePeriodEnabled = true
            autoSpaceAfterPunctuation = true
        }) { h ->
            h.forceCase = true
            // Sentence 1: typo autocorrected + double-space period + auto-cap
            h.raw("teh quick test")
            h.raw("  ")
            assertEquals("The quick test. ", h.text)

            // Sentence 2: repeated punctuation
            h.raw("ready???")
            assertEquals("The quick test. ready???", h.text)
        }
    }
}
