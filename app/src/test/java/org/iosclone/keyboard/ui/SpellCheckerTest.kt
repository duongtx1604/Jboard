package org.iosclone.keyboard.ui

import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.spell.IOSSpellCheckerService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The system spell checker apps use for red underlines. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpellCheckerTest {
    @Test fun flagsTyposAndOffersFixes() {
        val svc = Robolectric.setupService(IOSSpellCheckerService::class.java)
        val engine = DictionaryEngine.shared(svc)
        val t = System.currentTimeMillis() + 30_000
        while (!engine.isReady && System.currentTimeMillis() < t) Thread.sleep(50)
        val session = svc.createSession()
        val m = session.javaClass.getDeclaredMethod("onCreate"); m.isAccessible = true; m.invoke(session)
        fun check(w: String) = session.onGetSuggestions(TextInfo(w), 3)
        val typo = check("recieve")
        assertTrue((typo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0)
        assertEquals("receive", typo.getSuggestionAt(0))
        for (ok in listOf("hello", "London", "lol", "don't", "iPhone", "2024"))
            assertTrue(ok, (check(ok).suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY) != 0)
        val sentence = session.onGetSentenceSuggestionsMultiple(arrayOf(TextInfo("I recieve teh mail")), 3)[0]
        val flagged = (0 until sentence.suggestionsCount).filter { (sentence.getSuggestionsInfoAt(it).suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0 }
        assertEquals(2, flagged.size)
    }

    /** Tester: no red underlines. The keyboard on another language must not switch spell check off. */
    @Test fun worksWhileTheKeyboardIsOnAnotherLanguage() {
        IOSSpellCheckerService.loadWaitMs = 90_000
        val svc = Robolectric.setupService(IOSSpellCheckerService::class.java)
        DictionaryEngine.shared(svc).setLanguage(org.iosclone.keyboard.layout.LanguageLayout.KOREAN)
        val session = svc.createSession()
        val m = session.javaClass.getDeclaredMethod("onCreate"); m.isAccessible = true; m.invoke(session)
        val typo = session.onGetSuggestions(TextInfo("recieve"), 3)
        val own = DictionaryEngine(svc).apply { setLanguage(org.iosclone.keyboard.layout.LanguageLayout.QWERTY) }
        val until = System.currentTimeMillis() + 60_000
        while (!own.isReady && System.currentTimeMillis() < until) Thread.sleep(25)
        assertTrue("attrs=${typo.suggestionsAttributes} knownNow=${own.isKnownWord("recieve")} learnedDb=${org.iosclone.keyboard.dictionary.UserDictionaryDb.getInstance(svc).getAllWordsForLanguage("QWERTY").filter { it.first.startsWith("reci") }}",
            (typo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0)
        DictionaryEngine.shared(svc).setLanguage(org.iosclone.keyboard.layout.LanguageLayout.QWERTY)
    }

    /** Asked right away (dictionary still loading): it waits instead of answering "correct". */
    @Test fun firstCheckWaitsForTheDictionary() {
        IOSSpellCheckerService.loadWaitMs = 90_000
        val svc = Robolectric.setupService(IOSSpellCheckerService::class.java)
        val session = svc.createSession()
        val m = session.javaClass.getDeclaredMethod("onCreate"); m.isAccessible = true; m.invoke(session)
        val typo = session.onGetSuggestions(TextInfo("teh"), 3)
        assertTrue((typo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0)
    }
}
