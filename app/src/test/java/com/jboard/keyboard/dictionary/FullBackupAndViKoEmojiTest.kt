package com.jboard.keyboard.dictionary

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.clipboard.ClipboardManagerHelper
import com.jboard.keyboard.layout.CustomLayouts
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.settings.CustomFonts
import com.jboard.keyboard.settings.FullBackupManager
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.ThemeMode
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.text.Normalizer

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
        UserDictionaryBackupHelper.deleteBackup(context)
        File(context.filesDir, "clipboard_media").deleteRecursively()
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
        kbPrefs.backgroundStamp = 1765432100000L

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
        assertEquals(1765432100000L, restoredKbPrefs.backgroundStamp)
        // Restore is an allowlist: a key this build never reads is not written back.
        val restoredRaw = context.getSharedPreferences(FullBackupManager.KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)
        assertFalse(restoredRaw.contains("custom_test_set"))
        assertFalse(restoredRaw.contains("gemini_api_key"))
        assertFalse(restoredRaw.contains("custom_ai_key"))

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

    @Test
    fun userDictionaryDbDeleteWordClearAndBatchRestore() {
        val db = UserDictionaryDb.getInstance(context)
        db.insertOrIncrementWord("deleteme", LanguageLayout.QWERTY.name)
        db.insertOrIncrementWord("keepme", LanguageLayout.QWERTY.name)
        db.insertOrIncrementWord("xinchaoviet", LanguageLayout.VIETNAMESE.name)
        db.learnBigram("deleteme", "soon")
        db.learnBigram("see", "deleteme")
        db.learnBigram("keepme", "always")
        db.addIgnoredWord("keepignored")

        db.deleteWord("  DeleteMe ", LanguageLayout.QWERTY.name)

        val enWords = db.getAllWordsForLanguage(LanguageLayout.QWERTY.name).map { it.first }
        assertFalse("deleteWord must remove 'deleteme' from user_words", "deleteme" in enWords)
        assertTrue("'keepme' must remain after deleteWord", "keepme" in enWords)
        val bigrams = db.getAllBigrams()
        assertFalse("Bigrams starting with deleted word must be removed", bigrams.containsKey("deleteme"))
        assertTrue(
            "Bigrams ending with deleted word must be removed",
            bigrams.values.flatten().none { it.first == "deleteme" }
        )
        assertEquals(listOf("always" to 1), bigrams["keepme"])

        db.clearWordsAndBigrams()
        assertTrue(db.getAllWordsForLanguage(LanguageLayout.QWERTY.name).isEmpty())
        assertTrue(db.getAllWordsForLanguage(LanguageLayout.VIETNAMESE.name).isEmpty())
        assertTrue(db.getAllBigrams().isEmpty())
        assertEquals(setOf("keepignored"), db.getAllIgnoredWords())

        db.restoreWords(
            listOf(
                Triple("customvi", LanguageLayout.VIETNAMESE.name, 321),
                Triple("한글단어", LanguageLayout.KOREAN.name, 42)
            )
        )
        db.restoreBigrams(listOf(Triple("hello", "world", 17)))

        assertEquals(listOf("customvi" to 321), db.getAllWordsForLanguage(LanguageLayout.VIETNAMESE.name))
        assertEquals(listOf("한글단어" to 42), db.getAllWordsForLanguage(LanguageLayout.KOREAN.name))
        assertEquals(listOf("world" to 17), db.getAllBigrams()["hello"])

        db.clearIgnoredWords()
        assertTrue(db.getAllIgnoredWords().isEmpty())
        assertEquals(2, db.learnedWordCount())
    }

    @Test
    fun clipboardDatabaseDeletesMediaFilesAndSupportsPinnedReadOnlyHelpers() {
        val db = ClipboardDatabase(context)
        val mediaDir = File(context.filesDir, "clipboard_media").apply { mkdirs() }
        val deletedFile = File(mediaDir, "clip_delete.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val expiredFile = File(mediaDir, "clip_expired.png").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val clearedFile = File(mediaDir, "clip_cleared.png").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        val pinnedFile = File(mediaDir, "clip_pinned.png").apply { writeBytes(byteArrayOf(10, 11, 12)) }
        val prunedFile = File(mediaDir, "clip_pruned.png").apply { writeBytes(byteArrayOf(13, 14, 15)) }
        val outsideFile = File(context.filesDir, "outside_clip.png").apply { writeBytes(byteArrayOf(16, 17)) }

        try {
            val deleteId = db.addMediaClip("Del", "image/png", deletedFile.absolutePath, null)
            db.deleteClip(deleteId)
            assertFalse("deleteClip must remove file inside clipboard_media/", deletedFile.exists())

            val outsideId = db.addMediaClip("Outside", "image/png", outsideFile.absolutePath, null)
            db.deleteClip(outsideId)
            assertTrue("deleteClip must not delete files outside clipboard_media/", outsideFile.exists())

            val pinnedId = db.addMediaClip("Pinned", "image/png", pinnedFile.absolutePath, null)
            db.setPinned(pinnedId, true)
            db.addMediaClip("Cleared", "image/png", clearedFile.absolutePath, null)
            db.clearAll()
            assertFalse("clearAll must delete unpinned media file", clearedFile.exists())
            assertTrue("clearAll must keep pinned media file", pinnedFile.exists())

            // Expired clip must survive getPinnedClipsReadOnly() and be removed with its file by removeExpired()
            val expiredId = db.addMediaClip("Expired", "image/png", expiredFile.absolutePath, null)
            val oldTimestamp = System.currentTimeMillis() - 3 * 60 * 60_000L
            db.writableDatabase.update(
                "clips",
                ContentValues().apply { put("timestamp", oldTimestamp) },
                "id = ?",
                arrayOf(expiredId.toString())
            )
            val pinnedOnly = db.getPinnedClipsReadOnly()
            assertEquals(1, pinnedOnly.size)
            assertTrue(pinnedOnly[0].isPinned)
            assertTrue("getPinnedClipsReadOnly must not expire clips", expiredFile.exists())

            db.removeExpired()
            assertFalse("removeExpired must delete expired media file", expiredFile.exists())

            // restorePinnedClip preserves exact timestamp and mimeType
            val restoredTs = 1700000000123L
            val restoredId = db.restorePinnedClip("Restored pinned", restoredTs, "text/html")
            assertTrue(restoredId > 0L)
            val restoredEntry = db.getPinnedClipsReadOnly().firstOrNull { it.id == restoredId }
            assertNotNull(restoredEntry)
            assertEquals(restoredTs, restoredEntry!!.timestamp)
            assertEquals("text/html", restoredEntry.mimeType)
            assertTrue(restoredEntry.isPinned)

            // pruneOldClips deletes media file of oldest unpinned clip beyond limit 50
            val prunedId = db.addMediaClip("Oldest", "image/png", prunedFile.absolutePath, null)
            db.writableDatabase.update(
                "clips",
                ContentValues().apply { put("timestamp", 1L) },
                "id = ?",
                arrayOf(prunedId.toString())
            )
            for (i in 1..50) {
                db.addClip("Recent clip $i")
            }
            assertFalse("pruneOldClips must delete pruned media file", prunedFile.exists())
        } finally {
            outsideFile.delete()
        }
    }

    @Test
    fun clipboardManagerHelperSkipsMediaCacheWhenHistoryDisabled() {
        val mediaDir = File(context.filesDir, "clipboard_media").apply { deleteRecursively() }
        val uri = Uri.parse("content://com.jboard.test/image.png")
        shadowOf(context.contentResolver).registerInputStream(
            uri,
            ByteArrayInputStream(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
        )
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData("Image", arrayOf("image/png"), ClipData.Item(uri)))

        val helper = ClipboardManagerHelper(context)
        helper.historyEnabled = { false }
        helper.checkCurrentClip()

        val cached = mediaDir.listFiles()
        assertTrue("Media must not be cached when history is disabled", cached == null || cached.isEmpty())
    }

    @Test
    fun userDictionaryBackupHelperUsesPrivateStorageIncludesViKoDeletesLegacyAndCapsSize() {
        val db = UserDictionaryDb.getInstance(context)
        db.restoreWords(
            listOf(
                Triple("enword", LanguageLayout.QWERTY.name, 150),
                Triple("viword", LanguageLayout.VIETNAMESE.name, 210),
                Triple("한국어", LanguageLayout.KOREAN.name, 88)
            )
        )
        db.restoreBigrams(listOf(Triple("good", "night", 9)))

        val publicLegacyFile = File(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "iOSKeyboard"),
            "autocorrect_backup.json"
        )
        publicLegacyFile.delete()

        val expectedPrivateFile = File(File(context.filesDir, "jboard_backup"), "autocorrect_backup.json")
        assertEquals(expectedPrivateFile.absolutePath, UserDictionaryBackupHelper.getBackupFile(context).absolutePath)

        val backedUpCount = UserDictionaryBackupHelper.backup(context, db)
        assertEquals(4, backedUpCount)
        assertTrue("Backup must be written to app-private jboard_backup dir", expectedPrivateFile.exists())
        assertFalse("Backup must not be written to public Documents/iOSKeyboard", publicLegacyFile.exists())

        db.clearAll()
        val restoredCount = UserDictionaryBackupHelper.restoreIfAvailable(context, db)
        assertEquals(4, restoredCount)
        assertEquals(listOf("enword" to 150), db.getAllWordsForLanguage(LanguageLayout.QWERTY.name))
        assertEquals(listOf("viword" to 210), db.getAllWordsForLanguage(LanguageLayout.VIETNAMESE.name))
        assertEquals(listOf("한국어" to 88), db.getAllWordsForLanguage(LanguageLayout.KOREAN.name))
        assertEquals(listOf("night" to 9), db.getAllBigrams()["good"])

        // deleteBackup removes both internal backup and legacy filesDir/iOSKeyboard backup
        val legacyInternalFile = File(File(context.filesDir, "iOSKeyboard"), "autocorrect_backup.json")
        legacyInternalFile.parentFile?.mkdirs()
        legacyInternalFile.writeText("{}")
        assertTrue(legacyInternalFile.exists())

        assertTrue(UserDictionaryBackupHelper.deleteBackup(context))
        assertFalse(expectedPrivateFile.exists())
        assertFalse(legacyInternalFile.exists())

        // Files larger than 16 MB are rejected without reading
        expectedPrivateFile.parentFile?.mkdirs()
        RandomAccessFile(expectedPrivateFile, "rw").use { raf ->
            raf.setLength(UserDictionaryBackupHelper.MAX_BACKUP_BYTES + 1L)
        }
        try {
            db.clearAll()
            assertEquals(0, UserDictionaryBackupHelper.restoreIfAvailable(context, db))
            assertEquals(0, db.learnedWordCount())
        } finally {
            expectedPrivateFile.delete()
        }
    }

    @Test
    fun koreanEmojiPhraseNoPrefixHijackingAndActiveLangAndNfd() {
        // Two-word Korean phrases must not prefix-match the first word's stem
        assertNull(PredictiveEmojiEngine.getSuggestedEmojisForPhrase("커피", "아니야"))
        val birthdayBread = PredictiveEmojiEngine.getSuggestedEmojisForPhrase("생일", "빵")
        assertNotNull(birthdayBread)
        assertTrue("Expected bread emoji for ('생일', '빵'), got $birthdayBread", birthdayBread!!.contains("🍞"))

        // Single-word conjugated Korean stem matching still works
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("사랑해요")!!.contains("❤️"))

        // Active language "en" avoids cross-language Vietnamese ASCII-only false positives
        assertNull(PredictiveEmojiEngine.getSuggestedEmojis("tim", activeLang = "en"))
        assertNull(PredictiveEmojiEngine.getSuggestedEmojis("cam", activeLang = "en"))
        assertNull(PredictiveEmojiEngine.getSuggestedEmojis("bia", activeLang = "en"))
        assertNull(PredictiveEmojiEngine.getSuggestedEmojis("hoa", activeLang = "en"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("fire", activeLang = "en")!!.contains("🔥"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("cà phê", activeLang = "en")!!.contains("☕"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("tim", activeLang = "vi")!!.contains("❤️"))
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis("tim")!!.contains("❤️"))

        // NFD Vietnamese with combining marks is normalized to NFC instead of stripped
        val nfdCoffee = Normalizer.normalize("cà phê", Normalizer.Form.NFD)
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis(nfdCoffee)!!.contains("☕"))
        val nfdLove = Normalizer.normalize("yêu", Normalizer.Form.NFD)
        assertTrue(PredictiveEmojiEngine.getSuggestedEmojis(nfdLove)!!.contains("❤️"))
    }

    @Test
    fun fullBackupPartialImportDoesNotWipeUnrelatedUserDbAndPreservesFreq() {
        val db = UserDictionaryDb.getInstance(context)
        db.restoreWords(listOf(Triple("keepword", LanguageLayout.QWERTY.name, 222)))
        db.restoreBigrams(listOf(Triple("keep", "pair", 15)))
        db.addIgnoredWord("keepignored")

        // 1. Preferences-only partial backup must NOT wipe userDb
        val prefsOnly = """{"schema":"jboard_full_backup","version":1,"preferences":{"sound_volume":{"type":"int","value":55}}}"""
        FullBackupManager.importFromJson(context, prefsOnly, replaceExisting = true)
        assertEquals(listOf("keepword" to 222), db.getAllWordsForLanguage(LanguageLayout.QWERTY.name))
        assertEquals(listOf("pair" to 15), db.getAllBigrams()["keep"])
        assertEquals(setOf("keepignored"), db.getAllIgnoredWords())
        assertTrue(
            context.getSharedPreferences(FullBackupManager.KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(FullBackupManager.KEY_FULL_BACKUP_RESTORED_AT, 0L) > 0L
        )

        // 2. Ignored-only partial backup replaces ignored words but keeps words and bigrams
        val ignoredOnly = """{"schema":"jboard_full_backup","version":1,"ignoredAutocorrectWords":["newignored"]}"""
        FullBackupManager.importFromJson(context, ignoredOnly, replaceExisting = true)
        assertEquals(listOf("keepword" to 222), db.getAllWordsForLanguage(LanguageLayout.QWERTY.name))
        assertEquals(listOf("pair" to 15), db.getAllBigrams()["keep"])
        assertEquals(setOf("newignored"), db.getAllIgnoredWords())

        // 3. PersonalDictionary-only partial backup keeps ignored words and preserves exact word/bigram freq
        val pdOnly = """
            {
              "schema": "jboard_full_backup",
              "version": 1,
              "personalDictionary": {
                "learnedWords": [{"word": "newword", "lang": "VIETNAMESE", "freq": 777}],
                "learnedBigrams": [{"prev": "xin", "next": "chào", "freq": 99}]
              }
            }
        """.trimIndent()
        FullBackupManager.importFromJson(context, pdOnly, replaceExisting = true)
        assertTrue(db.getAllWordsForLanguage(LanguageLayout.QWERTY.name).isEmpty())
        assertEquals(listOf("newword" to 777), db.getAllWordsForLanguage(LanguageLayout.VIETNAMESE.name))
        assertEquals(listOf("chào" to 99), db.getAllBigrams()["xin"])
        assertEquals(setOf("newignored"), db.getAllIgnoredWords())
    }

    @Test
    fun fullBackupRejectsLongVersionWrapAroundAndMismatchedPrefTypesWithoutMutating() {
        val rawPrefs = context.getSharedPreferences(FullBackupManager.KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)
        rawPrefs.edit().putInt("sound_volume", 77).putBoolean("liquid_glass", true).commit()

        val invalidPayloads = listOf(
            // Long wrap-around: (1L << 32) + 1 == 1 as 32-bit Int
            """{"schema":"jboard_full_backup","version":4294967297}""",
            """{"schema":"jboard_full_backup","version":1,"preferences":{"a":{"type":"boolean","value":"true"}}}""",
            """{"schema":"jboard_full_backup","version":1,"preferences":{"a":{"type":"int","value":"123"}}}""",
            """{"schema":"jboard_full_backup","version":1,"preferences":{"a":{"type":"int","value":4294967297}}}""",
            """{"schema":"jboard_full_backup","version":1,"preferences":{"a":{"type":"long","value":1.5}}}""",
            """{"schema":"jboard_full_backup","version":1,"preferences":{"a":{"type":"float","value":"loud"}}}""",
            """{"schema":"jboard_full_backup","version":1,"preferences":{"a":{"type":"string","value":42}}}""",
            """{"schema":"jboard_full_backup","version":1,"preferences":{"a":{"type":"string_set","value":[1,2]}}}""",
            """{"schema":"jboard_full_backup","version":1,"preferences":{"a":{"type":"string_set","value":"nope"}}}"""
        )

        for (payload in invalidPayloads) {
            assertFalse("Must reject: $payload", FullBackupManager.validate(payload).valid)
            try {
                FullBackupManager.importFromJson(context, payload, replaceExisting = true)
                fail("Expected BackupValidationException for: $payload")
            } catch (_: FullBackupManager.BackupValidationException) {
                // Expected
            }
        }

        // State must remain completely untouched
        assertEquals(77, rawPrefs.getInt("sound_volume", -1))
        assertTrue(rawPrefs.getBoolean("liquid_glass", false))

        // Existing pref type mismatch is skipped without ClassCastException
        val typeConflict = """{"schema":"jboard_full_backup","version":1,"preferences":{"sound_volume":{"type":"string","value":"loud"}}}"""
        FullBackupManager.importFromJson(context, typeConflict, replaceExisting = false)
        assertEquals(77, rawPrefs.getInt("sound_volume", -1))

        // appearance_per_key imagePath values are stripped on import
        val perKeyJson = JSONObject().put("a", JSONObject().put("image", "/data/data/com.jboard.keyboard/shared_prefs/secret.xml").put("tint", 123)).toString()
        val withImage = JSONObject()
            .put("schema", "jboard_full_backup")
            .put("version", 1)
            .put("preferences", JSONObject().put("appearance_per_key", JSONObject().put("type", "string").put("value", perKeyJson)))
            .toString()
        FullBackupManager.importFromJson(context, withImage, replaceExisting = false)
        val parsedPerKey = AppearanceConfig.parsePerKey(rawPrefs.getString("appearance_per_key", null))
        assertNull("imagePath must be stripped on import", parsedPerKey["a"]?.imagePath)
    }

    @Test
    fun fullBackupUriCapLegacySecretsAndImportLimits() {
        fun zeroStream(length: Long): InputStream = object : InputStream() {
            private var remaining = length
            override fun read(): Int = if (remaining > 0) { remaining--; ' '.code } else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0) return -1
                val take = minOf(len.toLong(), remaining).toInt()
                b.fill(' '.code.toByte(), off, off + take)
                remaining -= take
                return take
            }
        }

        val bigUri = Uri.parse("content://com.jboard.test/huge_backup.json")
        shadowOf(context.contentResolver).registerInputStream(bigUri, zeroStream(FullBackupManager.MAX_IMPORT_BYTES.toLong() + 1L))
        try {
            FullBackupManager.importFromUri(context, bigUri)
            fail("Expected BackupValidationException for oversized backup URI")
        } catch (_: FullBackupManager.BackupValidationException) {
            // Expected
        }

        // A crafted backup can't plant secrets / internal state: denied keys are skipped.
        val rawPrefs = context.getSharedPreferences(FullBackupManager.KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)
        rawPrefs.edit().clear().commit()
        val crafted = JSONObject()
            .put("schema", FullBackupManager.SCHEMA_ID)
            .put("version", FullBackupManager.SCHEMA_VERSION)
            .put("preferences", JSONObject()
                .put("gemini_api_key", JSONObject().put("type", "string").put("value", "EVIL_KEY"))
                .put("full_backup_restored_at", JSONObject().put("type", "long").put("value", 1L))
                .put("totally_unknown_flag", JSONObject().put("type", "boolean").put("value", true))
                .put("theme_mode", JSONObject().put("type", "string").put("value", "LIGHT")))
            .toString()
        FullBackupManager.importFromJson(context, crafted, replaceExisting = false)
        assertFalse(rawPrefs.contains("gemini_api_key"))
        assertFalse(rawPrefs.contains("totally_unknown_flag"))
        assertNotEquals(1L, rawPrefs.getLong("full_backup_restored_at", 0L))
        assertEquals("LIGHT", rawPrefs.getString("theme_mode", null))

        // CustomLayouts > 100 KB rejected
        assertNull(CustomLayouts.parse("a ".repeat(CustomLayouts.MAX_INPUT_BYTES / 2 + 10)))

        // ImportedDictionaries > 50 MB rejected
        val chunk = "word".repeat(2500) // 10,000 bytes
        try {
            ImportedDictionaries.import(context, LanguageLayout.QWERTY, sequence {
                repeat(6000) { yield(chunk) }
            })
            fail("Expected IllegalArgumentException for oversized dictionary")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // AutocorrectUndoManager.reload() refreshes ignored words from UserDictionaryDb
        val db = UserDictionaryDb.getInstance(context)
        db.addIgnoredWord("initial")
        val undo = AutocorrectUndoManager(db)
        assertTrue(undo.isIgnored("initial"))
        db.clearIgnoredWords()
        db.addIgnoredWord("reloaded")
        undo.reload()
        assertFalse(undo.isIgnored("initial"))
        assertTrue(undo.isIgnored("reloaded"))

        // CustomFonts returns TOO_BIG instead of silently truncating oversized stream
        val bigFontUri = Uri.parse("content://com.jboard.test/huge_font.ttf")
        shadowOf(context.contentResolver).registerInputStream(bigFontUri, zeroStream(CustomFonts.MAX_BYTES + 64L))
        assertEquals(CustomFonts.Result.Failed(CustomFonts.Problem.TOO_BIG), CustomFonts.import(context, bigFontUri))
    }
}
