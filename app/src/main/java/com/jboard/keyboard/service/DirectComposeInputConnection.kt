package com.jboard.keyboard.service

import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper

/**
 * For Termux (a terminal: `inputType` TYPE_NULL), which doesn't draw composing
 * text: they only show what is committed, so a Telex / Hangul word stayed invisible until Space.
 *
 * Here composing text is typed straight into the editor instead. Each update deletes the part
 * that changed and types the new part (`tie` -> `tiê`: one Backspace, then `ê`), like Unikey in a
 * terminal. The service keeps composing as usual; only this connection changes how it lands.
 */
class DirectComposeInputConnection(target: InputConnection) : InputConnectionWrapper(target, false) {
    /*
     * Termux turns deleteSurroundingText into DEL key events, which reach the terminal later than
     * commitText's text (key events are queued, text is written at once): `ㅗ` -> `ㅘ` came out as
     * `ㅘ` deleted again. So deletes go in the same commit, as the DEL character (0x7f) a terminal
     * reads as Backspace, ahead of the new text: order is kept.
     */
    private fun dels(n: Int) = "\u007f".repeat(n)

    /** The composing text already typed into the editor (ends at the cursor). */
    private var shown = ""

    /** Tests: what this connection has typed for the current composing text. */
    internal val shownForTest: String get() = shown

    private fun replaceShown(text: String) {
        var p = 0
        val max = minOf(shown.length, text.length)
        while (p < max && shown[p] == text[p]) p++
        // Never split a surrogate pair.
        if (p > 0 && Character.isHighSurrogate(text[p - 1])) p--
        val out = dels(shown.codePointCount(p, shown.length)) + text.substring(p)
        if (out.isNotEmpty()) super.commitText(out, 1)
        shown = text
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        replaceShown(text?.toString().orEmpty())
        return true
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (shown.isEmpty()) return super.commitText(text, newCursorPosition)
        replaceShown(text?.toString().orEmpty())
        shown = ""
        return true
    }

    override fun finishComposingText(): Boolean {
        shown = "" // already in the editor
        return true
    }

    /** Re-attaching a word for editing isn't possible here: it was typed for real already. */
    override fun setComposingRegion(start: Int, end: Int): Boolean = false

    // Deletes before the cursor: DEL characters too, so a delete followed by new text (shortcut
    // expansion, autocorrect undo) lands in order. Text after the cursor can't be deleted in a terminal.
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        shown = ""
        return beforeLength <= 0 || super.commitText(dels(beforeLength), 1)
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        shown = ""
        return beforeLength <= 0 || super.commitText(dels(beforeLength), 1)
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        shown = ""
        return super.setSelection(start, end)
    }

    override fun sendKeyEvent(event: android.view.KeyEvent?): Boolean {
        shown = ""
        return super.sendKeyEvent(event)
    }
}
