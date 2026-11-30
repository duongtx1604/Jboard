package org.iosclone.keyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.AutocorrectResult
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.dictionary.SymSpellLexicon
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Autocorrect and next-word prediction with the real bundled dictionaries. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PredictionEngineTest {

    private fun engine(lang: LanguageLayout = LanguageLayout.QWERTY): DictionaryEngine {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val e = DictionaryEngine(ctx)
        e.setLanguage(lang)
        val deadline = System.currentTimeMillis() + 30_000
        while (!e.isReady && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertTrue("dictionary loaded", e.isReady)
        return e
    }

    private fun DictionaryEngine.correct(word: String, prev: List<String> = emptyList()): String? =
        getSuggestions(word, prev).let { if (it.isAutocorrectCandidate) it.centerCandidate else null }

    private fun AutocorrectResult.slots() = listOf(leftCandidate, centerCandidate, rightCandidate)

    @Test fun fixesCommonTypos() {
        val e = engine()
        val cases = mapOf(
            "helo" to "hello", "teh" to "the", "recieve" to "receive", "becuase" to "because",
            "definately" to "definitely", "wierd" to "weird", "tommorow" to "tomorrow", "freind" to "friend",
            "goverment" to "government", "thsi" to "this", "beautifull" to "beautiful", "probaly" to "probably",
            "realy" to "really", "seperate" to "separate", "untill" to "until", "wich" to "which",
            "knwo" to "know", "abotu" to "about", "pepole" to "people", "tahnks" to "thanks"
        )
        val wrong = cases.filter { (typo, fix) -> e.correct(typo) != fix }.map { (t, f) -> "$t→${e.correct(t)} (want $f)" }
        assertTrue("wrong: $wrong", wrong.isEmpty())
    }

    @Test fun keepsRealWordsAndCase() {
        val e = engine()
        for (w in listOf("the", "their", "there", "kids", "hello", "form", "from", "lead", "quiet", "quite", "android"))
            assertEquals("must not touch $w", null, e.correct(w))
        assertEquals("Hello", e.correct("Helo"))
        assertEquals("HELLO", e.correct("HELO").let { it ?: "HELLO" }) // acronym-style input may stay
    }

    @Test fun knowsModernAndGenZWords() {
        val e = engine()
        for (w in listOf("ok", "lol", "omg", "tbh", "ngl", "rizz", "slay", "bussin", "lowkey", "delulu", "situationship",
            "yeet", "goated", "sus", "iykyk", "tiktok", "chatgpt", "selfie", "emoji", "gonna", "wanna", "brainrot", "aura"))
            assertEquals("must keep $w", null, e.correct(w))
        assertTrue(e.isKnownWord("situationship"))
        assertEquals("rizz", e.correct("rizzz"))
        assertTrue(e.getSuggestions("lowk").slots().contains("lowkey"))
    }

    @Test fun bigDictionary() {
        val e = engine()
        // rare-but-real words from the AOSP list must not be "corrected"
        for (w in listOf("quixotic", "zeitgeist", "photosynthesis", "cappuccino", "smartwatch", "kombucha"))
            assertTrue("knows $w", e.isKnownWord(w))
    }

    @Test fun contractionsAndI() {
        val e = engine()
        assertEquals("don't", e.correct("dont"))
        assertEquals("I'm", e.correct("im"))
        assertEquals("I", e.correct("i"))
        assertEquals("can't", e.correct("cant"))
    }

    @Test fun nextWordPredictions() {
        val e = engine()
        assertTrue(e.getSuggestions("", listOf("thank")).slots().contains("you"))
        assertTrue(e.getSuggestions("", listOf("how")).slots().contains("to"))
        val afterI = e.getSuggestions("", listOf("i")).slots()
        assertTrue(afterI.toString(), afterI.any { it in listOf("have", "am", "was", "think") })
        assertEquals("most likely word sits in the middle", "you", e.getSuggestions("", listOf("thank")).centerCandidate)
        assertEquals(setOf("I", "The", "I'm"), e.getSuggestions("", emptyList()).slots().toSet())
    }

    @Test fun completionsWhileTyping() {
        val e = engine()
        val r = e.getSuggestions("beau")
        assertFalse(r.isAutocorrectCandidate)
        assertTrue(r.slots().toString(), r.slots().any { it.startsWith("beaut") })
        assertEquals("beau", r.leftCandidate)
    }

    @Test fun contextBreaksTies() {
        val e = engine()
        // "thw" is one edit from both "the" and "thy"/"thaw"; "the" must win after "of".
        assertEquals("the", e.correct("thw", listOf("of")))
    }

    @Test fun learnsNewWords() {
        val e = engine()
        assertTrue(e.correct("zorblax") == null || e.correct("zorblax") != "zorblax")
        e.onWordCommitted("zorblax"); e.onWordCommitted("zorblax")
        assertTrue(e.isKnownWord("zorblax"))
        assertEquals(null, e.correct("zorblax"))
        assertTrue(e.getFuzzySuggestions("zorblx").contains("zorblax"))
    }

    @Test fun otherLanguagesLoad() {
        val es = engine(LanguageLayout.SPANISH)
        assertEquals("gracias", es.correct("grascias"))
        val fr = engine(LanguageLayout.AZERTY)
        assertEquals("bonjour", fr.correct("bonjoru"))
        val de = engine(LanguageLayout.QWERTZ)
        assertTrue(de.isKnownWord("danke"))
    }

    @Test fun fastEnoughForEveryKeystroke() {
        val e = engine()
        val words = listOf("helo", "wrold", "keybaord", "beautifull", "th", "goverment", "x", "programing")
        repeat(3) { words.forEach { e.getSuggestions(it, listOf("the")) } } // warm up
        val t0 = System.nanoTime()
        repeat(20) { words.forEach { e.getSuggestions(it, listOf("the")) } }
        val avgMs = (System.nanoTime() - t0) / 1e6 / (20 * words.size)
        assertTrue("avg $avgMs ms", avgMs < 8.0)
    }

    @Test fun damerauDistance() {
        assertEquals(1, SymSpellLexicon.damerauOsa("teh", "the", 2))
        assertEquals(2, SymSpellLexicon.damerauOsa("hllo", "hello!", 2))
        assertEquals(-1, SymSpellLexicon.damerauOsa("abc", "xyzw", 2))
        val lex = SymSpellLexicon.fromWords(listOf("hello", "help", "world"), listOf(100L, 80L, 50L))
        assertEquals("hello", lex.lookup("helo").first().term)
        assertEquals(listOf("hello", "help"), lex.completions("hel", 3).map { it.term })
    }
}
