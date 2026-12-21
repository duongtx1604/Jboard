package com.jboard.keyboard.clipboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.ui.TypingHarness
import com.jboard.keyboard.view.ClipboardDrawerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Clipboard history has no length limit; large clips live in a file so the list stays light. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LargeClipboardTest {

    /** ~1M chars with an emoji straddling the preview cut (index 1999/2000). */
    private fun hugeText(): String = buildString {
        append("a".repeat(ClipboardDatabase.PREVIEW_CHARS - 1))
        append("😀")
        while (length < 1_000_000) append("Xin chào 한국어 line ").append(length).append('\n')
    }

    @Test
    fun hugeClipIsSavedWholeInAFileWithALightPreviewRow() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = ClipboardDatabase(ctx)
        db.clearAll()
        val big = hugeText()

        val id = db.addClip(big)
        val entry = db.getAllClips().single { it.id == id }
        assertTrue(entry.isLargeText)
        assertEquals(big.length, entry.textLength)
        assertTrue("row keeps only a preview", entry.text.length <= ClipboardDatabase.PREVIEW_CHARS)
        assertFalse("preview never ends in half an emoji", Character.isHighSurrogate(entry.text.last()))
        assertEquals(big, entry.fullText())

        // Copying the same text again reuses the row and its file.
        assertEquals(id, db.addClip(big))
        assertEquals(1, db.getAllClips().count { it.isLargeText })

        // Short clips stay inline exactly as before.
        val shortId = db.addClip("short one")
        val short = db.getAllClips().single { it.id == shortId }
        assertNull(short.textPath)
        assertEquals("short one", short.fullText())

        // Deleting the clip removes its file.
        val file = File(entry.textPath!!)
        assertTrue(file.isFile)
        db.deleteClip(id)
        assertFalse(file.exists())
    }

    @Test
    fun editingALargeClipDownToShortMovesItBackInlineAndDropsTheFile() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = ClipboardDatabase(ctx)
        db.clearAll()
        val id = db.addClip("b".repeat(ClipboardDatabase.LARGE_TEXT_CHARS + 1))
        val file = File(db.getAllClips().single { it.id == id }.textPath!!)
        assertTrue(db.updateClipText(id, "now short"))
        val e = db.getAllClips().single { it.id == id }
        assertNull(e.textPath)
        assertEquals("now short", e.text)
        assertFalse(file.exists())
    }

    @Test
    fun copyingMoreThanTheOld100kLimitIsSavedAndPastesWhole() {
        // Multi-line field: Android 14 itself caps a single-line field at 5000 chars.
        val h = TypingHarness(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        val cm = h.service.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val db = ClipboardDatabase(h.service)
        db.clearAll()

        // Emoji right at a paste-chunk boundary: the chunked paste must not split it.
        val big = buildString {
            append("x".repeat(15_999)).append("😀")
            while (length < 120_000) append("Tiếng Việt và 한글 ").append(length).append(' ')
        }.trim()
        cm.setPrimaryClip(ClipData.newPlainText("label", big))
        h.idle(100)
        val entry = db.getAllClips().single { it.isLargeText }
        assertEquals(big, entry.fullText())

        h.service.showClipboardDrawerForTest()
        h.idle(50)
        val drawer = h.find(ClipboardDrawerView::class.java)
        assertNotNull(drawer)
        val card = drawer!!.findViewWithTag<View>("clip_card_${entry.id}")
        assertNotNull("large clip has a card", card)
        card.performClick()
        h.idle(50)
        assertEquals(big, h.text)
    }
}
