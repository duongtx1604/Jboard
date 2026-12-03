package org.iosclone.keyboard.view

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import org.iosclone.keyboard.theme.ThemeColors

/**
 * The Liquid Glass capsule the word bubbles use (the loupe above the text field and the
 * one in the prediction bar): see-through tinted glass, a bright refracted rim that's
 * strongest on top, a specular highlight, a faint inner shade along the bottom and a soft
 * floating shadow. Fully rounded.
 */
class GlassBubble(private val d: Float) {
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val r2 = RectF()

    fun draw(canvas: Canvas, b: RectF, theme: ThemeColors, floating: Boolean = true) {
        val r = b.height() / 2f
        if (floating) {
            shadow.color = 0
            shadow.setShadowLayer(16f * d, 0f, 5f * d, if (theme.isDark) 0x8C000000.toInt() else 0x33000000)
            canvas.drawRoundRect(b, r, r, shadow)
        }
        // Glass body: see-through, tinted to the theme (the shadow above doesn't show through
        // because the shadow layer is drawn outside the shape only on a transparent paint).
        body.shader = LinearGradient(0f, b.top, 0f, b.bottom,
            // Over the app (floating) it must hide the text behind it; in the bar it can be clearer.
            if (theme.isDark) intArrayOf(if (floating) 0xF53A3A3E.toInt() else 0xD93A3A3E.toInt(), if (floating) 0xF2232326.toInt() else 0xCC232326.toInt())
            else intArrayOf(if (floating) 0xFAFFFFFF.toInt() else 0xE6FFFFFF.toInt(), if (floating) 0xF5F2F2F6.toInt() else 0xD1F2F2F6.toInt()),
            null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(b, r, r, body)
        // Specular sheen over the top half, and a soft light spot near the top-left.
        sheen.shader = LinearGradient(0f, b.top, 0f, b.centerY() + r * 0.2f,
            intArrayOf(if (theme.isDark) 0x33FFFFFF else 0x80FFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        r2.set(b.left + 1.5f * d, b.top + 1.5f * d, b.right - 1.5f * d, b.centerY() + r * 0.2f)
        canvas.drawRoundRect(r2, r - 1.5f * d, r - 1.5f * d, sheen)
        spot.shader = RadialGradient(b.left + b.width() * 0.22f, b.top + b.height() * 0.18f, b.height() * 0.9f,
            intArrayOf(if (theme.isDark) 0x1FFFFFFF else 0x4DFFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(b, r, r, spot)
        // Refracted rim: bright on top, fading at the sides, a little light again at the bottom.
        rim.strokeWidth = 1.2f * d
        rim.shader = LinearGradient(0f, b.top, 0f, b.bottom,
            if (theme.isDark) intArrayOf(0x8CFFFFFF.toInt(), 0x1AFFFFFF, 0x40FFFFFF)
            else intArrayOf(0xFFFFFFFF.toInt(), 0x59FFFFFF, 0xB3FFFFFF.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        r2.set(b); r2.inset(0.6f * d, 0.6f * d)
        canvas.drawRoundRect(r2, r - 0.6f * d, r - 0.6f * d, rim)
        // Thin inner shade along the bottom edge gives the glass its thickness.
        inner.strokeWidth = 1f * d
        inner.shader = LinearGradient(0f, b.centerY(), 0f, b.bottom,
            intArrayOf(0x00000000, if (theme.isDark) 0x66000000 else 0x1F000000), null, Shader.TileMode.CLAMP)
        r2.set(b); r2.inset(1.8f * d, 1.8f * d)
        canvas.drawRoundRect(r2, r - 1.8f * d, r - 1.8f * d, inner)
    }
}
