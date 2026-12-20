package com.jboard.keyboard.layout

enum class KeyType {
    CHARACTER,
    SHIFT,
    DELETE,
    SWITCH_NUMERIC,
    SWITCH_ALPHA,
    SWITCH_SYMBOL,
    GLOBE,
    SPACE,
    RETURN,
    EMOJI,
    DICTATION,
    ONE_HANDED_LEFT,
    ONE_HANDED_RIGHT,
    ONE_HANDED_EXPAND,
    /** "⋯" button on wide screens: Split / Full keyboard. */
    LAYOUT_MENU,
    /** A customizable bottom-bar button running a Top Bar action (its id is the key's label). */
    BAR_ACTION
}
