package com.jboard.keyboard.theme

import android.graphics.Color

/**
 * Colours for one keyboard appearance. [Light] and [Dark] are the stock iOS 26/27
 * keyboard: a frosted Liquid Glass panel with white (light) or graphite (dark)
 * pebble keys. In the new design every key, function keys included, shares the
 * same pebble colour; only the pressed state turns gray.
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
    val trackpadHighlightColor: Int,
    /** Thin specular line along the top edge of the glass panel. */
    val panelHighlight: Int = if (isDark) 0x26FFFFFF else 0xB3FFFFFF.toInt(),
    /** Key colour while the space-bar trackpad is active (labels hidden). */
    val trackpadKey: Int = if (isDark) 0x33FFFFFF else 0x66FFFFFF,
    /** Selected item in the accent bar and menus. */
    val selectionFill: Int = if (isDark) 0x33FFFFFF else 0x1F000000,
    /** Globe / mic icons in the bar under the keys. */
    val bottomIcon: Int = if (isDark) 0xFFE5E5EA.toInt() else 0xFF1C1C1E.toInt(),
    /** Dark disc behind the mic while dictation is running. */
    val dictationActiveFill: Int = if (isDark) 0xFFE5E5EA.toInt() else 0xFF3A3A3C.toInt(),
    val dictationActiveIcon: Int = if (isDark) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt(),
    /** Draw keys with the Liquid Glass sheen + rim (custom themes). */
    val glassKeys: Boolean = false,
    /** Colour of the separators between predictions. */
    val separator: Int = if (isDark) 0x33FFFFFF else 0x24000000,
    /** Store themes: label colour of function keys (0 = same as [textPrimary]). */
    val modifierText: Int = 0,
    /** Store themes: the Shift icon while Shift is on (0 = no change). */
    val shiftActive: Int = 0,
    /** Store themes: the middle suggestion (0 = like the others). */
    val suggestionHighlight: Int = 0,
    /** Store themes: disc behind the tools above the keys. */
    val toolDisc: Int = 0
) {
    companion object {
        val Light = ThemeColors(
            isDark = false,
            keyboardBackground = Color.parseColor("#EDE3E5EA"),     // frosted light glass
            keyboardGlassStroke = Color.parseColor("#00FFFFFF"),
            keyBackground = Color.parseColor("#FFFFFFFF"),          // white pebble
            keyBackgroundPressed = Color.parseColor("#FFD8DADF"),   // pressed key turns gray
            keyShadow = Color.parseColor("#1F000000"),
            modifierKeyBackground = Color.parseColor("#FFFFFFFF"),  // iOS 26: function keys are white too
            modifierKeyBackgroundPressed = Color.parseColor("#FFD8DADF"),
            textPrimary = Color.parseColor("#FF000000"),
            textSecondary = Color.parseColor("#FF8A8A8E"),
            // Graphite accent (Liquid Glass look, no blue): action keys/buttons are near-black.
            accentBlue = Color.parseColor("#FF1C1C1E"),
            returnKeyBlue = Color.parseColor("#FF1C1C1E"),
            returnKeyText = Color.parseColor("#FFFFFFFF"),
            suggestionStripBackground = Color.TRANSPARENT,
            suggestionStripText = Color.parseColor("#FF3A3A3C"),
            suggestionAutocorrectBackground = Color.parseColor("#FFFFFFFF"),
            popupBackground = Color.parseColor("#FFFFFFFF"),
            popupShadow = Color.parseColor("#33000000"),
            gestureTrailColor = Color.parseColor("#661C1C1E"),
            trackpadHighlightColor = Color.parseColor("#00000000")
        )

        val Dark = ThemeColors(
            isDark = true,
            keyboardBackground = Color.parseColor("#F01E1E20"),     // frosted graphite glass
            keyboardGlassStroke = Color.parseColor("#00FFFFFF"),
            keyBackground = Color.parseColor("#FF636366"),
            keyBackgroundPressed = Color.parseColor("#FF8E8E93"),
            keyShadow = Color.parseColor("#40000000"),
            modifierKeyBackground = Color.parseColor("#FF636366"),
            modifierKeyBackgroundPressed = Color.parseColor("#FF8E8E93"),
            textPrimary = Color.parseColor("#FFFFFFFF"),
            textSecondary = Color.parseColor("#FF98989F"),
            // Dark mode: soft-white accent with dark labels on it.
            accentBlue = Color.parseColor("#FFF2F2F7"),
            returnKeyBlue = Color.parseColor("#FFF2F2F7"),
            returnKeyText = Color.parseColor("#FF1C1C1E"),
            suggestionStripBackground = Color.TRANSPARENT,
            suggestionStripText = Color.parseColor("#FFE5E5EA"),
            suggestionAutocorrectBackground = Color.parseColor("#FF636366"),
            popupBackground = Color.parseColor("#FF636366"),
            popupShadow = Color.parseColor("#66000000"),
            gestureTrailColor = Color.parseColor("#66FFFFFF"),
            trackpadHighlightColor = Color.parseColor("#00000000")
        )
    }
}
