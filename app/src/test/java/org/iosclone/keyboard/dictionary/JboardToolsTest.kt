package org.iosclone.keyboard.dictionary

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PersistableBundle
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.iosclone.keyboard.dictation.VoiceDictationEngine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JboardToolsTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ios_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        UserDictionaryDb.getInstance(context).clearAll()
    }

    @Test
    fun sensitiveClipboardIsNotSavedOrOffered() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val helper = ClipboardManagerHelper(context)
        helper.clearHistory()

        val offered = mutableListOf<String>()
        helper.onNewClipAvailable = { offered.add(it) }
        helper.startListening()

        // 1. Normal plain-text clip MUST be saved and offered.
        val normalClip = ClipData.newPlainText("Note", "Hello Jboard")
        assertFalse(helper.isSensitiveClip(normalClip.description))
        clipboard.setPrimaryClip(normalClip)

        assertTrue(
            "Normal clip should be saved to history",
            helper.getRecentClips().any { it.text == "Hello Jboard" }
        )
        assertTrue(
            "Normal clip should be offered for quick paste",
            "Hello Jboard" in offered
        )

        // 2. Sensitive password clip (API 33+ EXTRA_IS_SENSITIVE) MUST be skipped.
        val sensitiveClip = ClipData.newPlainText("Password", "S3cr3t!Passw0rd").apply {
            description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        assertTrue(helper.isSensitiveClip(sensitiveClip.description))
        clipboard.setPrimaryClip(sensitiveClip)

        assertFalse(
            "Sensitive clip must NEVER be saved to clipboard history",
            helper.getRecentClips().any { it.text == "S3cr3t!Passw0rd" }
        )
        assertFalse(
            "Sensitive clip must NEVER be offered in quick paste",
            "S3cr3t!Passw0rd" in offered
        )

        helper.stopListening()
    }

    @Test
    fun telexDualRawAndComposedLookupMatchesWfh() {
        val manager = TextReplacementManager(context)
        manager.addOrUpdateShortcut("wfh", "Work from home")
        manager.addOrUpdateShortcut("đc", "được")

        // In Vietnamese Telex, typing "wfh" composes as "ừh" (w->ư, f->huyền, h->h).
        assertEquals(
            "Work from home",
            manager.findReplacement(rawInput = "wfh", composedInput = "ừh", triggerIsBoundary = true)
        )
        // Case-insensitive dual lookup
        assertEquals(
            "Work from home",
            manager.findReplacement(rawInput = "WFH", composedInput = "ỪH", triggerIsBoundary = true)
        )
        // Vietnamese composed shortcut matched via composedInput even when rawInput is Telex "ddc"
        assertEquals(
            "được",
            manager.findReplacement(rawInput = "ddc", composedInput = "đc", triggerIsBoundary = true)
        )
    }

    @Test
    fun instantExpandRespectsPerEntryFlagAndGlobalSetting() {
        val manager = TextReplacementManager(context)
        manager.globalInstantExpand = false
        manager.addOrUpdateShortcut("omw", "On my way!", instant = false)
        manager.addOrUpdateShortcut("wfh", "Work from home", instant = true)

        // Non-instant shortcut waits for boundary when globalInstantExpand is off
        assertNull(manager.findReplacement("omw", "omw", triggerIsBoundary = false))
        assertEquals("On my way!", manager.findReplacement("omw", "omw", triggerIsBoundary = true))

        // Per-entry instant shortcut expands mid-typing (even via Telex raw buffer)
        assertEquals("Work from home", manager.findReplacement("wfh", "ừh", triggerIsBoundary = false))

        // Enabling globalInstantExpand expands non-instant entries immediately too
        manager.globalInstantExpand = true
        assertEquals("On my way!", manager.findReplacement("omw", "omw", triggerIsBoundary = false))
    }

    @Test
    fun multiLinePhrasesArePreservedAndPersisted() {
        val manager = TextReplacementManager(context)
        val rawPhrase = "Best regards,\r\nJack\nJboard Team"
        val expectedPhrase = "Best regards,\nJack\nJboard Team"

        manager.addOrUpdateShortcut("sig", rawPhrase, instant = false)
        assertEquals(expectedPhrase, manager.findReplacement("sig", "sig", triggerIsBoundary = true))

        // Verify persistence across a new instance
        val reloaded = TextReplacementManager(context)
        assertEquals(expectedPhrase, reloaded.getReplacement("sig"))
        assertEquals(3, reloaded.getReplacement("sig")?.lines()?.size)
    }

    @Test
    fun jsonExportAndImportRoundTripShortcutsAndPersonalWords() {
        val userDb = UserDictionaryDb.getInstance(context)
        userDb.insertOrIncrementWord("Kapydo", "QWERTY")

        val exporter = TextReplacementManager(context)
        exporter.globalInstantExpand = true
        exporter.addOrUpdateShortcut("wfh", "Work from home", instant = true)
        exporter.addOrUpdateShortcut("addr", "123 Le Loi\nDistrict 1\nHo Chi Minh City", instant = false)
        exporter.addPersonalWord("Jboard")
        exporter.addPersonalWord("Nguyễn")

        val json = exporter.exportToJson(userDb = userDb)
        val parsed = JSONObject(json)
        assertEquals(TextReplacementManager.EXPORT_VERSION, parsed.getInt("version"))
        assertTrue(parsed.getBoolean("globalInstantExpand"))
        assertTrue(parsed.getJSONArray("shortcuts").length() >= 2)
        assertTrue(parsed.getJSONArray("personalWords").length() >= 3)

        // Wipe local state before importing into a fresh manager
        context.getSharedPreferences("ios_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        userDb.clearAll()

        val importer = TextReplacementManager(context)
        val result = importer.importFromJson(json, userDb = userDb, replaceExisting = true)

        assertTrue(result.shortcutsImported >= 2)
        assertTrue(result.personalWordsImported >= 3)
        assertTrue(importer.globalInstantExpand)

        val wfhEntry = importer.getEntry("wfh")
        assertNotNull(wfhEntry)
        assertEquals("Work from home", wfhEntry?.phrase)
        assertTrue(wfhEntry?.instant == true)

        val addrEntry = importer.getEntry("addr")
        assertNotNull(addrEntry)
        assertEquals("123 Le Loi\nDistrict 1\nHo Chi Minh City", addrEntry?.phrase)
        assertFalse(addrEntry?.instant == true)

        val restoredWords = importer.getPersonalWords()
        assertTrue("Jboard" in restoredWords)
        assertTrue("Nguyễn" in restoredWords)
        assertTrue("kapydo" in restoredWords.map { it.lowercase() })

        val dbWords = userDb.getAllWordsForLanguage("QWERTY").map { it.first }
        assertTrue("jboard" in dbWords)
        assertTrue("kapydo" in dbWords)
    }

    @Test
    fun voiceDictationSupportsEnViKoViaSystemSpeechRecognizerWithoutInternet() {
        val engine = VoiceDictationEngine(context)
        assertFalse(engine.requiresInternetPermission())

        // Canonical BCP-47 locale mapping for EN, VI, KO
        assertEquals("en-US", VoiceDictationEngine.normalizeLocale("QWERTY"))
        assertEquals("en-US", VoiceDictationEngine.normalizeLocale("en_US"))
        assertEquals("vi-VN", VoiceDictationEngine.normalizeLocale("VIETNAMESE"))
        assertEquals("vi-VN", VoiceDictationEngine.normalizeLocale("vi_VN"))
        assertEquals("ko-KR", VoiceDictationEngine.normalizeLocale("KOREAN"))
        assertEquals("ko-KR", VoiceDictationEngine.normalizeLocale("ko_KR"))

        // Verify RecognitionIntent extras for EN, VI, KO
        for ((input, expected) in listOf(
            "QWERTY" to "en-US",
            "VIETNAMESE" to "vi-VN",
            "KOREAN" to "ko-KR"
        )) {
            val intent = engine.buildRecognitionIntent(input)
            assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, intent.action)
            assertEquals(
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL)
            )
            assertEquals(expected, intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
            assertEquals(expected, intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE))
            assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        }

        // Register a mock system RecognitionService in Robolectric PackageManager
        val shadowPm = Shadows.shadowOf(context.packageManager)
        val serviceComponent = ComponentName("com.google.android.as", "com.google.android.as.FakeRecognitionService")
        shadowPm.addServiceIfNotPresent(serviceComponent)
        shadowPm.addIntentFilterForService(
            serviceComponent,
            IntentFilter(RecognitionService.SERVICE_INTERFACE)
        )

        assertTrue(engine.googleAvailable())
        assertEquals(VoiceDictationEngine.Engine.GOOGLE, engine.resolveEngine("en-US"))
        assertEquals(VoiceDictationEngine.Engine.GOOGLE, engine.resolveEngine("vi-VN"))
        assertEquals(VoiceDictationEngine.Engine.GOOGLE, engine.resolveEngine("ko-KR"))
    }
}
