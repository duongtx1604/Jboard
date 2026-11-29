package org.iosclone.keyboard.theme

import android.graphics.Color

/**
 * iOS keyboard color specification (light & dark), matched to the authentic iOS
 * keyboard materials: light-gray frosted canvas, white pebble keys, cool-gray
 * function keys and a subtle glass rim highlight on every key.
 */
data class ThemeColors(
    val isDark: Boolean,
    val keyboardBackground: Int,
    val keyboardGlassStroke: Int,
    val keyBackground: Int,
    val keyBackgroundPressed: Int,
    val keyShadow: Int,
    val modifierKeyBackground: Int,
    val modifierKeyBackgroundPressed: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val accentBlue: Int,
    val returnKeyBlue: Int,
    val returnKeyText: Int,
    val suggestionStripBackground: Int,
    val suggestionStripText: Int,
    val suggestionAutocorrectBackground: Int,
    val popupBackground: Int,
    val popupShadow: Int,
    val gestureTrailColor: Int,
    val trackpadHighlightColor: Int
) {
    companion object {
        // Authentic iOS keyboard (Light Mode): light-gray frosted canvas so the white
        // pebble keys stand out, cool-gray function keys, subtle glass edge highlight.
        val Light = ThemeColors(
            isDark = false,
            keyboardBackground = Color.parseColor("#F2D4D8DF"),      // Frosted light-gray canvas (iOS #D1D4DB family)
            keyboardGlassStroke = Color.parseColor("#59FFFFFF"),    // Luminous glass rim highlight on keys
            keyBackground = Color.parseColor("#F6FFFFFF"),          // Bright rounded white glass pebble
            keyBackgroundPressed = Color.parseColor("#D4CFD4DC"),
            keyShadow = Color.parseColor("#26000000"),              // Soft ambient drop shadow
            modifierKeyBackground = Color.parseColor("#E0A9AFBA"),  // iOS cool-gray function key
            modifierKeyBackgroundPressed = Color.parseColor("#F5FFFFFF"),
            textPrimary = Color.parseColor("#1C1C1E"),               // Crisp dark charcoal iOS typography
            textSecondary = Color.parseColor("#8E8E93"),
            accentBlue = Color.parseColor("#007AFF"),
            returnKeyBlue = Color.parseColor("#007AFF"),
            returnKeyText = Color.parseColor("#FFFFFF"),
            suggestionStripBackground = Color.parseColor("#00000000"),
            suggestionStripText = Color.parseColor("#1C1C1E"),
            suggestionAutocorrectBackground = Color.parseColor("#33000000"),
            popupBackground = Color.parseColor("#F5FFFFFF"),
            popupShadow = Color.parseColor("#40000000"),
            gestureTrailColor = Color.parseColor("#66007AFF"),
            trackpadHighlightColor = Color.parseColor("#33007AFF")
        )

        // Authentic iOS keyboard (Dark Mode): deep charcoal canvas, luminous slate keys.
        val Dark = ThemeColors(
            isDark = true,
            keyboardBackground = Color.parseColor("#F516171A"),      // Deep charcoal canvas
            keyboardGlassStroke = Color.parseColor("#14FFFFFF"),    // Faint glass rim on keys
            keyBackground = Color.parseColor("#99515558"),          // Luminous slate glass pebble
            keyBackgroundPressed = Color.parseColor("#CC63666B"),
            keyShadow = Color.parseColor("#4D000000"),              // Dark depth shadow
            modifierKeyBackground = Color.parseColor("#993A3B41"), // Deep functional glass
            modifierKeyBackgroundPressed = Color.parseColor("#99515558"),
            textPrimary = Color.parseColor("#FFFFFF"),              // Pure luminous white font
            textSecondary = Color.parseColor("#8E8E93"),
            accentBlue = Color.parseColor("#0A84FF"),
            returnKeyBlue = Color.parseColor("#0A84FF"),
            returnKeyText = Color.parseColor("#FFFFFF"),
            suggestionStripBackground = Color.parseColor("#00000000"),
            suggestionStripText = Color.parseColor("#FFFFFF"),
            suggestionAutocorrectBackground = Color.parseColor("#33FFFFFF"),
            popupBackground = Color.parseColor("#E0242428"),
            popupShadow = Color.parseColor("#80000000"),
            gestureTrailColor = Color.parseColor("#660A84FF"),
            trackpadHighlightColor = Color.parseColor("#440A84FF")
        )
    }
}
