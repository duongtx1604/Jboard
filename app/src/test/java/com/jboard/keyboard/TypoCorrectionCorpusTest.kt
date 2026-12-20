package com.jboard.keyboard

import com.jboard.keyboard.dictionary.TypoCorrectionCorpus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TypoCorrectionCorpusTest {

    @Test
    fun testCorpusSize() {
        assertTrue("Corpus should contain over 300 typo rules", TypoCorrectionCorpus.typoMap.size > 300)
    }

    @Test
    fun testDeterministicTypoFixes() {
        assertEquals("the", TypoCorrectionCorpus.findCorrection("teh"))
        assertEquals("definitely", TypoCorrectionCorpus.findCorrection("definately"))
        assertEquals("because", TypoCorrectionCorpus.findCorrection("becuase"))
        assertEquals("receive", TypoCorrectionCorpus.findCorrection("recieve"))
        assertEquals("separate", TypoCorrectionCorpus.findCorrection("seperate"))
        assertEquals("accommodate", TypoCorrectionCorpus.findCorrection("accomodate"))
        assertEquals("tomorrow", TypoCorrectionCorpus.findCorrection("tomorow"))
        assertEquals("government", TypoCorrectionCorpus.findCorrection("goverment"))
    }

    @Test
    fun testContractionCorrections() {
        assertEquals("don't", TypoCorrectionCorpus.findCorrection("dont"))
        assertEquals("can't", TypoCorrectionCorpus.findCorrection("cant"))
        assertEquals("won't", TypoCorrectionCorpus.findCorrection("wont"))
        assertEquals("I'm", TypoCorrectionCorpus.findCorrection("im"))
        assertEquals("they're", TypoCorrectionCorpus.findCorrection("theyre"))
        assertEquals("you're", TypoCorrectionCorpus.findCorrection("youre"))
    }

    @Test
    fun testCapitalizationPreservation() {
        assertEquals("The", TypoCorrectionCorpus.findCorrection("Teh"))
        assertEquals("Definitely", TypoCorrectionCorpus.findCorrection("Definately"))
        assertEquals("BECAUSE", TypoCorrectionCorpus.findCorrection("BECUASE"))
    }

    /**
     * The corpus fires unconditionally (no context), so a "typo" must never be a real, common
     * English word: "the weather is nice" became "the whether is nice" on device (S20 benchmark).
     * Only well-known apostrophe-less contractions are allowed to rewrite a dictionary word.
     */
    @Test
    fun noCommonEnglishWordIsRewritten() {
        val assets = java.io.File(System.getProperty("assets.dir") ?: "src/main/assets")
        val freq = HashMap<String, Long>()
        java.io.File(assets, "dictionaries/en_words.txt").forEachLine { l ->
            val p = l.trim().split(Regex("\\s+"))
            if (p.isNotEmpty() && p[0].isNotEmpty()) freq[p[0].lowercase()] = p.getOrNull(1)?.toLongOrNull() ?: 0L
        }
        val contractions = setOf("id", "ill", "lets", "cant", "whats", "wont", "heres", "hows", "wheres")
        val offenders = TypoCorrectionCorpus.typoMap.filter { (k, v) ->
            !k.equals(v, ignoreCase = true) && k !in contractions && (freq[k] ?: 0L) > 1_500_000L
        }
        assertTrue("typo rules that rewrite common real words: $offenders", offenders.isEmpty())
        for (w in listOf("weather", "lighting", "modem", "shell", "hell", "congrats", "alright", "judgement", "fulfil")) {
            assertEquals("$w is a real word", null, TypoCorrectionCorpus.findCorrection(w))
        }
    }
}
