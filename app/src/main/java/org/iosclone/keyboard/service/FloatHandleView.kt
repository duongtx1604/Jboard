package org.iosclone.keyboard.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/**
 * The grab handle on top of the floating keyboard (like iPad's floating keyboard): a small
 * pill; drag it to move the keyboard anywhere on the screen.
 */
class FloatHandleView(context: Context) : View(context) {
    var onMoved: ((dx: Float, dy: Float) -> Unit)? = null
    var onReleased: (() -> Unit)? = null
    var dark = false
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pill = RectF()
    private var lastX = 0f
    private var lastY = 0f

    init { contentDescription = "Move keyboard" }

    override fun onDraw(canvas: Canvas) {
        paint.color = if (dark) 0x99FFFFFF.toInt() else 0x59000000
        val w = 38f * d; val h = 5f * d
        pill.set(width / 2f - w / 2f, height / 2f - h / 2f + 2f * d, width / 2f + w / 2f, height / 2f + h / 2f + 2f * d)
        canvas.drawRoundRect(pill, h / 2f, h / 2f, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = e.rawX; lastY = e.rawY; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {
                onMoved?.invoke(e.rawX - lastX, e.rawY - lastY)
                lastX = e.rawX; lastY = e.rawY
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onReleased?.invoke()
        }
        return true
    }
}
