package org.iosclone.keyboard.service

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * Liquid Glass blur for phones that keep the keyboard window full-screen (Xiaomi
 * HyperOS / MIUI and some others). Window blur blurs everything behind a window, so it
 * can't go on the keyboard window there. Instead this puts a small, invisible,
 * keyboard-sized window *behind* the keyboard (a media sub-window of it) and blurs
 * behind that one: the app is blurred only under the keyboard.
 */
class BlurBackdrop(private val context: Context) {
    private var dialog: Dialog? = null
    private val last = Rect()
    private var lastRadius = -1

    val isShowing: Boolean get() = dialog?.isShowing == true
    /** Tests: how many times the window was created (each one fades the blur in again). */
    var createdCount = 0
        private set

    /**
     * Shows (or moves) the backdrop over [rect] (screen coordinates). Returns false if
     * the system refused the window; callers then fall back to frosted glass.
     */
    fun show(token: IBinder?, rect: Rect, cornerPx: Float, blurPx: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || token == null || rect.isEmpty) return false
        return try {
            val d = dialog ?: Dialog(context).also { dlg ->
                dlg.setCancelable(false)
                dlg.setContentView(View(context))
                dlg.window!!.apply {
                    setFormat(PixelFormat.TRANSLUCENT)
                    clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    addFlags(
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    )
                    val lp = attributes
                    lp.token = token
                    // A media sub-window sits *behind* its parent (the keyboard window).
                    lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_MEDIA
                    lp.gravity = Gravity.TOP or Gravity.START
                    lp.windowAnimations = 0
                    attributes = lp
                }
                dialog = dlg
                createdCount++
            }
            val win = d.window!!
            // Only what changed: resetting the drawable or the radius on every move made the
            // system rebuild the blur layer, which flashed dark over the keys (1.5.8 bug).
            if (blurPx != lastRadius) {
                win.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.argb(1, 255, 255, 255)); cornerRadius = cornerPx })
                win.setBackgroundBlurRadius(blurPx)
                lastRadius = blurPx
            }
            if (rect != last) {
                val lp = win.attributes
                lp.x = rect.left; lp.y = rect.top; lp.width = rect.width(); lp.height = rect.height()
                win.attributes = lp
                last.set(rect)
            }
            if (!d.isShowing) d.show()
            true
        } catch (t: Throwable) {
            android.util.Log.w("IOSKeyboard", "Blur backdrop not allowed here", t)
            hide()
            false
        }
    }

    fun hide() {
        try { dialog?.dismiss() } catch (_: Throwable) {}
        dialog = null
        last.setEmpty(); lastRadius = -1
    }
}
