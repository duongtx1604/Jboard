package com.jboard.keyboard.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * The Siri / Apple Intelligence button glyph: a ring with a soft wave running through
 * its middle, drawn in the label colour like the other prediction-bar icons.
 * Static, no shaders, no animation — essentially free to draw.
 */
object AssistantOrb {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val wave = Path()

    fun draw(canvas: Canvas, cx: Float, cy: Float, r: Float, dark: Boolean, color: Int? = null) {
        stroke.color = color ?: if (dark) 0xFFE5E5EA.toInt() else 0xFF3A3A3C.toInt()
        stroke.strokeWidth = r * 0.17f
        val rr = r - stroke.strokeWidth / 2f
        canvas.drawCircle(cx, cy, rr, stroke)
        // Wave: rises out of the left edge, crosses the centre, dips toward the right edge.
        wave.reset()
        wave.moveTo(cx - rr, cy + rr * 0.08f)
        wave.cubicTo(cx - rr * 0.45f, cy - rr * 0.62f, cx + rr * 0.05f, cy - rr * 0.30f, cx + rr * 0.12f, cy + rr * 0.04f)
        wave.cubicTo(cx + rr * 0.22f, cy + rr * 0.45f, cx + rr * 0.62f, cy + rr * 0.52f, cx + rr, cy - rr * 0.06f)
        canvas.drawPath(wave, stroke)
    }
}

/** Stand-alone orb button (Writing Tools sheets). */
class AssistantOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private var dark = false
    private var pressedScale = 1f

    init {
        isClickable = true
        isFocusable = true
    }

    fun setTheme(isDark: Boolean) {
        if (dark != isDark) { dark = isDark; invalidate() }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressedScale = 0.9f; invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { pressedScale = 1f; invalidate() }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val r = minOf(width, height) / 2f * 0.8f * pressedScale
        if (r <= 0f) return
        AssistantOrb.draw(canvas, width / 2f, height / 2f, r, dark)
    }
}
