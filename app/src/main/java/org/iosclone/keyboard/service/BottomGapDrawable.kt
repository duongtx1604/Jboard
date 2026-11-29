package org.iosclone.keyboard.service

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * Window background for the IME. Three layers, bottom-most first:
 *
 * 1. Fully transparent above the keyboard (so the app behind stays untouched).
 * 2. The frosted "Liquid Glass" region from [glassTop] down to the bottom edge:
 *    a rounded-top translucent tint. When the system background blur
 *    (Window#setBackgroundBlurRadius, Android 12+) is active, the blur is
 *    clipped to exactly this region, which produces the real glass effect
 *    without blurring the whole app like FLAG_BLUR_BEHIND would.
 * 3. The strip from [fillTop] down (the navigation-bar / gesture area),
 *    painted with the solid [color] so there is never a see-through gap.
 */
internal class BottomGapDrawable : Drawable() {

    private val paint = Paint().apply { style = Paint.Style.FILL }
    private val glassPaint = Paint().apply { style = Paint.Style.FILL }
    private val glassPath = Path()
    private val glassRadii = FloatArray(8)

    var fillTop: Int = Int.MAX_VALUE

    var color: Int
        get() = paint.color
        set(value) {
            if (paint.color != value) {
                paint.color = value
                invalidateSelf()
            }
        }

    /** Top of the glass region in window coordinates (top of the keyboard content). */
    var glassTop: Int = Int.MAX_VALUE

    var glassCornerRadius: Float = 0f

    /** Translucent tint of the glass region (same rounded-top shape as the keyboard canvas). */
    var glassColor: Int
        get() = glassPaint.color
        set(value) {
            if (glassPaint.color != value) {
                glassPaint.color = value
                invalidateSelf()
            }
        }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (glassTop in 0 until b.bottom) {
            val r = glassCornerRadius
            glassRadii[0] = r; glassRadii[1] = r   // top-left
            glassRadii[2] = r; glassRadii[3] = r   // top-right
            glassRadii[4] = 0f; glassRadii[5] = 0f // bottom-right
            glassRadii[6] = 0f; glassRadii[7] = 0f // bottom-left
            glassPath.reset()
            glassPath.addRoundRect(
                b.left.toFloat(), glassTop.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
                glassRadii, Path.Direction.CW
            )
            canvas.drawPath(glassPath, glassPaint)
        }
        if (fillTop < b.bottom) {
            canvas.drawRect(b.left.toFloat(), fillTop.toFloat(), b.right.toFloat(), b.bottom.toFloat(), paint)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        glassPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        glassPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
