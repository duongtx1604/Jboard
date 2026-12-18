package com.jboard.keyboard.layout

/**
 * Your own keyboard pages (Settings › Custom Layouts), for the letters, 123 and #+= pages.
 *
 * Text format: one row per line, keys separated by spaces. A key can list its hold popup
 * after a bar: `e|é,è,ê` (or `e|éèê`). Lines starting with // are comments.
 *
 * JSON also works: `[["q","w"],["a",{"label":"s","popup":["ß","ś"]}]]`, or the same inside
 * `{"rows": …}`. Shift, delete, 123/ABC/#+= and the bottom row are added automatically.
 */
object CustomLayouts {
    data class Key(val label: String, val popups: List<String>)

    const val MAX_ROWS = 5
    const val MAX_KEYS = 14
    const val MAX_INPUT_BYTES = 100 * 1024
    /** JSON starts with {, [[, [" or [{ (a text layout may start with a "[" key). */
    private val JSON_START = Regex("""^(\{|\[\s*[\[{"])""")

    /** The parsed rows, or null when the text isn't a usable layout ([problem] says why). */
    fun parse(text: String?): List<List<Key>>? = text?.let { runCatching { parseOrThrow(it) }.getOrNull() }

    /** Why [text] can't be used, or null when it's fine. */
    fun problem(text: String): String? = try { parseOrThrow(text); null } catch (e: IllegalArgumentException) { e.message ?: "Not a layout" }

    private fun parseOrThrow(text: String): List<List<Key>> {
        require(text.length <= MAX_INPUT_BYTES && text.toByteArray(Charsets.UTF_8).size <= MAX_INPUT_BYTES) {
            "The layout is too large (max 100 KB)."
        }
        val t = text.trim()
        require(t.isNotEmpty()) { "The layout is empty." }
        val rows = if (JSON_START.containsMatchIn(t)) parseJson(t) else parseText(t)
        require(rows.isNotEmpty()) { "The layout is empty." }
        require(rows.size <= MAX_ROWS) { "Use at most 5 rows." }
        for (r in rows) {
            require(r.isNotEmpty()) { "A row has no keys." }
            require(r.size <= MAX_KEYS) { "Use at most 14 keys in a row." }
            for (k in r) require(k.label.isNotBlank() && k.label.length <= 8) { "Keys need a short label (up to 8 characters)." }
        }
        return rows
    }

    private fun parseText(t: String): List<List<Key>> = t.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("//") }
        .map { line -> line.split(Regex("\\s+")).filter { it.isNotEmpty() }.map { textKey(it) } }

    private fun textKey(token: String): Key {
        val bar = token.indexOf('|')
        if (bar <= 0 || bar == token.length - 1) return Key(token, emptyList())
        return Key(token.substring(0, bar), popupList(token.substring(bar + 1)))
    }

    private fun popupList(s: String): List<String> =
        if (',' in s) s.split(',').map { it.trim() }.filter { it.isNotEmpty() } else graphemes(s)

    private fun parseJson(t: String): List<List<Key>> {
        val arr = try {
            if (t.startsWith("{")) org.json.JSONObject(t).getJSONArray("rows") else org.json.JSONArray(t)
        } catch (e: Exception) { throw IllegalArgumentException("That JSON isn't a list of rows.") }
        return (0 until arr.length()).map { i ->
            val row = arr.optJSONArray(i) ?: throw IllegalArgumentException("Each row must be a list of keys.")
            (0 until row.length()).map { j ->
                when (val v = row.get(j)) {
                    is String -> textKey(v)
                    is org.json.JSONObject -> {
                        val label = v.optString("label", v.optString("key", ""))
                        val p = v.opt("popup") ?: v.opt("popups")
                        val pops = when (p) {
                            is org.json.JSONArray -> (0 until p.length()).map { p.getString(it) }.filter { it.isNotEmpty() }
                            is String -> popupList(p)
                            else -> emptyList()
                        }
                        Key(label, pops)
                    }
                    else -> Key(v.toString(), emptyList())
                }
            }
        }
    }

    /** Turns rows back into the text format (export / editing). */
    fun toText(rows: List<List<Key>>): String = rows.joinToString("\n") { r ->
        r.joinToString(" ") { k -> if (k.popups.isEmpty()) k.label else k.label + "|" + k.popups.joinToString(",") }
    }

    /** Text for the standard page, so editing starts from what's there now. */
    fun defaultText(page: String, language: LanguageLayout): String = when (page) {
        "numbers" -> "1 2 3 4 5 6 7 8 9 0\n- / : ; ( ) $ & @ \"\n. , ? ! '"
        "symbols" -> "[ ] { } # % ^ * + =\n_ \\ | ~ < > € £ ¥ •\n. , ? ! '"
        else -> KeyboardLayoutFactory.baseLetterRows(language).joinToString("\n") { r -> graphemes(r).joinToString(" ") }
    }

    fun graphemes(s: String): List<String> {
        val out = ArrayList<String>()
        val it = java.text.BreakIterator.getCharacterInstance().apply { setText(s) }
        var start = it.first(); var end = it.next()
        while (end != java.text.BreakIterator.DONE) {
            val g = s.substring(start, end)
            if (g.isNotBlank()) out += g
            start = end; end = it.next()
        }
        return out
    }
}
