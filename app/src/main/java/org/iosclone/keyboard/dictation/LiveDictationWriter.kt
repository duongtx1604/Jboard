package org.iosclone.keyboard.dictation

import android.view.inputmethod.InputConnection

/**
 * Writes dictation into the text field like iOS: the words being spoken appear live at
 * the cursor (as composing, underlined text) and become final when the recogniser is
 * sure. The user can keep typing, deleting or moving the cursor while dictating: the
 * live words step aside and the finished phrase lands wherever the cursor is then.
 */
class LiveDictationWriter(private val connection: () -> InputConnection?) {

    /** True while recognised-but-unfinished words are shown in the field. */
    var showingLive = false
        private set

    /** The recogniser's current guess for the phrase being spoken. */
    fun partial(text: String) {
        val ic = connection() ?: return
        val t = text.trim()
        if (t.isEmpty()) return
        if (!showingLive) {
            // Decide spacing and capitals once, from the text before the phrase (later
            // updates would see the live words themselves before the cursor).
            val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
            capital = before.isBlank() || before.trimEnd().lastOrNull() in setOf('.', '!', '?', '\n')
            lead = if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in "([{\"'“‘/") " " else ""
        }
        ic.setComposingText(lead + (if (capital) t.replaceFirstChar { it.uppercaseChar() } else t), 1)
        showingLive = true
    }

    private var lead = ""
    private var capital = false

    /** The phrase is final (already punctuated / capitalised by the dictation engine). */
    fun final(text: String) {
        val ic = connection() ?: return
        if (showingLive) {
            // Replace the live words with the final text in one step.
            ic.setComposingText("", 1)
            showingLive = false
        }
        if (text.isNotEmpty()) ic.commitText(text, 1)
    }

    /**
     * The user typed, deleted or moved the cursor: take the live words out so their
     * edit stays exactly where they made it. The phrase comes back, final, at the cursor.
     */
    fun userEdited() {
        if (!showingLive) return
        connection()?.let { it.beginBatchEdit(); it.setComposingText("", 1); it.finishComposingText(); it.endBatchEdit() }
        showingLive = false
    }

    /** Takes the live words out just before the final text is worked out (spacing / capitals). */
    fun clearLive() {
        if (showingLive) connection()?.setComposingText("", 1)
        showingLive = false
    }

    /** Dictation ended: keep whatever is showing as normal text. */
    fun stop() {
        if (showingLive) connection()?.finishComposingText()
        showingLive = false
    }
}
