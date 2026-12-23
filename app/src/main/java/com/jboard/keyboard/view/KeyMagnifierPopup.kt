package com.jboard.keyboard.view

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.jboard.keyboard.layout.KeyDefinition
import com.jboard.keyboard.theme.ThemeColors

/**
 * Renders the authentic iOS balloon magnifier popup bubble
 * directly above the finger on key touch down.
 * Features edge-clamping to prevent clipping on border keys (Q, P, 1, 0),
 * continuous glitch-free Bezier contour, and spring pop scaling.
 */
class KeyMagnifierPopup {

    private val bubblePath = Path()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    /** The store theme's bubble, or null for Jboard's own; [modelTypeface] is its font. */
    var model: com.jboard.keyboard.theme.KeyboardModel? = null
    var modelTypeface: Typeface? = null
    private val modelRect = RectF()

    private var activeKey: KeyDefinition? = null
    private var pressStartTime: Long = 0L
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    // Cached path geometry so the 70ms ease-in frames don't rebuild Bezier contours every frame.
    private var cachedPathKey: KeyDefinition? = null
    private var cachedPathViewWidth: Float = -1f
    private var cachedPathDensity: Float = -1f
    private var cachedLeft: Float = 0f
    private var cachedRight: Float = 0f
    private var cachedTop: Float = 0f
    private var cachedShoulder: Float = 0f

    fun onKeyDown(key: KeyDefinition) {
        activeKey = key
        pressStartTime = android.os.SystemClock.uptimeMillis()
    }

    /** Still easing in (the host keeps redrawing until it's done). */
    fun isAnimating(): Boolean = activeKey != null && Motion.progressMs(android.os.SystemClock.uptimeMillis() - pressStartTime) < APPEAR_MS

    /**
     * The iOS letter preview: a rounded bubble that flows into the key through smooth
     * S-curves, a soft shadow, and a short ease-in (grow a little + fade) instead of a
     * hard pop, so it's there without flashing at every keystroke.
     */
    fun draw(
        canvas: Canvas,
        key: KeyDefinition,
        theme: ThemeColors,
        density: Float,
        viewWidth: Float
    ) {
        if (key.isModifier() || key.label.length > 2) return
        val d = density
        val b = key.bounds
        model?.let { drawModel(canvas, it, key, theme, d, viewWidth); return }
        val left: Float
        val right: Float
        val top: Float
        val shoulder: Float
        if (cachedPathKey === key && cachedPathViewWidth == viewWidth && cachedPathDensity == d) {
            left = cachedLeft
            right = cachedRight
            top = cachedTop
            shoulder = cachedShoulder
        } else {
            val bubbleW = b.width() * 1.42f
            val bubbleH = b.height() * 1.18f
            val r = minOf(11f * d, bubbleW * 0.22f)
            val keyR = minOf(8f * d, b.width() * 0.22f)
            val margin = 3f * d

            left = (b.centerX() - bubbleW / 2f).coerceIn(margin, maxOf(margin, viewWidth - margin - bubbleW))
            right = left + bubbleW
            top = b.top - bubbleH + 2f * d
            // Where the bubble's straight sides end and the curves into the key begin.
            shoulder = b.top - bubbleH * 0.18f
            val neck = b.top + b.height() * 0.24f

            bubblePath.reset()
            bubblePath.moveTo(left + r, top)
            bubblePath.lineTo(right - r, top)
            bubblePath.quadTo(right, top, right, top + r)
            bubblePath.lineTo(right, shoulder)
            // Right S-curve: leaves the bubble straight down, arrives at the key straight down.
            bubblePath.cubicTo(right, shoulder + (neck - shoulder) * 0.55f, b.right, neck - (neck - shoulder) * 0.55f, b.right, neck)
            bubblePath.lineTo(b.right, b.bottom - keyR)
            bubblePath.quadTo(b.right, b.bottom, b.right - keyR, b.bottom)
            bubblePath.lineTo(b.left + keyR, b.bottom)
            bubblePath.quadTo(b.left, b.bottom, b.left, b.bottom - keyR)
            bubblePath.lineTo(b.left, neck)
            bubblePath.cubicTo(b.left, neck - (neck - shoulder) * 0.55f, left, shoulder + (neck - shoulder) * 0.55f, left, shoulder)
            bubblePath.lineTo(left, top + r)
            bubblePath.quadTo(left, top, left + r, top)
            bubblePath.close()

            cachedPathKey = key
            cachedPathViewWidth = viewWidth
            cachedPathDensity = d
            cachedLeft = left
            cachedRight = right
            cachedTop = top
            cachedShoulder = shoulder
        }

        // Ease-out over APPEAR_MS: from 92% size and 55% opacity to full.
        val t = (if (activeKey === key) (Motion.progressMs(android.os.SystemClock.uptimeMillis() - pressStartTime).toFloat() / APPEAR_MS) else 1f).coerceIn(0f, 1f)
        val e = 1f - (1f - t) * (1f - t) * (1f - t)
        val scale = 0.92f + 0.08f * e
        val alpha = 0.55f + 0.45f * e

        canvas.save()
        canvas.scale(scale, scale, b.centerX(), b.bottom)

        // Fast 2-layer soft drop shadow (avoids per-frame Skia setShadowLayer Gaussian blur on Bezier path).
        val baseShadowA = (if (theme.isDark) 0.36f else 0.14f) * alpha * 255f
        shadowPaint.color = android.graphics.Color.argb((baseShadowA * 0.42f).toInt(), 0, 0, 0)
        canvas.save()
        canvas.translate(0f, 2.5f * d)
        canvas.drawPath(bubblePath, shadowPaint)
        canvas.restore()
        shadowPaint.color = android.graphics.Color.argb((baseShadowA * 0.65f).toInt(), 0, 0, 0)
        canvas.save()
        canvas.translate(0f, 1.2f * d)
        canvas.drawPath(bubblePath, shadowPaint)
        canvas.restore()
        bubblePaint.color = theme.popupBackground
        bubblePaint.alpha = (255 * alpha).toInt()
        canvas.drawPath(bubblePath, bubblePaint)
        // Hairline edge so the bubble separates from the keys (mostly visible in dark mode).
        edgePaint.strokeWidth = maxOf(1f, 0.6f * d)
        edgePaint.color = if (theme.isDark) android.graphics.Color.argb((40 * alpha).toInt(), 255, 255, 255)
            else android.graphics.Color.argb((22 * alpha).toInt(), 0, 0, 0)
        canvas.drawPath(bubblePath, edgePaint)

        textPaint.color = theme.textPrimary
        textPaint.alpha = (255 * alpha).toInt()
        textPaint.textSize = b.height() * 0.64f
        textPaint.typeface = if (com.jboard.keyboard.emoji.EmojiTextView.isEmoji(key.label))
            com.jboard.keyboard.emoji.EmojiTextView.loadedTypeface() ?: Typeface.DEFAULT
            else Motion.keyTypeface
        val fm = textPaint.fontMetrics
        val cy = (top + shoulder) / 2f + 1f * d
        canvas.drawText(key.label, (left + right) / 2f, cy - (fm.ascent + fm.descent) / 2f, textPaint)
        canvas.restore()
    }

