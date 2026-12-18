package org.iosclone.keyboard

import android.content.ContentValues
import android.content.Context
import org.iosclone.keyboard.clipboard.ClipboardDatabase
import org.iosclone.keyboard.dictionary.UserDictionaryDb
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.ui.TypingHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class JboardViKoPredictionTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("ios_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private inline fun withHarness(
        noinline configure: KeyboardPreferences.() -> Unit = {},
        block: (TypingHarness) -> Unit
    ) {
        val h = TypingHarness(configure = configure)
        try {
            block(h)
        } finally {
            h.service.onDestroy()
            h.activity.finish()
        }
    }

    private fun TypingHarness.raw(s: String) {
        for (c in s) {
            service.onText(c.toString(), -1f, -1f)
            idle(5)
        }
    }

    private fun TypingHarness.space() {
        val sp = keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.SPACE }
        service.onKey(sp)
        idle(20)
    }

    @Test
    fun viAndKoNextWordPredictionPersonalBigramLearningAndIncognitoSuppression() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            predictiveTextEnabled = true
            incognitoMode = false
        }) { h ->
            val userDb = UserDictionaryDb.getInstance(appContext)

            // 1) Vietnamese next-word prediction, personal bigram learning, and suggestion taps.
            h.raw("xin")
            h.space()
            h.raw("chao")
            h.space()

            val viWords = userDb.getAllWordsForLanguage(LanguageLayout.VIETNAMESE.name).map { it.first }
            assertTrue("Expected 'xin' learned in VI userDictionaryDb, got: $viWords", "xin" in viWords)
            assertTrue("Expected 'chao' learned in VI userDictionaryDb, got: $viWords", "chao" in viWords)

            h.raw("xin")
            h.space()
            assertTrue(
                "Expected 'chao' in VI next-word suggestions, got: ${h.suggestions}",
                h.suggestions.any { it.equals("chao", ignoreCase = true) }
            )

            h.service.tapSuggestionForTest("chao")
            h.idle(20)
            assertEquals("xin chao xin chao ", h.text)

            h.raw("xin")
            h.space()
            h.raw("lo")
            h.service.tapSuggestionForTest("loi")
            h.idle(20)
            assertEquals("xin chao xin chao xin loi ", h.text)

            val viWordsAfterTap = userDb.getAllWordsForLanguage(LanguageLayout.VIETNAMESE.name).map { it.first }
            assertTrue("Expected tapped VI word 'loi' learned in userDictionaryDb", "loi" in viWordsAfterTap)

            h.raw("xin")
            h.space()
            assertTrue(
                "Expected both 'chao' and 'loi' in VI next-word predictions, got: ${h.suggestions}",
                h.suggestions.containsAll(listOf("chao", "loi"))
            )

            // 2) Korean next-word prediction, personal bigram learning, and suggestion taps.
            h.field.setText("")
            h.service.onLanguageSelected(LanguageLayout.KOREAN)
            h.idle(20)

            h.raw("ㅇㅏㄴㄴㅕㅇ")
            h.space()
            h.raw("ㅎㅏㅅㅔㅇㅛ")
            h.space()

            val koWords = userDb.getAllWordsForLanguage(LanguageLayout.KOREAN.name).map { it.first }
            assertTrue("Expected '안녕' learned in KO userDictionaryDb, got: $koWords", "안녕" in koWords)
            assertTrue("Expected '하세요' learned in KO userDictionaryDb, got: $koWords", "하세요" in koWords)

            h.raw("ㅇㅏㄴㄴㅕㅇ")
            h.space()
            assertTrue(
                "Expected '하세요' in KO next-word suggestions, got: ${h.suggestions}",
                h.suggestions.any { it == "하세요" }
            )

            h.service.tapSuggestionForTest("하세요")
            h.idle(20)
            assertEquals("안녕 하세요 안녕 하세요 ", h.text)

            h.raw("ㅇㅏㄴㄴㅕㅇ")
            h.space()
            h.raw("ㅎㅏ")
            h.service.tapSuggestionForTest("하십니까")
            h.idle(20)
            assertEquals("안녕 하세요 안녕 하세요 안녕 하십니까 ", h.text)

            val koWordsAfterTap = userDb.getAllWordsForLanguage(LanguageLayout.KOREAN.name).map { it.first }
            assertTrue("Expected tapped KO word '하십니까' learned in userDictionaryDb", "하십니까" in koWordsAfterTap)

            h.raw("ㅇㅏㄴㄴㅕㅇ")
            h.space()
            assertTrue(
                "Expected both '하세요' and '하십니까' in KO next-word predictions, got: ${h.suggestions}",
                h.suggestions.containsAll(listOf("하세요", "하십니까"))
            )

            // 3) Incognito mode suppresses both VI and KO bigram + vocabulary learning.
            h.prefs.incognitoMode = true
            h.idle(200)
            assertTrue("Incognito mode should be active", h.service.isIncognito())

            h.field.setText("")
            h.service.onLanguageSelected(LanguageLayout.VIETNAMESE)
            h.idle(20)

            h.raw("secretvi")
            h.space()
            h.raw("tokenvi")
            h.space()
            h.raw("secretvi")
            h.space()

            assertFalse(
                "Incognito must suppress VI bigram learning, got: ${h.suggestions}",
                h.suggestions.any { it.equals("tokenvi", ignoreCase = true) }
            )
            val viWordsIncognito = userDb.getAllWordsForLanguage(LanguageLayout.VIETNAMESE.name).map { it.first }
            assertFalse("Incognito must suppress VI userDictionaryDb learning", "secretvi" in viWordsIncognito)
            assertFalse("Incognito must suppress VI userDictionaryDb learning", "tokenvi" in viWordsIncognito)

            h.field.setText("")
            h.service.onLanguageSelected(LanguageLayout.KOREAN)
            h.idle(20)

            h.raw("ㅂㅣㅁㅣㄹ")
            h.space()
            h.raw("ㅂㅓㄴㅎㅗ")
            h.space()
            h.raw("ㅂㅣㅁㅣㄹ")
            h.space()

            assertFalse(
                "Incognito must suppress KO bigram learning, got: ${h.suggestions}",
                h.suggestions.any { it == "번호" }
            )
            val koWordsIncognito = userDb.getAllWordsForLanguage(LanguageLayout.KOREAN.name).map { it.first }
            assertFalse("Incognito must suppress KO userDictionaryDb learning", "비밀" in koWordsIncognito)
            assertFalse("Incognito must suppress KO userDictionaryDb learning", "번호" in koWordsIncognito)
        }
    }

    @Test
    fun liveShowMicKeyClipboardButtonAndCustomLayoutCacheInvalidation() {
        withHarness({
            activeLanguage = LanguageLayout.QWERTY
            dictationEnabled = true
            showMicKey = true
            showClipboardButton = true
        }) { h ->
            // Live mic and clipboard button updates in SuggestionStripView
            assertTrue("Mic button should start visible", h.strip.showMicButton)
            assertTrue("Clipboard button should start visible", h.strip.showClipboardButton)

            h.prefs.showMicKey = false
            h.idle(200)
            assertFalse("Turning off showMicKey must hide mic button live", h.strip.showMicButton)

            h.prefs.showMicKey = true
            h.prefs.dictationEnabled = false
            h.idle(200)
            assertFalse("Turning off dictationEnabled must hide mic button live", h.strip.showMicButton)

            h.prefs.dictationEnabled = true
            h.idle(200)
            assertTrue("Re-enabling dictationEnabled + showMicKey must show mic button live", h.strip.showMicButton)

            h.prefs.showClipboardButton = false
            h.idle(200)
            assertFalse("Turning off showClipboardButton must hide clipboard button live", h.strip.showClipboardButton)

            h.prefs.showClipboardButton = true
            h.idle(200)
            assertTrue("Re-enabling showClipboardButton must show clipboard button live", h.strip.showClipboardButton)

            // Custom letter rows edit invalidates layoutCache instead of serving stale cached layout
            val initialRow0 = h.keyboard.layout!!.rows[0].map { it.label.lowercase() }
            assertEquals("q", initialRow0.first())

            h.prefs.setCustomLetterRows(LanguageLayout.QWERTY, listOf("zxcvbnm", "asdfghjkl", "qwertyuiop"))
            h.idle(200)

            val updatedRow0 = h.keyboard.layout!!.rows[0].map { it.label.lowercase() }
            assertEquals(
                "Custom letter rows must invalidate layoutCache instead of serving stale cached layout",
                "z",
                updatedRow0.first()
            )
        }
    }

    @Test
    fun clipboardDatabaseDefaultsTo60MinuteExpiry() {
        val prefs = KeyboardPreferences(appContext)
        assertEquals(60, prefs.clipboardExpiryMinutes)

        val db = ClipboardDatabase(appContext)
        try {
            db.clearAll()
            val now = System.currentTimeMillis()

            val recentId = db.addClip("recent clip")
            val expiredId = db.addClip("expired clip")
            val pinnedOldId = db.addClip("pinned old clip")
            db.setPinned(pinnedOldId, true)

            val sqlDb = db.writableDatabase
            sqlDb.update(
                "clips",
                ContentValues().apply { put("timestamp", now - 30 * 60_000L) },
                "id = ?",
                arrayOf(recentId.toString())
            )
            sqlDb.update(
                "clips",
                ContentValues().apply { put("timestamp", now - 61 * 60_000L) },
                "id = ?",
                arrayOf(expiredId.toString())
            )
            sqlDb.update(
                "clips",
                ContentValues().apply { put("timestamp", now - 120 * 60_000L) },
                "id = ?",
                arrayOf(pinnedOldId.toString())
            )

            db.removeExpired(now)
            val remainingTexts = db.getAllClips().map { it.text }
            assertTrue("Recent 30-min clip must remain", "recent clip" in remainingTexts)
            assertTrue("Pinned old clip must remain", "pinned old clip" in remainingTexts)
            assertFalse("Unpinned 61-min clip must be expired under 60-min default", "expired clip" in remainingTexts)
        } finally {
            db.close()
        }
    }

    @Test
    fun longPressSuggestionRemovesAndBlocksWordPermanently() {
        withHarness({
            activeLanguage = LanguageLayout.VIETNAMESE
            predictiveTextEnabled = true
        }) { h ->
            // Teach a custom VI phrase 'xin jboard'
            h.raw("xin"); h.space()
            h.raw("jboard"); h.space()
            h.raw("xin"); h.space()
            assertTrue("Expected 'jboard' predicted after 'xin', got ${h.suggestions}", h.suggestions.any { it.equals("jboard", ignoreCase = true) })

            // Simulate long-press on SuggestionStripView slot containing 'jboard'
            var longPressedWord: String? = null
            var tappedWord: String? = null
            h.strip.onCandidateSelected = { tappedWord = it }
            h.strip.onCandidateLongPressed = { w, _ -> longPressedWord = w }

            val cx = h.strip.width / 2f
            val cy = h.strip.height / 2f
            val t0 = android.os.SystemClock.uptimeMillis()
            val down = android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, cx, cy, 0)
            h.strip.onTouchEvent(down); down.recycle()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)
            val up = android.view.MotionEvent.obtain(t0, t0 + 520L, android.view.MotionEvent.ACTION_UP, cx, cy, 0)
            h.strip.onTouchEvent(up); up.recycle()

            assertEquals("Long-press on center suggestion must fire onCandidateLongPressed", "jboard", longPressedWord)
            assertEquals("Long-press must NOT also commit the word on release", null, tappedWord)

            // Block the word via IME service -> disappears immediately and never returns
            h.service.blockSuggestionWord("jboard")
            assertFalse("Blocked word must disappear immediately from suggestions", h.suggestions.any { it.equals("jboard", ignoreCase = true) })

            h.field.setText("")
            h.raw("xin"); h.space()
            assertFalse("Blocked word must NEVER be predicted again", h.suggestions.any { it.equals("jboard", ignoreCase = true) })
        }
    }
}
