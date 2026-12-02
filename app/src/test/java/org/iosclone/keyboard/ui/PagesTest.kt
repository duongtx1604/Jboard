package org.iosclone.keyboard.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.clipboard.ClipboardDatabase
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.iosclone.keyboard.settings.FullBackup
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.AppearanceStore
import org.iosclone.keyboard.theme.KeyStyle
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.view.ClipKind
import org.iosclone.keyboard.view.ClipboardDrawerView
import org.iosclone.keyboard.writingtools.WritingToolsPanelView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Clipboard page, Writing Tools page and the full backup used for key-conflict updates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class PagesTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun texts(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun findClickable(v: View, desc: String): View? {
        if (v.contentDescription == desc && v.isClickable) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findClickable(v.getChildAt(i), desc)?.let { return it }
        return null
    }

    @Test fun clipKinds() {
        assertEquals(ClipKind.LINK, ClipKind.of("https://apple.com/ios"))
        assertEquals(ClipKind.LINK, ClipKind.of("www.example.org/a?b=c"))
        assertEquals(ClipKind.EMAIL, ClipKind.of("john.appleseed@example.com"))
        assertEquals(ClipKind.PHONE, ClipKind.of("+1 (415) 555-0132"))
        assertEquals(ClipKind.CODE, ClipKind.of("482913"))
        assertEquals(ClipKind.NUMBER, ClipKind.of("1,250.00"))
        assertEquals("github.com" to "/qxmcu/repo", ClipKind.splitLink("https://www.github.com/qxmcu/repo/"))
        assertEquals(ClipKind.TEXT, ClipKind.of("See you at 8!"))
        assertEquals(ClipKind.TEXT, ClipKind.of("12"))
    }

    @Test fun clipboardShowsSectionsAndPastes() {
        val db = ClipboardDatabase(ctx)
        db.addClip("hello there")
        db.setPinned(db.addClip("https://apple.com"), true)
        var pasted: String? = null
        val drawer = ClipboardDrawerView(ctx).apply {
            bindHelper(ClipboardManagerHelper(ctx)); applyTheme(ThemeColors.Light)
            onClipSelected = { pasted = it }
        }
        val all = texts(drawer)
        assertTrue(all.containsAll(listOf("Clipboard", "PINNED", "RECENT", "hello there", "apple.com")))
        // Tap the "hello there" row
        fun rowOf(v: View, label: String): View? {
            if (v is ViewGroup && v.isClickable && texts(v).contains(label)) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) rowOf(v.getChildAt(i), label)?.let { return it }
            return null
        }
        rowOf(drawer, "hello there")!!.performClick()
        assertEquals("hello there", pasted)
    }

    @Test fun clipboardEmptyState() {
        ClipboardDatabase(ctx).clearAll()
        val drawer = ClipboardDrawerView(ctx).apply { bindHelper(ClipboardManagerHelper(ctx)); applyTheme(ThemeColors.Dark) }
        assertTrue(texts(drawer).contains("Nothing Copied Yet"))
    }

    @Test fun writingToolsSetupWhenNoKey() {
        KeyboardPreferences(ctx).apply { geminiApiKey = ""; writingToolsSetupDeclined = false }
        val p = WritingToolsPanelView(ctx).apply { applyTheme(ThemeColors.Light); open("some text") }
        assertTrue(texts(p).contains("Set Up Writing Tools"))
    }

    @Test fun writingToolsOfflineProofreadAndReplace() {
        KeyboardPreferences(ctx).apply { geminiApiKey = ""; writingToolsSetupDeclined = true }
        var replaced: String? = null
        val p = WritingToolsPanelView(ctx).apply {
            applyTheme(ThemeColors.Light); open("i has went to the store")
            onReplace = { replaced = it }
        }
        assertTrue(texts(p).containsAll(listOf("Proofread", "Rewrite", "Friendly", "Professional", "Concise", "Summary", "Key Points", "List", "Table")))
        findClickable(p, "Proofread")!!.performClick()
        repeat(30) { if (!texts(p).contains("Replace")) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle() } }
        assertTrue("result shown: ${texts(p)}", texts(p).contains("Replace"))
        fun pill(v: View, label: String): View? {
            if (v is ViewGroup && v.isClickable && texts(v) == listOf(label)) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) pill(v.getChildAt(i), label)?.let { return it }
            return null
        }
        pill(p, "Replace")!!.performClick()
        assertTrue(replaced!!.isNotBlank())
    }

    @Test fun writingToolsDescribeTyping() {
        KeyboardPreferences(ctx).apply { geminiApiKey = ""; writingToolsSetupDeclined = true }
        val p = WritingToolsPanelView(ctx).apply { applyTheme(ThemeColors.Light); open("") }
        p.beginDescribe()
        "make it shorter".forEach { p.appendInstruction(it.toString()) }
        p.deleteInstructionChar(); p.appendInstruction("r")
        assertEquals("make it shorter", p.instruction)
        assertTrue(texts(p).any { it.startsWith("make it shorter") })
    }

    @Test fun fullBackupRoundTrip() {
        val prefs = KeyboardPreferences(ctx)
        prefs.keyboardWidthPercent = 80
        prefs.splitKeyboard = true
        prefs.geminiApiKey = "AIzaSECRET-not-exported-000000000000000"
        val img = File(ctx.filesDir, "key_images").apply { mkdirs() }.let { File(it, "q_1.png") }
        img.writeBytes(byteArrayOf(1, 2, 3))
        AppearanceStore(ctx).save(AppearanceConfig(customEnabled = true, glassTint = 0xFFFF2D55.toInt(),
            perKey = mapOf("q" to KeyStyle(imagePath = img.absolutePath))))
        ClipboardDatabase(ctx).apply { setPinned(addClip("keep me"), true) }
        // Fixes the keyboard learned from you ("nosjjssjtsj" → nothing) travel with the backup.
        ctx.getSharedPreferences("ios_keyboard_learning", Context.MODE_PRIVATE).edit().putString("fixes", "{\"nosjjssjtsj\":\"nothing\"}").commit()

        val json = FullBackup.export(ctx).toString()
        assertTrue(!json.contains("AIzaSECRET"))

        // Simulate a fresh install
        ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("ios_keyboard_learning", Context.MODE_PRIVATE).edit().clear().commit()
        img.delete()
        ClipboardDatabase(ctx).apply { getAllClips().forEach { deleteClip(it.id) } }

        val msg = FullBackup.restore(ctx, json)
        assertTrue(msg, msg.startsWith("Restored"))
        assertEquals(80, prefs.keyboardWidthPercent)
        assertTrue(prefs.splitKeyboard)
        val cfg = AppearanceStore(ctx).load()
        assertEquals(0xFFFF2D55.toInt(), cfg.glassTint)
        val restoredImg = File(cfg.perKey["q"]!!.imagePath!!)
        assertTrue(restoredImg.exists() && restoredImg.readBytes().contentEquals(byteArrayOf(1, 2, 3)))
        assertTrue(ClipboardDatabase(ctx).getAllClips().any { it.text == "keep me" && it.isPinned })
        assertEquals("{\"nosjjssjtsj\":\"nothing\"}", ctx.getSharedPreferences("ios_keyboard_learning", Context.MODE_PRIVATE).getString("fixes", null))
    }
}
