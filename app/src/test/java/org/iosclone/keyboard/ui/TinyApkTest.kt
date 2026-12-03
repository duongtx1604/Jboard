package org.iosclone.keyboard.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.iosclone.keyboard.emoji.ZFontAutomator
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.FirstRun
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.Packs
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme
import org.iosclone.keyboard.settings.ui.SetupChoice
import org.iosclone.keyboard.settings.ui.SetupSheet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

/**
 * 1.6.0 tiny APK: optional parts are downloads (checked by SHA-256), new installs get the
 * setup card, updates from 1.5.x get back what they had, and the zFont flow is fixed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class TinyApkTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val repoPacks = System.getProperty("packs.dir")!!
    private val fetched = ArrayList<String>()

    @Before fun noPacksYet() {
        ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        // Like a fresh phone: nothing downloaded, packs come from the "network" (the repo files).
        System.clearProperty("packs.dir")
        File(ctx.filesDir, "packs").deleteRecursively()
        Packs.fetchForTest = { path -> fetched += path; File(repoPacks, path).takeIf { it.isFile }?.readBytes() }
        org.iosclone.keyboard.emoji.EmojiTextView.reset()
    }

    @After fun restore() {
        System.setProperty("packs.dir", repoPacks)
        Packs.fetchForTest = null
        org.iosclone.keyboard.emoji.EmojiTextView.reset()
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
    }

    private fun idle(ms: Long = 50) = Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))
    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!cond() && System.currentTimeMillis() < end) { Thread.sleep(20); idle() }
        assertTrue(what, cond())
    }

    @Test fun apkHasNoOptionalFiles() {
        val assets = ctx.assets.list("dictionaries")!!.toList()
        assertTrue("only English is built in: $assets", assets.all { it.startsWith("en_") })
        assertTrue(ctx.assets.list("fonts").isNullOrEmpty())
        assertFalse(Packs.isAvailable(ctx, Packs.EMOJI_FONT))
        assertTrue(Packs.isPack(ctx, "dictionaries/de_words.txt"))
    }

    @Test fun downloadIsCheckedBySha256() {
        Packs.fetchForTest = { "not the real file".toByteArray() }
        assertFalse(Packs.downloadNow(ctx, "dictionaries/de_words.txt"))
        assertNull(Packs.file(ctx, "dictionaries/de_words.txt"))
        Packs.fetchForTest = { p -> File(repoPacks, p).readBytes() }
        assertTrue(Packs.downloadNow(ctx, "dictionaries/de_words.txt"))
        assertNotNull(Packs.file(ctx, "dictionaries/de_words.txt"))
    }

    @Test fun keyboardLanguageDownloadsItsWordList_thenAutocorrects() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.SPANISH); activeLanguage = LanguageLayout.SPANISH }
        h.service.onModeChange(KeyboardMode.LOWERCASE)
        waitFor("Spanish list downloaded") { Packs.file(ctx, "dictionaries/es_words.txt") != null }
        waitFor("Spanish dictionary loaded") { h.service.dictionaryReadyForTest() }
        h.settle()
        h.tapType("gracias "); h.idle(200)
        assertEquals("gracias ", h.text.lowercase())
        assertTrue("es_words fetched", "dictionaries/es_words.txt" in fetched)
    }

    @Test fun freshInstall_setupCardDecides() {
        val prefs = KeyboardPreferences(ctx)
        assertEquals(FirstRun.FRESH, FirstRun.decide(ctx, prefs))
        assertTrue(FirstRun.needsSetup(prefs))
        prefs.enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.QWERTZ)
        var result: Boolean? = null
        FirstRun.applySetup(ctx, prefs, iosEmoji = true, wordLists = true, translate = false) { result = it }
        waitFor("setup downloads finished") { result != null }
        assertEquals(true, result)
        assertNotNull(Packs.file(ctx, Packs.EMOJI_FONT))
        assertNotNull(Packs.file(ctx, "dictionaries/de_words.txt"))
        assertFalse(FirstRun.needsSetup(prefs))
        // Skip downloads nothing.
        ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        File(ctx.filesDir, "packs").deleteRecursively(); fetched.clear()
        val p2 = KeyboardPreferences(ctx); FirstRun.decide(ctx, p2)
        FirstRun.applySetup(ctx, p2, iosEmoji = false, wordLists = false, translate = false)
        idle(200)
        assertTrue(fetched.isEmpty())
        assertFalse(p2.iosEmojiFont)
    }

    @Test fun updateFrom158_keepsSetup_noCard_wordListsComeBack() {
        val prefs = KeyboardPreferences(ctx)
        // A 1.5.8 install: settings exist already.
        prefs.enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.AZERTY)
        prefs.soundEnabled = false
        assertEquals(FirstRun.UPGRADE, FirstRun.decide(ctx, prefs))
        assertFalse(FirstRun.needsSetup(prefs))
        FirstRun.restoreAfterUpdate(ctx, prefs)
        waitFor("French list restored") { Packs.file(ctx, "dictionaries/fr_words.txt") != null }
        assertFalse("settings untouched", prefs.soundEnabled)
        assertTrue("iOS emoji stays on", prefs.iosEmojiFont)
    }

    @Test fun setupCard_tapsAndAnswers() {
        var answer: List<Boolean>? = null
        compose.setContent {
            IOSSettingsTheme {
                SetupSheet(listOf(SetupChoice("iOS Emoji", "22 MB", true), SetupChoice("Autocorrect for Your Languages", "1 MB", true),
                    SetupChoice("Translate", "later", false)), onContinue = { answer = it }, onSkip = { answer = emptyList() })
            }
        }
        compose.onNodeWithText("Set Up iOS Keyboard").assertExists()
        compose.onNodeWithText("Translate").performClick()
        compose.onNodeWithText("iOS Emoji").performClick()
        compose.onNodeWithText("Continue").performClick()
        compose.waitForIdle()
        assertEquals(listOf(false, true, true), answer)
    }

    @Test fun zFont_rightPackage_andFlow() {
        assertEquals("com.htetznaing.zfont2", ZFontAutomator.ZFONT_PACKAGE)
        assertEquals(ZFontAutomator.ApplyResult.NEEDS_FONT, ZFontAutomator.apply(ctx))
        assertTrue(Packs.downloadNow(ctx, Packs.EMOJI_FONT))
        assertEquals(ZFontAutomator.ApplyResult.NEEDS_ZFONT, ZFontAutomator.apply(ctx))
        // Same font both sides = "already iOS emoji" (nothing would be changed).
        val ios = android.graphics.Typeface.createFromFile(Packs.file(ctx, Packs.EMOJI_FONT)!!)
        assertEquals(1.0, ZFontAutomator.similarity("😀", ios, ios), 0.0001)
        // zFont installed: the font is handed to it.
        val pm = Shadows.shadowOf(ctx.packageManager)
        pm.installPackage(android.content.pm.PackageInfo().apply { packageName = ZFontAutomator.ZFONT_PACKAGE })
        val r = ZFontAutomator.apply(ctx)
        assertTrue("$r", r == ZFontAutomator.ApplyResult.OPENED_ZFONT || r == ZFontAutomator.ApplyResult.ALREADY_IOS)
    }

    @Test fun settings_iosEmojiToggleDownloadsFont() {
        val prefs = KeyboardPreferences(ctx)
        prefs.iosEmojiFont = false
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
        compose.setContent { IOSSettingsTheme { IOSSettingsScreen(prefs) } }
        compose.waitForIdle()
        compose.onNodeWithText("iOS Emoji in Keyboard").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(prefs.iosEmojiFont)
        waitFor("font downloaded from Settings") { Packs.file(ctx, Packs.EMOJI_FONT) != null }
    }
}
