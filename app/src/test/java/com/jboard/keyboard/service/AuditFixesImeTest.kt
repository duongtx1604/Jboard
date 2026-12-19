package com.jboard.keyboard.service

import android.content.Context
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.ui.TypingHarness
import com.jboard.keyboard.view.JboardContextMenu
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class AuditFixesImeTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("jboard_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
        JboardContextMenu.dismissAll()
    }

    @After
    fun tearDown() {
        JboardContextMenu.dismissAll()
    }

    private inline fun withHarness(
        noinline configure: KeyboardPreferences.() -> Unit = {},
        inputType: Int = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES,
        block: (TypingHarness) -> Unit
    ) {
        val h = TypingHarness(inputType = inputType, configure = configure)
        try {
            block(h)
        } finally {
            h.service.onDestroy()
        }
    }

    private fun TypingHarness.raw(s: String) {
        for (c in s) {
            service.onText(c.toString(), -1f, -1f)
            idle(5)
        }
    }

    private fun TypingHarness.space() {
        val sp = keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.SPACE }
        service.onKey(sp)
        idle(20)
    }

    @Test
    fun vniInlineToneRepairOnCommittedWordAndLiteralDigitAfterSpace() {
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            viInputMethod = KeyboardPreferences.VI_INPUT_VNI
            autoCapitalizationEnabled = false
        }) { h ->
            h.forceCase = true

            // 1. Committed Vietnamese word immediately before cursor: VNI digit repairs tone inline.
            h.field.setText("hoa")
            h.field.setSelection("hoa".length)
            h.idle(20)
            assertEquals("", h.service.viStateForTest().first)

            h.raw("2")
            assertEquals("hoà", h.text)
            assertEquals("hoà", h.service.viStateForTest().first)

            // Commit the repaired word with space, then type a digit after space -> literal digit.
            h.space()
            assertEquals("hoà ", h.text)
            assertEquals("", h.service.viStateForTest().first)

            h.raw("1")
            assertEquals("hoà 1", h.text)

            // 2. Immediately after a digit -> stays a literal digit.
            h.raw("2")
            assertEquals("hoà 12", h.text)

            // 3. Start of empty field -> literal digit.
            h.field.setText("")
            h.field.setSelection(0)
            h.idle(20)
            h.raw("5")
            assertEquals("5", h.text)

            // 4. Committed "ba" immediately before cursor -> VNI '1' adds sắc -> "bá".
            h.field.setText("ba")
            h.field.setSelection(2)
            h.idle(20)
            h.raw("1")
            assertEquals("bá", h.text)
            h.space()

            // 5. Committed "d" immediately before cursor -> VNI '9' transforms to "đ".
            h.field.setText("d")
            h.field.setSelection(1)
            h.idle(20)
            h.raw("9")
            assertEquals("đ", h.text)

            // 6. Inline non-Telex/VNI token (snake_case) -> literal digit, no reopen.
            h.space()
            h.field.setText("user_name")
            h.field.setSelection("user_name".length)
            h.idle(20)
            h.raw("1")
            assertEquals("user_name1", h.text)
        }
    }

    @Test
    fun blockSuggestionWordImmediatelyReloadsPersonalAndUndoCaches() {
        val blockedWord = "zyxblocked"
        withHarness(configure = {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            autoCapitalizationEnabled = false
            predictiveTextEnabled = true
        }) { h ->
            val db = UserDictionaryDb.getInstance(appContext)
            db.deleteWord(blockedWord, LanguageLayout.QWERTY.name)
            db.removeIgnoredWord(blockedWord)
            db.insertOrIncrementWord(blockedWord, LanguageLayout.QWERTY.name)
            h.service.undoManagerForTest().reload()

            assertFalse(
                "Expected word not to be ignored before blockSuggestionWord",
                h.service.undoManagerForTest().isIgnored(blockedWord)
            )
            assertTrue(
                "Expected word in user dictionary before blockSuggestionWord",
                db.getAllWordsForLanguage(LanguageLayout.QWERTY.name).any { it.first == blockedWord }
            )

            h.service.blockSuggestionWord(blockedWord)
            h.idle(50)

            assertTrue(
                "Expected undoManager cache to reflect ignored word immediately",
                h.service.undoManagerForTest().isIgnored(blockedWord)
            )
            assertFalse(
                "Expected word removed from user dictionary DB",
                db.getAllWordsForLanguage(LanguageLayout.QWERTY.name).any { it.first == blockedWord }
            )
            assertTrue(
                "Expected word persisted in ignored words DB",
                blockedWord in db.getAllIgnoredWords()
            )

            h.raw("zyxblock")
            h.idle(50)
            assertFalse(
                "Expected blocked word not to appear in suggestions, got: ${h.suggestions}",
                blockedWord in h.suggestions
            )
        }
    }

    @Test
    fun contextMenuScrollViewViewportClipsScrolledOffHoverAndCommit() {
        withHarness { h ->
            val theme = ThemeColors.Light
            val clicked = mutableListOf<Int>()
            val menu = JboardContextMenu(h.activity, theme)
            for (i in 0 until 25) {
                menu.item("Item $i") { clicked += i }
            }

            menu.show(h.root, anchorLeft = 16f, anchorTop = 200f, widthDp = 240)
            h.idle(20)

            val popup = menu.popupForTest()!!
            assertTrue("Expected tall context menu to be showing", menu.isShowing)
            val scrollView = popup.contentView as ScrollView
            val wSpec = View.MeasureSpec.makeMeasureSpec(popup.width, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(popup.height, View.MeasureSpec.EXACTLY)
            scrollView.measure(wSpec, hSpec)
            scrollView.layout(0, 0, popup.width, popup.height)

            val content = scrollView.getChildAt(0) as LinearLayout
            assertTrue(
                "Expected content taller than ScrollView viewport (${content.height} <= ${scrollView.height})",
                content.height > scrollView.height
            )

            val scrollLoc = IntArray(2)
            scrollView.getLocationOnScreen(scrollLoc)
            val viewportTop = scrollLoc[1].toFloat()
            val viewportBottom = viewportTop + scrollView.height

            // Last item is scrolled off below the ScrollView viewport: must NOT hover or commit.
            val offBottomView = content.getChildAt(24)
            val offBottomLoc = IntArray(2)
            offBottomView.getLocationOnScreen(offBottomLoc)
            val offBottomX = offBottomLoc[0] + offBottomView.width / 2f
            val offBottomY = offBottomLoc[1] + offBottomView.height / 2f
            assertTrue(
                "Expected last item center ($offBottomY) to be below viewportBottom ($viewportBottom)",
                offBottomY > viewportBottom
            )
            assertFalse("Scrolled-off bottom item must not hover", menu.updateHover(offBottomX, offBottomY))
            assertFalse("Scrolled-off bottom item must not commit", menu.commitHover(offBottomX, offBottomY))
            assertTrue("Menu should stay open when releasing on scrolled-off area", menu.isShowing)
            assertTrue("No action should have fired for scrolled-off item", clicked.isEmpty())

            // Scroll down so Item 0 is scrolled off above the viewport: Item 0 must NOT hover or commit.
            scrollView.scrollTo(0, 300)
            val offTopView = content.getChildAt(0)
            val offTopLoc = IntArray(2)
            offTopView.getLocationOnScreen(offTopLoc)
            val offTopX = offTopLoc[0] + offTopView.width / 2f
            val offTopY = offTopLoc[1] + offTopView.height / 2f
            assertTrue(
                "Expected first item center ($offTopY) to be above viewportTop ($viewportTop)",
                offTopY < viewportTop
            )
            assertFalse("Scrolled-off top item must not hover", menu.updateHover(offTopX, offTopY))
            assertFalse("Scrolled-off top item must not commit", menu.commitHover(offTopX, offTopY))
            assertTrue("No action should have fired for scrolled-off top item", clicked.isEmpty())

            // Find an item currently visible inside the ScrollView viewport: hover and commit MUST succeed.
            var visibleIdx = -1
            var visX = 0f
            var visY = 0f
            val childLoc = IntArray(2)
            for (i in 0 until content.childCount) {
                val child = content.getChildAt(i)
                child.getLocationOnScreen(childLoc)
                val cy = childLoc[1] + child.height / 2f
                if (cy > viewportTop + 4f && cy < viewportBottom - 4f) {
                    visibleIdx = i
                    visX = childLoc[0] + child.width / 2f
                    visY = cy
                    break
                }
            }
            assertTrue("Expected at least one visible item inside ScrollView viewport", visibleIdx >= 0)
            assertTrue("Visible item inside viewport must hover", menu.updateHover(visX, visY))
            assertTrue("Visible item inside viewport must commit", menu.commitHover(visX, visY))
            assertEquals(listOf(visibleIdx), clicked)
            assertFalse("Menu should dismiss after committing visible item", menu.isShowing)
        }
    }
}
