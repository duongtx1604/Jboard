package com.jboard.keyboard.ui

import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** User report (1.6.2): no space before "." / ",", and AZERTY's bottom row like iOS French. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class PunctuationAndAzertyTest {
    @Test fun punctuationAfterASpaceHugsTheWord() {
        val h = TypingHarness()
        h.type("hello , world . ok ")
        assertEquals("Hello, world. Ok ", h.text)
        h.type("really ! yes ? ")
        assertEquals("Hello, world. Ok really! Yes? ", h.text)
    }

    @Test fun afterASuggestionOrAutocorrectToo() {
        val h = TypingHarness()
        h.type("teh ")                    // autocorrected to "The "
        h.type(".")
        assertEquals("The.", h.text)
        val h2 = TypingHarness()
        h2.type("i like ")
        h2.tap(h2.suggestions.first { it.isNotBlank() })   // a prediction adds "word "
        assertTrue(h2.text, h2.text.endsWith(" "))
        h2.type(",")
        assertTrue(h2.text, h2.text.endsWith(",") && !h2.text.endsWith(" ,"))
    }

    @Test fun backspaceRightAfterPutsTheSpaceBack() {
        val h = TypingHarness()
        h.type("hi .")
        assertEquals("Hi.", h.text)
        h.type("\b")
        assertEquals("Hi ", h.text)
        h.type("\b")
        assertEquals("Hi", h.text)
        // Not after something else was typed.
        val h2 = TypingHarness()
        h2.type("ok . \b\b")
        assertEquals("Ok", h2.text)
    }

    @Test fun leftAlone() {
        val h = TypingHarness()
        h.type("ok :")                   // ":)" and ";)" keep their space
        assertEquals("Ok :", h.text)
        val h2 = TypingHarness()
        h2.type("yes  ")                 // double space still makes ". "
        assertEquals("Yes. ", h2.text)
        val h3 = TypingHarness()
        h3.type(". ")                    // nothing before it
        assertEquals(". ", h3.text)
        val h4 = TypingHarness()
        h4.type("a  .")                  // ". " from double space, then "." hugs the "." (v1.7.2: "..." / "???" never split)
        assertEquals("A..", h4.text)
    }

    @Test fun frenchKeepsItsSpaceBeforeExclamationAndQuestionMarks() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.AZERTY); activeLanguage = LanguageLayout.AZERTY }
        h.forceCase = true
        h.type("oui ! non ? ok , fin .")
        assertEquals("oui ! non ? ok, fin.", h.text.replaceFirstChar { it.lowercase() })
    }

    @Test fun azertyBottomRowHasTheApostropheAndSameSizeKeys() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.AZERTY); activeLanguage = LanguageLayout.AZERTY }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val rows = h.keyboard.layout!!.rows
        val letters3 = rows[2].filter { it.keyType == KeyType.CHARACTER }.map { it.label }
        assertEquals(listOf("w", "x", "c", "v", "b", "n", "'"), letters3)
        val w1 = rows[0].first { it.keyType == KeyType.CHARACTER }.bounds.width()
        val w3 = rows[2].first { it.label == "w" }.bounds.width()
        assertTrue("row 1 key $w1 vs row 3 key $w3", abs(w1 - w3) < 2f)
        // The apostrophe types and stays in the word (l'homme).
        h.forceCase = true
        h.type("l'")
        assertEquals("l'", h.text.lowercase())
        // Other layouts are unchanged.
        for (l in listOf(LanguageLayout.QWERTY, LanguageLayout.QWERTZ, LanguageLayout.SPANISH)) {
            val r = KeyboardLayoutFactory.createLayout(l, KeyboardMode.LOWERCASE).rows
            assertTrue(l.name, r[2].none { it.label == "'" })
        }
        // AZERTY picked in the Layout Editor on English gets it too, and the arrangement stays valid.
        val custom = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE,
            customRows = listOf("azertyuiop", "qsdfghjklm", "wxcvbn")).rows
        assertEquals(listOf("w", "x", "c", "v", "b", "n", "'"), custom[2].filter { it.keyType == KeyType.CHARACTER }.map { it.label })
    }
}
