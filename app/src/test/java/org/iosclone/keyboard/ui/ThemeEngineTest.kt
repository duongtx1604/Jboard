package org.iosclone.keyboard.ui

import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.ColorMath
import org.iosclone.keyboard.theme.KeyStyle
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.theme.ThemeEngine
import org.iosclone.keyboard.theme.ThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeEngineTest {
    @Test fun solidStockIsExactlyIos() {
        val cfg = AppearanceConfig(glassBackground = false)
        assertEquals(ThemeColors.Light, ThemeEngine.apply(ThemeColors.Light, cfg))
        assertEquals(ThemeColors.Dark, ThemeEngine.apply(ThemeColors.Dark, cfg))
    }

    @Test fun liquidGlassIsSeeThroughAndTintable() {
        val glass = ThemeEngine.apply(ThemeColors.Light, AppearanceConfig())
        assertTrue(ColorMath.alpha(glass.keyboardBackground) < 0xC0)
        val clearer = ThemeEngine.apply(ThemeColors.Light, AppearanceConfig(glassTransparency = 0.9f))
        assertTrue(ColorMath.alpha(clearer.keyboardBackground) < ColorMath.alpha(glass.keyboardBackground))
        val tinted = ThemeEngine.apply(ThemeColors.Light, AppearanceConfig(glassTint = 0xFFFF2D55.toInt(), glassTintStrength = 0.5f))
        assertTrue(ColorMath.red(tinted.keyboardBackground) > ColorMath.blue(tinted.keyboardBackground))
    }

    @Test fun presetsTintKeysAndKeepTextReadable() {
        for (p in ThemePreset.entries.filter { it != ThemePreset.STOCK && it != ThemePreset.CUSTOM }) {
            for (base in listOf(ThemeColors.Light, ThemeColors.Dark)) {
                val t = ThemeEngine.apply(base, AppearanceConfig(customEnabled = true, preset = p))
                assertNotEquals(base.keyBackground, t.keyBackground)
                val keyLum = ColorMath.luminance(ColorMath.withAlpha(t.keyBackground, 0xFF))
                val txtLum = ColorMath.luminance(t.textPrimary)
                val contrast = (maxOf(keyLum, txtLum) + 0.05) / (minOf(keyLum, txtLum) + 0.05)
                assertTrue("$p contrast $contrast", contrast >= 3.0)
            }
        }
    }

    @Test fun perKeyStylesRoundTrip() {
        val cfg = AppearanceConfig(perKey = mapOf(
            "a" to KeyStyle(tint = 0xFF34C759.toInt(), tintStrength = 0.7f, glass = true),
            "space" to KeyStyle(imagePath = "/data/x.png", hideLabel = true, glass = false)
        ))
        assertEquals(cfg.perKey, AppearanceConfig.parsePerKey(cfg.perKeyJson()))
    }

    @Test fun colourMath() {
        assertEquals(0xFF808080.toInt(), ColorMath.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
        assertEquals(0xFF000000.toInt(), ColorMath.contrastText(0xFFFFFFFF.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), ColorMath.contrastText(0xFF1C1C1E.toInt()))
    }
}
