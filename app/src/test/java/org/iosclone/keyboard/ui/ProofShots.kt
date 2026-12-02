package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.settings.KeyCustomizationActivity
import org.iosclone.keyboard.settings.SettingsActivity
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Screenshots of the real keyboard service and settings screens for the 1.5.6 features.
 * Only runs with -Dshowcase.dir=/path.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class ProofShots {
    private val dir: File? get() = System.getProperty("showcase.dir")?.let { File(it).apply { mkdirs() } }

    @After fun english() {
        org.iosclone.keyboard.i18n.I18n.load(org.robolectric.RuntimeEnvironment.getApplication(), "en")
    }

    private fun save(name: String, v: View, bg: Int = Color.rgb(198, 204, 214)) {
        shadowOf(Looper.getMainLooper()).idle()
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(bg); v.draw(this) }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun clearPrefs() = org.robolectric.RuntimeEnvironment.getApplication()
        .getSharedPreferences("ios_keyboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()

    private fun keyboard(name: String, mode: KeyboardMode = KeyboardMode.LOWERCASE, configure: org.iosclone.keyboard.settings.KeyboardPreferences.() -> Unit) {
        clearPrefs()
        val h = TypingHarness(configure = configure)
        h.service.onModeChange(mode); h.settle()
        save(name, h.root)
    }

    @Test fun keyboards() {
        assumeTrue(dir != null)
        keyboard("proof_remapped_keys") { keyRemap = mapOf("q" to "@", "w" to "#", "z" to "😀") }
        keyboard("proof_your_symbols_row", KeyboardMode.SYMBOL) { customSymbols = "→✓°©§∞≈😀👍🔥" }
        keyboard("proof_floating") { floatingKeyboard = true; floatingWidthPercent = 75; floatingBottomDp = 40; floatingX = 0.3f }
        keyboard("proof_space_below_none") { keysBelowKeyboard = false; spaceBelowPercent = 0 }
        keyboard("proof_space_below_normal") { keysBelowKeyboard = false; spaceBelowPercent = 100 }
        keyboard("proof_small_keyboard") { keyboardWidthPercent = 60; keyboardHeightFactor = 0.8f }
    }

    @Test fun keyboardFollowsAppLanguage() {
        assumeTrue(dir != null)
        for (code in listOf("ru", "de", "ar", "hi")) {
            clearPrefs()
            val h = TypingHarness { appLanguage = code; followAppLanguage(code) }
            h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
            save("proof_app_language_${code}_keyboard", h.root)
        }
    }

    @Test fun aiServiceSettings() {
        assumeTrue(dir != null)
        org.robolectric.RuntimeEnvironment.setQualifiers("w393dp-h5200dp-xxhdpi")
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        org.iosclone.keyboard.settings.KeyboardPreferences(ctx).apply {
            aiProvider = "custom"; aiPreset = "ollama"; customAiBaseUrl = "http://192.168.1.20:11434/v1"; customAiModel = "llama3.2"
            customSymbols = "→✓°©"; keyRemap = mapOf("q" to "@")
        }
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) }
        save("proof_settings_full", a.window.decorView, Color.WHITE)
    }

    @Test fun keyCustomizer() {
        assumeTrue(dir != null)
        org.robolectric.RuntimeEnvironment.setQualifiers("w393dp-h1500dp-xxhdpi")
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        org.iosclone.keyboard.settings.KeyboardPreferences(ctx).apply { keyRemap = mapOf("a" to "@"); customLongPress = mapOf("a" to "€£") }
        val a = Robolectric.buildActivity(KeyCustomizationActivity::class.java).setup().get()
        repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) }
        save("proof_key_customizer", a.window.decorView, Color.WHITE)
    }
}
