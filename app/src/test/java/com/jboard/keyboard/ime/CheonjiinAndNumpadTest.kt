package com.jboard.keyboard.ime

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.TextView
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.theme.KeyboardModel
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

    @Test
    fun testWeightedGridSpansFullRowWidthForNumpadAndCheonjiin() {
        val configs = listOf(
            Triple(1080f, 720f, 3f),   // 360dp phone
            Triple(2520f, 900f, 3f)    // 840dp tablet/foldable
        )
        for ((viewWidth, viewHeight, density) in configs) {
            val wide = (viewWidth / density) >= 600f
            val sideMargin = (if (wide) 6f else 3.5f) * density

            val layouts = listOf(
                "Numpad" to KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.NUMPAD),
                "Cheonjiin" to KeyboardLayoutFactory.createCheonjiinLayout()
            )
            for ((name, layout) in layouts) {
                layout.measure(viewWidth, viewHeight, density)
                val rowWidth = layout.keyArea.width() - sideMargin * 2f
                assertEquals(4, layout.rows.size)
                for ((ri, row) in layout.rows.withIndex()) {
                    val span = row.last().bounds.right - row.first().bounds.left
                    assertTrue(
                        "$name row $ri span $span must be >= 95% of rowWidth $rowWidth (width=$viewWidth)",
                        span >= rowWidth * 0.95f
                    )
                    assertEquals(
                        "$name row $ri left edge",
                        layout.keyArea.left + sideMargin,
                        row.first().bounds.left,
                        1f
                    )
                    for (ki in 0 until row.lastIndex) {
                        assertTrue(
                            "$name row $ri key $ki overlaps next key",
                            row[ki].bounds.right < row[ki + 1].bounds.left
                        )
                    }
                    for (k in row) {
                        assertEquals("$name row $ri height", layout.rowHeight, k.bounds.height(), 0.5f)
                    }
                }
            }
        }

        // Standard QWERTY (>5 keys in a row) keeps its existing centered/indented row 2 geometry
        val qwerty = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE)
        qwerty.measure(1080f, 720f, 3f)
        val qRowSpan = qwerty.rows[0].last().bounds.right - qwerty.rows[0].first().bounds.left
        val aRowSpan = qwerty.rows[1].last().bounds.right - qwerty.rows[1].first().bounds.left
        assertTrue("QWERTY middle row should stay indented/narrower than top row", aRowSpan < qRowSpan * 0.95f)
    }

    @Test
    fun testNumpadRow4WeightsAndUrlAndSplitGuards() {
        val numpad = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.NUMPAD)
        assertEquals(4, numpad.rows.size)
        for ((ri, row) in numpad.rows.withIndex()) {
            val weightSum = row.sumOf { it.weight.toDouble() }.toFloat()
            assertEquals("Numpad row $ri weights should sum to 4.2f", 4.2f, weightSum, 1e-5f)
        }

        // '.' stays numeric (not WEB_ENDINGS) in FIELD_URL and FIELD_EMAIL
        for (fieldKind in listOf(KeyboardLayoutFactory.FIELD_URL, KeyboardLayoutFactory.FIELD_EMAIL)) {
            val layout = KeyboardLayoutFactory.createLayout(
                language = LanguageLayout.QWERTY,
                mode = KeyboardMode.NUMPAD,
                fieldKind = fieldKind
            )
            val dotKey = layout.rows.flatten().first { it.label == "." }
            assertEquals(listOf(".", ",", ":"), dotKey.accents)
            assertFalse("Numpad '.' must not get .com in fieldKind=$fieldKind", ".com" in dotKey.accents)
        }

        // split=true does not split Numpad
        val splitNumpad = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.NUMPAD,
            split = true
        )
        assertFalse("Numpad layout must not be split", splitNumpad.split)
    }

    @Test
    fun testVerticalTenKeyNumericLayoutsAcrossModels() {
        val numericKinds = listOf(
            KeyboardLayoutFactory.FIELD_NUMBER,
            KeyboardLayoutFactory.FIELD_PHONE,
            KeyboardLayoutFactory.FIELD_DATE,
            KeyboardLayoutFactory.FIELD_TIME,
            KeyboardLayoutFactory.FIELD_DATETIME
        )
        val models = listOf(null, KeyboardModel.CLASSIC, KeyboardModel.ROUNDED)

        for (kind in numericKinds) {
            for (model in models) {
                val layout = KeyboardLayoutFactory.createLayout(
                    language = LanguageLayout.QWERTY,
                    mode = KeyboardMode.NUMPAD,
                    fieldKind = kind,
                    model = model
                )
                assertEquals("kind=$kind model=${model?.id} must have 4 rows", 4, layout.rows.size)
                assertFalse("Numpad must not be split for kind=$kind", layout.split)
                for ((ri, row) in layout.rows.withIndex()) {
                    assertEquals("kind=$kind row $ri must have 4 keys", 4, row.size)
                    for (k in row) {
                        assertEquals("kind=$kind key ${k.label} weight must be 1.0f", 1.0f, k.weight, 1e-5f)
                    }
                }
                assertEquals(listOf("1", "2", "3"), layout.rows[0].take(3).map { it.label })
                assertEquals(listOf("4", "5", "6"), layout.rows[1].take(3).map { it.label })
                assertEquals(KeyType.SPACE, layout.rows[1][3].keyType)
                assertEquals(listOf("7", "8", "9"), layout.rows[2].take(3).map { it.label })
                assertEquals(KeyType.DELETE, layout.rows[2][3].keyType)
                assertEquals("0", layout.rows[3][1].label)
                assertEquals(KeyType.RETURN, layout.rows[3][3].keyType)

                layout.measure(1080f, 720f, 3f)
                // Exact vertical X-alignment for all 4 columns (1-4-7, 2-5-8-0, 3-6-9, actions)
                for (col in 0..3) {
                    val refLeft = layout.rows[0][col].bounds.left
                    val refRight = layout.rows[0][col].bounds.right
                    for (rowIdx in 1..3) {
                        assertEquals("kind=$kind col=$col row=$rowIdx left", refLeft, layout.rows[rowIdx][col].bounds.left, 0.5f)
                        assertEquals("kind=$kind col=$col row=$rowIdx right", refRight, layout.rows[rowIdx][col].bounds.right, 0.5f)
                    }
                }
                // Non-overlapping key bounds across the entire 4x4 grid
                val allKeys = layout.rows.flatten()
                for (i in allKeys.indices) {
                    assertTrue("kind=$kind key ${allKeys[i].label} width > 0", allKeys[i].bounds.width() > 0f)
                    assertTrue("kind=$kind key ${allKeys[i].label} height > 0", allKeys[i].bounds.height() > 0f)
                    for (j in i + 1 until allKeys.size) {
                        assertFalse(
                            "kind=$kind model=${model?.id} keys ${allKeys[i].label} and ${allKeys[j].label} overlap",
                            android.graphics.RectF.intersects(allKeys[i].bounds, allKeys[j].bounds)
                        )
                    }
                }
            }
        }

        // FIELD_PHONE T9 sub-labels & 0 -> + long-press
        val phone = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.NUMPAD, fieldKind = KeyboardLayoutFactory.FIELD_PHONE)
        val phoneKeys = phone.rows.flatten().associateBy { it.label }
        assertEquals("ABC", phoneKeys["2"]?.secondaryLabel)
        assertEquals("DEF", phoneKeys["3"]?.secondaryLabel)
        assertEquals("GHI", phoneKeys["4"]?.secondaryLabel)
        assertEquals("JKL", phoneKeys["5"]?.secondaryLabel)
        assertEquals("MNO", phoneKeys["6"]?.secondaryLabel)
        assertEquals("PQRS", phoneKeys["7"]?.secondaryLabel)
        assertEquals("TUV", phoneKeys["8"]?.secondaryLabel)
        assertEquals("WXYZ", phoneKeys["9"]?.secondaryLabel)
        assertEquals("+", phoneKeys["0"]?.secondaryLabel)
        assertEquals(listOf("+", "0"), phoneKeys["0"]?.accents)
        assertEquals("*", phone.rows[3][0].label)
        assertEquals("#", phone.rows[3][2].label)

        // FIELD_DATE, FIELD_TIME, FIELD_DATETIME tailored delimiters
        val dateLabels = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.NUMPAD, fieldKind = KeyboardLayoutFactory.FIELD_DATE).rows.flatten().map { it.label }
        assertTrue(listOf("/", "-", ".").all { it in dateLabels })

        val timeLabels = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.NUMPAD, fieldKind = KeyboardLayoutFactory.FIELD_TIME).rows.flatten().map { it.label }
        assertTrue(listOf(":", "-", ".").all { it in timeLabels })

        val dtLabels = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.NUMPAD, fieldKind = KeyboardLayoutFactory.FIELD_DATETIME).rows.flatten().map { it.label }
        assertTrue(listOf("/", "-", ":").all { it in dtLabels })

        // FIELD_NUMBER in LOWERCASE must NOT get URL/email .com or / keys
        val lowerNum = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            fieldKind = KeyboardLayoutFactory.FIELD_NUMBER,
            showPeriodKey = true
        )
        val lowerDot = lowerNum.rows.flatten().first { it.label == "." }
        assertFalse("FIELD_NUMBER lowercase '.' must not get .com", ".com" in lowerDot.accents)
        assertFalse("FIELD_NUMBER lowercase must not get URL '/' key", lowerNum.rows.last().any { it.label == "/" })
    }

    @Test
    fun testCheonjiinCycleBreakByTimeoutAndExplicitCall() {
        fun typeWithTimeout(segments: List<String>, pauseMs: Long): String {
            var now = 0L
            val engine = CheonjiinEngine(nowMs = { now }, cycleTimeoutMs = 1000L)
            val out = StringBuilder()
            for ((i, seg) in segments.withIndex()) {
                if (i > 0) now += pauseMs
                for (ch in seg) {
                    out.append(engine.input(ch))
                }
            }
            out.append(engine.flush())
            return out.toString()
        }

        fun typeWithBreak(segments: List<String>): String {
            val engine = CheonjiinEngine(nowMs = { 0L }, cycleTimeoutMs = 1000L)
            val out = StringBuilder()
            for ((i, seg) in segments.withIndex()) {
                if (i > 0) engine.breakConsonantCycle()
                for (ch in seg) {
                    out.append(engine.input(ch))
                }
            }
            out.append(engine.flush())
            return out.toString()
        }

        val words = listOf(
            "학교" to listOf("ㅅㅅㅣㆍㄱ", "ㄱㆍㆍㅡ"),
            "먹고" to listOf("ㅇㅇㆍㅣㄱ", "ㄱㆍㅡ"),
            "엄마" to listOf("ㅇㆍㅣㅇㅇ", "ㅇㅇㅣㆍ"),
            "언니" to listOf("ㅇㆍㅣㄴ", "ㄴㅣ")
        )
        for ((expected, segments) in words) {
            assertEquals("Timeout typing failed for $expected", expected, typeWithTimeout(segments, 1000L))
            assertEquals("Explicit break typing failed for $expected", expected, typeWithBreak(segments))
        }

        // Below timeout (999ms) still cycles the consonant instead of breaking
        assertEquals("하코", typeWithTimeout(listOf("ㅅㅅㅣㆍㄱ", "ㄱㆍㅡ"), 999L))
    }

    @Test
    fun testCheonjiinIsCyclingConsonantState() {
        var now = 100L
        val engine = CheonjiinEngine(nowMs = { now }, cycleTimeoutMs = 1000L)

        assertFalse(engine.isCyclingConsonant)

        engine.input('ㄱ')
        assertTrue(engine.isCyclingConsonant)

        // Still active just before timeout
        now = 1099L
        assertTrue(engine.isCyclingConsonant)

        // Cycling refreshes the timeout window
        engine.input('ㄱ')
        assertEquals("ㅋ", engine.composing)
        assertTrue(engine.isCyclingConsonant)

        now = 2098L
        assertTrue(engine.isCyclingConsonant)

        // Expires at >= cycleTimeoutMs
        now = 2099L
        assertFalse(engine.isCyclingConsonant)

        // Explicit breakConsonantCycle clears active cycling state
        engine.input('ㄴ')
        assertTrue(engine.isCyclingConsonant)
        engine.breakConsonantCycle()
        assertFalse(engine.isCyclingConsonant)

        // Vowel clears cycling state
        engine.input('ㄷ')
        assertTrue(engine.isCyclingConsonant)
        engine.input('ㅣ')
        assertFalse(engine.isCyclingConsonant)

        // Backspace clears cycling state
        engine.input('ㄱ')
        assertTrue(engine.isCyclingConsonant)
        assertTrue(engine.backspace())
        assertFalse(engine.isCyclingConsonant)

        // Flush clears cycling state
        engine.input('ㅂ')
        assertTrue(engine.isCyclingConsonant)
        engine.flush()
        assertFalse(engine.isCyclingConsonant)

        // Reset clears cycling state
        engine.input('ㅅ')
        assertTrue(engine.isCyclingConsonant)
        engine.reset()
        assertFalse(engine.isCyclingConsonant)
    }

    @Test
    fun testCheonjiinInputKeyLabelSurrogatePairSafety() {
        val engine = CheonjiinEngine(nowMs = { 0L })
        assertEquals("", engine.inputKeyLabel(""))

        val emoji = "\uD83D\uDE00" // 😀
        assertEquals(emoji, engine.inputKeyLabel(emoji))
        assertTrue(engine.isEmpty)

        // While composing, a surrogate-pair label flushes composing text intact + full emoji
        for (ch in listOf('ㅅ', 'ㅅ', 'ㅣ', 'ㆍ', 'ㄴ')) {
            engine.input(ch)
        }
        assertEquals("한", engine.composing)
        assertEquals("한$emoji", engine.inputKeyLabel(emoji))
        assertTrue(engine.isEmpty)
        assertEquals("", engine.composing)

        // Non-surrogate multi-char key labels still use their leading consonant key
        assertEquals("", engine.inputKeyLabel("ㄱㅋ"))
        assertEquals("ㄱ", engine.composing)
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
