package com.jboard.keyboard.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.settings.CustomFonts
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ShareSetup
import com.jboard.keyboard.settings.ui.JboardSettingsScreen
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.view.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** 1.6.0 custom key fonts: import (checked), pick, keyboard uses it, delete, share. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class CustomFontsTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream("testfonts/$name")!!.readBytes()
    private val gloock get() = res("Gloock-Regular.ttf")

    @Before fun clean() {
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        CustomFonts.dir(ctx).deleteRecursively()
        Motion.fontDir = CustomFonts.dir(ctx)
        com.jboard.keyboard.i18n.I18n.load(ctx, "en")
    }

    private fun width(tf: Typeface) = Paint().apply { typeface = tf; textSize = 40f }.measureText("Wmmm iiii")

    @Test fun importChecksTheFile() {
        val ok = CustomFonts.importBytes(ctx, gloock, "Gloock-Regular.ttf") as CustomFonts.Result.Ok
        assertTrue(ok.font.file.isFile)
        assertTrue(ok.font.name, ok.font.name.startsWith("Gloock"))
        // Same file twice: one copy.
        val again = CustomFonts.importBytes(ctx, gloock, "copy.ttf") as CustomFonts.Result.Ok
        assertEquals(ok.font.id, again.font.id)
        assertEquals(1, CustomFonts.list(ctx).size)
        // Bad files get a reason, nothing is kept.
        fun problem(b: ByteArray) = (CustomFonts.importBytes(ctx, b, "x.ttf") as CustomFonts.Result.Failed).problem
        assertEquals(CustomFonts.Problem.NOT_A_FONT, problem("just some text, not a font".toByteArray()))
        assertEquals(CustomFonts.Problem.NOT_A_FONT, problem(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()) + ByteArray(64)))
        assertEquals(CustomFonts.Problem.NOT_A_FONT, problem(byteArrayOf(0, 1, 0, 0) + ByteArray(500)))   // looks like a font, isn't
        assertEquals(CustomFonts.Problem.NO_LETTERS, problem(res("DigitsOnly-Test.ttf")))
        assertEquals(CustomFonts.Problem.TOO_BIG, problem(byteArrayOf(0, 1, 0, 0) + ByteArray((CustomFonts.MAX_BYTES + 1).toInt())))
        assertEquals(1, CustomFonts.list(ctx).size)
        assertTrue("no half-written files", CustomFonts.dir(ctx).listFiles()!!.none { it.name.endsWith(".part") })
        // Import from a file the user picked (content/file Uri).
        val picked = File(ctx.cacheDir, "My Font.ttf").apply { writeBytes(res("Gloock-Regular.ttf") + ByteArray(10)) }
        val fromUri = CustomFonts.import(ctx, android.net.Uri.fromFile(picked))
        assertTrue("$fromUri", fromUri is CustomFonts.Result.Ok)
    }

    @Test fun keyboardDrawsKeysInTheImportedFont_andFallsBackIfDeleted() {
        val font = (CustomFonts.importBytes(ctx, gloock, "Gloock-Regular.ttf") as CustomFonts.Result.Ok).font
        KeyboardPreferences(ctx).keyFont = font.id
        val h = TypingHarness {}
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val def = Typeface.create("sans-serif", Typeface.NORMAL)
        assertNotEquals("keys use Gloock", width(def), width(Motion.keyTypeface), 0.5f)
        h.tapType("hello "); h.idle(100)
        assertTrue(h.text, h.text.endsWith("hello "))
        // File gone (deleted elsewhere): the default font, no crash.
        font.file.delete()
        Motion.apply("normal", font.id)
        assertEquals(width(def), width(Motion.keyTypeface), 0.5f)
    }

    @Test fun settings_fontSheet_pickAndDelete() {
        val font = (CustomFonts.importBytes(ctx, gloock, "Gloock-Regular.ttf") as CustomFonts.Result.Ok).font
        val prefs = KeyboardPreferences(ctx)
        compose.setContent { IOSSettingsTheme { JboardSettingsScreen(prefs) } }
        compose.waitForIdle()
        // Settings v3 (2.3.0): Key Font lives in the "Fonts, Emoji, Sound & Haptics" studio.
        compose.inTabs("Fonts, Emoji, Sound & Haptics").scrollAndTap(); compose.waitForIdle()
        compose.onNodeWithText("Key Font").scrollAndTap(); compose.waitForIdle()
        compose.onNodeWithTag("font_serif").performScrollTo().performClick(); compose.waitForIdle()
        assertEquals("serif", prefs.keyFont)
        compose.onNodeWithTag("font_${font.id}").performScrollTo().performClick(); compose.waitForIdle()
        assertEquals(font.id, prefs.keyFont)
        compose.onNodeWithTag("fontList").performScrollToNode(hasTestTag("font_${font.id}")); compose.waitForIdle()
        val del = compose.onNodeWithTag("deleteFont_${font.id}")
        del.performClick(); compose.waitForIdle()
        compose.onNodeWithText("The keys go back to the Default font.").assertExists()
        compose.onAllNodesWithText("Delete").onLast().performClick(); compose.waitForIdle()
        assertFalse(font.file.exists())
        assertEquals("system", prefs.keyFont)
        compose.onNodeWithTag("font_${font.id}").assertDoesNotExist()
        // The studio behind has its own Done: tap the one on the sheet on top (last in the tree).
        compose.onAllNodesWithText("Done").onLast().performClick(); compose.waitForIdle()
        compose.onNodeWithText("Default").assertExists()   // the Key Font row
    }

    @Test fun shareLinks_carryTheFont_whenSmallEnough() {
        val font = (CustomFonts.importBytes(ctx, gloock, "Gloock-Regular.ttf") as CustomFonts.Result.Ok).font
        KeyboardPreferences(ctx).keyFont = font.id
        val setup = ShareSetup.parse(ShareSetup.findCode(ShareSetup.exportLink(ctx))!!)!!
        assertTrue(ShareSetup.summarize(setup).font!!.startsWith("Gloock"))
        // Other phone: no fonts yet.
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        CustomFonts.dir(ctx).deleteRecursively()
        ShareSetup.apply(ctx, setup)
        val now = KeyboardPreferences(ctx).keyFont
        assertTrue(now, now.startsWith(CustomFonts.PREFIX))
        assertTrue(CustomFonts.fileFor(ctx, now)!!.readBytes().contentEquals(gloock))

        // A font too big for a link: the link says Default and the sheet says why.
        CustomFonts.dir(ctx).deleteRecursively()
        val big = (CustomFonts.importBytes(ctx, gloock + ByteArray(CustomFonts.MAX_SHARE_BYTES), "Big.ttf") as CustomFonts.Result.Ok).font
        KeyboardPreferences(ctx).keyFont = big.id
        val bigSetup = ShareSetup.exportJson(ctx)
        assertFalse(bigSetup.has("font"))
        assertTrue(ShareSetup.summarize(bigSetup).fontTooBig)
        assertEquals("system", bigSetup.getJSONObject("p").getString("key_font"))
        // A link that names a custom font but carries none (or a fake one): Default.
        val fake = org.json.JSONObject().put("v", 1).put("p", org.json.JSONObject().put("key_font", "custom:evil.ttf"))
            .put("font", org.json.JSONObject().put("name", "evil.ttf").put("data", android.util.Base64.encodeToString("nope".toByteArray(), 0)))
        ShareSetup.apply(ctx, ShareSetup.parse(ShareSetup.encode(fake.toString()))!!)
        assertEquals("system", KeyboardPreferences(ctx).keyFont)
        assertNull(CustomFonts.fileFor(ctx, "custom:evil.ttf"))
    }
}
