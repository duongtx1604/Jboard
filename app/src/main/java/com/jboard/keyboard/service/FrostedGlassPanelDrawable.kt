package com.jboard.keyboard.service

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
class FrostedGlassPanelDrawable(private val density: Float) : Drawable() {
    var fillColor: Int = 0xEDE3E5EA.toInt()
        set(v) { field = v; invalidateSelf() }
    var highlightColor: Int = 0xB3FFFFFF.toInt()
        set(v) { field = v; rebuild(bounds); invalidateSelf() }
    var cornerRadius: Float = 26f * density
        set(v) { if (field != v) { field = v; rebuild(bounds); invalidateSelf() } }
    /** Floating keyboard: round the bottom corners too (docked, the bottom sits on the screen edge). */
    var roundAllCorners: Boolean = false
        set(v) { if (field != v) { field = v; rebuild(bounds); invalidateSelf() } }

    /** Your background picture (Settings › Background Image), drawn under a dimming layer. */
    var image: android.graphics.Bitmap? = null
        set(v) { if (field !== v) { field = v; imageShader = null; invalidateSelf() } }
    /** How dark (dark theme) or light the layer over the picture is, 0..255. */
    var imageScrim: Int = 0x40000000
        set(v) { field = v; invalidateSelf() }
    /** A gradient instead of [fillColor], over the whole panel. */
    var gradient: com.jboard.keyboard.theme.Fill? = null
        set(v) { if (field != v) { field = v; gradientShader = v?.unitShader(); invalidateSelf() } }
    /** A colour set's drawing, over the fill. Not shown over a background picture. */
    var art: com.jboard.keyboard.theme.PanelArt? = null
        set(v) { if (field != v) { field = v; if (v == null) artPainter = null; invalidateSelf() } }
    private var artPainter: com.jboard.keyboard.theme.PanelArtPainter? = null
    private var gradientShader: Shader? = null
    private val gradientMatrix = android.graphics.Matrix()
    private var imageShader: android.graphics.BitmapShader? = null
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val rimPath = Path()

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        imageShader = null
        rebuild(b)
    }

    /** Centre-crops [image] into the panel. */
    private fun shaderFor(bmp: android.graphics.Bitmap): android.graphics.BitmapShader? {
        val b = bounds
        if (b.isEmpty || bmp.width <= 0 || bmp.height <= 0) return null
        return imageShader ?: android.graphics.BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { sh ->
            val scale = maxOf(b.width().toFloat() / bmp.width, b.height().toFloat() / bmp.height)
            val m = android.graphics.Matrix()
            m.setScale(scale, scale)
            m.postTranslate(b.left + (b.width() - bmp.width * scale) / 2f, b.top + (b.height() - bmp.height * scale) / 2f)
            sh.setLocalMatrix(m)
            imageShader = sh
        }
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
        val bmp = image
        val sh = bmp?.let { shaderFor(it) }
        if (sh != null) {
            imagePaint.shader = sh
            canvas.drawPath(path, imagePaint)
            fill.color = imageScrim
        } else fill.color = fillColor
        val g = gradientShader.takeIf { sh == null }
        if (g != null) {
            val b = bounds
            gradientMatrix.setScale(b.width().toFloat(), b.height().toFloat())
            gradientMatrix.postTranslate(b.left.toFloat(), b.top.toFloat())
            g.setLocalMatrix(gradientMatrix)
            fill.color = 0xFF000000.toInt()
        }
        fill.shader = g
        canvas.drawPath(path, fill)
        fill.shader = null
        art?.takeIf { sh == null }?.let { a ->
            val painter = artPainter ?: com.jboard.keyboard.theme.PanelArtPainter().also { artPainter = it }
            canvas.save()
            canvas.clipPath(path)
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            painter.draw(canvas, bounds.width(), bounds.height(), density, a)
            canvas.restore()
        }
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
