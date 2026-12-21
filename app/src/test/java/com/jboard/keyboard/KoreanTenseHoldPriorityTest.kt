package com.jboard.keyboard

import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Test

/** Korean 2-beolsik: holding ㅂㅈㄷㄱㅅㅐㅔ picks the tense letter first, even with number / symbol hints on. */
class KoreanTenseHoldPriorityTest {
    private fun topRow(numberRow: Boolean, numberHints: Boolean, symbolHints: Boolean = false) =
        KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.KOREAN, mode = KeyboardMode.LOWERCASE,
            showNumberRow = numberRow, numberHints = numberHints, symbolHints = symbolHints,
        ).rows[if (numberRow) 1 else 0]

    private fun assertTenseFirst(row: List<com.jboard.keyboard.layout.KeyDefinition>, second: List<String>) {
        val expect = listOf("ㅂ" to "ㅃ", "ㅈ" to "ㅉ", "ㄷ" to "ㄸ", "ㄱ" to "ㄲ", "ㅅ" to "ㅆ")
        expect.forEachIndexed { i, (base, tense) ->
            val k = row.first { it.label == base }
            assertEquals("$base hint", tense, k.secondaryLabel)
            assertEquals("$base hold pick", tense, k.accents.first())
            assertEquals("$base second", second[i], k.accents[1])
            assert(base in k.accents) { "$base still reachable: ${k.accents}" }
        }
        val ae = row.first { it.label == "ㅐ" }
        assertEquals("ㅒ", ae.accents.first())
    }

    @Test fun holdNumbersOn_tenseFirstThenDigit() =
        assertTenseFirst(topRow(numberRow = false, numberHints = true), listOf("1", "2", "3", "4", "5"))

    @Test fun numberRowAndHoldNumbersOn_tenseFirst() =
        assertTenseFirst(topRow(numberRow = true, numberHints = true), listOf("1", "2", "3", "4", "5"))

    @Test fun numberRowAndSymbolHintsOn_tenseFirstThenSymbol() =
        assertTenseFirst(topRow(numberRow = true, numberHints = false, symbolHints = true), "%^~|[".map { it.toString() })

    @Test fun englishTopRowStillDigitFirst() {
        val q = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE, numberHints = true).rows[0][0]
        assertEquals("1", q.accents.first())
    }
}
