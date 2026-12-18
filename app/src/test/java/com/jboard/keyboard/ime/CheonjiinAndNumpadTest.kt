package com.jboard.keyboard.ime

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.TextView
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.view.TextEditPanelView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CheonjiinAndNumpadTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
    }

    private fun typeCheonjiin(vararg keys: Char): String {
        val engine = CheonjiinEngine()
        val out = StringBuilder()
        for (k in keys) {
            out.append(engine.input(k))
        }
        out.append(engine.flush())
        return out.toString()
    }

    // -------------------------------------------------------------------------
    // 1. Cheonjiin Vowel Composition Tests (ㅣ, ㆍ, ㅡ)
    // -------------------------------------------------------------------------

    @Test
    fun testCheonjiinAllVowelsStandalone() {
        assertEquals("ㅣ", typeCheonjiin('ㅣ'))
        assertEquals("ㅡ", typeCheonjiin('ㅡ'))
        assertEquals("ㅏ", typeCheonjiin('ㅣ', 'ㆍ'))
        assertEquals("ㅑ", typeCheonjiin('ㅣ', 'ㆍ', 'ㆍ'))
        assertEquals("ㅓ", typeCheonjiin('ㆍ', 'ㅣ'))
        assertEquals("ㅕ", typeCheonjiin('ㆍ', 'ㆍ', 'ㅣ'))
        assertEquals("ㅗ", typeCheonjiin('ㆍ', 'ㅡ'))
        assertEquals("ㅛ", typeCheonjiin('ㆍ', 'ㆍ', 'ㅡ'))
        assertEquals("ㅜ", typeCheonjiin('ㅡ', 'ㆍ'))
        assertEquals("ㅠ", typeCheonjiin('ㅡ', 'ㆍ', 'ㆍ'))
        assertEquals("ㅐ", typeCheonjiin('ㅣ', 'ㆍ', 'ㅣ'))
        assertEquals("ㅒ", typeCheonjiin('ㅣ', 'ㆍ', 'ㆍ', 'ㅣ'))
        assertEquals("ㅔ", typeCheonjiin('ㆍ', 'ㅣ', 'ㅣ'))
        assertEquals("ㅖ", typeCheonjiin('ㆍ', 'ㆍ', 'ㅣ', 'ㅣ'))
        assertEquals("ㅚ", typeCheonjiin('ㆍ', 'ㅡ', 'ㅣ'))
        assertEquals("ㅘ", typeCheonjiin('ㆍ', 'ㅡ', 'ㅣ', 'ㆍ'))
        assertEquals("ㅙ", typeCheonjiin('ㆍ', 'ㅡ', 'ㅣ', 'ㆍ', 'ㅣ'))
        assertEquals("ㅟ", typeCheonjiin('ㅡ', 'ㆍ', 'ㅣ'))
        assertEquals("ㅝ", typeCheonjiin('ㅡ', 'ㆍ', 'ㆍ', 'ㅣ'))
        assertEquals("ㅞ", typeCheonjiin('ㅡ', 'ㆍ', 'ㆍ', 'ㅣ', 'ㅣ'))
        assertEquals("ㅢ", typeCheonjiin('ㅡ', 'ㅣ'))
    }

    @Test
    fun testCheonjiinAllVowelsWithInitialConsonant() {
        assertEquals("아", typeCheonjiin('ㅇ', 'ㅣ', 'ㆍ'))
        assertEquals("야", typeCheonjiin('ㅇ', 'ㅣ', 'ㆍ', 'ㆍ'))
        assertEquals("어", typeCheonjiin('ㅇ', 'ㆍ', 'ㅣ'))
        assertEquals("여", typeCheonjiin('ㅇ', 'ㆍ', 'ㆍ', 'ㅣ'))
        assertEquals("오", typeCheonjiin('ㅇ', 'ㆍ', 'ㅡ'))
        assertEquals("요", typeCheonjiin('ㅇ', 'ㆍ', 'ㆍ', 'ㅡ'))
        assertEquals("우", typeCheonjiin('ㅇ', 'ㅡ', 'ㆍ'))
        assertEquals("유", typeCheonjiin('ㅇ', 'ㅡ', 'ㆍ', 'ㆍ'))
        assertEquals("애", typeCheonjiin('ㅇ', 'ㅣ', 'ㆍ', 'ㅣ'))
        assertEquals("에", typeCheonjiin('ㅇ', 'ㆍ', 'ㅣ', 'ㅣ'))
        assertEquals("와", typeCheonjiin('ㅇ', 'ㆍ', 'ㅡ', 'ㅣ', 'ㆍ'))
        assertEquals("워", typeCheonjiin('ㅇ', 'ㅡ', 'ㆍ', 'ㆍ', 'ㅣ'))
        assertEquals("외", typeCheonjiin('ㅇ', 'ㆍ', 'ㅡ', 'ㅣ'))
        assertEquals("위", typeCheonjiin('ㅇ', 'ㅡ', 'ㆍ', 'ㅣ'))
        assertEquals("의", typeCheonjiin('ㅇ', 'ㅡ', 'ㅣ'))
    }

    // -------------------------------------------------------------------------
    // 2. Cheonjiin Multi-Tap Consonant Cycling Tests
    // -------------------------------------------------------------------------

    @Test
    fun testCheonjiinAllSevenConsonantCycles() {
        val cases = listOf(
            'ㄱ' to listOf("ㄱ", "ㅋ", "ㄲ", "ㄱ"),
            'ㄴ' to listOf("ㄴ", "ㄹ", "ㄴ"),
            'ㄷ' to listOf("ㄷ", "ㅌ", "ㄸ", "ㄷ"),
            'ㅂ' to listOf("ㅂ", "ㅍ", "ㅃ", "ㅂ"),
            'ㅅ' to listOf("ㅅ", "ㅎ", "ㅆ", "ㅅ"),
            'ㅈ' to listOf("ㅈ", "ㅊ", "ㅉ", "ㅈ"),
            'ㅇ' to listOf("ㅇ", "ㅁ", "ㅇ")
        )
        for ((key, expectedSequence) in cases) {
            val engine = CheonjiinEngine()
            for (expected in expectedSequence) {
                val committed = engine.input(key)
                assertEquals("Unexpected commit while cycling $key", "", committed)
                assertEquals("Unexpected composing for $key", expected, engine.composing)
            }
        }
    }

    @Test
    fun testCheonjiinWordsAndDokkaebibul() {
        // "한글" = ㅎ(ㅅx2) + ㅏ(ㅣㆍ) + ㄴ + ㄱ + ㅡ + ㄹ(ㄴx2)
        assertEquals("한글", typeCheonjiin('ㅅ', 'ㅅ', 'ㅣ', 'ㆍ', 'ㄴ', 'ㄱ', 'ㅡ', 'ㄴ', 'ㄴ'))

        // "사랑" = ㅅ + ㅏ + ㄹ(ㄴx2) + ㅏ + ㅇ
        assertEquals("사랑", typeCheonjiin('ㅅ', 'ㅣ', 'ㆍ', 'ㄴ', 'ㄴ', 'ㅣ', 'ㆍ', 'ㅇ'))

        // "아빠" = ㅇ + ㅏ + ㅃ(ㅂx3 -> splits from jong to next cho) + ㅏ
        assertEquals("아빠", typeCheonjiin('ㅇ', 'ㅣ', 'ㆍ', 'ㅂ', 'ㅂ', 'ㅂ', 'ㅣ', 'ㆍ'))

        // "가따" = ㄱ + ㅏ + ㄸ(ㄷx3 -> splits from jong to next cho) + ㅏ
        assertEquals("가따", typeCheonjiin('ㄱ', 'ㅣ', 'ㆍ', 'ㄷ', 'ㄷ', 'ㄷ', 'ㅣ', 'ㆍ'))

        // "닭" (compound batchim ㄺ) and Dokkaebibul "달기"
        assertEquals("닭", typeCheonjiin('ㄷ', 'ㅣ', 'ㆍ', 'ㄴ', 'ㄴ', 'ㄱ'))
        assertEquals("달기", typeCheonjiin('ㄷ', 'ㅣ', 'ㆍ', 'ㄴ', 'ㄴ', 'ㄱ', 'ㅣ'))

        // Deferred compound batchim: "않다" (ㄴ + ㅎ = ㄶ) and "삶" (ㄹ + ㅁ = ㄻ)
        assertEquals("않다", typeCheonjiin('ㅇ', 'ㅣ', 'ㆍ', 'ㄴ', 'ㅅ', 'ㅅ', 'ㄷ', 'ㅣ', 'ㆍ'))
        assertEquals("삶", typeCheonjiin('ㅅ', 'ㅣ', 'ㆍ', 'ㄴ', 'ㄴ', 'ㅇ', 'ㅇ'))

        // Cycled compound batchim: "닳" (ㄹ + ㅅ = ㄽ -> ㄹ + ㅎ = ㅀ)
        assertEquals("닳", typeCheonjiin('ㄷ', 'ㅣ', 'ㆍ', 'ㄴ', 'ㄴ', 'ㅅ', 'ㅅ'))
    }

    @Test
    fun testCheonjiinBackspaceAndBreakCycle() {
        val engine = CheonjiinEngine()
        // Build "닭" step by step
        engine.input('ㄷ')
        engine.input('ㅣ')
        engine.input('ㆍ')
        engine.input('ㄴ')
        engine.input('ㄴ')
        engine.input('ㄱ')
        assertEquals("닭", engine.composing)

        // Backspace removes ㄱ from ㄺ -> 달
        assertTrue(engine.backspace())
        assertEquals("달", engine.composing)
        // Backspace removes ㄹ -> 다
        assertTrue(engine.backspace())
        assertEquals("다", engine.composing)
        // Backspace reverts ㅏ -> 디
        assertTrue(engine.backspace())
        assertEquals("디", engine.composing)
        // Backspace removes ㅣ -> ㄷ
        assertTrue(engine.backspace())
        assertEquals("ㄷ", engine.composing)
        // Backspace removes ㄷ -> empty
        assertTrue(engine.backspace())
        assertTrue(engine.isEmpty)
        assertFalse(engine.backspace())

        // breakConsonantCycle separates same-group consonants
        val out = StringBuilder()
        out.append(engine.input('ㄱ'))
        engine.breakConsonantCycle()
        out.append(engine.input('ㄱ'))
        out.append(engine.flush())
        assertEquals("ㄱㄱ", out.toString())
    }

    @Test
    fun testCheonjiinInputKeyLabelMatchesLayout() {
        val layout = KeyboardLayoutFactory.createCheonjiinLayout()
        assertEquals(4, layout.rows.size)
        assertEquals(LanguageLayout.KOREAN, layout.language)

        val allKeys = layout.rows.flatten()
        val labels = allKeys.map { it.label }
        for (expected in listOf("ㅣ", "ㆍ", "ㅡ", "ㄱㅋ", "ㄴㄹ", "ㄷㅌ", "ㅂㅍ", "ㅅㅎ", "ㅈㅊ", "ㅇㅁ")) {
            assertTrue("Missing Cheonjiin key $expected", expected in labels)
        }
        assertTrue(allKeys.any { it.keyType == KeyType.DELETE })
        assertTrue(allKeys.any { it.keyType == KeyType.SPACE })
        assertTrue(allKeys.any { it.keyType == KeyType.SWITCH_NUMERIC })
        assertTrue(allKeys.any { it.keyType == KeyType.RETURN })

        // Feed key labels from the layout directly into CheonjiinEngine -> "한글"
        val engine = CheonjiinEngine()
        val result = StringBuilder()
        for (lbl in listOf("ㅅㅎ", "ㅅㅎ", "ㅣ", "ㆍ", "ㄴㄹ", "ㄱㅋ", "ㅡ", "ㄴㄹ", "ㄴㄹ")) {
            result.append(engine.inputKeyLabel(lbl))
        }
        result.append(engine.flush())
        assertEquals("한글", result.toString())

        // Measure layout geometry cleanly
        layout.measure(1080f, 720f, 3f)
        for (k in allKeys) {
            assertTrue("Key ${k.label} should have positive width", k.bounds.width() > 0f)
            assertTrue("Key ${k.label} should have positive height", k.bounds.height() > 0f)
        }
    }

    // -------------------------------------------------------------------------
    // 3. 3x4 Numpad Mode & Layout Tests
    // -------------------------------------------------------------------------

    @Test
    fun testNumpadModeCreates3x4CalculatorLayout() {
        val layout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.NUMPAD
        )
        assertEquals(KeyboardMode.NUMPAD, layout.mode)
        assertEquals(4, layout.rows.size)

        // Row 0: 1 2 3 + Backspace
        assertEquals(listOf("1", "2", "3"), layout.rows[0].take(3).map { it.label })
        assertEquals(KeyType.DELETE, layout.rows[0].last().keyType)

        // Row 1: 4 5 6 + Space
        assertEquals(listOf("4", "5", "6"), layout.rows[1].take(3).map { it.label })
        assertEquals(KeyType.SPACE, layout.rows[1].last().keyType)

        // Row 2: 7 8 9 + 123 switch
        assertEquals(listOf("7", "8", "9"), layout.rows[2].take(3).map { it.label })
        assertEquals(KeyType.SWITCH_NUMERIC, layout.rows[2].last().keyType)

        // Row 3: ABC switch + '+' '0' '.' + Enter
        assertEquals(KeyType.SWITCH_ALPHA, layout.rows[3].first().keyType)
        assertEquals(listOf("+", "0", "."), layout.rows[3].subList(1, 4).map { it.label })
        assertEquals(KeyType.RETURN, layout.rows[3].last().keyType)

        // Measure layout geometry cleanly
        layout.measure(1080f, 720f, 3f)
        for (k in layout.rows.flatten()) {
            assertTrue("Numpad key ${k.label} should have positive width", k.bounds.width() > 0f)
            assertTrue("Numpad key ${k.label} should have positive height", k.bounds.height() > 0f)
        }
    }

    // -------------------------------------------------------------------------
    // 4. TextEditPanelView Tests (Light/Dark + All Controls)
    // -------------------------------------------------------------------------

    @Test
    fun testTextEditPanelControlsAndCallbacks() {
        val panel = TextEditPanelView(context, ThemeColors.Light)
        val moves = mutableListOf<Pair<TextEditPanelView.Direction, Boolean>>()
        val homeCalls = mutableListOf<Boolean>()
        val endCalls = mutableListOf<Boolean>()
        val selectToggles = mutableListOf<Boolean>()
        var selectAllCount = 0
        var cutCount = 0
        var copyCount = 0
        var pasteCount = 0
        var backspaceCount = 0
        var closeCount = 0

        panel.onMoveCursor = { dir, sel -> moves.add(dir to sel) }
        panel.onMoveLineStart = { sel -> homeCalls.add(sel) }
        panel.onMoveLineEnd = { sel -> endCalls.add(sel) }
        panel.onSelectToggle = { sel -> selectToggles.add(sel) }
        panel.onSelectAll = { selectAllCount++ }
        panel.onCut = { cutCount++ }
        panel.onCopy = { copyCount++ }
        panel.onPaste = { pasteCount++ }
        panel.onBackspace = { backspaceCount++ }
        panel.onClose = { closeCount++ }

        fun clickTag(tag: String) {
            val v = panel.findViewWithTag<View>(tag)
            assertNotNull("Expected button with tag '$tag'", v)
            assertTrue("Button '$tag' should be clickable", v.isClickable)
            v.performClick()
        }

        // Initial non-selecting navigation
        assertFalse(panel.isSelecting)
        clickTag(TextEditPanelView.TAG_ARROW_LEFT)
        clickTag(TextEditPanelView.TAG_ARROW_RIGHT)
        clickTag(TextEditPanelView.TAG_ARROW_UP)
        clickTag(TextEditPanelView.TAG_ARROW_DOWN)
        clickTag(TextEditPanelView.TAG_HOME)
        clickTag(TextEditPanelView.TAG_END)

        // Toggle Select ON and navigate
        clickTag(TextEditPanelView.TAG_SELECT)
        assertTrue(panel.isSelecting)
        clickTag(TextEditPanelView.TAG_ARROW_RIGHT)
        clickTag(TextEditPanelView.TAG_HOME)
        clickTag(TextEditPanelView.TAG_END)

        // Toggle Select OFF
        clickTag(TextEditPanelView.TAG_SELECT)
        assertFalse(panel.isSelecting)

        // Clipboard & editing actions
        clickTag(TextEditPanelView.TAG_SELECT_ALL)
        clickTag(TextEditPanelView.TAG_CUT)
        clickTag(TextEditPanelView.TAG_COPY)
        clickTag(TextEditPanelView.TAG_PASTE)
        clickTag(TextEditPanelView.TAG_BACKSPACE)
        clickTag(TextEditPanelView.TAG_CLOSE)

        assertEquals(
            listOf(
                TextEditPanelView.Direction.LEFT to false,
                TextEditPanelView.Direction.RIGHT to false,
                TextEditPanelView.Direction.UP to false,
                TextEditPanelView.Direction.DOWN to false,
                TextEditPanelView.Direction.RIGHT to true
            ),
            moves
        )
        assertEquals(listOf(false, true), homeCalls)
        assertEquals(listOf(false, true), endCalls)
        assertEquals(listOf(true, false), selectToggles)
        assertEquals(1, selectAllCount)
        assertEquals(1, cutCount)
        assertEquals(1, copyCount)
        assertEquals(1, pasteCount)
        assertEquals(1, backspaceCount)
        assertEquals(1, closeCount)
    }

    @Test
    fun testTextEditPanelLightAndDarkThemeSwitching() {
        val panel = TextEditPanelView(context, ThemeColors.Light)
        assertEquals(ThemeColors.Light.keyboardBackground, (panel.background as ColorDrawable).color)
        val cutBtn = panel.findViewWithTag<TextView>(TextEditPanelView.TAG_CUT)
        assertEquals(ThemeColors.Light.textPrimary, cutBtn.currentTextColor)

        // Switch to Dark theme
        panel.applyTheme(ThemeColors.Dark)
        assertEquals(ThemeColors.Dark, panel.currentTheme())
        assertEquals(ThemeColors.Dark.keyboardBackground, (panel.background as ColorDrawable).color)
        assertEquals(ThemeColors.Dark.textPrimary, cutBtn.currentTextColor)

        // Select toggle uses accent contrast color when active
        panel.setSelecting(true)
        val selectBtn = panel.findViewWithTag<TextView>(TextEditPanelView.TAG_SELECT)
        assertEquals(ThemeColors.Dark.returnKeyText, selectBtn.currentTextColor)
    }

    @Test
    fun testTextEditPanelLayoutFitsAllButtonsWithinFixedHeight() {
        val panel = TextEditPanelView(context, ThemeColors.Light)
        val widthPx = 1080
        val heightPx = 720
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        )
        panel.layout(0, 0, widthPx, heightPx)

        val allTags = listOf(
            TextEditPanelView.TAG_CLOSE,
            TextEditPanelView.TAG_HOME,
            TextEditPanelView.TAG_ARROW_UP,
            TextEditPanelView.TAG_END,
            TextEditPanelView.TAG_ARROW_LEFT,
            TextEditPanelView.TAG_SELECT,
            TextEditPanelView.TAG_ARROW_RIGHT,
            TextEditPanelView.TAG_SELECT_ALL,
            TextEditPanelView.TAG_ARROW_DOWN,
            TextEditPanelView.TAG_BACKSPACE,
            TextEditPanelView.TAG_CUT,
            TextEditPanelView.TAG_COPY,
            TextEditPanelView.TAG_PASTE
        )

        for (tag in allTags) {
            val btn = panel.findViewWithTag<View>(tag)
            assertNotNull("Missing button '$tag'", btn)
            assertTrue("Button '$tag' should have positive width", btn.width > 0)
            assertTrue("Button '$tag' should have positive height", btn.height > 0)

            // Compute button bottom relative to panel
            var topInPanel = 0
            var cur: View? = btn
            while (cur != null && cur !== panel) {
                topInPanel += cur.top
                cur = cur.parent as? View
            }
            val bottomInPanel = topInPanel + btn.height
            assertTrue(
                "Button '$tag' top ($topInPanel) must be >= 0",
                topInPanel >= 0
            )
            assertTrue(
                "Button '$tag' bottom ($bottomInPanel) must fit within panel height (${panel.height})",
                bottomInPanel <= panel.height
            )
        }
    }
}
