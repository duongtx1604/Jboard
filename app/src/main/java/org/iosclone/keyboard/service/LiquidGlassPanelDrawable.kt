package org.iosclone.keyboard.service

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Background of the whole keyboard: the iOS 26 Liquid Glass panel. A frosted fill
 * with large rounded top corners, a soft light sheen at the top and a thin
 * specular rim along the top edge. Cheap to draw (one path, two shaders built on
 * size change only).
 */
class LiquidGlassPanelDrawable(private val density: Float) : Drawable() {
    var fillColor: Int = 0xEDE3E5EA.toInt()
        set(v) { field = v; invalidateSelf() }
    var highlightColor: Int = 0xB3FFFFFF.toInt()
        set(v) { field = v; rebuild(bounds); invalidateSelf() }
    var cornerRadius: Float = 26f * density
    /** Floating keyboard: round the bottom corners too (docked, the bottom sits on the screen edge). */
    var roundAllCorners: Boolean = false
        set(v) { if (field != v) { field = v; rebuild(bounds); invalidateSelf() } }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val rimPath = Path()

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        rebuild(b)
    }

    private fun rebuild(b: Rect) {
        if (b.isEmpty) return
        val r = cornerRadius
        val bottom = if (roundAllCorners) r else 0f
        val radii = floatArrayOf(r, r, r, r, bottom, bottom, bottom, bottom)
        path.reset()
        path.addRoundRect(RectF(b), radii, Path.Direction.CW)
        rimPath.reset()
        val inset = 0.5f * density
        rimPath.addRoundRect(RectF(b.left + inset, b.top + inset, b.right - inset, if (roundAllCorners) b.bottom - inset else b.bottom + r), radii, Path.Direction.CW)
        sheen.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.top + 56f * density,
            intArrayOf(highlightColor and 0x40FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        rim.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.top + 40f * density,
            intArrayOf(highlightColor, highlightColor and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        fill.color = fillColor
        canvas.drawPath(path, fill)
        canvas.drawPath(path, sheen)
        rim.strokeWidth = 1f * density
        canvas.save()
        canvas.clipPath(path)
        canvas.drawPath(rimPath, rim)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { fill.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { fill.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getOutline(outline: android.graphics.Outline) {
        val b = bounds
        outline.setRoundRect(b.left, b.top, b.right, if (roundAllCorners) b.bottom else b.bottom + cornerRadius.toInt(), cornerRadius)
    }
}
