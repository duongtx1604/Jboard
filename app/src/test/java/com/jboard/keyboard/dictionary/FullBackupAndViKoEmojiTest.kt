package com.jboard.keyboard.dictionary

import android.content.Context
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.settings.FullBackupManager
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.ThemeMode
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FullBackupAndViKoEmojiTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        clearAllUserState()
    }

    private fun clearAllUserState() {
        context.getSharedPreferences(FullBackupManager.KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("jboard_text_replacements", Context.MODE_PRIVATE)
            .edit().clear().commit()
        UserDictionaryDb.getInstance(context).clearAll()
        val clipDb = ClipboardDatabase(context)
        for (clip in clipDb.getAllClips()) {
            clipDb.deleteClip(clip.id)
        }
        val bigramsFile = FullBackupManager.getPersonalBigramsFile(context)
        if (bigramsFile.exists()) {
            bigramsFile.delete()
        }
    }

    @Test
    fun fullBackupExportAndRestoreRoundTrip() {
        // 1. Configure KeyboardPreferences (all SharedPreferences types) + secret keys
        val kbPrefs = KeyboardPreferences(context)
        kbPrefs.themeMode = ThemeMode.DARK
        kbPrefs.liquidGlass = true
        kbPrefs.keyboardHeightFactor = 1.15f
        kbPrefs.soundVolume = 42
        kbPrefs.topCornerRadiusDp = 18
        kbPrefs.lastUpdateCheckAt = 1765432100000L

        val rawPrefs = context.getSharedPreferences(FullBackupManager.KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)
        rawPrefs.edit()
            .putStringSet("custom_test_set", setOf("alpha", "beta"))
            .putString("gemini_api_key", "TOP_SECRET_GEMINI_KEY")
            .putString("custom_ai_key", "TOP_SECRET_CUSTOM_KEY")
            .commit()

        // 2. Configure TextReplacement shortcuts & Personal Dictionary words
        val tr = TextReplacementManager(context)
        tr.globalInstantExpand = true
        tr.addOrUpdateShortcut("wfh", "Working from home\nAvailable on chat", instant = true, lang = "vi")
        tr.addOrUpdateShortcut("krg", "감사합니다!", instant = false, lang = "ko")
        tr.addPersonalWord("JboardOffline")
        tr.addPersonalWord("Tết Nguyên Đán")

        // 3. Configure UserDictionaryDb (learned words, bigrams, ignored autocorrect words)
        val userDb = UserDictionaryDb.getInstance(context)
        userDb.insertOrIncrementWord("jboardcore", LanguageLayout.QWERTY.name)
        userDb.insertOrIncrementWord("saigon", LanguageLayout.VIETNAMESE.name)
        userDb.insertOrIncrementWord("한글키보드", LanguageLayout.KOREAN.name)
        userDb.learnBigram("good", "morning")
        userDb.learnBigram("good", "morning")
        userDb.addIgnoredWord("telexx")
        userDb.addIgnoredWord("kpopz")

        // 4. Configure ClipboardDatabase (pinned + unpinned)
        val clipDb = ClipboardDatabase(context)
        val pinnedId1 = clipDb.addClip("Pinned address: 123 Nguyen Hue")
        clipDb.setPinned(pinnedId1, true)
        val pinnedId2 = clipDb.addClip("Pinned Korean: 서울특별시")
        clipDb.setPinned(pinnedId2, true)
        clipDb.addClip("Transient unpinned clip")

        // 5. Write personal_bigrams.json (including blocked suggestions)
        val bigramsFile = FullBackupManager.getPersonalBigramsFile(context)
        bigramsFile.parentFile?.mkdirs()
        val bigramsPayload = JSONObject().apply {
            put("version", 2)
            put("seq", 77)
            put(
                "bigrams_v2",
                JSONObject().put(
                    "vi",
                    JSONObject().put(
                        "chào",
                        JSONObject().put(
                            "bạn",
                            JSONObject().put("count", 5).put("last_seq", 70)
                        )
                    )
                )
            )
            put(
                "blocked",
                JSONObject()
                    .put("en", JSONArray(listOf("badword", "typooo")))
                    .put("vi", JSONArray(listOf("khongdung")))
            )
        }
        bigramsFile.writeText(bigramsPayload.toString(2), Charsets.UTF_8)

        // Export & verify schema
        val backupJson = FullBackupManager.exportToJson(context)
        val validation = FullBackupManager.validate(backupJson)
        assertTrue("Exported backup must be valid: ${validation.error}", validation.valid)
        assertEquals(FullBackupManager.SCHEMA_VERSION, validation.schemaVersion)

        // Secrets MUST NOT appear in backup JSON
        assertFalse(backupJson.contains("TOP_SECRET_GEMINI_KEY"))
        assertFalse(backupJson.contains("TOP_SECRET_CUSTOM_KEY"))
        assertFalse(backupJson.contains("Transient unpinned clip"))

        // Wipe everything completely to simulate a clean install / restore
        clearAllUserState()

        assertFalse(KeyboardPreferences(context).liquidGlass)
        assertEquals(ThemeMode.SYSTEM, KeyboardPreferences(context).themeMode)
        assertTrue(UserDictionaryDb.getInstance(context).getAllIgnoredWords().isEmpty())
        assertTrue(ClipboardDatabase(context).getAllClips().isEmpty())
        assertFalse(FullBackupManager.getPersonalBigramsFile(context).exists())

        // Restore from backup JSON
        val result = FullBackupManager.importFromJson(context, backupJson, replaceExisting = true)
        assertTrue(result.settingsRestored >= 7)
        assertTrue(result.shortcutsRestored >= 2)
        assertEquals(2, result.personalWordsRestored)
        assertEquals(2, result.pinnedClipsRestored)
        assertEquals(2, result.ignoredWordsRestored)
        assertEquals(3, result.userWordsRestored)
        assertEquals(1, result.userBigramsRestored)
        assertTrue(result.personalBigramsRestored)

        // Verify KeyboardPreferences restored with exact types
        val restoredKbPrefs = KeyboardPreferences(context)
        assertEquals(ThemeMode.DARK, restoredKbPrefs.themeMode)
        assertTrue(restoredKbPrefs.liquidGlass)
        assertEquals(1.15f, restoredKbPrefs.keyboardHeightFactor, 0.001f)
        assertEquals(42, restoredKbPrefs.soundVolume)
        assertEquals(18, restoredKbPrefs.topCornerRadiusDp)
        assertEquals(1765432100000L, restoredKbPrefs.lastUpdateCheckAt)
        val restoredSet = context.getSharedPreferences(FullBackupManager.KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet("custom_test_set", emptySet())
        assertEquals(setOf("alpha", "beta"), restoredSet)

        // Verify TextReplacement shortcuts & Personal Dictionary words
        val restoredTr = TextReplacementManager(context)
        assertTrue(restoredTr.globalInstantExpand)
        val wfh = restoredTr.getEntry("wfh")
        assertNotNull(wfh)
        assertEquals("Working from home\nAvailable on chat", wfh!!.phrase)
        assertTrue(wfh.instant)
        assertEquals("vi", wfh.lang)
        val krg = restoredTr.getEntry("krg")
        assertNotNull(krg)
        assertEquals("감사합니다!", krg!!.phrase)
        assertFalse(krg.instant)
        assertEquals("ko", krg.lang)
        assertEquals(setOf("JboardOffline", "Tết Nguyên Đán"), restoredTr.getPersonalWords())

        // Verify UserDictionaryDb learned words, bigrams, and ignored words
        val restoredDb = UserDictionaryDb.getInstance(context)
        assertTrue(restoredDb.getAllWordsForLanguage(LanguageLayout.QWERTY.name).any { it.first == "jboardcore" })
        assertTrue(restoredDb.getAllWordsForLanguage(LanguageLayout.VIETNAMESE.name).any { it.first == "saigon" })
        assertTrue(restoredDb.getAllWordsForLanguage(LanguageLayout.KOREAN.name).any { it.first == "한글키보드" })
        assertEquals(2, restoredDb.getAllBigrams()["good"]?.firstOrNull { it.first == "morning" }?.second)
        assertEquals(setOf("telexx", "kpopz"), restoredDb.getAllIgnoredWords())

        // Verify Pinned Clipboard entries restored as pinned
        val restoredClips = ClipboardDatabase(context).getAllClips()
        assertEquals(2, restoredClips.size)
        assertTrue(restoredClips.all { it.isPinned })
        val clipTexts = restoredClips.map { it.text }.toSet()
        assertEquals(setOf("Pinned address: 123 Nguyen Hue", "Pinned Korean: 서울특별시"), clipTexts)

        // Verify personal_bigrams.json restored intact including blocked suggestions
        val restoredBigramsFile = FullBackupManager.getPersonalBigramsFile(context)
        assertTrue(restoredBigramsFile.exists())
        val restoredBigramsJson = JSONObject(restoredBigramsFile.readText(Charsets.UTF_8))
        assertEquals(2, restoredBigramsJson.getInt("version"))
        assertEquals(77, restoredBigramsJson.getInt("seq"))
        val blockedEn = restoredBigramsJson.getJSONObject("blocked").getJSONArray("en")
        assertEquals("badword", blockedEn.getString(0))
        assertEquals("typooo", blockedEn.getString(1))
        val blockedVi = restoredBigramsJson.getJSONObject("blocked").getJSONArray("vi")
        assertEquals("khongdung", blockedVi.getString(0))
    }

    @Test
    fun fullBackupRejectsInvalidSchemasWithoutMutatingState() {
        val kbPrefs = KeyboardPreferences(context)
        kbPrefs.soundVolume = 88

        val invalidPayloads = listOf(
            "",
            "not valid json {",
            """{"schema":"wrong_schema","version":1}""",
            """{"schema":"jboard_full_backup"}""",
            """{"schema":"jboard_full_backup","version":0}""",
            """{"schema":"jboard_full_backup","version":999}""",
            """{"schema":"jboard_full_backup","version":1,"preferences":{"a":{"type":"bogus","value":1}}}""",
            """{"schema":"jboard_full_backup","version":1,"pinnedClipboard":{"not":"array"}}""",
            """{"schema":"jboard_full_backup","version":1,"personalBigrams":["not","object"]}"""
        )

        for (payload in invalidPayloads) {
            val validation = FullBackupManager.validate(payload)
            assertFalse("Payload should be rejected: $payload", validation.valid)
            try {
                FullBackupManager.importFromJson(context, payload)
                fail("Expected BackupValidationException for payload: $payload")
            } catch (_: FullBackupManager.BackupValidationException) {
                // Expected
            }
        }

        // Existing preference must remain untouched after failed imports
        assertEquals(88, KeyboardPreferences(context).soundVolume)
    }

    @Test
    fun vietnameseEmojiCoverageAndPredictions() {
        assertTrue(
            "Expected >= 80 Vietnamese emoji entries, got ${PredictiveEmojiEngine.vietnameseWordCount()}",
            PredictiveEmojiEngine.vietnameseWordCount() >= 80
        )

        val expectedVi = mapOf(
            "cười" to "😂",
            "yêu" to "❤️",
            "cà phê" to "☕",
            "mưa" to "🌧️",
            "buồn" to "😢",
            "chúc mừng" to "🎉",
            "ngon" to "😋",
            "ngủ" to "😴",
            "lửa" to "🔥",
            "tim" to "❤️",
            "tiền" to "💰",
            "xe" to "🚗",
            "nhà" to "🏠",
            "mèo" to "🐱",
            "chó" to "🐶",
            "sinh nhật" to "🎂",
            "cảm ơn" to "🙏",
            "xin chào" to "👋"
        )

        for ((word, expectedEmoji) in expectedVi) {
            val suggestions = PredictiveEmojiEngine.getSuggestedEmojis(word)
            assertNotNull("Expected emoji suggestions for Vietnamese word '$word'", suggestions)
            assertTrue(
                "Expected '$expectedEmoji' in suggestions for '$word', got $suggestions",
                suggestions!!.contains(expectedEmoji)
            )
        }

        // Case-insensitivity, whitespace & punctuation normalization
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("  Cà   Phê! ")!!.contains("☕"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("CHÚC MỪNG!!!")!!.contains("🎉"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("Xin chào,")!!.contains("👋"))

        // 2-word phrase helper
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojisForPhrase("cà", "phê")!!.contains("☕"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojisForPhrase("sinh", "nhật")!!.contains("🎂"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojisForPhrase("tôi", "mèo")!!.contains("🐱"))
    }

    @Test
    fun koreanEmojiCoverageAndPredictions() {
        assertTrue(
            "Expected >= 50 Korean emoji entries, got ${PredictiveEmojiEngine.koreanWordCount()}",
            PredictiveEmojiEngine.koreanWordCount() >= 50
        )

        val expectedKo = mapOf(
            "사랑" to "❤️",
            "커피" to "☕",
            "웃어" to "😂",
            "비" to "🌧️",
            "슬퍼" to "😢",
            "축하" to "🎉",
            "맛있" to "😋",
            "잠" to "😴",
            "불" to "🔥",
            "돈" to "💰",
            "고양이" to "🐱",
            "강아지" to "🐶",
            "생일" to "🎂",
            "감사" to "🙏",
            "안녕" to "👋"
        )

        for ((word, expectedEmoji) in expectedKo) {
            val suggestions = PredictiveEmojiEngine.getSuggestedEmojis(word)
            assertNotNull("Expected emoji suggestions for Korean word '$word'", suggestions)
            assertTrue(
                "Expected '$expectedEmoji' in suggestions for '$word', got $suggestions",
                suggestions!!.contains(expectedEmoji)
            )
        }

        // Conjugated Korean forms via stem matching + punctuation handling
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("사랑해요!")!!.contains("❤️"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("맛있어요")!!.contains("😋"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("감사합니다.")!!.contains("🙏"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("안녕하세요")!!.contains("👋"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("축하해요!")!!.contains("🎉"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("  커피! ")!!.contains("☕"))
    }

    @Test
    fun englishBackwardCompatibilityAndUnknownWords() {
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("fire")!!.contains("🔥"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("LOVE!")!!.contains("❤️"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("ice cream")!!.contains("🍦"))
        assertNull(PredictiveEmojiEngine.getSuggestedEmojis(""))
        assertNull(PredictiveEmojiEngine.getSuggestedEmojis("   !!!   "))
        assertNull(PredictiveEmojiEngine.getSuggestedEmojis("xyzunknownword123"))
    }
}
