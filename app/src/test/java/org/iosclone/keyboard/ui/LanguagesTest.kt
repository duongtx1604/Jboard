package org.iosclone.keyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.dictionary.TouchPoint
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** New languages: layouts, dictionaries, accent-free typing, multilingual typing, glide. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LanguagesTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun engine(lang: LanguageLayout): DictionaryEngine = DictionaryEngine(ctx).also {
        it.setLanguage(lang)
        val t = System.currentTimeMillis() + 30_000
        while (!it.isReady && System.currentTimeMillis() < t) Thread.sleep(50)
        assertTrue("$lang dictionary loaded", it.isReady)
    }

    /** Autocorrect on space with taps on the key centres (letters without a key: no touch data). */
    private fun DictionaryEngine.fix(lang: LanguageLayout, typed: String): String? {
        val keys = KeyboardLayoutFactory.createLayout(lang, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }.keyMatrix
        val tp = typed.map { c -> keys[c]?.let { TouchPoint(c, it.x, it.y) } }
        val touches = if (tp.all { it != null }) tp.filterNotNull() else null
        return getSuggestions(typed, emptyList(), true, touches, if (touches != null) keys else null)
            .let { if (it.isAutocorrectCandidate) it.centerCandidate else null }
    }

    @Test fun layoutsMatchIos() {
        fun row(lang: LanguageLayout, i: Int, mode: KeyboardMode = KeyboardMode.LOWERCASE) =
            KeyboardLayoutFactory.createLayout(lang, mode).rows[i].filter { it.keyType == org.iosclone.keyboard.layout.KeyType.CHARACTER }.joinToString("") { it.label }
        assertEquals("qwertyuiopå", row(LanguageLayout.SWEDISH, 0))
        assertEquals("asdfghjklöä", row(LanguageLayout.SWEDISH, 1))
        assertEquals("asdfghjkløæ", row(LanguageLayout.NORWEGIAN, 1))
        assertEquals("asdfghjklæø", row(LanguageLayout.DANISH, 1))
        assertEquals("qwertyuıopğü", row(LanguageLayout.TURKISH, 0))
        assertEquals("QWERTYUIOPĞÜ", row(LanguageLayout.TURKISH, 0, KeyboardMode.UPPERCASE))
        assertEquals("ASDFGHJKLŞİ", row(LanguageLayout.TURKISH, 1, KeyboardMode.UPPERCASE)) // dotted capital İ
        assertEquals("фівапролджє", row(LanguageLayout.UKRAINIAN, 1))
    }

    @Test fun newLanguagesCorrectTypos() {
        val cases = mapOf(
            LanguageLayout.ITALIAN to ("grazei" to "grazie"),
            LanguageLayout.PORTUGUESE to ("obrigdo" to "obrigado"),
            LanguageLayout.DUTCH to ("bedakt" to "bedankt"),
            LanguageLayout.POLISH to ("dziekuje" to "dziękuję"),      // typed without accents
            LanguageLayout.SWEDISH to ("tcak" to "tack"),
            LanguageLayout.NORWEGIAN to ("takkk" to "takk"),
            LanguageLayout.DANISH to ("hejsaa" to "hejsa"),
            LanguageLayout.TURKISH to ("tesekkurler" to "teşekkürler"),
            LanguageLayout.INDONESIAN to ("selamt" to "selamat"),
            LanguageLayout.CYRILLIC to ("пирвет" to "привет"),
            LanguageLayout.UKRAINIAN to ("дякуюю" to "дякую")
        )
        val wrong = cases.mapNotNull { (lang, p) ->
            val e = engine(lang)
            val got = e.fix(lang, p.first)
            if (got != p.second) "$lang ${p.first}→$got (want ${p.second})" else null
        }
        assertTrue("$wrong", wrong.isEmpty())
    }

    /** 1.6.0 cloud-phone finding: short words typed without accents stayed as typed. */
    @Test fun missingAccentsAreAddedToShortWordsToo() {
        val cases = listOf(
            LanguageLayout.QWERTZ to ("fur" to "für"),
            LanguageLayout.PORTUGUESE to ("nao" to "não"),
            LanguageLayout.TURKISH to ("cok" to "çok"),
            LanguageLayout.SWEDISH to ("nar" to "när")
        )
        val wrong = cases.mapNotNull { (lang, p) -> e(lang).fix(lang, p.first).let { if (it != p.second) "$lang ${p.first}→$it" else null } }
        assertTrue("$wrong", wrong.isEmpty())
        // Real words that differ only by an accent stay as typed ("que" / "qué", "este" / "esté").
        val es = e(LanguageLayout.SPANISH)
        for (w in listOf("que", "este", "como", "mas")) assertEquals(w, es.fix(LanguageLayout.SPANISH, w) ?: w)
    }

    @Test fun aWordKnownOnlyInYourOtherLanguageGetsItsAccents() {
        val es = e(LanguageLayout.SPANISH)
        es.setSecondaryLanguages(listOf(LanguageLayout.QWERTY))
        val t = System.currentTimeMillis() + 10_000
        while (LanguageLayout.QWERTY !in es.secondaryLanguagesForTest() && System.currentTimeMillis() < t) Thread.sleep(50)
        assertEquals("estés", es.fix(LanguageLayout.SPANISH, "estes"))
    }
    private fun e(lang: LanguageLayout) = engine(lang)

    /** Cloud-phone finding: right after a download the bar stayed empty; the keyboard is told when it's loaded. */
    @Test fun loadingALanguageTellsTheKeyboard_andSentenceStartsHavePredictions() {
        val loaded = java.util.concurrent.CopyOnWriteArrayList<LanguageLayout>()
        val e = DictionaryEngine(ctx).apply { onLanguageLoaded = { loaded += it } }
        e.setLanguage(LanguageLayout.QWERTZ)
        val t = System.currentTimeMillis() + 30_000
        while (LanguageLayout.QWERTZ !in loaded && System.currentTimeMillis() < t) Thread.sleep(50)
        assertTrue(LanguageLayout.QWERTZ in loaded)
        val r = e.getSuggestions("", emptyList(), true)
        assertTrue("German sentence start: $r", r.centerCandidate.isNotBlank())
    }

    @Test fun scriptsWithoutADictionaryAreNeverCorrectedIntoEnglish() {
        val e = DictionaryEngine(ctx).apply { setLanguage(LanguageLayout.JAPANESE) }
        Thread.sleep(500)
        val r = e.getSuggestions("konnichiha")
        assertTrue(!r.isAutocorrectCandidate)
    }

    @Test fun multilingualTypingLeavesOtherLanguagesAlone() {
        val e = engine(LanguageLayout.QWERTY)
        assertEquals("before: Spanish word gets 'fixed'", true, e.getSuggestions("gracias").isAutocorrectCandidate || !e.isKnownWord("gracias"))
        e.setSecondaryLanguages(listOf(LanguageLayout.SPANISH))
        val t = System.currentTimeMillis() + 10_000
        while (LanguageLayout.SPANISH !in e.secondaryLanguagesForTest() && System.currentTimeMillis() < t) Thread.sleep(50)
        for (w in listOf("gracias", "mañana", "también", "porque"))
            assertTrue("must keep $w", !e.getSuggestions(w).isAutocorrectCandidate)
        val r = e.getSuggestions("graci")
        assertTrue(listOf(r.leftCandidate, r.centerCandidate, r.rightCandidate).toString(), "gracias" in listOf(r.leftCandidate, r.centerCandidate, r.rightCandidate))
        // English typos are still fixed.
        assertEquals("hello", e.fix(LanguageLayout.QWERTY, "helo"))
    }

    @Test fun glideWorksInOtherAlphabets() {
        for ((lang, word) in listOf(LanguageLayout.CYRILLIC to "привет", LanguageLayout.AZERTY to "très", LanguageLayout.TURKISH to "güzel")) {
            val e = engine(lang)
            val l = KeyboardLayoutFactory.createLayout(lang, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
            val kw = l.rows[0][0].bounds.width()
            val pts = word.map { c -> l.keyMatrix[c] ?: l.keyMatrix[org.iosclone.keyboard.gesture.GlideTypingDecoder.baseLetter(c)]!! }
            val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
            for (i in pts.indices) { val a = pts[i]; val b = pts.getOrElse(i + 1) { a }; for (s in 0 until 8) { xs += a.x + (b.x - a.x) * s / 8f; ys += a.y + (b.y - a.y) * s / 8f } }
            val r = e.glideDecoder()!!.decode(xs.toFloatArray(), ys.toFloatArray(), l.keyMatrix, kw)
            assertTrue("$lang $word → $r", word in r)
        }
    }

    @Test fun aSentenceInYourOtherLanguageIsSpelledInThatLanguage() {
        val e = engine(LanguageLayout.QWERTY)
        e.setSecondaryLanguages(listOf(LanguageLayout.SPANISH))
        var t = System.currentTimeMillis() + 10_000
        while (LanguageLayout.SPANISH !in e.secondaryLanguagesForTest() && System.currentTimeMillis() < t) Thread.sleep(50)
        val spanish = listOf("hola", "como", "estás", "mi")
        assertEquals(LanguageLayout.SPANISH, e.sentenceLanguageForTest(spanish))
        t = System.currentTimeMillis() + 20_000
        while (!e.sentenceDataReadyForTest(LanguageLayout.SPANISH) && System.currentTimeMillis() < t) Thread.sleep(50)
        // Typos inside a Spanish sentence get Spanish fixes, no keyboard switch.
        val cases = mapOf("amgo" to "amigo", "graicas" to "gracias", "manana" to "mañana", "tambien" to "también")
        val wrong = cases.mapNotNull { (typo, want) ->
            val r = e.getSuggestions(typo, spanish)
            if (r.isAutocorrectCandidate && r.centerCandidate == want) null else "$typo→${r.centerCandidate} (auto=${r.isAutocorrectCandidate})"
        }
        assertTrue("$wrong", wrong.isEmpty())
        // English sentences are still English: same typo engine, English answer.
        assertEquals(null, e.sentenceLanguageForTest(listOf("how", "are", "you", "my")))
        val en = e.getSuggestions("frend", listOf("see", "my"))
        assertEquals("friend", en.centerCandidate)
        // Words of the other language aren't turned into English names ("como" is not Lake Como).
        val como = e.getSuggestions("como", listOf("hola"))
        assertTrue("como → ${como.centerCandidate} auto=${como.isAutocorrectCandidate}", !(como.isAutocorrectCandidate && como.centerCandidate == "Como"))
        // English words dropped into a Spanish sentence are left alone.
        assertTrue(!e.getSuggestions("weekend", spanish).isAutocorrectCandidate)
    }
}
