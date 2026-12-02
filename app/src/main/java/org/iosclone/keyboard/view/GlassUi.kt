package org.iosclone.keyboard.view

import org.iosclone.keyboard.i18n.tr

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.iosclone.keyboard.theme.ColorMath
import org.iosclone.keyboard.theme.ThemeColors

/**
 * Shared building blocks for the in-keyboard pages (clipboard, Writing Tools) so they
 * use the same materials as the keys: white/graphite "pebble" cards on the Liquid Glass
 * panel, small circular glass buttons, SF-like type and iOS inset-grouped lists.
 */
class GlassUi(private val context: Context, var theme: ThemeColors) {
    val d = context.resources.displayMetrics.density
    val semibold: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)

    fun dp(v: Float) = (v * d).toInt()

    /** Solid card in the key colour (always opaque enough to read text on). */
    fun cardColor(): Int = ColorMath.withAlpha(theme.keyBackground, if (theme.isDark) 0xE6 else 0xF7)

    fun pressColor(): Int = theme.selectionFill

    fun rounded(color: Int, radiusDp: Float, strokeColor: Int? = null): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * d
        if (strokeColor != null) setStroke(maxOf(1, (0.7f * d).toInt()), strokeColor)
    }

    /** Card background with an iOS-style pressed highlight. */
    fun card(radiusDp: Float = 16f, color: Int = cardColor()): Drawable =
        RippleDrawable(ColorStateList.valueOf(pressColor()), rounded(color, radiusDp, hairline()), rounded(0xFFFFFFFF.toInt(), radiusDp))

    fun hairline(): Int = if (theme.isDark) 0x1FFFFFFF else 0x0F000000

    fun icon(name: String): Drawable? {
        val id = context.resources.getIdentifier(name, "drawable", context.packageName)
        return if (id != 0) ContextCompat.getDrawable(context, id)?.mutate() else null
    }

    fun text(value: String, sizeSp: Float, color: Int = theme.textPrimary, bold: Boolean = false) = TextView(context).apply {
        text = tr(value)
        textSize = sizeSp
        typeface = if (bold) semibold else regular
        setTextColor(color)
        includeFontPadding = false
    }

    /** 34dp round glass button with an icon (close, trash …). */
    fun circleButton(iconName: String, description: String, tint: Int = theme.textPrimary, onClick: () -> Unit) =
        ImageView(context).apply {
            setImageDrawable(icon(iconName))
            setColorFilter(tint)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val p = dp(8f); setPadding(p, p, p, p)
            background = RippleDrawable(ColorStateList.valueOf(pressColor()),
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(cardColor()) }, null)
            contentDescription = description
            layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f)).apply { marginStart = dp(8f) }
            setOnClickListener { onClick() }
        }

    /** Capsule button; [filled] uses the accent colour like iOS primary actions. */
    fun pill(label: String, iconName: String? = null, filled: Boolean = false, onClick: () -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        val fg = if (filled) theme.returnKeyText else theme.textPrimary
        setPadding(dp(16f), 0, dp(16f), 0)
        background = RippleDrawable(ColorStateList.valueOf(pressColor()),
            rounded(if (filled) theme.accentBlue else cardColor(), 20f, if (filled) null else hairline()), null)
        if (iconName != null) addView(ImageView(context).apply {
            setImageDrawable(icon(iconName)); setColorFilter(fg)
            layoutParams = LinearLayout.LayoutParams(dp(17f), dp(17f)).apply { marginEnd = dp(6f) }
        })
        addView(text(label, 15f, fg, bold = true)) // (text() translates)
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Small gray section caption ("PINNED", "RECENT"). */
    fun caption(value: String) = text(value.uppercase(), 12.5f, theme.textSecondary, bold = true).apply {
        letterSpacing = 0.04f
        setPadding(dp(18f), dp(10f), dp(18f), dp(6f))
    }

    fun separator(insetStartDp: Float) = View(context).apply {
        setBackgroundColor(theme.separator)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(1, (0.6f * d).toInt())).apply {
            marginStart = dp(insetStartDp)
        }
    }

    /** Tinted rounded square holding an icon (leading glyph of list rows / tiles). */
    fun badge(iconName: String, tint: Int, sizeDp: Float = 30f) = ImageView(context).apply {
        setImageDrawable(icon(iconName))
        setColorFilter(tint)
        val p = dp(sizeDp * 0.2f); setPadding(p, p, p, p)
        background = rounded(ColorMath.withAlpha(tint, if (theme.isDark) 0x40 else 0x24), sizeDp * 0.3f)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }
}
