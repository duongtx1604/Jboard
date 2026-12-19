package com.jboard.keyboard.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.jboard.keyboard.dictionary.AutocorrectResult
import com.jboard.keyboard.emoji.EmojiTextView
import com.jboard.keyboard.theme.ThemeColors

/**
 * The iOS prediction bar above the keys, drawn in one pass (no child views).
 *
 * Modes, in priority order:
 *  - accent bar: long-press variants of a key spread across the bar (iOS 26),
 *  - dictation status: what the recogniser is hearing,
 *  - predictions: three slots split by thin separators; the literal typed word is
 *    quoted and an autocorrection sits on a white pill, like iOS.
 * Optional buttons: Siri orb (Writing Tools) on the left, clipboard on the right.
 */
class SuggestionStripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onCandidateSelected: ((String) -> Unit)? = null
    /** Long-press on a suggestion slot: offers to remove/hide that word from future suggestions. */
    var onCandidateLongPressed: ((String, RectF) -> Unit)? = null
    var onQuickPasteSelected: ((String) -> Unit)? = null
    var onQuickPasteMediaSelected: ((com.jboard.keyboard.clipboard.ClipboardEntry) -> Unit)? = null
    var onQuickPasteDismissed: (() -> Unit)? = null
    var onWritingToolsRequested: (() -> Unit)? = null
    var onClipboardRequested: (() -> Unit)? = null
    var onMicRequested: (() -> Unit)? = null
    var onStatusTapped: (() -> Unit)? = null
    /** Settings › Swipe Gestures: -1 = swiped left (undo), 1 = right (redo). Null = off. */
    var onSwipe: ((Int) -> Unit)? = null
    private var swipeDownX = 0f
    private var swipeDownY = 0f
    private var swiped = false
    private var longPressConsumed = false
    private val longPressHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val candidateLongPressRunnable = Runnable {
        val p = pressed
        if (p in 0..2) {
            val word = slots[p]
            if (word.isNotBlank()) {
                longPressConsumed = true
                pressed = NONE
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                invalidate()
                onCandidateLongPressed?.invoke(word, RectF(slotRects[p]))
            }
        }
    }

    var showOrb = false
        set(v) { field = v; invalidate() }
    var showMicButton = true
        set(v) { field = v; invalidate() }
    var micActive = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var showClipboardButton = true
        set(v) { field = v; invalidate() }
    /** Settings › Toolbar › ⋮ in the Prediction Bar: opens the tools bar. */
    var showToolsButton = false
        set(v) { field = v; invalidate() }
    var onToolsRequested: (() -> Unit)? = null
    /** Incognito: a small eye-slash at the left of the bar says nothing is learned. */
    var incognito = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private var theme: ThemeColors = ThemeColors.Light
    private val slots = arrayOf("", "", "")
    private var raw = ""
    private var autocorrectSlot = -1
    private var emojiSlot = -1
    private var quickPaste: String? = null
    private var quickPasteMedia: com.jboard.keyboard.clipboard.ClipboardEntry? = null
    private var quickPasteFullWidth = false
    private var status: String? = null
    private var accentItems: List<String>? = null
    private var loupeBefore: String? = null
    private var loupeAfter = ""
    private var accentSelected = -1

    private val d = resources.displayMetrics.density
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val slotRects = Array(3) { RectF() }
    private val orbRect = RectF()
    private val micRect = RectF()
    private val clipRect = RectF()
    private val pasteRect = RectF()
    private val pasteDismissRect = RectF()
    private val toolsRect = RectF()
    private val incognitoRect = RectF()
    private val toolsIcon: Drawable? by lazy { drawable("ic_more_vert") }
    private val incognitoIcon: Drawable? by lazy { drawable("ic_t_incognito") }
    private var pressed: Int = NONE
    private val clipboardIcon: Drawable? = drawable("ic_clipboard")
    private val micIcon: Drawable? = drawable("ic_dictation")
    private val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val emojiTypeface: Typeface? get() = EmojiTextView.getBundledTypeface(context)

    private fun drawable(name: String): Drawable? {
        val id = resources.getIdentifier(name, "drawable", context.packageName)
        return if (id != 0) ContextCompat.getDrawable(context, id)?.mutate() else null
    }

    fun applyTheme(t: ThemeColors) {
        theme = t
        invalidate()
    }

    // ---------------------------------------------------------------- API

    fun setSuggestions(result: AutocorrectResult) {
        raw = result.rawTypedWord
        slots[0] = result.leftCandidate
        slots[1] = result.centerCandidate
        slots[2] = result.suggestedEmoji ?: result.rightCandidate
        emojiSlot = if (result.suggestedEmoji != null) 2 else -1
        autocorrectSlot = if (result.isAutocorrectCandidate && result.centerCandidate.isNotBlank() &&
            !result.centerCandidate.equals(raw, ignoreCase = true)) 1 else -1
        invalidate()
    }

    /** Tests: the three words currently in the bar. */
    fun visibleSuggestionsForTest(): List<String> = slots.toList()

    fun clearSuggestions() {
        slots.fill("")
        raw = ""
        autocorrectSlot = -1
        emojiSlot = -1
        invalidate()
    }

    /**
     * Calm, non-jarring visual feedback right after Backspace reverts an autocorrection or
     * text-replacement expansion: gently cross-fades the strip (160ms) showing the restored
     * original word in the left slot and the reverted candidate in the center slot for 1-tap restore.
     */
    fun showSmoothUndoRevert(original: String, revertedFrom: String) {
        val orig = original.trim()
        val prev = revertedFrom.trim()
        if (orig.isEmpty()) return
        raw = orig
        slots[0] = orig
        slots[1] = if (prev.isNotEmpty() && !prev.equals(orig, ignoreCase = true)) prev else ""
        slots[2] = ""
        autocorrectSlot = -1
        emojiSlot = -1
        invalidate()
        animate().cancel()
        alpha = 0.35f
        translationY = 4f * resources.displayMetrics.density
        animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(160L)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()
    }

    /** The clip the bar offers to paste right now, if any. */
    val quickPasteText: String? get() = quickPaste

    fun showQuickPaste(text: String?) {
        quickPasteMedia = null
        quickPaste = text?.takeIf { it.isNotBlank() }
        invalidate()
    }

    fun showQuickPasteMedia(entry: com.jboard.keyboard.clipboard.ClipboardEntry?) {
        quickPaste = null
        quickPasteMedia = entry
        invalidate()
    }

    fun setDictationStatus(text: String?) {
        status = text
        invalidate()
    }

    /** Long-press accent bar; pass null to hide it. */
    fun showAccentBar(items: List<String>?, selected: Int) {
        accentItems = items
        accentSelected = selected
        invalidate()
    }

    /**
     * Cursor loupe (space-bar trackpad): the text around the cursor, magnified, with the
     * insertion point in it — like the iOS magnifier. Pass null to hide.
     */
    fun showLoupe(before: String?, after: String = "") {
        loupeBefore = before
        loupeAfter = after
        invalidate()
    }

    fun hasSuggestions() = slots.any { it.isNotBlank() }

    // ---------------------------------------------------------------- layout

    private fun computeRects() {
        val h = height.toFloat()
        val w = width.toFloat()
        val btn = 44f * d
        var left = 6f * d
        var right = w - 6f * d
        orbRect.setEmpty(); micRect.setEmpty(); clipRect.setEmpty(); toolsRect.setEmpty(); incognitoRect.setEmpty()
        if (showMicButton) { micRect.set(left, 0f, left + btn, h); left += btn }
        if (showOrb) { orbRect.set(left, 0f, left + btn, h); left += btn }
        if (incognito) { incognitoRect.set(left, 0f, left + 28f * d, h); left += 28f * d }
        if (showClipboardButton) { clipRect.set(right - btn, 0f, right, h); right -= btn }
        if (showToolsButton) { toolsRect.set(right - btn * 0.8f, 0f, right, h); right -= btn * 0.8f }
        val availW = (right - left).coerceAtLeast(0f)
        val slotW = availW / 3f
        for (i in 0..2) slotRects[i].set(left + slotW * i, 0f, left + slotW * (i + 1), h)
        pasteRect.setEmpty()
        pasteDismissRect.setEmpty()
        quickPasteFullWidth = false
        // Samsung Keyboard style: quick-paste occupies the center suggestion slot (1/3 width)
        // when there is room alongside side suggestions. When no suggestions are shown, or when
        // slot 1 is too narrow (< 115dp, e.g. Floating 240-306dp or multiple chrome icons),
        // widen smoothly up to the full available strip width so quick-paste stays readable.
        if ((quickPaste != null || quickPasteMedia != null) && (!hasSuggestions() || raw.isBlank())) {
            val minCenterW = MIN_QUICK_PASTE_SLOT_WIDTH_DP * d
            val minSideW = MIN_SIDE_SLOT_WIDTH_DP * d
            val hasSideSuggestions = slots[0].isNotBlank() || slots[2].isNotBlank()
            val useFullStrip = !hasSuggestions() || !hasSideSuggestions || availW < minCenterW + 2f * minSideW
            val pillLeft: Float
            val pillRight: Float
            if (useFullStrip) {
                quickPasteFullWidth = true
                pillLeft = left + 3f * d
                pillRight = right - 3f * d
            } else if (slotW < minCenterW) {
                val sideW = (availW - minCenterW) / 2f
                slotRects[0].set(left, 0f, left + sideW, h)
                slotRects[1].set(left + sideW, 0f, right - sideW, h)
                slotRects[2].set(right - sideW, 0f, right, h)
                pillLeft = slotRects[1].left + 3f * d
                pillRight = slotRects[1].right - 3f * d
            } else {
                val center = slotRects[1]
                pillLeft = center.left + 3f * d
                pillRight = center.right - 3f * d
            }
            if (pillRight - pillLeft > 44f * d) {
                pasteRect.set(pillLeft, h * 0.14f, pillRight, h * 0.86f)
                val dismissW = minOf(22f * d, (pillRight - pillLeft) * 0.28f)
                pasteDismissRect.set(pillRight - dismissW, pasteRect.top, pillRight, pasteRect.bottom)
            } else {
                quickPasteFullWidth = false
            }
        }
    }

    fun pasteRectForTest(): RectF {
        computeRects()
        return RectF(pasteRect)
    }

    fun slotRectForTest(index: Int): RectF {
        computeRects()
        return RectF(slotRects[index])
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY)
            MeasureSpec.getSize(heightMeasureSpec) else (44f * d).toInt()
        setMeasuredDimension(w, h)
    }

    // ---------------------------------------------------------------- drawing

    override fun onDraw(canvas: Canvas) {
        computeRects()
        accentItems?.let { drawAccentBar(canvas, it); return }
        loupeBefore?.let { drawLoupe(canvas, it, loupeAfter); return }

        if (showMicButton) {
            micIcon?.let {
                val s = (21f * d).toInt()
                val cx = micRect.centerX().toInt(); val cy = micRect.centerY().toInt()
                it.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
                it.setTint(if (pressed == MIC || micActive) theme.accentBlue else theme.textSecondary)
                it.draw(canvas)
            }
        }
        if (showOrb) {
            val r = 12f * d
            AssistantOrb.draw(canvas, orbRect.centerX(), orbRect.centerY(), if (pressed == ORB) r * 0.9f else r, theme.isDark,
                if (pressed == ORB) theme.textSecondary else theme.suggestionStripText)
        }
        if (showClipboardButton) {
            clipboardIcon?.let {
                val s = (21f * d).toInt()
                val cx = clipRect.centerX().toInt(); val cy = clipRect.centerY().toInt()
                it.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
                it.setTint(if (pressed == CLIP) theme.accentBlue else theme.textSecondary)
                it.draw(canvas)
            }
        }

        if (showToolsButton) toolsIcon?.let {
            val s = (22f * d).toInt()
            val cx = toolsRect.centerX().toInt(); val cy = toolsRect.centerY().toInt()
            it.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
            it.setTint(if (pressed == TOOLS) theme.accentBlue else theme.textSecondary)
            it.draw(canvas)
        }
        if (incognito) incognitoIcon?.let {
            val s = (18f * d).toInt()
            val cx = incognitoRect.centerX().toInt(); val cy = incognitoRect.centerY().toInt()
            it.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
            it.setTint(theme.textSecondary)
            it.draw(canvas)
        }

        val st = status
        if (st != null) {
            val area = RectF(slotRects[0].left, 0f, slotRects[2].right, height.toFloat())
            drawText(canvas, st, area, theme.textSecondary, 15.5f, bold = false, ellipsizeStart = true)
            return
        }

        val showQuickPasteCenter = !pasteRect.isEmpty && (quickPasteMedia != null || quickPaste != null)
        if (!hasSuggestions() && !showQuickPasteCenter) return

        val drawDividers = hasSuggestions() && !quickPasteFullWidth
        if (drawDividers) {
            linePaint.color = theme.separator
            linePaint.strokeWidth = maxOf(1f, 0.75f * d)
            for (i in 1..2) {
                val x = slotRects[i].left
                canvas.drawLine(x, height * 0.28f, x, height * 0.72f, linePaint)
            }
        }
        for (i in 0..2) {
            if (i == 1 && showQuickPasteCenter) {
                val media = quickPasteMedia
                val qp = quickPaste
                fillPaint.color = if (pressed == PASTE) theme.selectionFill else theme.suggestionAutocorrectBackground
                val r = pasteRect.height() / 2f
                canvas.drawRoundRect(pasteRect, r, r, fillPaint)
                clipboardIcon?.let {
                    val s = (13.5f * d).toInt()
                    val cx = (pasteRect.left + 12f * d).toInt()
                    val cy = pasteRect.centerY().toInt()
                    it.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
                    it.setTint(theme.accentBlue)
                    it.draw(canvas)
                }
                rect.set(pasteRect.left + 20f * d, pasteRect.top, pasteDismissRect.left, pasteRect.bottom)
                val label = if (media != null) {
                    "🖼️ ${com.jboard.keyboard.i18n.tr("Image")}"
                } else {
                    qp!!.take(60).trim().replace(WHITESPACE_REGEX, " ")
                }
                drawText(canvas, label, rect, theme.suggestionStripText, 13.5f)
                drawText(canvas, "×", pasteDismissRect, if (pressed == PASTE_DISMISS) theme.accentBlue else theme.textSecondary, 14.5f)
                continue
            }
            if (quickPasteFullWidth) continue
            val text = slots[i]
            if (text.isBlank()) continue
            val r = slotRects[i]
            if (i == autocorrectSlot || pressed == i) {
                fillPaint.color = if (pressed == i) theme.selectionFill else theme.suggestionAutocorrectBackground
                rect.set(r.left + 4f * d, r.top + 6f * d, r.right - 4f * d, r.bottom - 6f * d)
                canvas.drawRoundRect(rect, 9f * d, 9f * d, fillPaint)
            }
            val quoted = raw.isNotEmpty() && i != autocorrectSlot && text.equals(raw, ignoreCase = true)
            val display = if (quoted) "“$text”" else text
            if (i == emojiSlot) drawText(canvas, display, r, theme.suggestionStripText, 21f, emoji = true)
            else drawText(canvas, display, r, theme.suggestionStripText, 16.5f)
        }
    }

    /** Left edge and width of the accent bar's cells (shared by drawing and hit testing). */
    private fun accentCells(n: Int): Pair<Float, Float> {
        val panelW = width - 8f * d
        val cellW = minOf((panelW - 8f * d) / n, 52f * d)
        return (width / 2f - cellW * n / 2f) to cellW
    }

    /**
     * Index of the accent under [screenX] (the finger), or null when the bar isn't
     * showing. Past either end it clamps to the first / last letter.
     */
    fun accentIndexAtScreenX(screenX: Float): Int? {
        val items = accentItems ?: return null
        if (width == 0) return null
        val loc = IntArray(2); getLocationOnScreen(loc)
        val (left, cellW) = accentCells(items.size)
        return ((screenX - loc[0] - left) / cellW).toInt().coerceIn(0, items.lastIndex)
    }

    private fun drawAccentBar(canvas: Canvas, items: List<String>) {
        val h = height.toFloat()
        val panel = RectF(4f * d, 2f * d, width - 4f * d, h - 2f * d)
        fillPaint.color = theme.popupShadow
        rect.set(panel); rect.offset(0f, 1f * d)
        canvas.drawRoundRect(rect, 14f * d, 14f * d, fillPaint)
        fillPaint.color = theme.popupBackground
        canvas.drawRoundRect(panel, 14f * d, 14f * d, fillPaint)
        val (left, cellW) = accentCells(items.size)
        var x = left
        for ((i, s) in items.withIndex()) {
            val cell = RectF(x, panel.top + 4f * d, x + cellW, panel.bottom - 4f * d)
            if (i == accentSelected) {
                fillPaint.color = theme.selectionFill
                rect.set(cell); rect.inset(2f * d, 0f)
                canvas.drawRoundRect(rect, 10f * d, 10f * d, fillPaint)
            }
            drawText(canvas, s, cell, theme.textPrimary, 21f, emoji = com.jboard.keyboard.emoji.EmojiTextView.isEmoji(s))
            x += cellW
        }
    }

    private val caretPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val loupeGlass = GlassBubble(resources.displayMetrics.density)

    private fun drawLoupe(canvas: Canvas, before: String, after: String) {
        val h = height.toFloat()
        val w = minOf(width * 0.82f, 360f * d)
        val panel = RectF((width - w) / 2f, 3f * d, (width + w) / 2f, h - 3f * d)
        val r = panel.height() / 2f
        loupeGlass.draw(canvas, panel, theme, floating = false)

        // Magnified text: everything left of the caret ends at the centre, the rest starts there.
        textPaint.textSize = 21f * d
        textPaint.typeface = regular
        textPaint.color = theme.textPrimary
        val fm = textPaint.fontMetrics
        val baseline = panel.centerY() - (fm.ascent + fm.descent) / 2f
        val cx = panel.centerX()
        canvas.save()
        canvas.clipRect(panel.left + r * 0.6f, panel.top, panel.right - r * 0.6f, panel.bottom)
        val left = before.replace('\n', ' ')
        val right = after.replace('\n', ' ')
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(left, cx - 2f * d, baseline, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(right, cx + 2f * d, baseline, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
        canvas.restore()
        // iOS-style caret
        caretPaint.color = theme.accentBlue
        canvas.drawRoundRect(RectF(cx - 1.2f * d, panel.top + 8f * d, cx + 1.2f * d, panel.bottom - 8f * d), 1.2f * d, 1.2f * d, caretPaint)
    }

    private fun drawText(
        canvas: Canvas, text: String, area: RectF, color: Int, sizeSp: Float,
        bold: Boolean = false, emoji: Boolean = false, ellipsizeStart: Boolean = false
    ) {
        textPaint.color = color
        textPaint.textSize = sizeSp * d
        textPaint.typeface = when {
            emoji -> emojiTypeface ?: Typeface.DEFAULT
            bold -> Typeface.DEFAULT_BOLD
            else -> regular
        }
        val avail = area.width() - 10f * d
        // Like iOS: a long word first shrinks a little, then is cut with "…" so it never
        // runs over the dividers (measured by hand; TextUtils.ellipsize isn't reliable everywhere).
        val full = textPaint.textSize
        // Long text (a pasted key, an article) is cut to what could ever fit first, then the
        // longest part that fits is found by halving (never one character at a time).
        val src = if (text.length > 160) (if (ellipsizeStart) text.takeLast(160) else text.take(160)) else text
        while (textPaint.measureText(src) > avail && textPaint.textSize > full * 0.8f) textPaint.textSize -= 0.5f * d
        val fitted = if (src.length == text.length && textPaint.measureText(text) <= avail) text else {
            var lo = 0; var hi = src.length
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                val cand = if (ellipsizeStart) "…" + src.takeLast(mid) else src.take(mid) + "…"
                if (textPaint.measureText(cand) <= avail) lo = mid else hi = mid - 1
            }
            if (ellipsizeStart) "…" + src.takeLast(lo) else src.take(lo) + "…"
        }
        val fm = textPaint.fontMetrics
        canvas.drawText(fitted, area.centerX(), area.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    // ---------------------------------------------------------------- touch

    private fun hit(x: Float, y: Float): Int {
        if (accentItems != null) return NONE
        if (!micRect.isEmpty && micRect.contains(x, y)) return MIC
        if (status != null) return STATUS
        if (!orbRect.isEmpty && orbRect.contains(x, y)) return ORB
        if (!clipRect.isEmpty && clipRect.contains(x, y)) return CLIP
        if (!toolsRect.isEmpty && toolsRect.contains(x, y)) return TOOLS
        if (!pasteDismissRect.isEmpty && pasteDismissRect.contains(x, y)) return PASTE_DISMISS
        if (!pasteRect.isEmpty && pasteRect.contains(x, y)) return PASTE
        if (quickPasteFullWidth) return NONE
        for (i in 0..2) {
            if (i == 1 && !pasteRect.isEmpty) continue
            if (slotRects[i].contains(x, y) && slots[i].isNotBlank()) return i
        }
        return NONE
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longPressHandler.removeCallbacks(candidateLongPressRunnable)
                computeRects()
                pressed = hit(e.x, e.y)
                swipeDownX = e.x; swipeDownY = e.y; swiped = false; longPressConsumed = false
                if (pressed in 0..2 && onCandidateLongPressed != null) {
                    longPressHandler.postDelayed(candidateLongPressRunnable, 420L)
                }
                invalidate()
                return pressed != NONE || (onSwipe != null && accentItems == null)
            }
            MotionEvent.ACTION_MOVE -> {
                if (longPressConsumed) return true
                val dx = e.x - swipeDownX
                val dy = e.y - swipeDownY
                if (kotlin.math.hypot(dx, dy) > 14f * d) {
                    longPressHandler.removeCallbacks(candidateLongPressRunnable)
                }
                if (onSwipe != null && !swiped && kotlin.math.abs(dx) > 56 * resources.displayMetrics.density &&
                    kotlin.math.abs(dx) > 2 * kotlin.math.abs(dy)) {
                    swiped = true
                    pressed = NONE
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                longPressHandler.removeCallbacks(candidateLongPressRunnable)
                if (longPressConsumed) {
                    longPressConsumed = false
                    pressed = NONE
                    invalidate()
                    return true
                }
                if (swiped) {
                    swiped = false
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    onSwipe?.invoke(if (e.x < swipeDownX) -1 else 1)
                    return true
                }
                val p = pressed
                pressed = NONE
                invalidate()
                if (p != NONE && hit(e.x, e.y) == p) {
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    when (p) {
                        MIC -> onMicRequested?.invoke()
                        ORB -> onWritingToolsRequested?.invoke()
                        CLIP -> onClipboardRequested?.invoke()
                        TOOLS -> onToolsRequested?.invoke()
                        PASTE -> {
                            val media = quickPasteMedia
                            if (media != null) onQuickPasteMediaSelected?.invoke(media)
                            else quickPaste?.let { onQuickPasteSelected?.invoke(it) }
                        }
                        PASTE_DISMISS -> {
                            quickPaste = null
                            quickPasteMedia = null
                            invalidate()
                            onQuickPasteDismissed?.invoke()
                        }
                        STATUS -> onStatusTapped?.invoke()
                        else -> slots[p].takeIf { it.isNotBlank() }?.let { onCandidateSelected?.invoke(it) }
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressHandler.removeCallbacks(candidateLongPressRunnable)
                longPressConsumed = false
                pressed = NONE
                invalidate()
                return true
            }
        }
        return true
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private const val MIN_QUICK_PASTE_SLOT_WIDTH_DP = 115f
        private const val MIN_SIDE_SLOT_WIDTH_DP = 48f
        private const val NONE = -1
        private const val ORB = 10
        private const val CLIP = 11
        private const val PASTE = 12
        private const val STATUS = 13
        private const val TOOLS = 14
        private const val MIC = 15
        private const val PASTE_DISMISS = 16
    }
}
