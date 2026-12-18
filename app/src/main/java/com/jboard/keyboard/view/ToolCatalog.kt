package com.jboard.keyboard.view

/**
 * Every tool the ⋮ tools bar can show (Settings › Toolbar picks which, and their order).
 * The first seven are the 1.6.0 bar; the rest are editing keys like HeliBoard's toolbar.
 */
object ToolCatalog {
    data class Item(val label: String, val id: String, val icon: String, val editing: Boolean)

    private fun item(label: String, id: String, icon: String, editing: Boolean = false) = Item(label, id, icon, editing)

    val ALL: List<Item> = listOf(
        item("Next Keyboard", "globe", "ic_globe"),
        item("Emoji", "emoji", "ic_emoji"),
        item("Dictation", "dictation", "ic_dictation"),
        item("Translate", "translate", "ic_translate"),
        item("Clipboard", "clipboard", "ic_clipboard"),
        item("Floating Keyboard", "float", "ic_float"),
        item("Keyboard Settings…", "settings", "ic_settings"),
        item("Undo", "undo", "ic_undo", true),
        item("Redo", "redo", "ic_t_redo", true),
        item("Cut", "cut", "ic_t_cut", true),
        item("Copy", "copy", "ic_copy", true),
        item("Paste", "paste", "ic_t_paste", true),
        item("Select All", "select_all", "ic_t_select_all", true),
        item("Select Word", "select_word", "ic_t_select_word", true),
        item("Cursor Left", "left", "ic_t_left", true),
        item("Cursor Right", "right", "ic_t_right", true),
        item("Cursor Up", "up", "ic_t_up", true),
        item("Cursor Down", "down", "ic_t_down", true),
        item("Word Left", "word_left", "ic_t_word_left", true),
        item("Word Right", "word_right", "ic_t_word_right", true),
        item("Page Up", "page_up", "ic_t_page_up", true),
        item("Page Down", "page_down", "ic_t_page_down", true),
        item("Start of Text", "text_start", "ic_t_text_start", true),
        item("End of Text", "text_end", "ic_t_text_end", true),
        item("Auto-Correction", "autocorrect", "ic_t_autocorrect", true),
        item("Incognito", "incognito", "ic_t_incognito", true),
        item("Text Editing", "text_edit", "ic_t_left", true),
        item("Numpad", "numpad", "ic_t_page_down"),
    )

    fun byId(id: String): Item? = ALL.firstOrNull { it.id == id }
}
