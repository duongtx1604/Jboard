package com.jboard.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import com.jboard.keyboard.i18n.I18n
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.SettingsActivity
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** App Language: every language is complete, and the real Settings screen shows no English. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h5200dp-xxhdpi")
class AppLanguageTest {
    private val ctx = org.robolectric.RuntimeEnvironment.getApplication()

    @After fun back() { KeyboardPreferences(ctx).appLanguage = "system"; I18n.load(ctx, "en"); I18n.recordMissing = false; I18n.missing.clear() }

    /** Text that is the same in every language (names, brands, units). */
    private val sameEverywhere = Regex("""^(v?[\d.]+.*|iOS Keyboard|Gemini|Vosk|GitHub|Google|OK|Auto|ABC|Liquid Glass|Apache 2\.0|.*\d+%|.*\d+dp|[A-Z]{2,}|Emoji|jboard\.kapydo\.me)$""")

    private fun openSettings(code: String): List<String> {
        KeyboardPreferences(ctx).appLanguage = code
        I18n.missing.clear(); I18n.recordMissing = true
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val a = controller.get()
        repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) }
        System.getProperty("showcase.dir")?.let { dir ->
            val v = a.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
            java.io.File(dir).mkdirs()
            java.io.FileOutputStream(java.io.File(dir, "settings_$code.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        I18n.recordMissing = false
        controller.pause().stop().destroy()
        // Language names in the App Language list and keyboard names are meant to stay as they are.
        val names = I18n.LANGUAGES.map { it.second }.toSet() +
            com.jboard.keyboard.layout.LanguageLayout.entries.map { it.localName } +
            com.jboard.keyboard.translate.TranslateLanguages.codes.map { com.jboard.keyboard.translate.TranslateLanguages.name(it) }
        return I18n.missing.filter { m -> m !in names && names.none { m.startsWith(it) } && !sameEverywhere.matches(m) &&
            !m.contains("Robolectric") && !m.endsWith(".json") }.sorted()
    }

    @Test fun everyLanguageHasEveryString() {
        val keys = ctx.assets.open("i18n/keys.txt").bufferedReader().readLines().filter { it.isNotEmpty() }.map { it.replace("\\n", "\n") }
        for ((code, _) in I18n.LANGUAGES.drop(1)) {
            val o = JSONObject(ctx.assets.open("i18n/$code.json").bufferedReader().readText())
            val missing = keys.filter { !o.has(it) }
            assertTrue("$code is missing ${missing.size}: ${missing.take(5)}", missing.isEmpty())
            for (k in keys) {
                val v = o.getString(k)
                assertEquals("$code: placeholders in '$k'", Regex("""\{\d\}""").findAll(k).map { it.value }.sorted().toList(),
                    Regex("""\{\d\}""").findAll(v).map { it.value }.sorted().toList())
            }
        }
    }

    @Test fun settingsShowNoEnglishInAnyLanguage() {
        val report = StringBuilder()
        for ((code, _) in I18n.LANGUAGES.drop(1)) {
            val left = openSettings(code)
            if (left.isNotEmpty()) report.append("$code: ").append(left.joinToString(" | ")).append("\n")
        }
        assertTrue("English left on Settings:\n$report", report.isEmpty())
    }
}
