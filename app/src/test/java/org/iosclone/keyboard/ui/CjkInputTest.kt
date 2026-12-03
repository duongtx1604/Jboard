package org.iosclone.keyboard.ui

import org.iosclone.keyboard.ime.CjkConverter
import org.iosclone.keyboard.ime.HangulComposer
import org.iosclone.keyboard.ime.KanaConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CjkInputTest {
    private fun hangul(jamo: String): String {
        val h = HangulComposer(); val sb = StringBuilder()
        for (c in jamo) sb.append(h.input(c))
        return sb.append(h.flush()).toString()
    }

    @Test fun hangulComposes() {
        assertEquals("한국어", hangul("ㅎㅏㄴㄱㅜㄱㅇㅓ"))
        assertEquals("안녕하세요", hangul("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ"))
        assertEquals("사랑해", hangul("ㅅㅏㄹㅏㅇㅎㅐ"))
        assertEquals("과자", hangul("ㄱㅗㅏㅈㅏ"))           // ㅗ+ㅏ → ㅘ
        assertEquals("닭", hangul("ㄷㅏㄹㄱ"))               // ㄹ+ㄱ → ㄺ
        assertEquals("달기", hangul("ㄷㅏㄹㄱㅣ"))            // compound final splits before a vowel
        assertEquals("값이", hangul("ㄱㅏㅂㅅㅇㅣ"))
        assertEquals("ㅋㅋㅋ", hangul("ㅋㅋㅋ"))
        assertEquals("빨리", hangul("ㅃㅏㄹㄹㅣ"))
        assertEquals("의사", hangul("ㅇㅡㅣㅅㅏ"))
    }

    @Test fun hangulBackspaceRemovesOneJamo() {
        val h = HangulComposer()
        for (c in "ㄷㅏㄹㄱ") h.input(c)
        assertEquals("닭", h.composing)
        h.backspace(); assertEquals("달", h.composing)
        h.backspace(); assertEquals("다", h.composing)
        h.backspace(); assertEquals("ㄷ", h.composing)
        h.backspace(); assertEquals("", h.composing)
    }

    @Test fun romajiToKana() {
        assertEquals("こんにちは", KanaConverter.toHiragana("konnichiha"))
        assertEquals("ありがとう", KanaConverter.toHiragana("arigatou"))
        assertEquals("きって", KanaConverter.toHiragana("kitte"))
        assertEquals("しんぶn", KanaConverter.toHiragana("shinbun"))          // while typing
        assertEquals("しんぶん", KanaConverter.toHiragana("shinbun", finish = true))
        assertEquals("きょう", KanaConverter.toHiragana("kyou"))
        assertEquals("らーめん", KanaConverter.toHiragana("ra-menn"))
        assertEquals("じゃあね", KanaConverter.toHiragana("jaane"))
        assertEquals("ky", KanaConverter.toHiragana("ky"))
        assertEquals("トウキョウ", KanaConverter.toKatakana("とうきょう"))
    }

    @Test fun conversionDictionaries() {
        val ja = CjkConverter.load(File(System.getProperty("packs.dir"), "dictionaries/ja_kana.txt").inputStream())
        assertEquals("日本", ja.candidates("にほん").first().text)
        assertTrue(ja.candidates("かんじ").toString(), ja.candidates("かんじ").map { it.text }.contains("漢字"))
        assertEquals("今日", ja.candidates("きょう").first().text)
        val zh = CjkConverter.load(File(System.getProperty("packs.dir"), "dictionaries/zh_pinyin.txt").inputStream())
        assertEquals("你好", zh.candidates("nihao").first().text)
        assertEquals("谢谢", zh.candidates("xiexie").first().text)
        assertEquals("中国", zh.candidates("zhongguo").first().text)
        // Longer input: the best prefix word, then the rest.
        val c = zh.candidates("nihaoma")
        assertEquals(c.toString(), "你好", c.first().text); assertEquals(5, c.first().consumes)
        assertTrue(zh.candidates("nih").toString(), zh.candidates("nih").map { it.text }.contains("你好"))
    }
}
