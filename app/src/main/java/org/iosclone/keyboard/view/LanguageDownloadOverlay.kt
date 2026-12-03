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
import android.widget.ProgressBar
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
    private val spinner = ProgressBar(context)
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
        spinner.isIndeterminate = true
        card.addView(spinner, LinearLayout.LayoutParams((34 * d).toInt(), (34 * d).toInt()).apply { bottomMargin = (10 * d).toInt() })
        title.textSize = 17f
        title.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        title.gravity = Gravity.CENTER
        card.addView(title)
        subtitle.textSize = 13f
        subtitle.gravity = Gravity.CENTER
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
        card.background = GradientDrawable().apply { setColor(androidx.core.graphics.ColorUtils.compositeColors(t.keyBackground, if (t.isDark) 0xFF2C2C2E.toInt() else 0xFFFFFFFF.toInt())); cornerRadius = 22 * d }
        title.setTextColor(t.textPrimary); subtitle.setTextColor(t.textSecondary)
        for (b in listOf(retry, back)) {
            b.setTextColor(t.textPrimary)
            b.background = GradientDrawable().apply { setColor(t.modifierKeyBackground); cornerRadius = 18 * d }
        }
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
