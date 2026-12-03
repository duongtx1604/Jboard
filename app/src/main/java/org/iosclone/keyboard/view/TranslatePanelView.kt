package org.iosclone.keyboard.view

import org.iosclone.keyboard.i18n.tr

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import org.iosclone.keyboard.theme.ColorMath
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.translate.TranslateLanguages

/**
 * Translate mode, shown in place of the prediction bar only while it's in use:
 *
 *   [ English ⌄ ]  ⇄  [ Spanish ⌄ ]                     (×)
 *   ┌──────────────────────────────────────────────┐
 *   │ What you type here▏                          │
 *   │ ──────────────────────────────────────── (↑) │
 *   │ Lo que escribes aquí                         │
 *   └──────────────────────────────────────────────┘
 *
 * Keys type into the card (not the app); the arrow (or return) puts the translation in
 * the text field. Language packs download once, with progress shown in the card.
 */
class TranslatePanelView(context: Context, private var theme: ThemeColors) : LinearLayout(context) {

    var onClose: (() -> Unit)? = null
    var onSwap: (() -> Unit)? = null
    var onPickLanguage: ((target: Boolean, anchor: View) -> Unit)? = null
    var onInsert: ((String) -> Unit)? = null
    /** Paste (shown while nothing is typed): the service fills the card from the clipboard. */
    var onPaste: (() -> Unit)? = null
    /** Whether the clipboard has text to paste (checked each time the card redraws). */
    var canPaste: () -> Boolean = { false }

    private val ui = GlassUi(context, theme)
    private val header = LinearLayout(context)
    private val fromPill = LinearLayout(context)
    private val toPill = LinearLayout(context)
    private val card = LinearLayout(context)
    private val sourceTv = TextView(context)
    private val resultRow = LinearLayout(context)
    private val resultTv = TextView(context)
    private val spinner = ProgressBar(context, null, android.R.attr.progressBarStyleSmall)
    private val insertBtn = ImageView(context)
    private val divider = View(context)
    private val pastePill = TextView(context)
    private val resultScroll = android.widget.ScrollView(context)

    private val source = StringBuilder()
    private var from = "en"
    private var to = "es"
    private var translation = ""
    private var state = State.READY
    private var status = ""

    private enum class State { READY, DOWNLOADING, ERROR }

    val sourceText: String get() = source.toString()
    val translationText: String get() = translation
    /** Lines the translation takes (tests). */
    fun resultTextForTest(): CharSequence = resultTv.text
    fun pasteShownForTest() = pastePill.visibility == View.VISIBLE

