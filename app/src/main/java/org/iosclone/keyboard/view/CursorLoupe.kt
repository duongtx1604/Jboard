package org.iosclone.keyboard.view

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import org.iosclone.keyboard.theme.ColorMath
import org.iosclone.keyboard.theme.ThemeColors

/**
 * iOS-style text loupe that floats right above the cursor in the app while the
 * space-bar trackpad is in use: a Liquid Glass capsule showing the text around the
 * insertion point, enlarged, with the caret in the middle.
 *
 * Position comes from the app's CursorAnchorInfo (screen coordinates of the caret).
 * A keyboard cannot read the app's pixels, so the loupe renders the text itself.
 */
class CursorLoupe(private val density: Float) {
    var visible = false
        private set
    private var caretX = 0f
    private var lineTop = 0f
    private var lineHeight = 0f
    private var before = ""
    private var after = ""

    /** Bounds of the capsule after the last draw (for tests). */
    val bounds = RectF()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    private val caret = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()

    /**
     * @param x caret x, @param top / @param height the caret's line, all in the
     * coordinates of the view that draws the loupe.
     */
    fun show(x: Float, top: Float, height: Float, textBefore: String, textAfter: String) {
        visible = true
        caretX = x; lineTop = top; lineHeight = height.coerceAtLeast(14f * density)
        before = textBefore.replace('\n', ' '); after = textAfter.replace('\n', ' ')
    }

    fun hide() { visible = false }

    fun draw(canvas: Canvas, theme: ThemeColors, viewWidth: Float) {
        if (!visible) return
        val d = density
        val w = 176f * d
        val h = (lineHeight * 2.1f).coerceIn(52f * d, 76f * d)
        var left = caretX - w / 2f
        left = left.coerceIn(6f * d, viewWidth - w - 6f * d)
        // Sits just above the line, like the iOS loupe (falls below if there's no room).
        var top = lineTop - h - 10f * d
        if (top < 4f * d) top = lineTop + lineHeight + 10f * d
        bounds.set(left, top, left + w, top + h)
        val r = h / 2f

        // Soft floating shadow (like the iOS loupe), then the frosted Liquid Glass body.
        shadow.color = 0x00000000
        shadow.setShadowLayer(14f * d, 0f, 4f * d, if (theme.isDark) 0x80000000.toInt() else 0x40000000)
        canvas.drawRoundRect(bounds, r, r, shadow)
        fill.color = if (theme.isDark) 0xFF2C2C2E.toInt() else 0xFFF8F8FA.toInt()
        canvas.drawRoundRect(bounds, r, r, fill)
        fill.color = ColorMath.withAlpha(theme.selectionFill, 0x14)
        canvas.drawRoundRect(bounds, r, r, fill)
        sheen.shader = LinearGradient(0f, bounds.top, 0f, bounds.bottom,
            intArrayOf(0x59FFFFFF, 0x0DFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(bounds, r, r, sheen)
        rim.shader = LinearGradient(0f, bounds.top, 0f, bounds.bottom,
            intArrayOf(0xE6FFFFFF.toInt(), 0x40FFFFFF, 0x80FFFFFF.toInt()), null, Shader.TileMode.CLAMP)
        rim.strokeWidth = 1.2f * d
        canvas.drawRoundRect(RectF(bounds).apply { inset(0.6f * d, 0.6f * d) }, r, r, rim)

        // Magnified text (about 1.35× the app's line), caret centred on where it is in the text.
        text.textSize = (lineHeight * 1.25f).coerceIn(22f * d, 34f * d)
        text.color = theme.textPrimary
        val fm = text.fontMetrics
        val baseline = bounds.centerY() - (fm.ascent + fm.descent) / 2f
        val cx = caretX.coerceIn(bounds.left + r, bounds.right - r)
        canvas.save()
        clip.reset(); clip.addRoundRect(bounds, r, r, Path.Direction.CW)
        canvas.clipPath(clip)
        text.textAlign = Paint.Align.RIGHT
        canvas.drawText(before, cx - 1.5f * d, baseline, text)
        text.textAlign = Paint.Align.LEFT
        canvas.drawText(after, cx + 1.5f * d, baseline, text)
        canvas.restore()
        caret.color = theme.accentBlue
        val ch = text.textSize * 1.15f
        canvas.drawRoundRect(RectF(cx - 1.2f * d, bounds.centerY() - ch / 2, cx + 1.2f * d, bounds.centerY() + ch / 2), 1.2f * d, 1.2f * d, caret)
    }
}
