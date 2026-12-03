package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import org.iosclone.keyboard.settings.FirstRun
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.SettingsActivity
import org.iosclone.keyboard.settings.ui.BannerAutoplay
import org.iosclone.keyboard.settings.ui.SettingsStart
import org.iosclone.keyboard.settings.ui.SettingsTab
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.6.2 Settings, every tab, dark and light. Writes to marketing/screenshots/v1.6.2 only with
 *   ./gradlew testDebugUnitTest --tests '*V162Shots*' -Dshowcase.dir=$PWD/marketing/screenshots/v1.6.2
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V162Shots {
    private val ctx get() = org.robolectric.RuntimeEnvironment.getApplication()

    @Before fun fresh() {
        ctx.getSharedPreferences("ios_keyboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
        KeyboardPreferences(ctx).setupV160 = FirstRun.FRESH_DONE
        BannerAutoplay.enabled = false
    }
    @After fun done() { BannerAutoplay.enabled = false; SettingsStart.tab = null }

    private fun save(name: String, v: View) {
        repeat(8) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        assertTrue(bmp.width > 0 && bmp.height > 0)
        val dir = System.getProperty("showcase.dir")?.let { File(it).apply { mkdirs() } } ?: return
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun allTabs(suffix: String) {
        for (t in SettingsTab.entries) {
            SettingsStart.tab = t
            val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
            save("settings_${t.name.lowercase()}_$suffix", a.window.decorView)
        }
    }

    @Test @Config(sdk = [34], qualifiers = "w393dp-h852dp-night-xxhdpi") fun dark() = allTabs("dark")
    @Test @Config(sdk = [34], qualifiers = "w393dp-h852dp-notnight-xxhdpi") fun light() = allTabs("light")
}
