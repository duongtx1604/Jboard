package com.jboard.keyboard.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.clipboard.ClipboardManagerHelper
import com.jboard.keyboard.dictionary.AutocorrectResult
import org.json.JSONObject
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
        val portraitExpandedText = drawer.findViewWithTag<TextView>("clip_text_$longId")
        assertNotNull(portraitExpandedText)
        assertEquals(7, portraitExpandedText.maxLines)
        assertEquals(TextUtils.TruncateAt.END, portraitExpandedText.ellipsize)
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

    @Test
    fun quickPasteStaysWideOn240dpFloatingAndEmptyStripOmitsDividers() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val d = ctx.resources.displayMetrics.density
        val strip = SuggestionStripView(ctx)
        val w240 = (240f * d).toInt()
        val h44 = (44f * d).toInt()
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(w240, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h44, View.MeasureSpec.EXACTLY)
        )
        strip.layout(0, 0, w240, h44)

        var dividerLinesDrawn = 0
        val countingCanvas = object : Canvas() {
            override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) {
                dividerLinesDrawn++
            }
        }

        // 1. Empty strip + quick-paste spans full available width between chrome icons and omits dividers.
        strip.clearSuggestions()
        strip.showQuickPaste("Copied floating clip text")
        val emptyPaste = strip.pasteRectForTest()
        assertFalse("Quick-paste pill must remain visible on 240dp floating width", emptyPaste.isEmpty)
        assertTrue(
            "Empty-strip quick-paste should span available width (>= 115dp), was ${emptyPaste.width() / d}dp",
            emptyPaste.width() >= 115f * d
        )
        dividerLinesDrawn = 0
        strip.draw(countingCanvas)
        assertEquals("Empty strip with quick-paste must NOT draw phantom vertical dividers", 0, dividerLinesDrawn)

        // 2. 240dp floating WITH suggestions widens quick-paste smoothly instead of collapsing/vanishing.
        strip.setSuggestions(
            AutocorrectResult(
                rawTypedWord = "",
                leftCandidate = "xin",
                centerCandidate = "chào",
                rightCandidate = "bạn",
                isExactMatch = true
            )
        )
        val floatingPasteWithSugg = strip.pasteRectForTest()
        assertFalse("Quick-paste pill must not vanish on 240dp floating width with suggestions", floatingPasteWithSugg.isEmpty)
        assertTrue(
            "Quick-paste pill must stay wide and readable (>= 115dp), was ${floatingPasteWithSugg.width() / d}dp",
            floatingPasteWithSugg.width() >= 115f * d
        )
        dividerLinesDrawn = 0
        strip.draw(countingCanvas)
        assertEquals("Full-width widened quick-paste should not have dividers crossing it", 0, dividerLinesDrawn)

        var pasted: String? = null
        strip.onQuickPasteSelected = { pasted = it }
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, floatingPasteWithSugg.left + floatingPasteWithSugg.width() * 0.35f, floatingPasteWithSugg.centerY(), 0)
        val up = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, floatingPasteWithSugg.left + floatingPasteWithSugg.width() * 0.35f, floatingPasteWithSugg.centerY(), 0)
        strip.onTouchEvent(down)
        strip.onTouchEvent(up)
        down.recycle()
        up.recycle()
        assertEquals("Copied floating clip text", pasted)

        // 3. Medium strip (360dp, 1/3 slot = 86.7dp < 115dp) widens slot 1 to >= 115dp while keeping side slots & dividers.
        val w360 = (360f * d).toInt()
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(w360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h44, View.MeasureSpec.EXACTLY)
        )
        strip.layout(0, 0, w360, h44)
        val widenedSlot1 = strip.slotRectForTest(1)
        val mediumPaste = strip.pasteRectForTest()
        assertTrue("Narrow center slot must widen to >= 115dp, was ${widenedSlot1.width() / d}dp", widenedSlot1.width() >= 115f * d - 0.5f)
        assertTrue("Medium strip quick-paste must be readable (>= 105dp), was ${mediumPaste.width() / d}dp", mediumPaste.width() >= 105f * d)
        dividerLinesDrawn = 0
        strip.draw(countingCanvas)
        assertEquals("Side suggestions with widened center slot should draw 2 dividers", 2, dividerLinesDrawn)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w853dp-h384dp-land-450dpi")
    fun narrowLandscapeFloatingUsesTwoColumnsBasedOnWidthNotOrientation() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val d = ctx.resources.displayMetrics.density
        val db = ClipboardDatabase(ctx)
        db.clearAll()
        db.addClip("Floating clip 1")
        db.addClip("Floating clip 2")
        db.addClip("Floating clip 3")

        val helper = ClipboardManagerHelper(ctx)
        val drawer = ClipboardDrawerView(ctx)
        val narrowW = (300f * d).toInt()
        val heightPx = (240f * d).toInt()
        drawer.measure(
            View.MeasureSpec.makeMeasureSpec(narrowW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        )
        drawer.layout(0, 0, narrowW, heightPx)
        drawer.bindHelper(helper)

        assertEquals(
            "Narrow 300dp landscape floating drawer must use 2 columns based on actual width",
            2,
            drawer.columnCountForTest()
        )

        val wideW = (500f * d).toInt()
        drawer.measure(
            View.MeasureSpec.makeMeasureSpec(wideW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        )
        drawer.layout(0, 0, wideW, heightPx)
        assertEquals(
            "Wide >= 480dp drawer must use 3 columns",
            3,
            drawer.columnCountForTest()
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w853dp-h384dp-land-450dpi")
    fun landscapeExpandedCardUsesFourMaxLinesWithEndEllipsizeAnd32dpFooterTargets() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val d = ctx.resources.displayMetrics.density
        val db = ClipboardDatabase(ctx)
        db.clearAll()
        val longId = db.addClip(
            "Line 1\nLine 2\nLine 3\nLine 4\nLine 5\nLine 6\nLine 7 — long landscape clip to verify maxLines=4 and ellipsis."
        )

        val helper = ClipboardManagerHelper(ctx)
        val drawer = ClipboardDrawerView(ctx)
        drawer.bindHelper(helper)

        drawer.findViewWithTag<View>("clip_expand_$longId").performClick()
        assertTrue(drawer.isClipExpandedForTest(longId))

        val expandedText = drawer.findViewWithTag<TextView>("clip_text_$longId")
        assertNotNull(expandedText)
        assertEquals("Landscape expanded card must cap maxLines to 4", 4, expandedText.maxLines)
        assertEquals("Landscape expanded card must ellipsize at END", TextUtils.TruncateAt.END, expandedText.ellipsize)

        val card = drawer.findViewWithTag<ViewGroup>("clip_card_$longId")
        assertNotNull(card)
        val actionIcons = mutableListOf<ImageView>()
        fun collect(v: View) {
            if (v is ImageView && v.contentDescription in setOf("Pin", "Unpin", "Edit", "Delete")) {
                actionIcons.add(v)
            } else if (v is ViewGroup) {
                for (i in 0 until v.childCount) collect(v.getChildAt(i))
            }
        }
        collect(card)
        assertEquals("Text card footer should contain Pin, Edit, and Delete action targets", 3, actionIcons.size)
        val expected32dp = (32f * d).toInt()
        for (icon in actionIcons) {
            assertEquals("Footer action width must be 32dp", expected32dp, icon.layoutParams.width)
            assertEquals("Footer action height must be 32dp", expected32dp, icon.layoutParams.height)
        }
    }

    @Test
    fun viJsonContainsAllSixClipboardAndEditingTranslations() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val raw = ctx.assets.open("i18n/vi.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val json = JSONObject(raw)

        val expected = mapOf(
            "Expand" to "Mở rộng",
            "Collapse" to "Thu gọn",
            "Recent" to "Gần đây",
            "Pinned" to "Đã ghim",
            "Image" to "Hình ảnh",
            "Text Editing" to "Chỉnh sửa văn bản"
        )
        for ((key, translation) in expected) {
            assertTrue("vi.json missing key: $key", json.has(key))
            assertEquals("vi.json mismatch for $key", translation, json.getString(key))
        }
    }
}