    /** A plain rounded box or circle floating above the key. */
    private fun drawModel(canvas: Canvas, m: com.jboard.keyboard.theme.KeyboardModel, key: KeyDefinition, theme: ThemeColors, d: Float, viewWidth: Float) {
        val p = m.popup
        val b = key.bounds
        val w = p.widthDp * d
        val left = (b.centerX() - w / 2f).coerceIn(2f * d, maxOf(2f * d, viewWidth - 2f * d - w))
        val bottom = b.top - p.gapDp * d
        modelRect.set(left, bottom - p.heightDp * d, left + w, bottom)
        val r = p.radiusDp * d
        for (i in 3 downTo 1) {
            shadowPaint.color = android.graphics.Color.argb(if (theme.isDark) 26 else 12, 0, 0, 0)
            canvas.save()
            canvas.translate(0f, i * 0.8f * d)
            canvas.drawRoundRect(modelRect, r, r, shadowPaint)
            canvas.restore()
        }
        bubblePaint.color = theme.popupBackground
        canvas.drawRoundRect(modelRect, r, r, bubblePaint)
        textPaint.color = theme.textPrimary
        textPaint.textSize = p.textDp * d
        textPaint.typeface = if (com.jboard.keyboard.emoji.EmojiTextView.isEmoji(key.label))
            com.jboard.keyboard.emoji.EmojiTextView.loadedTypeface() ?: Typeface.DEFAULT
            else modelTypeface ?: Motion.keyTypeface
        val fm = textPaint.fontMetrics
        canvas.drawText(key.label, modelRect.centerX(), modelRect.centerY() + p.dropDp * d - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    companion object {
        /** How long the preview takes to appear (short: quick, but no flash). */
        const val APPEAR_MS = 70L
    }
}
