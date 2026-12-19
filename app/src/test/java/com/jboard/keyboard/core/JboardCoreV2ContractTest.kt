package com.jboard.keyboard.core

import android.content.Context
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.dictionary.DictionaryEngine
import com.jboard.keyboard.dictionary.TypoCorrectionCorpus
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.service.JboardInputMethodService
import com.jboard.keyboard.settings.KeyboardPreferences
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
import java.io.File
import java.lang.reflect.Modifier

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JboardCoreV2ContractTest {

    private fun resolveAppDir(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return when {
            File(cwd, "src/main/assets/fst").exists() -> cwd
            File(cwd, "app/src/main/assets/fst").exists() -> File(cwd, "app")
            else -> cwd
        }
    }

    @Test
    fun testV2NativeExternalSignaturesMatchJniBridge() {
        val actualNativeMethods = JboardCore::class.java.declaredMethods
            .filter { Modifier.isNative(it.modifiers) && Modifier.isStatic(it.modifiers) }
            .map { it.name }
            .toSet()

        val jniBridge = File(resolveAppDir().parentFile, "rust/jboard-core/src/jni_bridge.rs").readText()
        val exportedNativeMethods = Regex("""fn\s+Java_com_jboard_keyboard_core_JboardCore_(\w+)\s*\(""")
            .findAll(jniBridge)
            .map { it.groupValues[1] }
            .toSet()

        assertEquals(38, actualNativeMethods.size)
        assertEquals(exportedNativeMethods, actualNativeMethods)

        val initV2 = JboardCore::class.java.declaredMethods.first { it.name == "nativeInitExtraFstsV2" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType
            ),
            initV2.parameterTypes.toList()
        )
        assertEquals(Void.TYPE, initV2.returnType)

        val koConfig = JboardCore::class.java.declaredMethods.first { it.name == "nativeKoConfig" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            ),
            koConfig.parameterTypes.toList()
        )
        assertEquals(Void.TYPE, koConfig.returnType)

        val suggestHanja = JboardCore::class.java.declaredMethods.first { it.name == "nativeSuggestHanja" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                String::class.java,
                Int::class.javaPrimitiveType
            ),
            suggestHanja.parameterTypes.toList()
        )
        assertEquals(Array<String>::class.java, suggestHanja.returnType)

        val glideCtx = JboardCore::class.java.declaredMethods.first { it.name == "nativeDecodeGlideInContext" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
                FloatArray::class.java,
                FloatArray::class.java,
                Int::class.javaPrimitiveType
            ),
            glideCtx.parameterTypes.toList()
        )
        assertEquals(Array<String>::class.java, glideCtx.returnType)

        val isKnownWord = JboardCore::class.java.declaredMethods.first { it.name == "nativeIsKnownWord" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            ),
            isKnownWord.parameterTypes.toList()
        )
        assertEquals(Boolean::class.javaPrimitiveType, isKnownWord.returnType)

        val matchBilateral = JboardCore::class.java.declaredMethods.first { it.name == "nativeMatchShortcutBilateral" }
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
            matchBilateral.parameterTypes.toList()
        )
        assertEquals(String::class.java, matchBilateral.returnType)
    }

    @Test
    fun testV2FstAssetsExistOnDiskAndMatchConstants() {
        val assetsDir = File(resolveAppDir(), "src/main/assets")
        val v2Assets = listOf(
            JboardCore.ASSET_EN_NGRAMS_FST,
            JboardCore.ASSET_EN_MISSPELLINGS_FST,
            JboardCore.ASSET_KO_SPACING_FST,
            JboardCore.ASSET_KO_HANJA_FST
        )
        for (rel in v2Assets) {
            val file = File(assetsDir, rel)
            assertTrue("Missing V2 FST asset: ${file.absolutePath}", file.isFile)
            assertTrue("V2 FST asset must be non-empty: $rel", file.length() > 0L)
        }
    }

    @Test
    fun testSetKoConfigAndSuggestHanjaFallback() {
        val handle = JboardCore.init(stateDir = "")
        try {
            assertTrue("handle must be non-zero", handle != 0L)

            // Enabled by default
            val defaultHanja = JboardCore.suggestHanja(handle, "한국", 3)
            assertTrue("Expected 韓國 for 한국, got: $defaultHanja", defaultHanja.contains("韓國"))

            // Disable Hanja suggestions via setKoConfig
            JboardCore.setKoConfig(handle, doubleTapTense = true, hanjaEnabled = false)
            assertTrue(
                "suggestHanja must return empty when hanjaEnabled=false",
                JboardCore.suggestHanja(handle, "한국", 3).isEmpty()
            )

            // Re-enable Hanja suggestions
            JboardCore.setKoConfig(handle, doubleTapTense = false, hanjaEnabled = true)
            assertEquals(listOf("學校"), JboardCore.suggestHanja(handle, "학교", 2))

            // Blocked Hanja must be filtered out
            JboardCore.blockSuggestion(handle, JboardCore.LANG_KO, "學校")
            assertTrue(JboardCore.suggestHanja(handle, "학교", 2).isEmpty())

            // Edge cases
            assertTrue(JboardCore.suggestHanja(0L, "한국", 3).isEmpty())
            assertTrue(JboardCore.suggestHanja(handle, "", 3).isEmpty())
            assertTrue(JboardCore.suggestHanja(handle, "한국", 0).isEmpty())
        } finally {
            JboardCore.destroy(handle)
        }
    }

    @Test
    fun testDecodeGlideInContextFallback() {
        val handle = JboardCore.init(stateDir = "")
        try {
            // Register two personal EN words that share start/end keys 't'..'e' so context breaks the tie
            JboardCore.syncShortcuts(
                handle,
                """
                {
                  "version": 1,
                  "globalInstantExpand": false,
                  "shortcuts": [],
                  "personalWords": [
                    {"word": "time", "lang": "en", "freq": 500},
                    {"word": "tone", "lang": "en", "freq": 500}
                  ]
                }
                """.trimIndent()
            )
            // Simple linear key grid covering t, i, o, m, n, e
            JboardCore.updateKeyGrid(
                handle = handle,
                langCode = JboardCore.LANG_EN,
                chars = charArrayOf('t', 'i', 'o', 'm', 'n', 'e'),
                cx = floatArrayOf(100f, 200f, 300f, 400f, 500f, 600f),
                cy = floatArrayOf(100f, 100f, 100f, 100f, 100f, 100f),
                kw = 80f,
                kh = 80f
            )
            // Swipe path touching t -> i -> o -> m -> n -> e (both "time" and "tone" are subsequences)
            val xs = floatArrayOf(100f, 200f, 300f, 400f, 500f, 600f)
            val ys = floatArrayOf(100f, 100f, 100f, 100f, 100f, 100f)

            // Train bigram "good -> tone"
            repeat(3) {
                JboardCore.recordCommittedContext(handle, JboardCore.LANG_EN, "", "good", "tone")
            }

            val contextual = JboardCore.decodeGlideInContext(handle, JboardCore.LANG_EN, "good", xs, ys, 3)
            assertTrue("Expected contextual glide candidates, got: $contextual", contextual.isNotEmpty())
            assertEquals("Context bigram 'good -> tone' must boost 'tone' to top", "tone", contextual.first())

            // Zero handle / short stroke safety
            assertTrue(JboardCore.decodeGlideInContext(0L, JboardCore.LANG_EN, "good", xs, ys, 3).isEmpty())
            assertTrue(JboardCore.decodeGlideInContext(handle, JboardCore.LANG_EN, "good", floatArrayOf(100f), floatArrayOf(100f), 3).isEmpty())
        } finally {
            JboardCore.destroy(handle)
        }
    }

    @Test
    fun testDictionaryEngineNativeEnDelegationSkipsJvmInflation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val handle = JboardCore.init(stateDir = "")
        val engine = DictionaryEngine(context)
        try {
            engine.externalCoreHandle = handle
            engine.nativeEnglishOverrideForTest = true
            JboardCore.syncShortcuts(
                handle,
                """
                {
                  "version": 1,
                  "globalInstantExpand": false,
                  "shortcuts": [],
                  "personalWords": [
                    {"word": "quantum", "lang": "en", "freq": 500},
                    {"word": "hello", "lang": "en", "freq": 400}
                  ]
                }
                """.trimIndent()
            )
            JboardCore.recordCommittedContext(handle, JboardCore.LANG_EN, "", "see", "you")

            engine.setLanguage(LanguageLayout.QWERTY)
            val deadline = System.currentTimeMillis() + 3_000L
            while (!engine.isReady && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
            }
            assertTrue("DictionaryEngine must become ready in native EN mode", engine.isReady)
            assertTrue(
                "Native EN mode must NOT inflate JVM SymSpell lexicon",
                engine.lexiconWordsForTest().isEmpty()
            )
            assertTrue(
                "Native EN mode must NOT allocate JVM GlideTypingDecoder",
                engine.glideDecoder() == null
            )

            // Next-word prediction delegated to JboardCore
            val nextRes = engine.getSuggestions("", previousWords = listOf("see"))
            assertEquals("you", nextRes.centerCandidate)

            // Prefix suggestion delegated to JboardCore
            val prefixRes = engine.getSuggestions("quan", previousWords = emptyList(), autocorrectEnabled = false)
            assertEquals("quantum", prefixRes.centerCandidate)

            // Autocorrect delegated to JboardCore (use a typo NOT in TypoCorrectionCorpus so it genuinely hits getNativeEnglishSuggestions)
            assertNull(
                "'wrold' must not be in TypoCorrectionCorpus so this test genuinely exercises JboardCore.autocorrectWord",
                TypoCorrectionCorpus.findCorrection("wrold")
            )
            val acRes = engine.getSuggestions("wrold", previousWords = emptyList(), autocorrectEnabled = true)
            assertTrue("Expected native autocorrect candidate for wrold", acRes.isAutocorrectCandidate)
            assertEquals("world", acRes.centerCandidate)

            // Fuzzy suggestions delegated to JboardCore
            val fuzzy = engine.getFuzzySuggestions("becuase", 3)
            assertTrue("Expected 'because' in fuzzy suggestions, got: $fuzzy", fuzzy.contains("because"))

            // Native glide delegation
            JboardCore.updateKeyGrid(
                handle = handle,
                langCode = JboardCore.LANG_EN,
                chars = charArrayOf('h', 'e', 'l', 'o'),
                cx = floatArrayOf(100f, 200f, 300f, 400f),
                cy = floatArrayOf(100f, 100f, 100f, 100f),
                kw = 80f,
                kh = 80f
            )
            val glide = engine.decodeGlideNative(
                xs = floatArrayOf(100f, 200f, 300f, 400f),
                ys = floatArrayOf(100f, 100f, 100f, 100f),
                previousWord = "",
                maxItems = 3
            )
            assertTrue("Expected 'hello' from decodeGlideNative, got: $glide", glide.contains("hello"))
        } finally {
            engine.nativeEnglishOverrideForTest = null
            engine.externalCoreHandle = 0L
            engine.close()
            JboardCore.destroy(handle)
        }
    }

    @Test
    fun testSpellCheckerServiceUsesJboardCoreWhenNativeLoaded() {
        val handle = JboardCore.init(stateDir = "")
        JboardCore.registerActiveHandle(handle)
        JboardSpellCheckerService.useNativeCoreOverrideForTest = true
        try {
            val service = Robolectric.buildService(JboardSpellCheckerService::class.java).create().get()
            val session = service.createSession()
            session.onCreate()

            val typoInfo = session.onGetSuggestions(TextInfo("recieve", 1, 1), 3)
            assertTrue(
                "Expected RESULT_ATTR_LOOKS_LIKE_TYPO for 'recieve'",
                (typoInfo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0
            )
            assertTrue(
                "Expected 'receive' suggestion from JboardCore",
                (0 until typoInfo.suggestionsCount).any { typoInfo.getSuggestionAt(it) == "receive" }
            )

            val okInfo = session.onGetSuggestions(TextInfo("ok", 1, 2), 3)
            assertFalse(
                "Valid word must not be flagged as typo",
                (okInfo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0
            )

            val sentence = session.onGetSentenceSuggestionsMultiple(arrayOf(TextInfo("I recieve teh mail", 2, 1)), 3)
            assertEquals(1, sentence.size)
            assertEquals(4, sentence[0].suggestionsCount)
            assertTrue(
                (sentence[0].getSuggestionsInfoAt(1).suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0
            )
            assertTrue(
                (sentence[0].getSuggestionsInfoAt(2).suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) != 0
            )
        } finally {
            JboardSpellCheckerService.useNativeCoreOverrideForTest = null
            JboardCore.unregisterActiveHandle(handle)
            JboardCore.destroy(handle)
        }
    }

    @Test
    fun testBuildGradleExcludesLegacyEnAssetsWhileKeepingDiskFiles() {
        val appDir = resolveAppDir()
        val gradleText = File(appDir, "build.gradle.kts").readText()
        assertTrue(
            "app/build.gradle.kts must exclude en_ngrams.txt from packaged APK assets",
            gradleText.contains("ignoreAssetsPattern") && gradleText.contains("en_ngrams.txt")
        )
        assertTrue(
            "app/build.gradle.kts must exclude en_glide.txt from packaged APK assets",
            gradleText.contains("ignoreAssetsPattern") && gradleText.contains("en_glide.txt")
        )
        assertTrue(
            "en_ngrams.txt must remain on disk for host JVM tests",
            File(appDir, "src/main/assets/dictionaries/en_ngrams.txt").isFile
        )
        assertTrue(
            "en_glide.txt must remain on disk for host JVM tests",
            File(appDir, "src/main/assets/dictionaries/en_glide.txt").isFile
        )
    }

    @Test
    fun testLivePreferenceSyncForKoDoubleTapTenseAndHanja() {
        val controller = Robolectric.buildService(JboardInputMethodService::class.java).create()
        val service = controller.get()
        val prefs = KeyboardPreferences(service)
        try {
            val handleField = JboardInputMethodService::class.java.getDeclaredField("coreHandle").apply { isAccessible = true }
            val handle = handleField.getLong(service)
            assertTrue("Service coreHandle must be non-zero", handle != 0L)

            val statesField = JboardCore::class.java.getDeclaredField("fallbackStates").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val states = statesField.get(JboardCore) as Map<Long, Any>
            val state = states[handle]!!
            val dtField = state.javaClass.getDeclaredField("koDoubleTapTense").apply { isAccessible = true }
            val hanjaField = state.javaClass.getDeclaredField("koHanjaEnabled").apply { isAccessible = true }

            // Live-toggle koDoubleTapTense ("korean_double_tap_tense") -> true and koHanjaSuggestions -> false
            prefs.koDoubleTapTense = true
            prefs.koHanjaSuggestions = false
            assertTrue("prefListener must sync korean_double_tap_tense=true to JboardCore", dtField.getBoolean(state))
            assertFalse("prefListener must sync ko_hanja_suggestions=false to JboardCore", hanjaField.getBoolean(state))
            assertTrue(
                "suggestHanja must return empty after live toggle koHanjaSuggestions=false",
                JboardCore.suggestHanja(handle, "한국", 3).isEmpty()
            )

            // Live-toggle both back
            prefs.koDoubleTapTense = false
            prefs.koHanjaSuggestions = true
            assertFalse("prefListener must sync korean_double_tap_tense=false to JboardCore", dtField.getBoolean(state))
            assertTrue("prefListener must sync ko_hanja_suggestions=true to JboardCore", hanjaField.getBoolean(state))
            assertTrue(
                "suggestHanja must return 韓國 after live toggle koHanjaSuggestions=true",
                JboardCore.suggestHanja(handle, "한국", 3).contains("韓國")
            )
        } finally {
            prefs.koDoubleTapTense = false
            prefs.koHanjaSuggestions = true
            controller.destroy()
        }
    }
}
