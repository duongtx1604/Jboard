package com.jboard.keyboard.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/**
 * Floating keyboard top handle (iPad / Samsung / Gboard style):
 * - Drag anywhere on the center pill to reposition the keyboard freely.
 * - Tap the right-side dock icon (⤓) to snap back to full docked mode in 1 tap.
 */
class FloatHandleView(context: Context) : View(context) {
    var onMoved: ((dx: Float, dy: Float) -> Unit)? = null
    var onReleased: (() -> Unit)? = null
    var onDockRequested: (() -> Unit)? = null
    var dark = false
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 13f * d
    }
    private val pill = RectF()
    private val dockRect = RectF()
    private var lastX = 0f
    private var lastY = 0f
    private var downInDock = false

    init { contentDescription = "Move keyboard" }

    override fun onDraw(canvas: Canvas) {
        val fg = if (dark) 0x99FFFFFF.toInt() else 0x66000000
        paint.color = fg
        val w = 38f * d
        val h = 4.5f * d
        pill.set(width / 2f - w / 2f, height / 2f - h / 2f + 1.5f * d, width / 2f + w / 2f, height / 2f + h / 2f + 1.5f * d)
        canvas.drawRoundRect(pill, h / 2f, h / 2f, paint)

        // Right-side 1-tap Dock button
        val btnW = 36f * d
        dockRect.set((width - btnW - 4f * d).coerceAtLeast(0f), 0f, width.toFloat(), height.toFloat())
        textPaint.color = fg
        val fm = textPaint.fontMetrics
        canvas.drawText("⤓", dockRect.centerX(), dockRect.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downInDock = !dockRect.isEmpty && dockRect.contains(e.x, e.y)
                lastX = e.rawX
                lastY = e.rawY
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!downInDock) {
                    onMoved?.invoke(e.rawX - lastX, e.rawY - lastY)
                    lastX = e.rawX
                    lastY = e.rawY
                }
            }
            MotionEvent.ACTION_UP -> {
                if (downInDock && dockRect.contains(e.x, e.y)) {
                    onDockRequested?.invoke()
                } else if (!downInDock) {
                    onReleased?.invoke()
                }
                downInDock = false
            }
            MotionEvent.ACTION_CANCEL -> {
                if (!downInDock) onReleased?.invoke()
                downInDock = false
            }
        }
        return true
    }
}
