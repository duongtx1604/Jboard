package com.jboard.keyboard.theme

import android.content.Context
import android.content.res.Configuration

class KeyboardTheme(private val context: Context) {

    private val store = AppearanceStore(context)

    /** Light/dark palette for [mode] (the store theme's, else stock), without user customisation. */
    fun resolveBase(mode: ThemeMode): ThemeColors {
        val dark = when (mode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM ->
                (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        return ThemeLibrary.active(context)?.colors(dark) ?: if (dark) ThemeColors.Dark else ThemeColors.Light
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

    fun appearance(): AppearanceConfig = store.load()
}
