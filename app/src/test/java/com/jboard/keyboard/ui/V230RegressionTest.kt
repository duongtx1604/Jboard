package com.jboard.keyboard.ui

import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.view.JboardContextMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Bugs found on v2.3.0 (post-merge audit). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V230RegressionTest {

    /** Incognito stops learning; it used to also stop English autocorrect (the word buffer was never filled). */
    @Test fun incognitoStillAutocorrectsButLearnsNothing() {
        val h = TypingHarness { incognitoMode = true; enabledLanguages = listOf(LanguageLayout.QWERTY); activeLanguage = LanguageLayout.QWERTY }
        h.service.onLanguageSelected(LanguageLayout.QWERTY); h.settle()
        h.tapType("teh ")
        assertEquals("The ", h.text)
        h.tapType("zqxjkword ")
        val learned = UserDictionaryDb.getInstance(h.service).getAllWordsForLanguage(LanguageLayout.QWERTY.name).map { it.first.lowercase() }
        assertFalse("incognito must not learn: $learned", "zqxjkword" in learned)
    }

    /** Hold Globe in the row and let go without sliding: the menu stays open (no item picked by accident). */
    @Test fun holdingGlobeAndReleasingKeepsTheMenuOpen() {
        val h = TypingHarness {
            keysBelowKeyboard = true; emojiKeyInRow = false
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.SPANISH)
        }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        h.gesture(h.keyOf(KeyType.GLOBE), emptyList(), holdMs = 700)
        val menu = JboardContextMenu.lastForTest()
        assertNotNull("menu still open after a plain release", menu)
        assertEquals("no language switched by accident", LanguageLayout.QWERTY, h.keyboard.layout!!.language)
        menu!!.popupForTest()?.dismiss()
    }

    /** Translate key on with no bar under the keys: it gets a key in the bottom row (it had none). */
    @Test fun translateKeyHasAPlaceWithoutTheBarUnderTheKeys() {
        val h = TypingHarness { translationEnabled = true; translateKey = true; dictationEnabled = false; keysBelowKeyboard = false }
        h.service.translator = FakeTranslator()
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        assertTrue(h.keyboard.layout!!.micIsTranslate)
        assertTrue(h.keyboard.layout!!.rows.last().any { it.keyType == KeyType.DICTATION })
        // No engine: no key.
        val off = TypingHarness { translationEnabled = true; translateKey = true; dictationEnabled = false; keysBelowKeyboard = false }
        off.service.onModeChange(KeyboardMode.LOWERCASE); off.settle()
        assertFalse(off.keyboard.layout!!.rows.last().any { it.keyType == KeyType.DICTATION })
    }
}
