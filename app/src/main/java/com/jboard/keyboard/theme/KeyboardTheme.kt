package com.jboard.keyboard.theme

import android.content.Context
import android.content.res.Configuration

class KeyboardTheme(private val context: Context) {

    private val store = AppearanceStore(context)

    /** Light/dark palette for [mode] (the colour set's or keyboard type's, else stock), without user customisation. */
    fun resolveBase(mode: ThemeMode): ThemeColors {
        val dark = when (mode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM ->
                (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        return ColorSets.active(context)?.colors(dark) ?: ThemeLibrary.active(context)?.colors(dark) ?: if (dark) ThemeColors.Dark else ThemeColors.Light
    }

    /** Final palette: stock iOS colours with the user's theme/tint applied (if enabled). */
    fun resolveTheme(mode: ThemeMode): ThemeColors {
        val cfg = store.load()
        return ThemeEngine.finish(ThemeEngine.apply(resolveBase(mode), cfg), cfg, com.jboard.keyboard.settings.KeyboardPreferences(context).blueAccents)
    }

    companion object {
        /** Classic iOS blue for the action key, Translate, Writing Tools, carets and the swipe trail. */
        fun withBlueAccents(t: ThemeColors): ThemeColors {
            val blue = if (t.isDark) 0xFF0A84FF.toInt() else 0xFF007AFF.toInt()
            return t.copy(accentBlue = blue, returnKeyBlue = blue, returnKeyText = 0xFFFFFFFF.toInt(),
                gestureTrailColor = ColorMath.withAlpha(blue, 0x88))
        }
    }

    /** The appearance the keyboard draws with. A colour set decides itself how see-through it is. */
    fun appearance(): AppearanceConfig {
        val raw = store.load()
        if (!ThemeLibrary.isThemed(context)) return raw
        val clear = ColorSets.active(context)?.transparency ?: 0f
        return raw.copy(glassBackground = clear > 0f, glassTransparency = clear, glassTint = 0, glassBlur = true)
    }
}
