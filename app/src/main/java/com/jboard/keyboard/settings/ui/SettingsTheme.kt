package com.jboard.keyboard.settings.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val IOSGreen = Color(0xFF34C759)
/**
 * The app's accent: graphite, not blue (Frosted Glass look: neutral greys and glass).
 * Kept under the old names so every screen follows: near-black in light mode, soft
 * white in dark mode.
 */
val IOSBlue = Color(0xFF1C1C1E)
val IOSBlueDark = Color(0xFFF2F2F7)

/** Accent for the current mode (text buttons, checkmarks, selection rings, sliders). */
fun glassAccent(dark: Boolean): Color = if (dark) IOSBlueDark else IOSBlue

/** Foreground label/icon color with high contrast on [glassAccent]. */
fun glassOnAccent(dark: Boolean): Color = if (dark) Color(0xFF1C1C1E) else Color.White

/** Frosted Glass surfaces: frosted card fill, its bright top edge, and the capsule button fill. */
fun glassCard(dark: Boolean): Color = if (dark) Color(0xB81C1C1E) else Color(0xC7FFFFFF)
fun glassEdge(dark: Boolean): Color = if (dark) Color(0x1FFFFFFF) else Color(0xE6FFFFFF)
fun glassCapsule(dark: Boolean): Color = if (dark) Color(0x3D787880) else Color(0x1F787880)

val IOSLightBackground = Color(0xFFF2F2F7)
val IOSLightCardBackground = Color(0xFFFFFFFF)
val IOSLightSeparator = Color(0xFFC6C6C8)
val IOSLightText = Color(0xFF000000)
val IOSLightTextSecondary = Color(0xFF8E8E93)

val IOSDarkBackground = Color(0xFF000000)
val IOSDarkCardBackground = Color(0xFF1C1C1E)
val IOSDarkSeparator = Color(0xFF38383A)
val IOSDarkText = Color(0xFFFFFFFF)
val IOSDarkTextSecondary = Color(0xFF8E8E93)

private val LightColorScheme = lightColorScheme(
    primary = IOSBlue,
    background = IOSLightBackground,
    surface = IOSLightCardBackground,
    onPrimary = Color.White,
    onBackground = IOSLightText,
    onSurface = IOSLightText
)

private val DarkColorScheme = darkColorScheme(
    primary = IOSBlueDark,
    background = IOSDarkBackground,
    surface = IOSDarkCardBackground,
    onPrimary = Color(0xFF1C1C1E),
    onBackground = IOSDarkText,
    onSurface = IOSDarkText
)

@Composable
fun IOSSettingsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
