package com.jboard.keyboard.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.jboard.keyboard.i18n.tr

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
    private val dockBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 13f * d
    }
    private val pill = RectF()
    private val dockRect = RectF()
    private val dockHighlightRect = RectF()
    private var lastX = 0f
    private var lastY = 0f
    private var downInDock = false
    private var dockPressed = false

    init {
        contentDescription = tr("Move keyboard")
        isHapticFeedbackEnabled = true
    }

    internal fun dockRectForTest(): RectF = RectF(dockRect)

    private fun updateDockRect(w: Int, h: Int) {
        if (w <= 0 || h <= 0) {
            dockRect.setEmpty()
            return
        }
        val btnW = 52f * d
        dockRect.set((w - btnW).coerceAtLeast(0f), 0f, w.toFloat(), h.toFloat())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateDockRect(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        if (dockRect.isEmpty && width > 0 && height > 0) {
            updateDockRect(width, height)
        }
        val fg = if (dark) 0x99FFFFFF.toInt() else 0x66000000
        paint.color = fg
        val w = 38f * d
        val h = 4.5f * d
        pill.set(width / 2f - w / 2f, height / 2f - h / 2f + 1.5f * d, width / 2f + w / 2f, height / 2f + h / 2f + 1.5f * d)
        canvas.drawRoundRect(pill, h / 2f, h / 2f, paint)

        // Right-side 1-tap Dock button with pressed visual feedback
        if (!dockRect.isEmpty) {
            if (dockPressed) {
                dockBgPaint.color = if (dark) 0x33FFFFFF else 0x1F000000
                val padX = 4f * d
                val padY = 2f * d
                dockHighlightRect.set(
                    dockRect.left + padX,
                    (dockRect.top + padY).coerceAtMost(dockRect.centerY()),
                    (dockRect.right - padX).coerceAtLeast(dockRect.left + padX),
                    (dockRect.bottom - padY).coerceAtLeast(dockRect.centerY())
                )
                canvas.drawRoundRect(dockHighlightRect, 8f * d, 8f * d, dockBgPaint)
            }
            textPaint.color = if (dockPressed) {
                if (dark) 0xFFFFFFFF.toInt() else 0xCC000000.toInt()
            } else {
                fg
            }
            val fm = textPaint.fontMetrics
            canvas.drawText("⤓", dockRect.centerX(), dockRect.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downInDock = !dockRect.isEmpty && dockRect.contains(e.x, e.y)
                lastX = e.rawX
                lastY = e.rawY
                parent?.requestDisallowInterceptTouchEvent(true)
                if (downInDock) {
                    dockPressed = true
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    invalidate()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (downInDock) {
                    val inside = dockRect.contains(e.x, e.y)
                    if (inside != dockPressed) {
                        dockPressed = inside
                        invalidate()
                    }
                } else {
                    onMoved?.invoke(e.rawX - lastX, e.rawY - lastY)
                    lastX = e.rawX
                    lastY = e.rawY
                }
            }
            MotionEvent.ACTION_UP -> {
                val wasDock = downInDock
                val shouldDock = wasDock && dockRect.contains(e.x, e.y)
                downInDock = false
                if (dockPressed) {
                    dockPressed = false
                    invalidate()
                }
                if (shouldDock) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onDockRequested?.invoke()
                } else if (!wasDock) {
                    onReleased?.invoke()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (!downInDock) onReleased?.invoke()
                downInDock = false
                if (dockPressed) {
                    dockPressed = false
                    invalidate()
                }
            }
        }
        return true
    }
}
