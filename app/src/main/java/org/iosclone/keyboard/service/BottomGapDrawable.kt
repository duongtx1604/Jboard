package org.iosclone.keyboard.service

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * Window background for the IME: fully transparent, except the strip from [fillTop]
 * down to the bottom edge, which is painted with [color]. Used to fill the system
 * navigation-bar area under the keyboard so there's no see-through gap.
 */
internal class BottomGapDrawable : Drawable() {

    private val paint = Paint().apply { style = Paint.Style.FILL }

    var fillTop: Int = Int.MAX_VALUE

    var color: Int
        get() = paint.color
        set(value) {
            if (paint.color != value) {
                paint.color = value
                invalidateSelf()
            }
        }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (fillTop < b.bottom) {
            canvas.drawRect(b.left.toFloat(), fillTop.toFloat(), b.right.toFloat(), b.bottom.toFloat(), paint)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
