package com.jboard.keyboard.ui

import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Customisation options requested on Reddit, tested with real touches on the keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class CustomisationTest {
    @Test fun swipeLeftOnDeleteDeletesWords() {
        val h = TypingHarness()
        h.type("one two three ")
        assertEquals("One two three ", h.text)
        h.gesture(h.keyOf(KeyType.DELETE), listOf(-10f to 0f, -25f to 0f, -45f to 0f))   // two words
        assertEquals("One ", h.text)
        // A plain tap still deletes one character.
        h.type("dog")
        h.gesture(h.keyOf(KeyType.DELETE), emptyList())
        assertEquals("One do", h.text)
    }

    @Test fun draggingBackCancelsTheDelete() {
        val h = TypingHarness()
        h.type("keep these words ")
        h.gesture(h.keyOf(KeyType.DELETE), listOf(-30f to 0f, -60f to 0f, -5f to 0f, 5f to 0f))
        assertEquals("Keep these words ", h.text)
    }

    @Test fun swipeOnDeleteCanBeTurnedOff() {
        val h = TypingHarness { swipeToDeleteWords = false }
        h.type("one two ")
        h.gesture(h.keyOf(KeyType.DELETE), listOf(-30f to 0f, -60f to 0f))
        assertEquals("One two", h.text)               // just one character, like before
    }

    @Test fun swipingTheSpaceBarMovesTheCursor() {
        val h = TypingHarness()
        h.type("hello world")
        val end = h.field.selectionStart
        h.gesture(h.keyOf(KeyType.SPACE), listOf(-20f to 0f, -40f to 0f, -60f to 0f))
        assertTrue("cursor ${h.field.selectionStart} vs $end", h.field.selectionStart < end - 2)
        assertEquals("Hello world", h.text)           // no space typed
    }

    @Test fun longPressNumbers() {
        val h = TypingHarness { longPressNumbers = true }
        val w = h.keyLabeled("w")
        assertEquals("2", w.secondaryLabel)
        h.gesture(w, emptyList(), holdMs = 600)
        assertEquals("2", h.text)
        h.gesture(h.keyLabeled("e"), emptyList(), holdMs = 600)
        assertEquals("23", h.text)
    }

    @Test fun keysMoveIntoTheBottomRow() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.SPANISH); keysBelowKeyboard = false }
        val l = h.keyboard.layout!!
        val bottom = l.rows.last().map { it.keyType }
        // Emoji moves into the row; Globe and Mic stay out so Space keeps its width (the mic lives
        // in the Top Bar, languages switch by swiping Space).
        assertTrue(bottom.toString(), KeyType.EMOJI in bottom && KeyType.GLOBE !in bottom && KeyType.DICTATION !in bottom)
        assertEquals(null, l.barLeftKey)
        assertTrue(l.dictationButtonBounds.isEmpty)
        // Keys are laid out without overlap and the globe works.
        val keys = l.rows.flatten()
        for (i in keys.indices) for (j in i + 1 until keys.size) {
            val a = keys[i].bounds; val b = keys[j].bounds
            assertTrue("${keys[i].label}/${keys[j].label}", !(a.left < b.right - 1 && b.left < a.right - 1 && a.top < b.bottom - 1 && b.top < a.bottom - 1))
        }
        h.service.onLanguageSwipe(1); h.settle()
        assertEquals(LanguageLayout.SPANISH, h.keyboard.layout!!.language)
    }
}
