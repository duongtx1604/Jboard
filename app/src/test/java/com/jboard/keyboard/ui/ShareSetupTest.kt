package com.jboard.keyboard.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.LayoutPresets
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ShareSetup
import com.jboard.keyboard.settings.ui.JboardSettingsScreen
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.settings.ui.SharedSetupStart
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.AppearanceStore
import com.jboard.keyboard.theme.KeyStyle
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** 1.6.0 share links: the exact look and layout travel; nothing personal does; imports are checked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class ShareSetupTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val sp get() = ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
    private val colemak get() = LayoutPresets.forLanguage(LanguageLayout.QWERTY).first { it.name == "Colemak" }.rows!!

    @Before fun clean() {
        sp.edit().clear().commit()
        File(ctx.filesDir, "key_images").deleteRecursively()
        com.jboard.keyboard.i18n.I18n.load(ctx, "en")
        SharedSetupStart.pendingCode = null
    }

    /** "My phone": a custom look with a key picture, Colemak, a sound pack, and personal things. */
    private fun mySetup(): String {
        val prefs = KeyboardPreferences(ctx)
        val dir = File(ctx.filesDir, "key_images").apply { mkdirs() }
        val pic = File(dir, "space_1.png")
        Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFF2D55.toInt()) }
            .let { b -> pic.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        AppearanceStore(ctx).save(AppearanceConfig(customEnabled = true, keyTint = 0xFF34C759.toInt(), glassTint = 0xFF5856D6.toInt(),
            perKey = mapOf("space" to KeyStyle(imagePath = pic.absolutePath), "a" to KeyStyle(tint = 0xFFFF9500.toInt()))))
        prefs.setCustomLetterRows(LanguageLayout.QWERTY, colemak)
        sp.edit().putString("sound_pack", "typewriter").putBoolean("show_number_row", true)
            .putString("gemini_api_key", "AIzaSECRETKEY123").putString("custom_ai_key", "sk-SECRET")
            .putString("custom_ai_base_url", "http://my.server").putString("recent_emojis", "😀").commit()
        return ShareSetup.exportLink(ctx)
    }

    @Test fun roundTrip_exactLook_noSecrets() {
        val link = mySetup()
        assertTrue(link, link.startsWith("jboard://setup?d=") && link.length < 60_000)
        val setup = ShareSetup.parse(ShareSetup.findCode("Look: $link 👍")!!)!!
        val raw = setup.toString()
        assertFalse("no file paths from my phone", "key_images" in raw || "/files/" in raw)
        for (secret in listOf("SECRETKEY", "sk-SECRET", "my.server", "recent_emojis", "gemini")) assertFalse(secret, secret in raw)

        // "The other phone": nothing of mine, its own AI key.
        sp.edit().clear().putString("gemini_api_key", "AIzaOTHERPHONE").commit()
        File(ctx.filesDir, "key_images").deleteRecursively()
        ShareSetup.apply(ctx, setup)
        val got = AppearanceStore(ctx).load()
        assertTrue(got.customEnabled)
        assertEquals(0xFF34C759.toInt(), got.keyTint)
        assertEquals(0xFF5856D6.toInt(), got.glassTint)
        assertEquals(0xFFFF9500.toInt(), got.perKey["a"]?.tint)
        val img = got.perKey["space"]?.imagePath
        assertNotNull("key picture came along", img)
        assertNotNull(File(img!!).inputStream().use { BitmapFactory.decodeStream(it) })
        assertEquals(colemak, KeyboardPreferences(ctx).customLetterRows(LanguageLayout.QWERTY))
        assertEquals("typewriter", sp.getString("sound_pack", null))
        assertTrue(sp.getBoolean("show_number_row", false))
        // A link never carries a key; a key an old build left behind is wiped (legacy purge), never replaced.
        assertTrue(sp.getString("gemini_api_key", null).let { it == null || it == "AIzaOTHERPHONE" })
        assertNull(sp.getString("custom_ai_base_url", null))

        // And the keyboard on that phone types with it.
        val h = TypingHarness {}
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        assertEquals("qwfpgjluy".map { it.toString() }, h.keyboard.layout!!.rows[1].map { it.label })
    }

    @Test fun hostileLink_onlyAllowedSettingsChecked() {
        sp.edit().putString("gemini_api_key", "AIzaMINE").commit()
        val evil = JSONObject().put("v", 1).put("p", JSONObject()
            .put("gemini_api_key", "AIzaEVIL").put("custom_ai_base_url", "http://evil.example").put("auto_update_enabled", false)
            .put("theme_mode", "DARK").put("sound_volume", "loud").put("haptics_intensity", Double.NaN.toString())
            .put("layout_rows_QWERTY", "aaaa|b|c").put("layout_rows_NOT_A_LANGUAGE", "x")
            .put("key_remap", "{not json").put("appearance_per_key", "{\"a\":{\"image\":\"/data/data/other/secret.png\"}}"))
            .put("img", JSONObject().put("a", android.util.Base64.encodeToString("not a picture".toByteArray(), 0)))
        val setup = ShareSetup.parse(ShareSetup.encode(evil.toString()))!!
        ShareSetup.apply(ctx, setup)
        assertNotEquals("hostile link can't plant a key", "AIzaEVIL", sp.getString("gemini_api_key", null))
        assertNull(sp.getString("custom_ai_base_url", null))
        assertFalse(sp.contains("auto_update_enabled"))
        assertEquals("DARK", sp.getString("theme_mode", null))
        assertFalse("wrong type skipped", sp.contains("sound_volume"))
        assertFalse("broken layout ignored", sp.contains("layout_rows_QWERTY"))
        assertFalse(sp.contains("layout_rows_NOT_A_LANGUAGE"))
        assertFalse("bad JSON skipped", sp.contains("key_remap"))
        assertNull("can't point at files outside the link", AppearanceStore(ctx).load().perKey["a"]?.imagePath)
        // Garbage and compression bombs aren't setups.
        assertNull(ShareSetup.parse("!!!not-base64"))
        assertNull(ShareSetup.parse(ShareSetup.encode(" ".repeat(6_000_000))))
        assertNull(ShareSetup.findCode("no link here"))
    }

    @Test fun schemeAndOversizedCode_rejected() {
        assertEquals("jboard", ShareSetup.SCHEME)
        assertNull(ShareSetup.parse("A".repeat(1_500_001)))
    }

    @Test fun settings_importCard_useThenUndo() {
        val link = mySetup()
        sp.edit().clear().commit()
        File(ctx.filesDir, "key_images").deleteRecursively()
        SharedSetupStart.pendingCode = ShareSetup.findCode(link)
        val prefs = KeyboardPreferences(ctx)
        compose.setContent { IOSSettingsTheme { JboardSettingsScreen(prefs) } }
        compose.waitForIdle()
        compose.onNodeWithText("Use This Setup?").assertExists()
        compose.onNodeWithText("Use Setup").performClick(); compose.waitForIdle()
        assertEquals(colemak, prefs.customLetterRows(LanguageLayout.QWERTY))
        assertTrue(AppearanceStore(ctx).load().customEnabled)
        compose.onNodeWithText("Setup Imported").assertExists()
        compose.onNodeWithText("Undo").performClick(); compose.waitForIdle()
        assertNull("Undo puts my setup back", prefs.customLetterRows(LanguageLayout.QWERTY))
        assertFalse(AppearanceStore(ctx).load().customEnabled)
    }

    @Test fun openingALink_opensTheImportCard() {
        val code = ShareSetup.findCode(mySetup())!!
        val view = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("jboard://setup?d=$code"))
            .setClassName(ctx, "com.jboard.keyboard.settings.SettingsActivity")
        Robolectric.buildActivity(com.jboard.keyboard.settings.SettingsActivity::class.java, view).create()
        assertEquals(code, SharedSetupStart.pendingCode)
        SharedSetupStart.pendingCode = null
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT, "try my keyboard jboard://setup?d=$code thanks")
            .setClassName(ctx, "com.jboard.keyboard.settings.SettingsActivity")
        Robolectric.buildActivity(com.jboard.keyboard.settings.SettingsActivity::class.java, send).create()
        assertEquals(code, SharedSetupStart.pendingCode)
        // The manifest really routes these links to Settings.
        val pm = ctx.packageManager
        val resolved = pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("jboard://setup?d=x")), 0)
        assertTrue(resolved.toString(), resolved.any { it.activityInfo.name.endsWith("SettingsActivity") })
    }

    @Test fun roundTrip_v210_v220_landscapeErgonomicsMenusAndLanguagePrefs() {
        val src = KeyboardPreferences(ctx).apply {
            topSpacingDp = 18
            topCornerRadiusDp = 12
            showTopBar = false
            floatingKeyboard = true
            floatingWidthPercent = 74
            floatingAlphaPercent = 82
            landscapeWidthPercent = 76
            landscapeHorizontalBias = -35
            landscapeBottomSpacingDp = 16
            landscapeTopSpacingDp = 12
            landscapeFloatingWidthPercent = 58
            splitInLandscape = false
            splitGapPercent = 32
            oneHandedMode = OneHandedMode.RIGHT_DOCKED
            oneHandedWidthPercent = 78
            globeMenuItems = listOf("languages", "clipboard", "floating")
            periodMenuItems = listOf("punctuation", "numpad", "undo")
            koHanjaSuggestions = false
            koDoubleTapTense = true
            viInputMethod = KeyboardPreferences.VI_INPUT_VNI
            koLayoutStyle = KeyboardPreferences.KO_LAYOUT_CHEONJIIN
            bilingualEnViEnabled = true
        }

        val shareMsg = ShareSetup.shareText(ctx)
        assertTrue("shareText must refer to Jboard: $shareMsg", shareMsg.contains("My Jboard setup"))
        assertFalse("shareText must not contain stale iOS Keyboard branding: $shareMsg", shareMsg.contains("iOS Keyboard"))

        val code = ShareSetup.findCode(shareMsg)!!
        val setup = ShareSetup.parse(code)!!

        // Clear all preferences to simulate a fresh target device
        sp.edit().clear().commit()
        ShareSetup.apply(ctx, setup)

        val dst = KeyboardPreferences(ctx)
        assertEquals(18, dst.topSpacingDp)
        assertEquals(12, dst.topCornerRadiusDp)
        assertFalse(dst.showTopBar)
        assertTrue(dst.floatingKeyboard)
        assertEquals(74, dst.floatingWidthPercent)
        assertEquals(82, dst.floatingAlphaPercent)
        assertEquals(76, dst.landscapeWidthPercent)
        assertEquals(-35, dst.landscapeHorizontalBias)
        assertEquals(16, dst.landscapeBottomSpacingDp)
        assertEquals(12, dst.landscapeTopSpacingDp)
        assertEquals(58, dst.landscapeFloatingWidthPercent)
        assertFalse(dst.splitInLandscape)
        assertEquals(32, dst.splitGapPercent)
        assertEquals(OneHandedMode.RIGHT_DOCKED, dst.oneHandedMode)
        assertEquals(78, dst.oneHandedWidthPercent)
        assertEquals(listOf("languages", "clipboard", "floating"), dst.globeMenuItems)
        assertEquals(listOf("punctuation", "numpad", "undo"), dst.periodMenuItems)
        assertFalse(dst.koHanjaSuggestions)
        assertTrue(dst.koDoubleTapTense)
        assertEquals(KeyboardPreferences.VI_INPUT_VNI, dst.viInputMethod)
        assertEquals(KeyboardPreferences.KO_LAYOUT_CHEONJIIN, dst.koLayoutStyle)
        assertTrue(dst.bilingualEnViEnabled)
    }
}