    init {
        orientation = VERTICAL
        setPadding(ui.dp(10f), ui.dp(6f), ui.dp(10f), ui.dp(6f))

        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.addView(fromPill)
        header.addView(TextView(context).apply {
            text = "⇄"; textSize = 16f; gravity = Gravity.CENTER
            layoutParams = LayoutParams(ui.dp(34f), ui.dp(30f))
            contentDescription = tr("Swap languages")
            setOnClickListener { onSwap?.invoke() }
            tag = "swap"
        })
        header.addView(toPill)
        header.addView(View(context), LayoutParams(0, 1, 1f))
        pastePill.apply {
            text = tr("Paste"); textSize = 14f; gravity = Gravity.CENTER
            setPadding(ui.dp(12f), 0, ui.dp(12f), 0)
            contentDescription = tr("Paste")
            tag = "paste"
            setOnClickListener { onPaste?.invoke() }
        }
        header.addView(pastePill, LayoutParams(LayoutParams.WRAP_CONTENT, ui.dp(30f)).apply { marginEnd = ui.dp(8f) })
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, ui.dp(34f)))

        card.orientation = HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        card.setPadding(ui.dp(14f), ui.dp(9f), ui.dp(8f), ui.dp(9f))
        val texts = LinearLayout(context).apply { orientation = VERTICAL }
        sourceTv.apply { textSize = 16f; maxLines = 1; ellipsize = TextUtils.TruncateAt.START; includeFontPadding = false }
        texts.addView(sourceTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        texts.addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, maxOf(1, (0.6f * ui.d).toInt())).apply {
            topMargin = ui.dp(7f); bottomMargin = ui.dp(7f)
        })
        resultRow.orientation = HORIZONTAL
        resultRow.gravity = Gravity.CENTER_VERTICAL
        spinner.layoutParams = LayoutParams(ui.dp(15f), ui.dp(15f)).apply { marginEnd = ui.dp(8f) }
        resultRow.addView(spinner)
        // Long translations wrap to 4 lines and scroll inside the card.
        resultTv.apply { textSize = 16f; includeFontPadding = false; typeface = ui.semibold }
        resultScroll.apply { isVerticalScrollBarEnabled = true; isFillViewport = false; addView(resultTv) }
        resultRow.addView(resultScroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        texts.addView(resultRow)
        card.addView(texts, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        insertBtn.apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val p = ui.dp(8f); setPadding(p, p, p, p)
            contentDescription = tr("Insert translation")
            layoutParams = LayoutParams(ui.dp(34f), ui.dp(34f)).apply { marginStart = ui.dp(10f) }
            setOnClickListener { if (translation.isNotBlank()) onInsert?.invoke(translation) }
        }
        card.addView(insertBtn)
        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(6f) })

        applyTheme(theme)
    }

    // ------------------------------------------------------------------ state

    fun setLanguages(from: String, to: String) {
        this.from = from; this.to = to
        buildPill(fromPill, TranslateLanguages.name(from), target = false)
        buildPill(toPill, TranslateLanguages.name(to), target = true)
        render()
    }

    fun append(text: String) { source.append(text); render() }

    fun deleteChar(): Boolean {
        if (source.isEmpty()) return false
        val cut = Character.offsetByCodePoints(source, source.length, -1)
        source.setLength(cut)
        if (source.isEmpty()) translation = ""
        render()
        return true
    }

    fun clear() { source.setLength(0); translation = ""; render() }

    fun setSource(text: String) { source.setLength(0); source.append(text); render() }

    fun showTranslation(text: String) { translation = text; state = State.READY; render() }

    fun showDownloading(languageName: String) { state = State.DOWNLOADING; status = tr("Downloading $languageName for offline use…"); render() }

    fun showError(message: String) { state = State.ERROR; status = message; render() }

    fun applyTheme(t: ThemeColors) {
        theme = t; ui.theme = t
        card.background = ui.rounded(ui.cardColor(), 18f, ui.hairline())
        divider.setBackgroundColor(t.separator)
        (header.findViewWithTag<TextView>("swap"))?.apply {
            setTextColor(t.accentBlue)
            background = RippleDrawable(ColorStateList.valueOf(ui.pressColor()), null,
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
        }
        spinner.indeterminateTintList = ColorStateList.valueOf(t.textSecondary)
        pastePill.setTextColor(t.textPrimary); pastePill.typeface = ui.semibold
        pastePill.background = RippleDrawable(ColorStateList.valueOf(ui.pressColor()), ui.rounded(ui.cardColor(), 15f, ui.hairline()), null)
        setLanguages(from, to)
    }

    private fun buildPill(pill: LinearLayout, label: String, target: Boolean) {
        pill.removeAllViews()
        pill.orientation = HORIZONTAL
        pill.gravity = Gravity.CENTER_VERTICAL
        pill.setPadding(ui.dp(12f), 0, ui.dp(9f), 0)
        pill.background = RippleDrawable(ColorStateList.valueOf(ui.pressColor()), ui.rounded(ui.cardColor(), 15f, ui.hairline()), null)
        pill.addView(ui.text(label, 14f, theme.textPrimary, bold = true))
        pill.addView(ImageView(context).apply {
            setImageDrawable(ui.icon("ic_chevron_right")); setColorFilter(theme.textSecondary); rotation = 90f
            layoutParams = LayoutParams(ui.dp(11f), ui.dp(11f)).apply { marginStart = ui.dp(5f) }
        })
        pill.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, ui.dp(30f))
        pill.isClickable = true
        pill.contentDescription = if (target) tr("Translate to $label") else tr("Translate from $label")
        pill.setOnClickListener { onPickLanguage?.invoke(target, pill) }
    }

    private fun render() {
        val caret = theme.accentBlue
        sourceTv.text = if (source.isEmpty()) {
            SpannableStringBuilder("▏" + tr("Type in ${TranslateLanguages.name(from)}")).apply {
                setSpan(ForegroundColorSpan(caret), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(theme.textSecondary), 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else SpannableStringBuilder(source).apply {
            append("▏"); setSpan(ForegroundColorSpan(caret), length - 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        sourceTv.setTextColor(theme.textPrimary)
        spinner.visibility = if (state == State.DOWNLOADING) View.VISIBLE else View.GONE
        when {
            state != State.READY -> { resultTv.text = status; resultTv.setTextColor(theme.textSecondary); resultTv.typeface = ui.regular; resultTv.textSize = 14f }
            translation.isBlank() -> { resultTv.text = TranslateLanguages.name(to); resultTv.setTextColor(theme.textSecondary); resultTv.typeface = ui.regular; resultTv.textSize = 16f }
            else -> { resultTv.text = translation; resultTv.setTextColor(theme.accentBlue); resultTv.typeface = ui.semibold; resultTv.textSize = 16f }
        }
        // At most 4 lines of translation; more scrolls.
        resultTv.post {
            val lines = resultTv.lineCount.coerceIn(1, 4)
            val h = resultTv.lineHeight * lines + resultTv.paddingTop + resultTv.paddingBottom
            if (resultScroll.layoutParams.height != h) { resultScroll.layoutParams.height = h; resultScroll.requestLayout() }
        }
        pastePill.visibility = if (source.isEmpty() && canPaste()) View.VISIBLE else View.GONE
        val ready = translation.isNotBlank() && state == State.READY
        insertBtn.setImageDrawable(ui.icon("ic_arrow_up"))
        insertBtn.setColorFilter(if (ready) theme.returnKeyText else theme.textSecondary)
        insertBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (ready) theme.accentBlue else ColorMath.withAlpha(theme.textSecondary, 0x33))
        }
        insertBtn.isEnabled = ready
    }

    /** Close button lives at the end of the header (added after construction so the header can stretch). */
    fun addCloseButton() {
        header.addView(ui.circleButton("ic_xmark", tr("Close Translate")) { onClose?.invoke() }.apply {
            layoutParams = LayoutParams(ui.dp(30f), ui.dp(30f))
        })
    }

    init { addCloseButton() }
}
