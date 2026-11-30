package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.ScrollView
import org.iosclone.keyboard.settings.KeyCustomizationActivity
import org.iosclone.keyboard.settings.SettingsActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Opens the real settings screens (Compose) and captures them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsScreenshotTest {
    private fun capture(v: View, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        Shots.save(name, bmp)
        assertTrue(v.width > 0 && v.height > 0)
    }

    @Test fun settingsOpens() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        capture(a.window.decorView, "18_settings")
    }

    @Test fun keyCustomizerOpens() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        org.iosclone.keyboard.theme.AppearanceStore(ctx).save(org.iosclone.keyboard.theme.AppearanceConfig(
            customEnabled = true,
            perKey = mapOf("a" to org.iosclone.keyboard.theme.KeyStyle(tint = 0xFF007AFF.toInt(), tintStrength = 0.7f))))
        val a = Robolectric.buildActivity(KeyCustomizationActivity::class.java).setup().get()
        capture(a.window.decorView, "19_key_customizer")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "xxxhdpi")
class LogoRenderTest {
    /** Renders the adaptive launcher icon (rounded square mask) to docs/logo.png. */
    @Test fun renderLogo() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val path = android.graphics.Path().apply {
            addRoundRect(android.graphics.RectF(0f, 0f, size.toFloat(), size.toFloat()), size * 0.225f, size * 0.225f, android.graphics.Path.Direction.CW)
        }
        c.clipPath(path)
        // adaptive icons crop 18dp of 108 on each side
        val inset = (size * 18f / 72f).toInt()
        for (id in listOf(org.iosclone.keyboard.R.drawable.ic_launcher_background, org.iosclone.keyboard.R.drawable.ic_launcher_foreground)) {
            val dr = androidx.core.content.ContextCompat.getDrawable(ctx, id)!!
            dr.setBounds(-inset, -inset, size + inset, size + inset)
            dr.draw(c)
        }
        val out = java.io.File(Shots.dir.parentFile, "logo.png")
        java.io.FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.length() > 0)
    }
}
