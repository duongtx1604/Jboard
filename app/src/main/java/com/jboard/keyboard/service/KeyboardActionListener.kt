package com.jboard.keyboard.service

import android.graphics.RectF
import com.jboard.keyboard.dictionary.Trie
import com.jboard.keyboard.layout.KeyDefinition
import com.jboard.keyboard.layout.KeyboardMode

interface KeyboardActionListener {
    fun onKey(key: KeyDefinition)
    fun onText(text: String, touchX: Float = -1f, touchY: Float = -1f)
    fun onDelete()
    fun onShiftToggle()
    fun onModeChange(mode: KeyboardMode)

    /** Globe tapped: switch to the next added keyboard. */
    fun onLanguageSwitch()
    /** Space bar swiped left (-1) or right (+1): cycle active language immediately. */
    fun onLanguageSwipe(direction: Int) {}
    fun onLanguageSelected(language: com.jboard.keyboard.layout.LanguageLayout)
    fun onOneHandedModeChange(oneHandedMode: com.jboard.keyboard.layout.OneHandedMode)
    fun onEmojiPickerRequested()
    fun onCursorMoved(deltaSteps: Int)
    fun onGlideTypingCompleted(candidates: List<String>)
    fun getDictionaryTrie(): Trie?

    /** Shape-based glide decoder for the active language (null until loaded). */
    fun getGlideDecoder(): com.jboard.keyboard.gesture.GlideTypingDecoder? = null
    /** Bigram counts after the previous word, to rank glide candidates. */
    fun getGlideContext(): ((String) -> Long)? = null
    /** Native Rust glide decoder hook for VI/KO (returns empty list if unhandled). */
    fun decodeNativeGlide(xs: FloatArray, ys: FloatArray, maxItems: Int = 3): List<String> = emptyList()

    /** Globe or emoji key held: show the keyboard menu anchored at [anchor] (view coordinates). */
    fun onGlobeLongPress(anchor: RectF) {}

    /** Period (.) key held: show the floating quick punctuation & actions menu anchored at [anchor]. */
    fun onPeriodLongPress(anchor: RectF) {}

    /** 123 key held: toggle the 3x4 calculator Numpad layout. */
    fun onNumpadToggleRequested() {}

    /** A customizable bottom-bar button tapped: run Top Bar action [actionId]. */
    fun onBarAction(actionId: String) {}

    /** "⋯" tapped on a wide screen: show Split / Full. */
    fun onLayoutMenuRequested(anchor: RectF) {}

    /** Trackpad moved vertically by [lines] (negative = up). */
    fun onCursorMovedVertical(lines: Int) {}

    /** Accent bar shown/updated (items != null) or hidden (items == null). */
    fun onAccentBar(items: List<String>?, selectedIndex: Int) {}
    /** Drag left from ⌫: select the last [words] words (0 = none). */
    fun onDeleteSwipe(words: Int) {}
    /** Drag from ⌫ ended: delete the selected words, or put the cursor back. */
    fun onDeleteSwipeEnd(delete: Boolean) {}
    /** Which accent-bar letter is under the finger (screen x), if the bar is showing. */
    fun accentIndexAt(screenX: Float): Int? = null

    /** Space-bar trackpad started or ended. */
    fun onTrackpadStateChanged(active: Boolean) {}
    /** Trackpad on and a second finger down (iOS): moving now selects text. */
    fun onTrackpadSelecting(active: Boolean) {}
}
