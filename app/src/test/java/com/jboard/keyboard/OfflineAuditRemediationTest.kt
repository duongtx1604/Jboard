package com.jboard.keyboard

import android.content.Context
import android.os.Looper
import com.jboard.keyboard.settings.BackupPrefPolicy
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.Packs
import com.jboard.keyboard.ui.TypingHarness
import com.jboard.keyboard.view.JboardKeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * Regression guards for the 2026-12 audit remediation: the app is genuinely offline, backups
 * restore only known settings, Translate is never offered without an engine, swipes stay bounded.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OfflineAuditRemediationTest {

    private val mainSrc = File("src/main/java")

    // ------------------------------------------------------------------ 100% offline

    @Test fun noNetworkCodeInTheApp() {
        assertTrue("run from the app module", mainSrc.isDirectory)
        val banned = listOf(
            "HttpURLConnection", "HttpsURLConnection", "openConnection(", "java.net.URL", "java.net.Socket",
            "okhttp3", "ConnectivityManager", "PackageInstaller", "generativelanguage.googleapis.com", "api.github.com"
        )
        val hits = mainSrc.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
            val text = f.readText()
            banned.filter { it in text }.map { "${f.relativeTo(mainSrc)}: $it" }
        }.toList()
        assertTrue("network code found:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test fun missingPackIsNeverFetchedFromTheNetwork() {
        val ctx = RuntimeEnvironment.getApplication()
        Packs.fetchForTest = null
        // Unit tests normally serve packs from the repo's packs/ folder; act like a real phone.
        val devDir = System.clearProperty("packs.dir")
        try {
            val path = Packs.index(ctx).keys.first { it.startsWith("dictionaries/") }
            Packs.delete(ctx, path)
            assertFalse("offline build has nothing to download from", Packs.downloadNow(ctx, path))
            var result: Boolean? = null
            Packs.download(ctx, path) { result = it }
            repeat(40) { if (result == null) { Thread.sleep(25); shadowOf(Looper.getMainLooper()).idle() } }
            assertEquals(false, result)
        } finally {
            if (devDir != null) System.setProperty("packs.dir", devDir)
        }
    }

    // ------------------------------------------------------------------ backup allowlist

    @Test fun backupPolicyAllowsUserSettingsOnly() {
        assertTrue(BackupPrefPolicy.isRestorable("theme_mode"))
        assertTrue(BackupPrefPolicy.isRestorable("layout_rows_QWERTY"))
        assertTrue(BackupPrefPolicy.isRestorable("custom_page_numbers"))
        assertFalse(BackupPrefPolicy.isRestorable("layout_rows_"))
        assertFalse(BackupPrefPolicy.isRestorable("gemini_api_key"))
        assertFalse(BackupPrefPolicy.isRestorable("custom_ai_key"))
        assertFalse(BackupPrefPolicy.isRestorable("auto_update_enabled"))
        assertFalse(BackupPrefPolicy.isRestorable("full_backup_restored_at"))
        assertFalse(BackupPrefPolicy.isRestorable("personal_ngrams_reload_at"))
        assertFalse(BackupPrefPolicy.isRestorable("some_unknown_flag"))
        assertFalse(BackupPrefPolicy.isRestorable("theme_mode\u0000"))
        assertFalse(BackupPrefPolicy.isRestorable("../theme_mode"))
    }

    /** Every key the settings code reads must be either restorable or explicitly denied (no silent drift). */
    @Test fun backupAllowlistCoversEveryPreferenceKey() {
        val sources = listOf(
            "com/jboard/keyboard/settings/KeyboardPreferences.kt",
            "com/jboard/keyboard/theme/KeyboardAppearance.kt",
            "com/jboard/keyboard/i18n/I18n.kt"
        ).map { File(mainSrc, it).readText() }
        val accessor = Regex("""prefs\.(?:edit\(\)\s*\.)?(?:get|put)(?:Boolean|Int|Long|Float|String|StringSet)\("([A-Za-z0-9_.]+)"[,)]""")
        val keys = sources.flatMap { src -> accessor.findAll(src).map { it.groupValues[1] }.toList() }.toSet()
        assertTrue("found the preference keys", keys.size > 100)
        val unclassified = keys.filter { !BackupPrefPolicy.isRestorable(it) && it !in BackupPrefPolicy.DENIED_KEYS }
        assertTrue("add these to BackupPrefPolicy.ALLOWED_KEYS or DENIED_KEYS: $unclassified", unclassified.isEmpty())
    }

    // ------------------------------------------------------------------ Translate / swipes

    @Test fun translateIsNeverOfferedWithoutAnEngine() {
        val h = TypingHarness { translationEnabled = true; translateKey = true }
        assertFalse(h.service.translator.isAvailable)
        h.service.startTranslate(); h.settle()
        assertFalse("no Translate mode without an engine", h.service.translateActiveForTest())
    }

    @Test fun longSwipeStaysBoundedAndKeepsItsEnd() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = JboardKeyboardView(ctx)
        val total = JboardKeyboardView.MAX_GLIDE_POINTS * 3 + 17
        for (i in 0 until total) view.addGlidePointForTest(i.toFloat(), 0f)
        val pts = view.glidePointsForTest()
        assertTrue("bounded: ${pts.size}", pts.size <= JboardKeyboardView.MAX_GLIDE_POINTS)
        assertEquals(0f, pts.first().x)
        assertEquals("end of the swipe kept", (total - 1).toFloat(), pts.last().x)
        assertTrue("still in order", pts.zipWithNext().all { (a, b) -> a.x < b.x })
    }

    @Test fun legacyApiKeysAreWipedWhenPreferencesOpen() {
        val ctx = RuntimeEnvironment.getApplication()
        val raw = ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        raw.edit().putString("gemini_api_key", "AIzaOLD").putString("custom_ai_key", "sk-OLD").commit()
        KeyboardPreferences(ctx)
        assertFalse(raw.contains("gemini_api_key"))
        assertFalse(raw.contains("custom_ai_key"))
    }
}
