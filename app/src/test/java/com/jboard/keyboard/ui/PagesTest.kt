package com.jboard.keyboard.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.clipboard.ClipboardManagerHelper
import com.jboard.keyboard.settings.FullBackupManager
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.AppearanceStore
import com.jboard.keyboard.theme.KeyStyle
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.view.ClipKind
import com.jboard.keyboard.view.ClipboardDrawerView
import com.jboard.keyboard.writingtools.WritingToolsPanelView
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

    @Test fun writingToolsOpensStraightToOnDeviceMenu() {
        // 100% offline: no API-key setup page, no network service - the tools are always on-device.
        val p = WritingToolsPanelView(ctx).apply { applyTheme(ThemeColors.Light); open("some text") }
        val shown = texts(p)
        assertTrue(shown.toString(), shown.contains("Proofread"))
        assertTrue(shown.toString(), shown.none { it.contains("Set Up Writing Tools") || it.contains("API key", ignoreCase = true) })
        assertTrue(shown.toString(), shown.any { it.contains("On-device") })
    }

    @Test fun writingToolsOfflineProofreadAndReplace() {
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
        // A key left behind by an older build with the (removed) AI feature must never be exported.
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit()
            .putString("gemini_api_key", "AIzaSECRET-not-exported-000000000000000").commit()
        AppearanceStore(ctx).save(AppearanceConfig(customEnabled = true, glassTint = 0xFFFF2D55.toInt()))
        ClipboardDatabase(ctx).apply { setPinned(addClip("keep me"), true) }

        val json = FullBackupManager.exportToJson(ctx)
        assertTrue(!json.contains("AIzaSECRET"))

        // Simulate a fresh install
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        ClipboardDatabase(ctx).apply { getAllClips().forEach { deleteClip(it.id) } }

        val result = FullBackupManager.importFromJson(ctx, json)
        assertTrue(result.settingsRestored > 0)
        assertEquals(80, prefs.keyboardWidthPercent)
        assertTrue(prefs.splitKeyboard)
        assertEquals(0xFFFF2D55.toInt(), AppearanceStore(ctx).load().glassTint)
        assertTrue(ClipboardDatabase(ctx).getAllClips().any { it.text == "keep me" && it.isPinned })
    }
}
