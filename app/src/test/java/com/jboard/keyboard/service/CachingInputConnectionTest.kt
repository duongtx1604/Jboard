package com.jboard.keyboard.service

import android.view.inputmethod.BaseInputConnection
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The cache must never return text the field doesn't have. A real EditText-backed connection is
 * driven with random IME edits; after each edit (and the selection update the app would send) every
 * read through the cache is compared with a direct read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CachingInputConnectionTest {

    private fun field(text: String = ""): Pair<EditText, android.view.inputmethod.InputConnection> {
        val et = EditText(RuntimeEnvironment.getApplication())
        et.setText(text); et.setSelection(text.length)
        // The EditText's own connection, so edits really change et.text.
        return et to et.onCreateInputConnection(android.view.inputmethod.EditorInfo())!!
    }

    /** What the app would report after an edit. */
    private fun sendSelection(et: EditText, c: CachingInputConnection) {
        val e = et.text
        c.onSelectionUpdate(et.selectionStart, et.selectionEnd, BaseInputConnection.getComposingSpanStart(e), BaseInputConnection.getComposingSpanEnd(e))
    }

    @Test fun repeatedReadsHitTheAppOnce() {
        val (et, real) = field("hello world")
        val c = CachingInputConnection(real)
        sendSelection(et, c)
        repeat(9) { assertEquals("world", c.getTextBeforeCursor(5, 0).toString()) }
        assertEquals("hello world", c.getTextBeforeCursor(40, 0).toString())
        assertEquals("o world", c.getTextBeforeCursor(7, 0).toString())
        assertEquals(1, c.remoteReads) // one prefetching read answers the longer request too
    }

    @Test fun ownComposingAndCommitKeepTheCacheExact() {
        val (et, real) = field("xin ")
        val c = CachingInputConnection(real)
        sendSelection(et, c)
        c.getTextBeforeCursor(50, 0)
        c.setComposingText("c", 1); c.setComposingText("ch", 1); c.setComposingText("chà", 1)
        assertEquals("xin chà", c.getTextBeforeCursor(50, 0).toString())
        c.commitText("chào", 1); c.commitText(" ", 1)
        assertEquals("xin chào ", c.getTextBeforeCursor(50, 0).toString())
        assertEquals(et.text.toString(), "xin chào ")
        assertEquals(1, c.remoteReads)
    }

    @Test fun unknownComposingSpanNeverCaches() {
        val (et, real) = field("ab")
        real.setComposingRegion(0, 2) // composing text the wrapper didn't write
        val c = CachingInputConnection(real)
        // No selection update yet: every read goes to the app.
        c.getTextBeforeCursor(10, 0); c.getTextBeforeCursor(10, 0)
        assertEquals(2, c.remoteReads)
        c.setComposingText("abc", 1)
        assertEquals("abc", c.getTextBeforeCursor(10, 0).toString())
        assertEquals(et.text.toString(), "abc")
    }

    @Test fun randomEditsNeverDiverge() {
        val rnd = java.util.Random(7)
        val words = listOf("a", "tô", "việt", "chào ", " ", "đ", "ươ", "x", "hello ", "")
        repeat(30) { round ->
            val (et, real) = field(if (round % 2 == 0) "" else "start text ")
            val c = CachingInputConnection(real)
            sendSelection(et, c)
            repeat(80) { step ->
                when (rnd.nextInt(10)) {
                    0, 1, 2 -> c.setComposingText(words[rnd.nextInt(words.size)], 1)
                    3, 4 -> c.commitText(words[rnd.nextInt(words.size)], 1)
                    5 -> c.finishComposingText()
                    6 -> c.deleteSurroundingText(rnd.nextInt(3), rnd.nextInt(2))
                    7 -> { val n = et.text.length; val a = rnd.nextInt(n + 1); c.setSelection(a, a) }
                    8 -> c.getSelectedText(0)
                    else -> {}
                }
                if (rnd.nextInt(3) == 0) sendSelection(et, c) // app updates arrive now and then
                val n = 1 + rnd.nextInt(30)
                val cachedBefore = c.getTextBeforeCursor(n, 0)?.toString()
                val realBefore = real.getTextBeforeCursor(n, 0)?.toString()
                assertEquals("round $round step $step before($n) text='${et.text}'", realBefore, cachedBefore)
                val cachedAfter = c.getTextAfterCursor(n, 0)?.toString()
                val realAfter = real.getTextAfterCursor(n, 0)?.toString()
                assertEquals("round $round step $step after($n) text='${et.text}'", realAfter, cachedAfter)
            }
        }
    }

    @Test fun cacheSavesMostReadsWhileTyping() {
        val (et, real) = field()
        val c = CachingInputConnection(real)
        sendSelection(et, c)
        var sent = 0
        for (ch in "toi dang di lam ") {
            // A key's handling: several reads around the edit (what the service did before the cache).
            repeat(4) { c.getTextBeforeCursor(64, 0) }; repeat(3) { c.getTextAfterCursor(64, 0) }
            if (ch == ' ') { c.finishComposingText(); c.commitText(" ", 1) } else c.setComposingText((c.getTextBeforeCursor(64, 0) ?: "").toString().substringAfterLast(' ') + ch, 1)
            repeat(2) { c.getTextBeforeCursor(64, 0) }
            sendSelection(et, c); sent++
        }
        assertEquals("toi dang di lam ", et.text.toString())
        assertTrue("reads per key ${c.remoteReads.toDouble() / sent}", c.remoteReads.toDouble() / sent <= 2.0)
    }

    /** The app rewrites the field (e.g. a chat clears it after Send) and no selection update has arrived yet. */
    @Test fun appSideChangeIsCaughtAtTheNextEvent() {
        val (et, real) = field("2w")
        val c = CachingInputConnection(real)
        sendSelection(et, c)
        c.beginEvent(); assertEquals("2w", c.getTextBeforeCursor(10, 0).toString())
        c.setComposingText("x", 1); c.finishComposingText()
        et.setText("2w "); et.setSelection(3) // app-side change, no onSelectionUpdate
        c.beginEvent()
        assertEquals("2w ", c.getTextBeforeCursor(10, 0).toString())
        assertEquals("2w ", c.getTextBeforeCursor(3, 0).toString())
        c.setComposingText("ư", 1)
        assertEquals(et.text.toString(), c.getTextBeforeCursor(10, 0).toString())
        // Same text as cached: one validating read per event, the rest from the cache.
        val reads = c.remoteReads
        c.beginEvent(); repeat(6) { c.getTextBeforeCursor(10, 0) }
        assertEquals(reads + 1, c.remoteReads)
    }
}
