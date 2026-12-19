package com.jboard.keyboard.view

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.clipboard.ClipboardManagerHelper
import com.jboard.keyboard.dictionary.AutocorrectResult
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipboardAndQuickPasteUiTest {

    @Test
    fun clipboardGridIsMultiColumnUniformHeightExpandableLongClipAndPinnedAtBottom() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = ClipboardDatabase(ctx)
        db.clearAll()

        val helper = ClipboardManagerHelper(ctx)
        val pinnedId = db.addClip("Pinned snippet")
        helper.pinClip(pinnedId, true)
        val shortId = db.addClip("Short copy")
        val longText = "Đây là một đoạn nội dung vừa copy rất dài để kiểm tra nút mũi tên mở rộng ở bên phải mà vẫn giữ độ cao cố định vừa phải không tràn layout."
        val longId = db.addClip(longText)
        val dummyImg = File(ctx.cacheDir, "test_screenshot.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val imgId = db.addMediaClip("Screenshot", dummyImg.absolutePath, "image/png", null)

        val drawer = ClipboardDrawerView(ctx)
        drawer.bindHelper(helper)

        assertTrue("Clipboard grid should use >= 2 columns", drawer.columnCountForTest() >= 2)
        assertEquals(
            "Recent section must appear first and Pinned section must be at the bottom",
            listOf("Recent", "Pinned"),
            drawer.sectionTitlesForTest()
        )

        val d = ctx.resources.displayMetrics.density
        val defaultH = (ClipboardDrawerView.DEFAULT_CARD_HEIGHT_DP * d).toInt()
        val expandedH = (ClipboardDrawerView.EXPANDED_CARD_HEIGHT_DP * d).toInt()

        val shortCard = drawer.findViewWithTag<View>("clip_card_$shortId")
        val longCard = drawer.findViewWithTag<View>("clip_card_$longId")
        val imgCard = drawer.findViewWithTag<View>("clip_card_$imgId")
        val pinnedCard = drawer.findViewWithTag<View>("clip_card_$pinnedId")
        assertNotNull(shortCard)
        assertNotNull(longCard)
        assertNotNull(imgCard)
        assertNotNull(pinnedCard)

        // All collapsed cards share the exact same default height (including screenshot card).
        assertEquals(defaultH, shortCard.layoutParams.height)
        assertEquals(defaultH, longCard.layoutParams.height)
        assertEquals(defaultH, imgCard.layoutParams.height)
        assertEquals(defaultH, pinnedCard.layoutParams.height)

        // Only the long text clip shows the right-side expand chevron.
        assertNull(drawer.findViewWithTag<View>("clip_expand_$shortId"))
        assertNull(drawer.findViewWithTag<View>("clip_expand_$imgId"))
        val expandBtn = drawer.findViewWithTag<View>("clip_expand_$longId")
        assertNotNull("Long clip must show expand chevron", expandBtn)

        // Clicking expand chevron expands ONLY that card to the capped expanded height.
        expandBtn.performClick()
        assertTrue(drawer.isClipExpandedForTest(longId))
        val expandedLongCard = drawer.findViewWithTag<View>("clip_card_$longId")
        assertEquals(expandedH, expandedLongCard.layoutParams.height)
        assertEquals(defaultH, drawer.findViewWithTag<View>("clip_card_$shortId").layoutParams.height)

        // Clicking again collapses it back to uniform default height.
        drawer.findViewWithTag<View>("clip_expand_$longId").performClick()
        assertFalse(drawer.isClipExpandedForTest(longId))
        assertEquals(defaultH, drawer.findViewWithTag<View>("clip_card_$longId").layoutParams.height)
    }

    @Test
    fun suggestionStripQuickPasteFitsCenterSlotOnlyAndKeepsSideSuggestionsClickable() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val strip = SuggestionStripView(ctx)
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(138, View.MeasureSpec.EXACTLY)
        )
        strip.layout(0, 0, 1080, 138)

        strip.setSuggestions(
            AutocorrectResult(
                rawTypedWord = "",
                leftCandidate = "xin",
                centerCandidate = "chào",
                rightCandidate = "bạn",
                isExactMatch = true
            )
        )
        val copied = "Nội dung vừa copy rất dài để kiểm tra chỉ chiếm 1 ô ở chính giữa"
        strip.showQuickPaste(copied)

        val slot0 = strip.slotRectForTest(0)
        val slot1 = strip.slotRectForTest(1)
        val slot2 = strip.slotRectForTest(2)
        val paste = strip.pasteRectForTest()

        assertFalse("Quick-paste pill should be visible", paste.isEmpty)
        assertTrue("Quick-paste pill left must stay inside center slot", paste.left >= slot1.left)
        assertTrue("Quick-paste pill right must stay inside center slot", paste.right <= slot1.right)
        assertTrue("Quick-paste pill width must not exceed 1 suggestion slot", paste.width() <= slot1.width())

        val tappedCandidates = mutableListOf<String>()
        var pastedText: String? = null
        strip.onCandidateSelected = { tappedCandidates.add(it) }
        strip.onQuickPasteSelected = { pastedText = it }

        fun tap(x: Float, y: Float) {
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            val up = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, x, y, 0)
            strip.onTouchEvent(down)
            strip.onTouchEvent(up)
            down.recycle()
            up.recycle()
        }

        // Left & right suggestions stay clickable alongside center quick-paste!
        tap(slot0.centerX(), slot0.centerY())
        tap(slot2.centerX(), slot2.centerY())
        assertEquals(listOf("xin", "bạn"), tappedCandidates)

        // Tapping center quick-paste pastes the copied text!
        tap(paste.left + paste.width() * 0.35f, paste.centerY())
        assertEquals(copied, pastedText)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w853dp-h384dp-land-450dpi")
    fun landscapeS20UsesThreeColumnsCompactHeightsAndDisablesFullscreenExtract() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = ClipboardDatabase(ctx)
        db.clearAll()
        val shortId = db.addClip("Landscape clip")
        val longId = db.addClip("Một đoạn nội dung rất dài trên màn hình ngang S20+ để kiểm tra mở rộng chiều cao giới hạn gọn gàng.")

        val helper = ClipboardManagerHelper(ctx)
        val drawer = ClipboardDrawerView(ctx)
        drawer.bindHelper(helper)

        assertEquals("Landscape S20+ must use 3 columns", 3, drawer.columnCountForTest())
        val d = ctx.resources.displayMetrics.density
        val landDefaultH = (ClipboardDrawerView.LANDSCAPE_CARD_HEIGHT_DP * d).toInt()
        val landExpandedH = (ClipboardDrawerView.LANDSCAPE_EXPANDED_CARD_HEIGHT_DP * d).toInt()

        assertEquals(landDefaultH, drawer.findViewWithTag<View>("clip_card_$shortId").layoutParams.height)
        assertEquals(landDefaultH, drawer.findViewWithTag<View>("clip_card_$longId").layoutParams.height)

        drawer.findViewWithTag<View>("clip_expand_$longId").performClick()
        assertEquals(landExpandedH, drawer.findViewWithTag<View>("clip_card_$longId").layoutParams.height)
    }
}
