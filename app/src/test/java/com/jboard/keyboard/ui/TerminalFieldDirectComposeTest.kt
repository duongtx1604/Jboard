package com.jboard.keyboard.ui

import android.text.InputType
import android.view.inputmethod.BaseInputConnection
import com.jboard.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Termux (inputType TYPE_NULL) doesn't draw composing text: a Telex or Hangul word was invisible
 * until Space. There the word is typed straight in (changes as DEL + new text), every key shows at once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class TerminalFieldDirectComposeTest {
    private fun harness(lang: LanguageLayout, inputType: Int) = TypingHarness(inputType) {
        enabledLanguages = listOf(LanguageLayout.QWERTY, lang)
        activeLanguage = lang
        autoCapitalizationEnabled = false
        predictiveTextEnabled = true
        autocorrectEnabled = true
    }

    private fun TypingHarness.noComposing() =
        assertEquals("no composing span in a terminal field", -1, BaseInputConnection.getComposingSpanStart(field.text))

    @Test fun koreanShowsEveryJamoAtOnce() {
        val h = harness(LanguageLayout.KOREAN, InputType.TYPE_NULL)
        try {
            assertTrue(h.service.isDirectComposeFieldForTest())
            h.type("ㅎ"); assertEquals("ㅎ", h.terminalText); h.noComposing()
            h.type("ㅏ"); assertEquals("하", h.terminalText); h.noComposing()
            h.type("ㄴ"); assertEquals("한", h.terminalText); h.noComposing()
            h.type("ㄱ"); assertEquals("한ㄱ", h.terminalText)
            h.type("ㅡ"); assertEquals("한그", h.terminalText)
            h.type("ㄹ"); assertEquals("한글", h.terminalText); h.noComposing()
            h.type("\b"); assertEquals("한그", h.terminalText); h.noComposing()
            h.type("ㄹ "); assertEquals("한글 ", h.terminalText)
            // After Space the word belongs to the shell (a terminal can't be read back): Backspace
            // erases whole characters there, like any key in Termux.
            h.type("\b\b"); assertEquals("한", h.terminalText)
        } finally { h.service.onDestroy() }
    }

    @Test fun vietnameseShowsEveryKeyAtOnce() {
        val h = harness(LanguageLayout.VIETNAMESE, InputType.TYPE_NULL)
        try {
            h.forceCase = true
            h.type("x"); assertEquals("x", h.terminalText); h.noComposing()
            h.type("i"); assertEquals("xi", h.terminalText); h.noComposing()
            h.type("n"); assertEquals("xin", h.terminalText); h.noComposing()
            h.type(" "); assertEquals("xin ", h.terminalText)
            h.type("cha"); assertEquals("xin cha", h.terminalText); h.noComposing()
            h.type("\b"); assertEquals("xin ch", h.terminalText); h.noComposing()
            h.type("ao "); assertEquals("xin chao ", h.terminalText)
        } finally { h.service.onDestroy() }
    }

    @Test fun replacementKeepsOrderAsDelCharacters() {
        val h = harness(LanguageLayout.KOREAN, InputType.TYPE_NULL)
        try {
            h.type("ㅗ"); h.type("ㅏ")
            // ㅗ -> ㅘ: one DEL then the new syllable, in a single commit (Termux queues key events).
            assertEquals("ㅗ\u007fㅘ", h.text)
            assertEquals("ㅘ", h.terminalText)
        } finally { h.service.onDestroy() }
    }

    @Test fun normalTextFieldsStillCompose() {
        val h = harness(LanguageLayout.KOREAN, InputType.TYPE_CLASS_TEXT)
        try {
            assertFalse(h.service.isDirectComposeFieldForTest())
            h.type("ㅎㅏ")
            assertEquals("하", h.text)
            assertEquals(0, BaseInputConnection.getComposingSpanStart(h.field.text))
        } finally { h.service.onDestroy() }
    }
}
