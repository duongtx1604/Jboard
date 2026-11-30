package org.iosclone.keyboard.theme

import android.content.Context
import android.content.res.Configuration

class KeyboardTheme(private val context: Context) {

    private val store = AppearanceStore(context)

    /** Stock light/dark palette for [mode], without user customisation. */
    fun resolveBase(mode: ThemeMode): ThemeColors = when (mode) {
        ThemeMode.LIGHT -> ThemeColors.Light
        ThemeMode.DARK -> ThemeColors.Dark
        ThemeMode.SYSTEM -> {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            if (night == Configuration.UI_MODE_NIGHT_YES) ThemeColors.Dark else ThemeColors.Light
        }
    }

    /** Final palette: stock iOS colours with the user's theme/tint applied (if enabled). */
    fun resolveTheme(mode: ThemeMode): ThemeColors = ThemeEngine.apply(resolveBase(mode), store.load())

    fun appearance(): AppearanceConfig = store.load()
}
