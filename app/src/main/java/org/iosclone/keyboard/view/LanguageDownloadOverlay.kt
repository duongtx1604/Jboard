package org.iosclone.keyboard.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.iosclone.keyboard.i18n.tr
import org.iosclone.keyboard.theme.ThemeColors

/**
 * Covers the keyboard while a language's word list / predictions download (tiny APK,
 * 1.6.0): a glass card with a spinner. Every touch is swallowed so nothing is typed with
 * a half-loaded language; if the download fails it offers Try Again or the previous
 * language, so nobody gets stuck.
 */
@SuppressLint("ViewConstructor")
class LanguageDownloadOverlay(context: Context) : FrameLayout(context) {
    private val d = resources.displayMetrics.density
    private val card = LinearLayout(context)
    private val spinner = ActivityIndicator(context)
    private val title = TextView(context)
    private val subtitle = TextView(context)
    private val buttons = LinearLayout(context)
    private val retry = TextView(context)
    private val back = TextView(context)

    var onRetry: (() -> Unit)? = null
    var onUsePrevious: (() -> Unit)? = null

    /** Tests: what the card says. */
    val titleText: String get() = title.text.toString()
    val failed: Boolean get() = buttons.visibility == View.VISIBLE

    init {
        isClickable = true
        isFocusable = true
        visibility = View.GONE
        card.orientation = LinearLayout.VERTICAL
        card.gravity = Gravity.CENTER_HORIZONTAL
        card.setPadding((22 * d).toInt(), (18 * d).toInt(), (22 * d).toInt(), (18 * d).toInt())
        card.addView(spinner, LinearLayout.LayoutParams((34 * d).toInt(), (34 * d).toInt()).apply { bottomMargin = (10 * d).toInt() })
        title.textSize = 17f
        title.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        title.gravity = Gravity.CENTER
        title.maxWidth = (300 * d).toInt()
        card.addView(title)
        subtitle.textSize = 13f
        subtitle.gravity = Gravity.CENTER
        subtitle.maxWidth = (300 * d).toInt()
        card.addView(subtitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = (4 * d).toInt() })
        buttons.orientation = LinearLayout.HORIZONTAL
        buttons.gravity = Gravity.CENTER
        buttons.visibility = View.GONE
        for (b in listOf(retry, back)) {
            b.textSize = 15f
            b.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            b.gravity = Gravity.CENTER
            b.setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
            buttons.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = (6 * d).toInt(); marginEnd = (6 * d).toInt() })
        }
        retry.setOnClickListener { onRetry?.invoke() }
        back.setOnClickListener { onUsePrevious?.invoke() }
        card.addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = (12 * d).toInt() })
        addView(card, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    fun applyTheme(t: ThemeColors) {
        // Opaque enough that the keys behind don't read as usable.
        setBackgroundColor(org.iosclone.keyboard.theme.ColorMath.withAlpha(androidx.core.graphics.ColorUtils.compositeColors(t.keyboardBackground, if (t.isDark) 0xFF1C1C1E.toInt() else 0xFFD1D3D9.toInt()), 0xF5))
        // Liquid Glass card: a lighter frosted panel with a thin bright rim.
        card.background = GradientDrawable().apply {
            setColor(androidx.core.graphics.ColorUtils.compositeColors(t.keyBackground, if (t.isDark) 0xFF2C2C2E.toInt() else 0xFFFFFFFF.toInt()))
            cornerRadius = 26 * d
            setStroke((0.8f * d).toInt().coerceAtLeast(1), if (t.isDark) 0x2EFFFFFF else 0xB3FFFFFF.toInt())
        }
        card.elevation = 10 * d
        spinner.color = t.textSecondary
        title.setTextColor(t.textPrimary); subtitle.setTextColor(t.textSecondary)
        // Try Again is the main action (filled, like iOS); the other is a quiet glass capsule.
        retry.setTextColor(if (t.isDark) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt())
        retry.background = GradientDrawable().apply { setColor(if (t.isDark) 0xFFF2F2F7.toInt() else 0xFF1C1C1E.toInt()); cornerRadius = 18 * d }
        back.setTextColor(t.textPrimary)
        back.background = GradientDrawable().apply { setColor(t.modifierKeyBackground); cornerRadius = 18 * d }
    }

    fun showDownloading(language: String, sizeMb: Int) {
        visibility = View.VISIBLE
        spinner.visibility = View.VISIBLE
        buttons.visibility = View.GONE
        title.text = tr("Downloading {0}…").replace("{0}", language)
        subtitle.text = tr("{0} MB · Autocorrect and predictions for this language").replace("{0}", sizeMb.toString())
    }

    fun showFailed(language: String, previous: String?) {
        visibility = View.VISIBLE
        spinner.visibility = View.GONE
        buttons.visibility = View.VISIBLE
        title.text = tr("Couldn't download {0}").replace("{0}", language)
        subtitle.text = tr("Check your connection and try again.")
        retry.text = tr("Try Again")
        back.visibility = if (previous != null) View.VISIBLE else View.GONE
        back.text = tr("Use {0}").replace("{0}", previous ?: "")
    }

    fun hide() { visibility = View.GONE }

    val isShowing: Boolean get() = visibility == View.VISIBLE

    // Swallow every touch that isn't on the card's buttons: nothing reaches the keys.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = true
}

/** The iOS activity indicator: 8 spokes fading around, turning in steps. Drawn by hand so it looks the same everywhere. */
private class ActivityIndicator(context: Context) : View(context) {
    var color: Int = 0xFF8E8E93.toInt()
        set(v) { field = v; invalidate() }
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { strokeCap = android.graphics.Paint.Cap.ROUND }
    private var step = 0
    private val tick = object : Runnable { override fun run() { step = (step + 1) % 8; invalidate(); if (isShown) postDelayed(this, 95) } }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(tick); postDelayed(tick, 95) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        removeCallbacks(tick); if (isShown) postDelayed(tick, 95)
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val r = minOf(width, height) / 2f
        val cx = width / 2f; val cy = height / 2f
        paint.strokeWidth = r * 0.2f
        for (i in 0 until 8) {
            val age = (step - i + 8) % 8          // 0 = newest (darkest)
            paint.color = org.iosclone.keyboard.theme.ColorMath.withAlpha(color, (255 * (1f - age / 9f)).toInt().coerceIn(40, 255))
            val a = Math.toRadians(i * 45.0 - 90)
            val c = Math.cos(a).toFloat(); val sn = Math.sin(a).toFloat()
            canvas.drawLine(cx + c * r * 0.45f, cy + sn * r * 0.45f, cx + c * r * 0.9f, cy + sn * r * 0.9f, paint)
        }
    }
}

