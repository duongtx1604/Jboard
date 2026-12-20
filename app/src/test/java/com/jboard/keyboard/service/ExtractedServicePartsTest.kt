package com.jboard.keyboard.service

import android.view.inputmethod.EditorInfo
import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.dictionary.UserDictionaryDb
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

    @Test fun autocorrectOnlyInPlainTextFields() {
        assertTrue(InputFieldPolicy.isAutocorrectEligible(text))
        assertTrue(InputFieldPolicy.isAutocorrectEligible(text or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES))
        assertFalse(InputFieldPolicy.isAutocorrectEligible(text or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        assertFalse(InputFieldPolicy.isAutocorrectEligible(text or EditorInfo.TYPE_TEXT_VARIATION_URI))
        assertFalse(InputFieldPolicy.isAutocorrectEligible(text or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(InputFieldPolicy.isAutocorrectEligible(text or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD))
        assertFalse(InputFieldPolicy.isAutocorrectEligible(EditorInfo.TYPE_CLASS_NUMBER))
    }

    @Test fun shortcutsBlockedWhereExpansionWouldBeWrong() {
        assertFalse(InputFieldPolicy.isShortcutBlocked(text, isPasswordField = false))
        assertTrue(InputFieldPolicy.isShortcutBlocked(text, isPasswordField = true))
        assertTrue(InputFieldPolicy.isShortcutBlocked(EditorInfo.TYPE_NULL, false))
        assertTrue(InputFieldPolicy.isShortcutBlocked(EditorInfo.TYPE_CLASS_PHONE, false))
        assertTrue(InputFieldPolicy.isShortcutBlocked(text or EditorInfo.TYPE_TEXT_VARIATION_URI, false))
        assertTrue(InputFieldPolicy.isEmailField(text or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(InputFieldPolicy.isEmailField(text))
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
