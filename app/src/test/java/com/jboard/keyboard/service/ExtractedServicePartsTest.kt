package com.jboard.keyboard.service

import android.view.inputmethod.EditorInfo
import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.LanguageLayout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Pieces split out of JboardInputMethodService: field classification and the core shortcut sync. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExtractedServicePartsTest {

    private val text = EditorInfo.TYPE_CLASS_TEXT

    @Test fun passwordFieldsAreRecognised() {
        assertTrue(InputFieldPolicy.isPassword(text or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD))
        assertTrue(InputFieldPolicy.isPassword(text or EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD))
        assertTrue(InputFieldPolicy.isPassword(text or EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
        assertTrue(InputFieldPolicy.isPassword(EditorInfo.TYPE_CLASS_NUMBER or EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(InputFieldPolicy.isPassword(text))
        assertFalse(InputFieldPolicy.isPassword(EditorInfo.TYPE_CLASS_PHONE))
    }

    @Test fun autocorrectEligibleInPlainTextAndUrlFieldsOnly() {
        assertTrue(InputFieldPolicy.isAutocorrectEligible(text))
        assertTrue(InputFieldPolicy.isAutocorrectEligible(text or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES))
        assertTrue(InputFieldPolicy.isAutocorrectEligible(text or EditorInfo.TYPE_TEXT_VARIATION_URI))
        assertTrue(
            InputFieldPolicy.isAutocorrectEligible(
                text or EditorInfo.TYPE_TEXT_VARIATION_URI or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            )
        )
        assertFalse(InputFieldPolicy.isAutocorrectEligible(text or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        assertFalse(InputFieldPolicy.isAutocorrectEligible(text or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(InputFieldPolicy.isAutocorrectEligible(text or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD))
        assertFalse(InputFieldPolicy.isAutocorrectEligible(EditorInfo.TYPE_CLASS_NUMBER))
    }

    @Test fun shortcutsBlockedWhereExpansionWouldBeWrong() {
        assertFalse(InputFieldPolicy.isShortcutBlocked(text, isPasswordField = false))
        assertFalse(InputFieldPolicy.isShortcutBlocked(text or EditorInfo.TYPE_TEXT_VARIATION_URI, false))
        assertFalse(
            InputFieldPolicy.isShortcutBlocked(
                text or EditorInfo.TYPE_TEXT_VARIATION_URI or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                false
            )
        )
        assertTrue(InputFieldPolicy.isShortcutBlocked(text or EditorInfo.TYPE_TEXT_VARIATION_URI, isPasswordField = true))
        assertTrue(InputFieldPolicy.isShortcutBlocked(text, isPasswordField = true))
        assertTrue(InputFieldPolicy.isShortcutBlocked(EditorInfo.TYPE_NULL, false))
        assertTrue(InputFieldPolicy.isShortcutBlocked(EditorInfo.TYPE_CLASS_PHONE, false))
        assertTrue(InputFieldPolicy.isShortcutBlocked(EditorInfo.TYPE_CLASS_NUMBER, false))
        assertTrue(InputFieldPolicy.isShortcutBlocked(EditorInfo.TYPE_CLASS_DATETIME, false))
        assertTrue(InputFieldPolicy.isShortcutBlocked(text or EditorInfo.TYPE_TEXT_VARIATION_FILTER, false))
        assertTrue(InputFieldPolicy.isShortcutBlocked(text or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS, false))
        assertTrue(InputFieldPolicy.isEmailField(text or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(InputFieldPolicy.isEmailField(text))
    }

    @Test fun urlFieldClassifiersAndTokenGuards() {
        val urlType = text or EditorInfo.TYPE_TEXT_VARIATION_URI
        val urlNoSug = urlType or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val emailType = text or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val pwdType = text or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD

        assertTrue(InputFieldPolicy.isUrlField(urlType))
        assertTrue(InputFieldPolicy.isUrlField(urlNoSug))
        assertFalse(InputFieldPolicy.isUrlField(text))
        assertFalse(InputFieldPolicy.isUrlField(emailType))

        assertFalse(InputFieldPolicy.isTelexDisabled(urlType))
        assertFalse(InputFieldPolicy.isTelexDisabled(urlNoSug))
        assertFalse(InputFieldPolicy.isTelexDisabled(text))
        assertTrue(InputFieldPolicy.isTelexDisabled(emailType))
        assertTrue(InputFieldPolicy.isTelexDisabled(pwdType))

        assertTrue(InputFieldPolicy.isAutoCapEligible(text))
        assertFalse(InputFieldPolicy.isAutoCapEligible(urlType))
        assertFalse(InputFieldPolicy.isAutoCapEligible(emailType))
        assertFalse(InputFieldPolicy.isAutoCapEligible(pwdType))

        assertTrue(InputFieldPolicy.isUrlTldOrSchemeChip(".com"))
        assertTrue(InputFieldPolicy.isUrlTldOrSchemeChip(".vn"))
        assertTrue(InputFieldPolicy.isUrlTldOrSchemeChip("://"))
        assertFalse(InputFieldPolicy.isUrlTldOrSchemeChip("."))
        assertFalse(InputFieldPolicy.isUrlTldOrSchemeChip("hello"))

        assertTrue(InputFieldPolicy.isUrlSyntaxToken("https"))
        assertTrue(InputFieldPolicy.isUrlSyntaxToken("www"))
        assertTrue(InputFieldPolicy.isUrlSyntaxToken("google.com"))
        assertTrue(InputFieldPolicy.isUrlSyntaxToken("kenh14"))
        assertFalse(InputFieldPolicy.isUrlSyntaxToken("weather"))

        assertTrue(InputFieldPolicy.isInActiveUrlToken("https://github.com/u"))
        assertTrue(InputFieldPolicy.isInActiveUrlToken("search google.com"))
        assertFalse(InputFieldPolicy.isInActiveUrlToken("google.com weather"))

        assertTrue(InputFieldPolicy.shouldRestoreRawViOnUrlDelimiter("docs", ".com"))
        assertTrue(InputFieldPolicy.shouldRestoreRawViOnUrlDelimiter("", "."))
        assertFalse(InputFieldPolicy.shouldRestoreRawViOnUrlDelimiter("thời tiết hà ", "."))
        assertTrue(InputFieldPolicy.shouldRestoreRawViOnUrlDelimiter("thời tiết ", "/"))
        assertTrue(InputFieldPolicy.shouldRestoreRawViOnUrlDelimiter("thời tiết ", ":"))

        assertTrue(InputFieldPolicy.shouldSuppressTrailingSpaceInUrl("google.", 0))
        assertTrue(InputFieldPolicy.shouldSuppressTrailingSpaceInUrl("google.c", 1))
        assertFalse(InputFieldPolicy.shouldSuppressTrailingSpaceInUrl("wea", 3))

        assertEquals(listOf("com", "vn", "net"), InputFieldPolicy.urlTldCandidates("google.", vietnamesePrimary = true))
        assertEquals(listOf("com", "org", "net"), InputFieldPolicy.urlTldCandidates("google.", vietnamesePrimary = false))
        assertEquals(listOf("com", "com.vn", "co"), InputFieldPolicy.urlTldCandidates("google.c", vietnamesePrimary = true))
        assertEquals(emptyList<String>(), InputFieldPolicy.urlTldCandidates("192.168.", vietnamesePrimary = true))
        assertEquals(emptyList<String>(), InputFieldPolicy.urlTldCandidates("example.com/file.c", vietnamesePrimary = true))
        assertEquals(emptyList<String>(), InputFieldPolicy.urlTldCandidates("hello world.", vietnamesePrimary = true))
    }

    @Test fun numericFieldKindsAndClassification() {
        val numberTypes = listOf(
            EditorInfo.TYPE_CLASS_NUMBER,
            EditorInfo.TYPE_CLASS_NUMBER or EditorInfo.TYPE_NUMBER_FLAG_DECIMAL,
            EditorInfo.TYPE_CLASS_NUMBER or EditorInfo.TYPE_NUMBER_FLAG_SIGNED,
            EditorInfo.TYPE_CLASS_NUMBER or EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD
        )
        for (t in numberTypes) {
            assertTrue("Expected numeric for inputType=$t", InputFieldPolicy.isNumericInputType(t))
            assertEquals(KeyboardLayoutFactory.FIELD_NUMBER, InputFieldPolicy.fieldKindFor(t))
            assertTrue(KeyboardLayoutFactory.isNumericFieldKind(InputFieldPolicy.fieldKindFor(t)))
            assertFalse(KeyboardLayoutFactory.isWebFieldKind(InputFieldPolicy.fieldKindFor(t)))
        }

        assertTrue(InputFieldPolicy.isNumericInputType(EditorInfo.TYPE_CLASS_PHONE))
        assertEquals(KeyboardLayoutFactory.FIELD_PHONE, InputFieldPolicy.fieldKindFor(EditorInfo.TYPE_CLASS_PHONE))

        assertTrue(InputFieldPolicy.isNumericInputType(EditorInfo.TYPE_CLASS_DATETIME))
        assertEquals(
            KeyboardLayoutFactory.FIELD_DATETIME,
            InputFieldPolicy.fieldKindFor(EditorInfo.TYPE_CLASS_DATETIME or EditorInfo.TYPE_DATETIME_VARIATION_NORMAL)
        )
        assertEquals(
            KeyboardLayoutFactory.FIELD_DATE,
            InputFieldPolicy.fieldKindFor(EditorInfo.TYPE_CLASS_DATETIME or EditorInfo.TYPE_DATETIME_VARIATION_DATE)
        )
        assertEquals(
            KeyboardLayoutFactory.FIELD_TIME,
            InputFieldPolicy.fieldKindFor(EditorInfo.TYPE_CLASS_DATETIME or EditorInfo.TYPE_DATETIME_VARIATION_TIME)
        )

        assertFalse(InputFieldPolicy.isNumericInputType(text))
        assertEquals(KeyboardLayoutFactory.FIELD_TEXT, InputFieldPolicy.fieldKindFor(text))
        assertEquals(
            KeyboardLayoutFactory.FIELD_URL,
            InputFieldPolicy.fieldKindFor(text or EditorInfo.TYPE_TEXT_VARIATION_URI)
        )
        assertEquals(
            KeyboardLayoutFactory.FIELD_EMAIL,
            InputFieldPolicy.fieldKindFor(text or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        )
        assertEquals(
            KeyboardLayoutFactory.FIELD_EMAIL,
            InputFieldPolicy.fieldKindFor(text or EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
        )
        assertTrue(KeyboardLayoutFactory.isWebFieldKind(KeyboardLayoutFactory.FIELD_URL))
        assertTrue(KeyboardLayoutFactory.isWebFieldKind(KeyboardLayoutFactory.FIELD_EMAIL))
        assertFalse(KeyboardLayoutFactory.isWebFieldKind(KeyboardLayoutFactory.FIELD_TEXT))
        assertFalse(KeyboardLayoutFactory.isNumericFieldKind(KeyboardLayoutFactory.FIELD_URL))
    }

    @Test fun coreSyncSkipsUnchangedDataAndRunsOffMain() {
        val ctx = RuntimeEnvironment.getApplication()
        val tr = TextReplacementManager(ctx)
        tr.addOrUpdateShortcut("omw", "On my way!", instant = false, lang = TextReplacementManager.LANG_ALL)
        val db = UserDictionaryDb.getInstance(ctx)
        val queued = ArrayList<Runnable>()
        val sync = CoreShortcutSync { queued += it }

        sync.sync(handle = 0L, textReplacements = tr, globalInstantExpand = false, userDictionary = db)
        assertTrue("no core handle: nothing to push", queued.isEmpty())

        sync.sync(handle = 42L, textReplacements = tr, globalInstantExpand = false, userDictionary = db)
        assertEquals("first sync goes to the background runner", 1, queued.size)
        sync.sync(handle = 42L, textReplacements = tr, globalInstantExpand = false, userDictionary = db)
        assertEquals("unchanged data: skipped", 1, queued.size)

        db.insertOrIncrementWord("jboardsync", LanguageLayout.QWERTY.name)
        sync.sync(handle = 42L, textReplacements = tr, globalInstantExpand = false, userDictionary = db)
        assertEquals("a learned word changes the fingerprint", 2, queued.size)

        sync.sync(handle = 42L, textReplacements = tr, globalInstantExpand = true, userDictionary = db)
        assertEquals("instant-expand flag changes the fingerprint", 3, queued.size)

        sync.sync(handle = 42L, textReplacements = tr, globalInstantExpand = true, userDictionary = db, force = true)
        assertEquals("forced sync runs inline, not queued", 3, queued.size)
    }

    @Test fun coreSyncPayloadCarriesShortcutsAndLearnedWords() {
        val ctx = RuntimeEnvironment.getApplication()
        val tr = TextReplacementManager(ctx)
        tr.addOrUpdateShortcut("brb", "Be right back", instant = true, lang = "vi")
        tr.addPersonalWord("Jboard")
        val db = UserDictionaryDb.getInstance(ctx)
        db.insertOrIncrementWord("xin", LanguageLayout.VIETNAMESE.name)
        val json = JSONObject(CoreShortcutSync.buildJson(true, tr.getAllEntries(), tr.getPersonalWords(), db))
        assertEquals(1, json.getInt("version"))
        assertTrue(json.getBoolean("globalInstantExpand"))
        val sc = json.getJSONArray("shortcuts")
        assertTrue((0 until sc.length()).any { sc.getJSONObject(it).getString("key") == "brb" && sc.getJSONObject(it).getBoolean("instant") })
        val pw = json.getJSONArray("personalWords")
        val words = (0 until pw.length()).map { pw.getJSONObject(it) }
        assertTrue(words.any { it.getString("word") == "Jboard" && it.getString("lang") == "" })
        assertTrue(words.any { it.getString("word") == "xin" && it.getString("lang") == "vi" })
        assertNotEquals(
            CoreShortcutSync.signature(tr.getAllEntries(), tr.getPersonalWords(), 1L, 7L, false),
            CoreShortcutSync.signature(tr.getAllEntries(), tr.getPersonalWords(), 2L, 7L, false)
        )
    }
}
