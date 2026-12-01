package org.iosclone.keyboard.ui

import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Korean, Japanese and Chinese typed into a real text field through the keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class CjkTypingTest {
    private fun harness(lang: LanguageLayout) = TypingHarness { enabledLanguages = listOf(lang) }
    private fun TypingHarness.raw(s: String) { for (c in s) { service.onText(c.toString(), -1f, -1f); idle(5) } }
    private fun TypingHarness.space() { service.onKey(keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.SPACE }); idle(20) }

    @Test fun koreanComposesSyllables() {
        val h = harness(LanguageLayout.KOREAN)
        h.raw("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ")
        h.space()
        assertEquals("안녕하세요 ", h.text)
        h.raw("ㄷㅏㄹㄱ"); h.service.onDelete(); h.idle(20)
        h.space()
        assertEquals("안녕하세요 달 ", h.text)
    }

    @Test fun japaneseConvertsToKanji() {
        val h = harness(LanguageLayout.JAPANESE)
        h.raw("nihon")
        assertEquals("にほn", h.text)                           // live kana while typing
        assertEquals("日本", h.service.compositionCandidatesForTest().first())
        h.space()
        assertEquals("日本", h.text)
        h.raw("kyouha")
        assertTrue(h.service.compositionCandidatesForTest().toString(), h.service.compositionCandidatesForTest().contains("今日"))
        h.tap("今日")                                            // converts きょう, leaves は
        assertEquals("日本今日は", h.text)
        assertEquals("は", h.service.compositionCandidatesForTest().first())
        h.space()                                                 // particle stays kana, no space in Japanese
        assertEquals("日本今日は", h.text)
        h.raw("arigatou")
        assertTrue(h.service.compositionCandidatesForTest().contains("ありがとう"))
        h.tap("ありがとう")
        assertEquals("日本今日はありがとう", h.text)
    }

    @Test fun chinesePinyinConverts() {
        val h = harness(LanguageLayout.CHINESE_PINYIN)
        h.raw("nihao")
        assertEquals("你好", h.service.compositionCandidatesForTest().first())
        h.space()
        assertEquals("你好", h.text)
        h.raw("zhongguoren")
        h.tap(h.service.compositionCandidatesForTest().first())
        assertTrue(h.text, h.text.startsWith("你好中国"))
        h.service.onDelete(); h.idle(20)
    }
}
