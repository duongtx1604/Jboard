package org.iosclone.keyboard.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class EditHistoryTest {
    private fun EditHistory.type(from: String, s: String): String {
        var t = from
        for (c in s) { t += c; observe(EditHistory.State(t, t.length, t.length)) }
        return t
    }
    private fun EditHistory.back(from: String, n: Int): String {
        var t = from
        repeat(n) { t = t.dropLast(1); observe(EditHistory.State(t, t.length, t.length)) }
        return t
    }
    /** Undo, then report what the field shows once the keyboard put it back. */
    private fun EditHistory.undoText(): String? = undo()?.also { observe(it) }?.text
    private fun EditHistory.redoText(): String? = redo()?.also { observe(it) }?.text

    @Test fun undoesWordByWord() {
        val h = EditHistory()
        h.observe(EditHistory.State("", 0, 0))
        h.type("", "good morning sunshine ")
        assertEquals("good morning ", h.undoText())
        assertEquals("good ", h.undoText())
        assertEquals("", h.undoText())
        assertNull(h.undo())
        assertEquals("good ", h.redoText())
        assertEquals("good morning ", h.redoText())
    }

    @Test fun deleteRunIsOneStep_andNewTypingClearsRedo() {
        val h = EditHistory()
        h.observe(EditHistory.State("", 0, 0))
        var t = h.type("", "hello world")
        t = h.back(t, 5)
        assertEquals("hello ", t)
        assertEquals("hello world", h.undoText())
        h.type("hello world", "!")
        assertFalse(h.canRedo())
    }

    @Test fun pasteIsOneStep() {
        val h = EditHistory()
        h.observe(EditHistory.State("hi ", 3, 3))
        h.observe(EditHistory.State("hi there friend", 15, 15))
        assertEquals("hi ", h.undoText())
    }
}
