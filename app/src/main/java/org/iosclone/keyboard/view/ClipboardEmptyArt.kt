package org.iosclone.keyboard.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.PathInterpolator
import org.iosclone.keyboard.theme.ColorMath
import org.iosclone.keyboard.theme.ThemeColors

/**
 * Illustration for the empty clipboard: two tilted glass cards fanned behind a front
 * card that holds a gradient clipboard glyph, on a soft glow with a few sparkles.
 * Plays a short settle-in once when shown and never animates while idle.
 */
class ClipboardEmptyArt(context: Context, private var theme: ThemeColors) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = d }
    private val glyph = context.getDrawable(context.resources.getIdentifier("ic_clipboard", "drawable", context.packageName))?.mutate()
    private val r = RectF()
    private var progress = 1f
    private var played = false

    // Silver / graphite glass (no blue), like the rest of the app.
    private val accentA get() = if (theme.isDark) 0xFFAEAEB2.toInt() else 0xFF3A3A3C.toInt()
    private val accentB get() = if (theme.isDark) 0xFF636366.toInt() else 0xFF8E8E93.toInt()

    fun setTheme(t: ThemeColors) { theme = t; invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (played) return
        played = true
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() || Motion.speed <= 0f) return
        progress = 0f
        val a = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.durationMs(420)
            interpolator = PathInterpolator(0.2f, 0.9f, 0.25f, 1f)
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
        }
        a.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((150 * d).toInt(), (112 * d).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f + 2 * d
        val p = progress

        // Glow
        paint.shader = RadialGradient(cx, cy, 70 * d,
            intArrayOf(ColorMath.withAlpha(accentA, (0x55 * p).toInt()), ColorMath.withAlpha(accentB, (0x22 * p).toInt()), 0),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, 70 * d, paint)
        paint.shader = null

        val w = 58 * d; val h = 70 * d
        // Back cards fan out as the art settles in.
        card(canvas, cx - 22 * d * p, cy + 4 * d, w * 0.9f, h * 0.9f, -12f * p, back = true)
        card(canvas, cx + 22 * d * p, cy + 4 * d, w * 0.9f, h * 0.9f, 12f * p, back = true)

        // Front card
        val lift = (1 - p) * 10 * d
        canvas.save()
        canvas.translate(0f, lift)
        r.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        paint.shader = LinearGradient(r.left, r.top, r.right, r.bottom, accentA, accentB, Shader.TileMode.CLAMP)
        paint.alpha = (255 * p).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(r, 16 * d, 16 * d, paint)
        paint.shader = null
        // Glass sheen on the top half
        paint.shader = LinearGradient(0f, r.top, 0f, r.centerY(), 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(r, 16 * d, 16 * d, paint)
        paint.shader = null
        stroke.color = ColorMath.withAlpha(0xFFFFFFFF.toInt(), (0x66 * p).toInt())
        canvas.drawRoundRect(r, 16 * d, 16 * d, stroke)
        glyph?.let {
            val s = (30 * d).toInt()
            it.setBounds((cx - s / 2).toInt(), (cy - s / 2).toInt(), (cx + s / 2).toInt(), (cy + s / 2).toInt())
            it.setTint(0xFFFFFFFF.toInt())
            it.alpha = (255 * p).toInt().coerceIn(0, 255)
            it.draw(canvas)
        }
        canvas.restore()

        // Sparkles
        paint.color = ColorMath.withAlpha(if (theme.isDark) 0xFFFFFFFF.toInt() else accentA, (0xCC * p).toInt())
        sparkle(canvas, cx + 46 * d, cy - 34 * d, 4.5f * d * p)
        sparkle(canvas, cx - 50 * d, cy - 22 * d, 3f * d * p)
        sparkle(canvas, cx + 54 * d, cy + 20 * d, 2.5f * d * p)
    }

    private fun card(c: Canvas, x: Float, y: Float, w: Float, h: Float, angle: Float, back: Boolean) {
        c.save()
        c.rotate(angle, x, y + h / 2)
        r.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
        val fill = if (theme.isDark) 0x33FFFFFF else 0xCCFFFFFF.toInt()
        paint.color = fill
        c.drawRoundRect(r, 14 * d, 14 * d, paint)
        stroke.color = if (theme.isDark) 0x33FFFFFF else 0x1A000000
        c.drawRoundRect(r, 14 * d, 14 * d, stroke)
        if (back) {
            // Two "text lines" on the card
            paint.color = if (theme.isDark) 0x40FFFFFF else 0x1F000000
            val lw = w * 0.5f
            c.drawRoundRect(x - lw / 2, y - 6 * d, x + lw / 2, y - 2 * d, 2 * d, 2 * d, paint)
            c.drawRoundRect(x - lw / 2, y + 4 * d, x + lw * 0.2f, y + 8 * d, 2 * d, 2 * d, paint)
        }
        c.restore()
    }

    private fun sparkle(c: Canvas, x: Float, y: Float, s: Float) {
        if (s <= 0f) return
        val path = android.graphics.Path().apply {
            moveTo(x, y - s * 2); quadTo(x, y, x + s * 2, y); quadTo(x, y, x, y + s * 2); quadTo(x, y, x - s * 2, y); quadTo(x, y, x, y - s * 2); close()
        }
        c.drawPath(path, paint)
    }
}
