package org.iosclone.keyboard.service

/**
 * Drag Selected Text (1.6.0): after words are moved, tidy the spaces like iOS does.
 * Where they were, two spaces become one; where they land, they get a space on each
 * side when they would otherwise stick to a word.
 */
object MoveTidy {
    data class Edit(val pos: Int, val delete: Int, val insert: String)

    /**
     * Edits (applied in order, each on the text the earlier ones leave) for [text], where
     * [len] moved characters now start at [at] and used to start at [from].
     */
    fun edits(text: String, at: Int, len: Int, from: Int): List<Edit> {
        if (len <= 0 || at < 0 || at + len > text.length) return emptyList()
        val moved = text.substring(at, at + len)
        if (moved.isBlank() || moved.first().isWhitespace() || moved.last().isWhitespace()) return emptyList()
        val out = ArrayList<Edit>()
        val sb = StringBuilder(text)
        var start = at
        fun apply(e: Edit) {
            sb.replace(e.pos, e.pos + e.delete, e.insert)
            if (e.pos < start || (e.pos == start && e.insert.isNotEmpty())) start += e.insert.length - e.delete
            out += e
        }
        // Where the words were (in the text as it is now).
        val gap = if (from < at) from else from + len
        if (gap in 1 until sb.length && sb[gap - 1] == ' ' && sb[gap] == ' ' && !(gap >= start && gap < start + len)) {
            apply(Edit(gap, 1, ""))
        } else if (gap == 0 && sb.isNotEmpty() && sb[0] == ' ' && start > 0) {
            apply(Edit(0, 1, ""))
        } else if (gap in 1 until sb.length && sb[gap - 1] == ' ' && sb[gap] in ".,!?;:" && gap - 1 != start + len) {
            apply(Edit(gap - 1, 1, ""))
        } else if (gap == sb.length && gap > 0 && sb[gap - 1] == ' ' && start + len < gap - 1) {
            apply(Edit(gap - 1, 1, ""))
        }
        // Where they landed.
        if (start > 0 && sb[start - 1].isLetterOrDigit()) apply(Edit(start, 0, " "))
        val end = start + len
        if (end < sb.length && sb[end].isLetterOrDigit()) apply(Edit(end, 0, " "))
        return out
    }

    /** The text after [edits] (for tests). */
    fun applied(text: String, edits: List<Edit>): String {
        val sb = StringBuilder(text)
        for (e in edits) sb.replace(e.pos, e.pos + e.delete, e.insert)
        return sb.toString()
    }
}
