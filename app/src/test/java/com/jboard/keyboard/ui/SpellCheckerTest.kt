package com.jboard.keyboard.ui

import android.content.Context
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.core.JboardCore
import com.jboard.keyboard.dictionary.DictionaryEngine
import com.jboard.keyboard.dictionary.ImportedDictionaries
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.spell.JboardSpellCheckerService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Modifier

/** The system spell checker apps use for red underlines. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpellCheckerTest {
    @Test fun flagsTyposAndOffersFixes() {
        val svc = Robolectric.setupService(JboardSpellCheckerService::class.java)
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
        JboardSpellCheckerService.loadWaitMs = 90_000
        val svc = Robolectric.setupService(JboardSpellCheckerService::class.java)
        DictionaryEngine.shared(svc).setLanguage(LanguageLayout.KOREAN)
        val session = svc.createSession()
        val m = session.javaClass.getDeclaredMethod("onCreate"); m.isAccessible = true; m.invoke(session)
        val typo = session.onGetSuggestions(TextInfo("recieve"), 3)
        val own = DictionaryEngine(svc).apply { setLanguage(LanguageLayout.QWERTY) }
        val until = System.currentTimeMillis() + 60_000
        while (!own.isReady && System.currentTimeMillis() < until) Thread.sleep(25)
        assertTrue("attrs=${typo.suggestionsAttributes} knownNow=${own.isKnownWord("recieve")} learnedDb=${UserDictionaryDb.getInstance(svc).getAllWordsForLanguage("QWERTY").filter { it.first.startsWith("reci") }}",
            (typo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0)
        DictionaryEngine.shared(svc).setLanguage(LanguageLayout.QWERTY)
    }

    /** Asked right away (dictionary still loading): it waits instead of answering "correct". */
    @Test fun firstCheckWaitsForTheDictionary() {
        JboardSpellCheckerService.loadWaitMs = 90_000
        val svc = Robolectric.setupService(JboardSpellCheckerService::class.java)
        val session = svc.createSession()
        val m = session.javaClass.getDeclaredMethod("onCreate"); m.isAccessible = true; m.invoke(session)
        val typo = session.onGetSuggestions(TextInfo("teh"), 3)
        assertTrue((typo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0)
    }

    @Test fun nativeSpellCheckerFlagsUnknownGibberishAsLooksLikeTypo() {
        val handle = JboardCore.init(stateDir = "")
        JboardCore.registerActiveHandle(handle)
        JboardSpellCheckerService.useNativeCoreOverrideForTest = true
        try {
            val svc = Robolectric.setupService(JboardSpellCheckerService::class.java)
            val session = svc.createSession()
            session.onCreate()

            val gibberish = session.onGetSuggestions(TextInfo("asdfghjkl", 1, 1), 3)
            assertTrue(
                "Unknown gibberish must be flagged as RESULT_ATTR_LOOKS_LIKE_TYPO, got attrs=${gibberish.suggestionsAttributes}",
                (gibberish.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0
            )
            assertEquals(
                "Unknown gibberish must NEVER be marked RESULT_ATTR_IN_THE_DICTIONARY",
                0,
                gibberish.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY
            )
            assertEquals(0, gibberish.suggestionsCount)

            val sentence = session.onGetSentenceSuggestionsMultiple(arrayOf(TextInfo("hello asdfghjkl world", 2, 1)), 3)[0]
            assertEquals(3, sentence.suggestionsCount)
            assertTrue((sentence.getSuggestionsInfoAt(0).suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY) != 0)
            assertTrue((sentence.getSuggestionsInfoAt(1).suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0)
            assertEquals(0, sentence.getSuggestionsInfoAt(1).suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY)
            assertTrue((sentence.getSuggestionsInfoAt(2).suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY) != 0)
        } finally {
            JboardSpellCheckerService.useNativeCoreOverrideForTest = null
            JboardCore.unregisterActiveHandle(handle)
            JboardCore.destroy(handle)
        }
    }

    @Test fun isKnownWordHandlesShortWordsAndRejectsShortPrefixes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val handle = JboardCore.init(stateDir = "")
        val engine = DictionaryEngine(context)
        JboardCore.registerActiveHandle(handle)
        JboardSpellCheckerService.useNativeCoreOverrideForTest = true
        try {
            // Flood prefix "zx" with 15 higher-frequency longer words + exact short word "zx" at low freq,
            // and add "quantum" without adding its short prefix "quan".
            val wordsJson = buildString {
                append("""{"version":1,"globalInstantExpand":false,"shortcuts":[],"personalWords":[""")
                for (i in 1..15) {
                    append("""{"word":"zxword$i","lang":"en","freq":${1000 - i}},""")
                }
                append("""{"word":"zx","lang":"en","freq":1},""")
                append("""{"word":"quantum","lang":"en","freq":500}""")
                append("]}")
            }
            JboardCore.syncShortcuts(handle, wordsJson)

            // Sanity: top-12 prefix suggest misses "zx", proving isKnownWord does NOT depend on suggest(..., 12).
            val top12 = JboardCore.suggest(handle, JboardCore.LANG_EN, "zx", 12)
            assertFalse("suggest(limit=12) should be saturated by longer words", top12.any { it.equals("zx", ignoreCase = true) })
            assertTrue("JboardCore.isKnownWord must recognize exact short word 'zx'", JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "zx"))
            assertTrue("JboardCore.isKnownWord must recognize 'quantum'", JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "quantum"))
            assertFalse("JboardCore.isKnownWord must reject short prefix 'quan'", JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "quan"))
            assertFalse("JboardCore.isKnownWord must reject short prefix 'zxw'", JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "zxw"))

            engine.externalCoreHandle = handle
            engine.nativeEnglishOverrideForTest = true
            engine.setLanguage(LanguageLayout.QWERTY)
            val deadline = System.currentTimeMillis() + 3_000L
            while (!engine.isReady && System.currentTimeMillis() < deadline) Thread.sleep(10)
            assertTrue(engine.isReady)

            assertTrue("DictionaryEngine.isKnownWord must recognize exact short word 'zx'", engine.isKnownWord("zx"))
            assertFalse("DictionaryEngine.isKnownWord must reject unknown short prefix 'quan'", engine.isKnownWord("quan"))

            val svc = Robolectric.setupService(JboardSpellCheckerService::class.java)
            val session = svc.createSession()
            session.onCreate()
            val zxInfo = session.onGetSuggestions(TextInfo("zx", 1, 1), 3)
            assertTrue("Known short word 'zx' must be IN_THE_DICTIONARY", (zxInfo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY) != 0)
            val quanInfo = session.onGetSuggestions(TextInfo("quan", 1, 2), 3)
            assertTrue("Short prefix 'quan' must be LOOKS_LIKE_TYPO", (quanInfo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0)
        } finally {
            JboardSpellCheckerService.useNativeCoreOverrideForTest = null
            JboardCore.unregisterActiveHandle(handle)
            engine.nativeEnglishOverrideForTest = null
            engine.externalCoreHandle = 0L
            engine.close()
            JboardCore.destroy(handle)
        }
    }

    @Test fun spellCheckerLocalePreservesKoreanAndVietnamese() {
        assertEquals(LanguageLayout.KOREAN, JboardSpellCheckerService.resolveWantedLanguage("ko_KR"))
        assertEquals(LanguageLayout.KOREAN, JboardSpellCheckerService.resolveWantedLanguage("ko"))
        assertEquals(LanguageLayout.VIETNAMESE, JboardSpellCheckerService.resolveWantedLanguage("vi_VN"))
        assertEquals(LanguageLayout.VIETNAMESE, JboardSpellCheckerService.resolveWantedLanguage("vi"))
        assertEquals(LanguageLayout.QWERTY, JboardSpellCheckerService.resolveWantedLanguage("en_US"))
        assertEquals(LanguageLayout.QWERTY, JboardSpellCheckerService.resolveWantedLanguage(null))
    }

    @Test fun dictionaryEngineLeavesIllAloneAndLoadsPersonalDataInNativeEnMode() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = UserDictionaryDb.getInstance(context)
        val handle = JboardCore.init(stateDir = "")
        val engine = DictionaryEngine(context)
        try {
            // Seed userDb word + imported dict word + personal fix before loading native EN mode.
            repeat(DictionaryEngine.LEARN_AFTER_TYPO) {
                db.insertOrIncrementWord("zorblaxian", "QWERTY")
            }
            ImportedDictionaries.import(context, LanguageLayout.QWERTY, sequenceOf("customvocabword\t180"))
            engine.learnFix("typozx", "correctedword")

            engine.externalCoreHandle = handle
            engine.nativeEnglishOverrideForTest = true
            engine.setLanguage(LanguageLayout.QWERTY)
            val deadline = System.currentTimeMillis() + 3_000L
            while (!engine.isReady && System.currentTimeMillis() < deadline) Thread.sleep(10)
            assertTrue("Native EN DictionaryEngine must be ready", engine.isReady)

            // "I feel ill" must stay "ill" (no unconditional CONTRACTIONS["ill"] -> "I'll").
            val illRes = engine.getSuggestions("ill", previousWords = listOf("I", "feel"), autocorrectEnabled = true)
            assertFalse("DictionaryEngine must NOT unconditionally autocorrect 'ill' to 'I'll'", illRes.isAutocorrectCandidate)

            // User DB word, imported dictionary word, and personalFixes must all work in native EN mode.
            assertTrue("userDb word must be known in native EN mode", engine.isKnownWord("zorblaxian"))
            assertTrue("ImportedDictionaries word must be known in native EN mode", engine.isKnownWord("customvocabword"))
            val fixRes = engine.getSuggestions("typozx", previousWords = emptyList(), autocorrectEnabled = true)
            assertTrue("personalFixes must apply in native EN mode", fixRes.isAutocorrectCandidate)
            assertEquals("correctedword", fixRes.centerCandidate)
        } finally {
            ImportedDictionaries.delete(context, LanguageLayout.QWERTY)
            engine.forgetEverythingLearned()
            engine.nativeEnglishOverrideForTest = null
            engine.externalCoreHandle = 0L
            engine.close()
            JboardCore.destroy(handle)
        }
    }

    @Test fun jboardCoreNativeIsKnownWordAndMatchShortcutBilateralSignaturesAndFallback() {
        val isKnownMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeIsKnownWord" }
        assertTrue(Modifier.isNative(isKnownMethod.modifiers) && Modifier.isStatic(isKnownMethod.modifiers))
        assertEquals(
            listOf(Long::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java),
            isKnownMethod.parameterTypes.toList()
        )
        assertEquals(Boolean::class.javaPrimitiveType, isKnownMethod.returnType)

        val bilateralMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeMatchShortcutBilateral" }
        assertTrue(Modifier.isNative(bilateralMethod.modifiers) && Modifier.isStatic(bilateralMethod.modifiers))
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Boolean::class.javaPrimitiveType
            ),
            bilateralMethod.parameterTypes.toList()
        )
        assertEquals(String::class.java, bilateralMethod.returnType)

        val handle = JboardCore.init(stateDir = "")
        try {
            JboardCore.syncShortcuts(
                handle,
                """{"version":1,"globalInstantExpand":false,"shortcuts":[{"key":"k","phrase":"không","instant":false,"lang":"vi"}],"personalWords":[]}"""
            )
            assertEquals(
                "không",
                JboardCore.matchShortcutBilateral(handle, JboardCore.LANG_VI, "k", "k", "em k", " ", true)
            )
            assertNull(
                "Left boundary must block '200k'",
                JboardCore.matchShortcutBilateral(handle, JboardCore.LANG_VI, "k", "k", "200k", " ", true)
            )
            assertNull(
                "Right boundary must block mid-word 'k|ết'",
                JboardCore.matchShortcutBilateral(handle, JboardCore.LANG_VI, "k", "k", "em k", "ết", true)
            )
        } finally {
            JboardCore.destroy(handle)
        }
    }
}
