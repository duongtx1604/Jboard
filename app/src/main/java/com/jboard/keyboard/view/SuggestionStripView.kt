package com.jboard.keyboard.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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
import com.jboard.keyboard.settings.TopBarSlotCatalog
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
    /** Unified callback when any of the 4 configurable corner slots is tapped (receives action id). */
    var onSlotTapped: ((String) -> Unit)? = null
    /** Long-press (420ms) callback on a configurable corner slot (e.g., language menu). */
    var onSlotLongPressed: ((String, RectF) -> Unit)? = null
    /** Settings › Swipe Gestures: -1 = swiped left (undo), 1 = right (redo). Null = off. */
    var onSwipe: ((Int) -> Unit)? = null
    private var swipeDownX = 0f
    private var swipeDownY = 0f
    private var swiped = false
    private var longPressConsumed = false
    private val longPressHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val longPressRunnable = Runnable {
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
        } else if (p in CORNER_SLOT_BASE until CORNER_SLOT_BASE + TopBarSlotCatalog.SLOT_COUNT) {
            val idx = p - CORNER_SLOT_BASE
            val actionId = cornerSlots[idx]
            if (actionId != TopBarSlotCatalog.ACTION_NONE && onSlotLongPressed != null) {
                longPressConsumed = true
                pressed = NONE
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                invalidate()
                onSlotLongPressed?.invoke(actionId, RectF(cornerSlotRects[idx]))
            }
        }
    }

    var showOrb = false
        set(v) { field = v; invalidate() }

    private var _showMicButton = true
    var showMicButton: Boolean
        get() = _showMicButton
        set(v) {
            _showMicButton = v
            cornerSlots[TopBarSlotCatalog.LEFT_OUTER] = if (v) {
                TopBarSlotCatalog.ACTION_DICTATION
            } else if (cornerSlots[TopBarSlotCatalog.LEFT_OUTER] == TopBarSlotCatalog.ACTION_DICTATION) {
                TopBarSlotCatalog.ACTION_NONE
            } else {
                cornerSlots[TopBarSlotCatalog.LEFT_OUTER]
            }
            invalidate()
        }

    var micActive = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private var _showClipboardButton = true
    var showClipboardButton: Boolean
        get() = _showClipboardButton
        set(v) {
            _showClipboardButton = v
            cornerSlots[TopBarSlotCatalog.RIGHT_OUTER] = if (v) {
                TopBarSlotCatalog.ACTION_CLIPBOARD
            } else if (cornerSlots[TopBarSlotCatalog.RIGHT_OUTER] == TopBarSlotCatalog.ACTION_CLIPBOARD) {
                TopBarSlotCatalog.ACTION_NONE
            } else {
                cornerSlots[TopBarSlotCatalog.RIGHT_OUTER]
            }
            invalidate()
        }

    /** Settings › Toolbar › ⋮ in the Prediction Bar: opens the tools bar. */
    private var _showToolsButton = false
    var showToolsButton: Boolean
        get() = _showToolsButton
        set(v) {
            _showToolsButton = v
            cornerSlots[TopBarSlotCatalog.RIGHT_INNER] = if (v) {
                TopBarSlotCatalog.ACTION_TOOLS
            } else if (cornerSlots[TopBarSlotCatalog.RIGHT_INNER] == TopBarSlotCatalog.ACTION_TOOLS) {
                TopBarSlotCatalog.ACTION_NONE
            } else {
                cornerSlots[TopBarSlotCatalog.RIGHT_INNER]
            }
            invalidate()
        }

    var onToolsRequested: (() -> Unit)? = null
    /** Incognito: a small eye-slash at the left of the bar says nothing is learned. */
    var incognito = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private val cornerSlots = arrayOf(
        TopBarSlotCatalog.ACTION_DICTATION,
        TopBarSlotCatalog.ACTION_NONE,
        TopBarSlotCatalog.ACTION_NONE,
        TopBarSlotCatalog.ACTION_CLIPBOARD
    )
    private val cornerSlotRects = Array(TopBarSlotCatalog.SLOT_COUNT) { RectF() }
    private var activeSlotActions: Set<String> = emptySet()
    private val iconCache = HashMap<String, Drawable?>()

    /**
     * The store theme's bar: its own tools while there is nothing to suggest, else three words
     * between its end buttons. It replaces the four corner slots. Null = Jboard's own bar.
     */
    var model: com.jboard.keyboard.theme.KeyboardModel? = null
        set(v) { if (field !== v) { field = v; toolsForced = false; invalidate() } }
    /** The user went back to the tools while words were showing (until the next words). */
    private var toolsForced = false
    private val toolRects = Array(5) { RectF() }
    private val toolActions = arrayOfNulls<String>(5)

    private fun showsWords(): Boolean = (hasSuggestions() && !toolsForced) || quickPaste != null || quickPasteMedia != null || status != null

    private fun computeModelRects(m: com.jboard.keyboard.theme.KeyboardModel) {
        val w = width.toFloat(); val h = height.toFloat()
        val words = showsWords()
        orbRect.setEmpty(); incognitoRect.setEmpty()
        cornerSlotRects.forEach { it.setEmpty() }
        val half = 24f * d
        for ((i, tool) in m.tools.withIndex()) {
            val end = i == 0 || i == m.tools.lastIndex
            toolActions[i] = when {
                !words -> tool.first
                !end -> null
                // Tools that open with a chevron keep it on the left while words show.
                i == 0 && !m.wordDividers -> SHOW_TOOLS
                else -> tool.first
            }
            val cx = if (words && i == 0 && !m.wordDividers) 0.058f * w else tool.second * w
            if (toolActions[i] == null) toolRects[i].setEmpty()
            else toolRects[i].set((cx - half).coerceAtLeast(0f), 0f, (cx + half).coerceAtMost(w), h)
        }
        val from = m.wordsFrom * w; val slotW = (m.wordsTo * w - from) / 3f
        for (i in 0..2) if (words) slotRects[i].set(from + slotW * i, 0f, from + slotW * (i + 1), h) else slotRects[i].setEmpty()
    }

    private fun drawModelTools(canvas: Canvas, m: com.jboard.keyboard.theme.KeyboardModel) {
        val words = showsWords()
        for (i in m.tools.indices) {
            val action = toolActions[i] ?: continue
            val r = toolRects[i]
            val cx = m.tools[i].second * width
            val x = if (action == SHOW_TOOLS) 0.058f * width else cx
            val cy = height / 2f
            val last = i == m.tools.lastIndex
            if (action != SHOW_TOOLS && (if (m.discOnlyLast) last else !last && !words)) {
                fillPaint.color = theme.toolDisc
                canvas.drawCircle(x, cy, m.discDp / 2f * d, fillPaint)
            }
            if (pressed == MODEL_TOOL_BASE + i) {
                fillPaint.color = theme.selectionFill
                canvas.drawCircle(x, cy, 17f * d, fillPaint)
            }
            val name = m.icon(if (action == SHOW_TOOLS) "back" else action)
            val on = action in activeSlotActions || (action == TopBarSlotCatalog.ACTION_DICTATION && micActive)
            iconCache.getOrPut(name) { drawable(name) }?.let {
                val s = (12f * d).toInt()
                it.setBounds(x.toInt() - s, cy.toInt() - s, x.toInt() + s, cy.toInt() + s)
                it.setTint(if (on) theme.accentBlue else theme.suggestionStripText)
                it.draw(canvas)
            }
            if (r.isEmpty) continue
        }
    }

    /** Tests: the tools on the bar right now, left to right. */
    fun modelToolsForTest(): List<String> { computeRects(); return if (model == null) emptyList() else toolActions.filterNotNull() }
    fun modelToolRectForTest(index: Int): RectF { computeRects(); return RectF(toolRects[index]) }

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
    private val pasteRect = RectF()
    private val pasteDismissRect = RectF()
    private val incognitoRect = RectF()
    private val incognitoIcon: Drawable? by lazy { drawable("ic_t_incognito") }
    private var pressed: Int = NONE
    private val clipboardIcon: Drawable? = drawable("ic_clipboard")
    private val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val emojiTypeface: Typeface? get() = EmojiTextView.getBundledTypeface(context)

    private fun drawable(name: String): Drawable? {
        val id = resources.getIdentifier(name, "drawable", context.packageName)
        return if (id != 0) ContextCompat.getDrawable(context, id)?.mutate() else null
    }

    private fun iconForAction(actionId: String): Drawable? {
        val name = TopBarSlotCatalog.drawableNameFor(actionId) ?: return null
        return iconCache.getOrPut(name) { drawable(name) }
    }

    private fun syncLegacyFlagsFromSlots() {
        _showMicButton = cornerSlots[TopBarSlotCatalog.LEFT_OUTER] == TopBarSlotCatalog.ACTION_DICTATION
        _showToolsButton = cornerSlots[TopBarSlotCatalog.RIGHT_INNER] == TopBarSlotCatalog.ACTION_TOOLS
        _showClipboardButton = cornerSlots[TopBarSlotCatalog.RIGHT_OUTER] == TopBarSlotCatalog.ACTION_CLIPBOARD
    }

    private fun isCornerSlotHighlighted(index: Int): Boolean {
        val actionId = cornerSlots[index]
        if (actionId == TopBarSlotCatalog.ACTION_NONE) return false
        return pressed == CORNER_SLOT_BASE + index ||
            (actionId == TopBarSlotCatalog.ACTION_DICTATION && micActive) ||
            actionId in activeSlotActions
    }

    private fun cornerSlotTint(index: Int): Int =
        if (isCornerSlotHighlighted(index)) theme.accentBlue else theme.textSecondary

    fun setTopBarSlots(leftOuter: String, leftInner: String, rightInner: String, rightOuter: String) {
        val n0 = TopBarSlotCatalog.normalizeAction(leftOuter)
        val n1 = TopBarSlotCatalog.normalizeAction(leftInner)
        val n2 = TopBarSlotCatalog.normalizeAction(rightInner)
        val n3 = TopBarSlotCatalog.normalizeAction(rightOuter)
        if (cornerSlots[0] == n0 && cornerSlots[1] == n1 &&
            cornerSlots[2] == n2 && cornerSlots[3] == n3
        ) return
        cornerSlots[0] = n0
        cornerSlots[1] = n1
        cornerSlots[2] = n2
        cornerSlots[3] = n3
        syncLegacyFlagsFromSlots()
        invalidate()
    }

    fun setTopBarSlots(slots: List<String>) {
        setTopBarSlots(
            slots.getOrElse(0) { TopBarSlotCatalog.ACTION_NONE },
            slots.getOrElse(1) { TopBarSlotCatalog.ACTION_NONE },
            slots.getOrElse(2) { TopBarSlotCatalog.ACTION_NONE },
            slots.getOrElse(3) { TopBarSlotCatalog.ACTION_NONE }
        )
    }

    fun setActiveSlotActions(active: Set<String>) {
        val normalized = active.map { TopBarSlotCatalog.normalizeAction(it) }
            .filter { it != TopBarSlotCatalog.ACTION_NONE }
            .toSet()
        if (activeSlotActions == normalized) return
        activeSlotActions = normalized
        invalidate()
    }

    fun topBarSlotsForTest(): List<String> = cornerSlots.toList()

    fun cornerSlotRectForTest(index: Int): RectF {
        computeRects()
        return RectF(cornerSlotRects[index])
    }

    fun incognitoRectForTest(): RectF {
        computeRects()
        return RectF(incognitoRect)
    }

    fun isCornerSlotHighlightedForTest(index: Int): Boolean = isCornerSlotHighlighted(index)

    fun cornerSlotTintForTest(index: Int): Int = cornerSlotTint(index)

    fun applyTheme(t: ThemeColors) {
        theme = t
        invalidate()
    }

    // ---------------------------------------------------------------- API

    fun setSuggestions(result: AutocorrectResult) {
        if (result.rawTypedWord != raw || result.centerCandidate != slots[1]) toolsForced = false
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
        var activeSlots = 0
        var hasIncognitoSlot = false
        for (i in 0 until TopBarSlotCatalog.SLOT_COUNT) {
            cornerSlotRects[i].setEmpty()
            val action = cornerSlots[i]
            if (action != TopBarSlotCatalog.ACTION_NONE) {
                activeSlots++
                if (action == TopBarSlotCatalog.ACTION_INCOGNITO) hasIncognitoSlot = true
            }
        }
        val btnDp = when {
            activeSlots >= 4 -> 36f
            activeSlots == 3 -> 38f
            else -> 44f
        }
        val btn = btnDp * d
        var left = 6f * d
        var right = w - 6f * d
        val m = model
        if (m != null) {
            computeModelRects(m)
            left = m.wordsFrom * w
            right = m.wordsTo * w
        } else {
        orbRect.setEmpty(); incognitoRect.setEmpty()
        // Left side in order: [leftOuter, leftInner]
        if (cornerSlots[TopBarSlotCatalog.LEFT_OUTER] != TopBarSlotCatalog.ACTION_NONE) {
            cornerSlotRects[TopBarSlotCatalog.LEFT_OUTER].set(left, 0f, left + btn, h)
            left += btn
        }
        if (cornerSlots[TopBarSlotCatalog.LEFT_INNER] != TopBarSlotCatalog.ACTION_NONE) {
            cornerSlotRects[TopBarSlotCatalog.LEFT_INNER].set(left, 0f, left + btn, h)
            left += btn
        }
        if (showOrb) { orbRect.set(left, 0f, left + btn, h); left += btn }
        if (incognito && !hasIncognitoSlot) { incognitoRect.set(left, 0f, left + 28f * d, h); left += 28f * d }
        // Right side in left-to-right order: [rightInner, rightOuter]
        if (cornerSlots[TopBarSlotCatalog.RIGHT_OUTER] != TopBarSlotCatalog.ACTION_NONE) {
            cornerSlotRects[TopBarSlotCatalog.RIGHT_OUTER].set(right - btn, 0f, right, h)
            right -= btn
        }
        if (cornerSlots[TopBarSlotCatalog.RIGHT_INNER] != TopBarSlotCatalog.ACTION_NONE) {
            cornerSlotRects[TopBarSlotCatalog.RIGHT_INNER].set(right - btn, 0f, right, h)
            right -= btn
        }
        }
        val availW = (right - left).coerceAtLeast(0f)
        val slotW = availW / 3f
        if (m == null || showsWords()) for (i in 0..2) slotRects[i].set(left + slotW * i, 0f, left + slotW * (i + 1), h)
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
        model?.let {
            // Not drawColor: this view isn't clipped, it would paint over the keys.
            if (Color.alpha(theme.suggestionStripBackground) != 0) {
                fillPaint.color = theme.suggestionStripBackground
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
            }
        }
        accentItems?.let { drawAccentBar(canvas, it); return }
        loupeBefore?.let { drawLoupe(canvas, it, loupeAfter); return }

        var activeSlots = 0
        for (i in 0 until TopBarSlotCatalog.SLOT_COUNT) {
            if (cornerSlots[i] != TopBarSlotCatalog.ACTION_NONE) activeSlots++
        }
        val iconSize = (if (activeSlots >= 4) 20f else 21f) * d
        val halfIcon = (iconSize / 2f).toInt()
        model?.let { drawModelTools(canvas, it) }
        for (i in 0 until TopBarSlotCatalog.SLOT_COUNT) {
            val actionId = cornerSlots[i]
            if (actionId == TopBarSlotCatalog.ACTION_NONE) continue
            val r = cornerSlotRects[i]
            if (r.isEmpty) continue
            iconForAction(actionId)?.let {
                val cx = r.centerX().toInt()
                val cy = r.centerY().toInt()
                it.setBounds(cx - halfIcon, cy - halfIcon, cx + halfIcon, cy + halfIcon)
                it.setTint(cornerSlotTint(i))
                it.draw(canvas)
            }
        }
        if (showOrb) {
            val r = 12f * d
            AssistantOrb.draw(canvas, orbRect.centerX(), orbRect.centerY(), if (pressed == ORB) r * 0.9f else r, theme.isDark,
                if (pressed == ORB) theme.textSecondary else theme.suggestionStripText)
        }
        if (!incognitoRect.isEmpty) incognitoIcon?.let {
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
        if (model != null && !showsWords()) return

        val drawDividers = hasSuggestions() && !quickPasteFullWidth && model?.wordDividers != false
        if (drawDividers) {
            linePaint.color = theme.separator
            linePaint.strokeWidth = maxOf(1f, 0.75f * d)
            for (i in 1..2) {
                val x = slotRects[i].left
                val inset = if (model != null) 0.22f else 0.28f
                canvas.drawLine(x, height * inset, x, height * (1f - inset), linePaint)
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
            if ((i == autocorrectSlot && model == null) || pressed == i) {
                fillPaint.color = if (pressed == i) theme.selectionFill else theme.suggestionAutocorrectBackground
                rect.set(r.left + 4f * d, r.top + 6f * d, r.right - 4f * d, r.bottom - 6f * d)
                canvas.drawRoundRect(rect, 9f * d, 9f * d, fillPaint)
            }
            val quoted = model == null && raw.isNotEmpty() && i != autocorrectSlot && text.equals(raw, ignoreCase = true)
            val display = if (quoted) "“$text”" else text
            if (i == emojiSlot) drawText(canvas, display, r, theme.suggestionStripText, 21f, emoji = true)
            else drawText(canvas, display, r, if (i == 1 && theme.suggestionHighlight != 0) theme.suggestionHighlight else theme.suggestionStripText, model?.stripTextDp ?: 16.5f)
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
            else -> model?.let { com.jboard.keyboard.theme.ModelFonts.regular(context, it) } ?: regular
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
        if (model != null) for (i in toolRects.indices) {
            val r = toolRects[i]
            if (toolActions[i] != null && r.contains(x, y))
                return if (y > r.bottom - kotlin.math.min(CORNER_EDGE_GUARD_DP * d, r.height() * 0.25f)) NONE else MODEL_TOOL_BASE + i
        }
        for (i in 0 until TopBarSlotCatalog.SLOT_COUNT) {
            val r = cornerSlotRects[i]
            if (cornerSlots[i] != TopBarSlotCatalog.ACTION_NONE && !r.isEmpty && r.contains(x, y)) {
                // Edge guard: a thumb reaching for the top key row (q…p) that lands a hair too high
                // must not open Clipboard / Tools and swallow the next keys (S20 benchmark: one such
                // slip lost 29 taps). Corner buttons ignore their bottom band (≤ 10 dp, ≤ 25 %).
                val guard = kotlin.math.min(CORNER_EDGE_GUARD_DP * d, r.height() * 0.25f)
                if (y > r.bottom - guard) return NONE
                return CORNER_SLOT_BASE + i
            }
        }
        if (status != null) return STATUS
        if (!orbRect.isEmpty && orbRect.contains(x, y)) return ORB
        if (!pasteDismissRect.isEmpty && pasteDismissRect.contains(x, y)) return PASTE_DISMISS
        if (!pasteRect.isEmpty && pasteRect.contains(x, y)) return PASTE
        if (quickPasteFullWidth) return NONE
        for (i in 0..2) {
            if (i == 1 && !pasteRect.isEmpty) continue
            if (slotRects[i].contains(x, y) && slots[i].isNotBlank()) return i
        }
        return NONE
    }

    override fun onDetachedFromWindow() {
        longPressHandler.removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longPressHandler.removeCallbacks(longPressRunnable)
                computeRects()
                pressed = hit(e.x, e.y)
                swipeDownX = e.x; swipeDownY = e.y; swiped = false; longPressConsumed = false
                if ((pressed in 0..2 && onCandidateLongPressed != null) ||
                    (pressed in CORNER_SLOT_BASE until CORNER_SLOT_BASE + TopBarSlotCatalog.SLOT_COUNT &&
                        onSlotLongPressed != null)
                ) {
                    longPressHandler.postDelayed(longPressRunnable, LONG_PRESS_DELAY_MS)
                }
                invalidate()
                return pressed != NONE || (onSwipe != null && accentItems == null)
            }
            MotionEvent.ACTION_MOVE -> {
                if (longPressConsumed) return true
                val dx = e.x - swipeDownX
                val dy = e.y - swipeDownY
                if (kotlin.math.hypot(dx, dy) > 14f * d) {
                    longPressHandler.removeCallbacks(longPressRunnable)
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
                longPressHandler.removeCallbacks(longPressRunnable)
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
                    when {
                        p >= MODEL_TOOL_BASE -> toolActions.getOrNull(p - MODEL_TOOL_BASE)?.let {
                            if (it == SHOW_TOOLS) { toolsForced = true; invalidate() } else onSlotTapped?.invoke(it)
                        }
                        p in CORNER_SLOT_BASE until CORNER_SLOT_BASE + TopBarSlotCatalog.SLOT_COUNT -> {
                            val actionId = cornerSlots[p - CORNER_SLOT_BASE]
                            if (actionId != TopBarSlotCatalog.ACTION_NONE) {
                                val slotCallback = onSlotTapped
                                if (slotCallback != null) {
                                    slotCallback.invoke(actionId)
                                } else {
                                    when (actionId) {
                                        TopBarSlotCatalog.ACTION_DICTATION -> onMicRequested?.invoke()
                                        TopBarSlotCatalog.ACTION_CLIPBOARD -> onClipboardRequested?.invoke()
                                        TopBarSlotCatalog.ACTION_TOOLS -> onToolsRequested?.invoke()
                                    }
                                }
                            }
                        }
                        p == ORB -> onWritingToolsRequested?.invoke()
                        p == PASTE -> {
                            val media = quickPasteMedia
                            if (media != null) onQuickPasteMediaSelected?.invoke(media)
                            else quickPaste?.let { onQuickPasteSelected?.invoke(it) }
                        }
                        p == PASTE_DISMISS -> {
                            quickPaste = null
                            quickPasteMedia = null
                            invalidate()
                            onQuickPasteDismissed?.invoke()
                        }
                        p == STATUS -> onStatusTapped?.invoke()
                        p in 0..2 -> slots[p].takeIf { it.isNotBlank() }?.let { onCandidateSelected?.invoke(it) }
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressHandler.removeCallbacks(longPressRunnable)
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
        private const val LONG_PRESS_DELAY_MS = 420L
        /** Bottom band of the corner buttons that doesn't count as a tap on them (see [hit]). */
        const val CORNER_EDGE_GUARD_DP = 10f
        private const val NONE = -1
        private const val ORB = 10
        private const val PASTE = 12
        private const val STATUS = 13
        private const val PASTE_DISMISS = 16
        private const val CORNER_SLOT_BASE = 20
        private const val MODEL_TOOL_BASE = 40
        /** The chevron that swaps the words for the tools. */
        private const val SHOW_TOOLS = "show_tools"
    }
}
