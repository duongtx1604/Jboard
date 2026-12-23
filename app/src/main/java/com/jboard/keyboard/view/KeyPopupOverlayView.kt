package com.jboard.keyboard.view

import android.content.Context
import android.graphics.Canvas
import android.view.View
import com.jboard.keyboard.layout.KeyDefinition
import com.jboard.keyboard.theme.ThemeColors

/**
 * Top-level overlay view that spans across the entire keyboard layout,
 * including above the suggestion strip.
 * Renders key magnifier balloons and long-press accent popups without
 * any view clipping or obstruction from sibling views.
 */
class KeyPopupOverlayView(context: Context) : View(context) {

    private val magnifierPopup = KeyMagnifierPopup()
    val cursorLoupe = CursorLoupe(context.resources.displayMetrics.density)

    private var activeKey: KeyDefinition? = null
    private var isLongPress = false
    private var currentTheme: ThemeColors = ThemeColors.Light
    private var keyboardView: JboardKeyboardView? = null

    // Floating iOS long-press accent/number popup (drawn directly above the pressed key, zero layout jump)
    private var accentKey: KeyDefinition? = null
    private var accentItems: List<String>? = null
    private var accentSelected: Int = 0
    private var accentOriginView: JboardKeyboardView? = null
    private var accentPopupLeft: Float = 0f
    private var accentCellW: Float = 0f
    private val accentFillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val accentShadowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val accentEdgePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
    }
    private val accentTextPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
    }
    private val accentRect = android.graphics.RectF()
    private val accentCellRect = android.graphics.RectF()

    init {
        isClickable = false
        isFocusable = false
        visibility = View.VISIBLE
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        setWillNotDraw(false)
    }

    fun setTheme(theme: ThemeColors) {
        this.currentTheme = theme
        invalidate()
    }

    fun showMagnifier(key: KeyDefinition, originView: JboardKeyboardView) {
        this.keyboardView = originView
        this.activeKey = key
        this.isLongPress = false
        magnifierPopup.model = originView.layout?.model
        magnifierPopup.modelTypeface = originView.modelTypeface()
        magnifierPopup.onKeyDown(key)
        invalidate()
    }

    fun hideMagnifier() {
        if (!isLongPress) {
            activeKey = null
            invalidate()
        }
    }

    fun showAccentPopup(key: KeyDefinition, originView: JboardKeyboardView, items: List<String>, selectedIndex: Int) {
        activeKey = null
        isLongPress = true
        accentKey = key
        accentOriginView = originView
        accentItems = items
        accentSelected = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        invalidate()
    }

    fun updateAccentSelection(selectedIndex: Int) {
        val items = accentItems ?: return
        val clamped = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        if (clamped != accentSelected) {
            accentSelected = clamped
            invalidate()
        }
    }

    fun hideAccentPopup() {
        isLongPress = false
        if (accentItems != null) {
            accentItems = null
            accentKey = null
            accentOriginView = null
            invalidate()
        }
    }

    fun accentIndexAtScreenX(screenX: Float): Int? {
        val items = accentItems ?: return null
        if (items.isEmpty() || accentCellW <= 0f) return null
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val localX = screenX - loc[0]
        return ((localX - accentPopupLeft) / accentCellW).toInt().coerceIn(0, items.lastIndex)
    }

    private fun originOffset(origin: View): Pair<Float, Float> {
        var ox = 0f
        var oy = 0f
        var v: View? = origin
        while (v != null && v !== this.parent && v !== this) {
            ox += v.x
            oy += v.y
            v = v.parent as? View
        }
        return ox to oy
    }

    private fun drawFloatingAccentPopup(canvas: Canvas, key: KeyDefinition, origin: JboardKeyboardView, items: List<String>) {
        val d = resources.displayMetrics.density
        val (ox, oy) = originOffset(origin)
        val kb = key.bounds
        val keyCenterX = ox + kb.centerX()
        val keyTopY = oy + kb.top

        val maxW = (width - 12f * d).coerceAtLeast(80f * d)
        val padH = 4f * d
        val cellW = minOf(42f * d, (maxW - padH * 2f) / items.size.coerceAtLeast(1)).coerceAtLeast(28f * d)
        val popupW = cellW * items.size + padH * 2f
        val popupH = 48f * d

        val left = (keyCenterX - popupW / 2f).coerceIn(6f * d, (width - 6f * d - popupW).coerceAtLeast(6f * d))
        // Float right above the pressed key; clamp inside overlay top so Q..P never clip off-screen.
        val top = (keyTopY - popupH - 4f * d).coerceAtLeast(2f * d)
        accentPopupLeft = left + padH
        accentCellW = cellW

        accentRect.set(left, top, left + popupW, top + popupH)
        val radius = 12f * d

        // Fast 2-layer soft drop shadow
        accentShadowPaint.color = if (currentTheme.isDark) 0x55000000 else 0x26000000
        canvas.save()
        canvas.translate(0f, 3f * d)
        canvas.drawRoundRect(accentRect, radius, radius, accentShadowPaint)
        canvas.restore()

        accentFillPaint.color = currentTheme.popupBackground
        canvas.drawRoundRect(accentRect, radius, radius, accentFillPaint)

        accentEdgePaint.strokeWidth = maxOf(1f, 0.6f * d)
        accentEdgePaint.color = if (currentTheme.isDark) 0x28FFFFFF else 0x18000000
        canvas.drawRoundRect(accentRect, radius, radius, accentEdgePaint)

        accentTextPaint.textSize = 20f * d
        // Always use authentic iOS Blue for the active selection pill so white text is
        // unmistakably crisp in both Light and Dark modes (even when graphite theme sets accentBlue to near-white).
        val selBg = if (currentTheme.isDark) 0xFF0A84FF.toInt() else 0xFF007AFF.toInt()
        for ((i, s) in items.withIndex()) {
            val cLeft = left + padH + i * cellW
            accentCellRect.set(cLeft + 1.5f * d, top + 4f * d, cLeft + cellW - 1.5f * d, top + popupH - 4f * d)
            val sel = i == accentSelected
            if (sel) {
                accentFillPaint.color = selBg
                canvas.drawRoundRect(accentCellRect, 8f * d, 8f * d, accentFillPaint)
            }
            accentTextPaint.color = if (sel) android.graphics.Color.WHITE else currentTheme.textPrimary
            accentTextPaint.typeface = if (com.jboard.keyboard.emoji.EmojiTextView.isEmoji(s))
                com.jboard.keyboard.emoji.EmojiTextView.loadedTypeface() ?: android.graphics.Typeface.DEFAULT
            else Motion.keyTypeface
            val fm = accentTextPaint.fontMetrics
            canvas.drawText(s, accentCellRect.centerX(), accentCellRect.centerY() - (fm.ascent + fm.descent) / 2f, accentTextPaint)
        }
    }


    /** Floating text loupe above the app's cursor (space-bar trackpad). Coordinates: this view. */
    fun showCursorLoupe(x: Float, top: Float, height: Float, before: String, after: String) {
        cursorLoupe.show(x, top, height, before, after)
        invalidate()
    }

    fun hideCursorLoupe() {
        if (cursorLoupe.visible) { cursorLoupe.hide(); invalidate() }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        cursorLoupe.draw(canvas, currentTheme, width.toFloat())
        val aItems = accentItems
        val aKey = accentKey
        val aOrigin = accentOriginView
        if (aItems != null && aKey != null && aOrigin != null) {
            drawFloatingAccentPopup(canvas, aKey, aOrigin, aItems)
            return
        }
        val key = activeKey ?: return
        val origin = keyboardView ?: return
        val density = resources.displayMetrics.density

        val (offsetX, offsetY) = originOffset(origin)

        canvas.save()
        canvas.translate(offsetX, offsetY)

        magnifierPopup.draw(canvas, key, currentTheme, density, origin.width.toFloat())

        canvas.restore()
        if (magnifierPopup.isAnimating()) postInvalidateOnAnimation()
    }
}
