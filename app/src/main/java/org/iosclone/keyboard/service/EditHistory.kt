package org.iosclone.keyboard.service

/**
 * Swipe to Undo and Redo: the field's text at word boundaries, so one undo takes back
 * one word (with its space), one run of deletes, or one paste. Only fed while the
 * setting is on; nothing is kept between fields.
 */
class EditHistory(private val max: Int = 60) {
    data class State(val text: String, val selStart: Int, val selEnd: Int)

    private enum class Kind { TYPE, DELETE, OTHER }

    private val states = ArrayList<State>()
    private val redo = ArrayList<State>()
    private var lastKind = Kind.OTHER
    /** Text we put back ourselves (its update must not count as an edit). */
    private var restoring: String? = null

    fun clear() { states.clear(); redo.clear(); lastKind = Kind.OTHER; restoring = null }

    /** The field changed (or only its cursor moved). */
    fun observe(s: State) {
        if (restoring != null) {
            if (s.text == restoring) { restoring = null; replaceTop(s) }
            return
        }
        val top = states.lastOrNull()
        if (top == null) { states += s; return }
        if (top.text == s.text) { replaceTop(s); return }
        redo.clear()
        val kind = kindOf(top.text, s.text, top.selEnd)
        // Typing a word (and the space after it) stays one step; so does a run of ⌫.
        if ((kind == Kind.TYPE && lastKind == Kind.TYPE && !startsNewWord(top.text, s.text, top.selEnd)) ||
            (kind == Kind.DELETE && lastKind == Kind.DELETE)) replaceTop(s)
        else {
            states += s
            if (states.size > max) states.removeAt(0)
        }
        lastKind = kind
    }

    private fun replaceTop(s: State) { states[states.lastIndex] = s }

    private fun kindOf(a: String, b: String, caret: Int): Kind = when {
        b.length == a.length + 1 && caret in 0..a.length && b.startsWith(a.substring(0, caret)) && b.endsWith(a.substring(caret)) -> Kind.TYPE
        b.length == a.length - 1 -> Kind.DELETE
        else -> Kind.OTHER
    }

    /** A letter typed right after a space starts a new step ("good |m"). */
    private fun startsNewWord(a: String, b: String, caret: Int): Boolean {
        val typed = b.getOrNull(caret) ?: return false
        val before = a.getOrNull(caret - 1) ?: return true
        return !typed.isWhitespace() && before.isWhitespace()
    }

    fun canUndo() = states.size >= 2
    fun canRedo() = redo.isNotEmpty()

    /** The state to put back for undo, or null. */
    fun undo(): State? {
        if (!canUndo()) return null
        redo += states.removeAt(states.lastIndex)
        lastKind = Kind.OTHER
        return states.last().also { restoring = it.text }
    }

    fun redo(): State? {
        val s = redo.removeLastOrNull() ?: return null
        states += s
        lastKind = Kind.OTHER
        return s.also { restoring = it.text }
    }
}
