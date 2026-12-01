package org.iosclone.keyboard.ui

import android.text.Selection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictation.LiveDictationWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** iOS-style dictation: live words in the field, and typing / editing while dictating. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveDictationTest {
    private val field = EditText(ApplicationProvider.getApplicationContext())
    private val ic by lazy { field.onCreateInputConnection(EditorInfo())!! }
    private val w by lazy { LiveDictationWriter { ic } }
    private val text get() = field.text.toString()

    private fun type(s: String) { w.userEdited(); ic.commitText(s, 1) }

    @Test fun wordsAppearLiveThenBecomeFinal() {
        ic.commitText("Hello", 1)
        w.partial("how are")
        assertEquals("Hello how are", text)
        w.partial("how are you")
        assertEquals("Hello how are you", text)
        w.clearLive()                       // the engine works out spacing from the text before
        w.final(" how are you?")
        assertEquals("Hello how are you?", text)
        assertFalse(w.showingLive)
    }

    @Test fun sentenceStartIsCapitalisedLive() {
        ic.commitText("Done.", 1)
        w.partial("see you")
        assertEquals("Done. See you", text)
    }

    @Test fun typingWhileDictatingKeepsBoth() {
        ic.commitText("Meet at", 1)
        w.partial("the park")
        type(" 5")                          // user types mid-phrase
        assertEquals("Meet at 5", text)
        w.clearLive(); w.final(" the park")
        assertEquals("Meet at 5 the park", text)
    }

    @Test fun movingTheCursorSendsThePhraseThere() {
        ic.commitText("one three", 1)
        w.partial("four")
        w.userEdited()                      // user taps after "one"
        Selection.setSelection(field.text, 3)
        w.clearLive(); w.final(" two")
        assertEquals("one two three", text)
    }

    @Test fun stoppingKeepsTheLiveWords() {
        w.partial("almost there")
        w.stop()
        assertEquals("Almost there", text)
        assertTrue(!w.showingLive)
    }
}
