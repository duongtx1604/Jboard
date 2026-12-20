package com.jboard.keyboard.view

import com.jboard.keyboard.i18n.tr

import android.content.Context
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.jboard.keyboard.theme.ColorMath
import com.jboard.keyboard.theme.ThemeColors

/**
 * iOS 26 style popup menu (globe / emoji long-press, "⋯" on wide screens): a big
 * rounded glass card with plain text rows, the current choice on a gray pill and
 * an optional row of icon buttons (the one-handed keyboard positions).
 */
class JboardContextMenu(
    private val context: Context,
    private val theme: ThemeColors
) {
    data class Item(val title: String, val selected: Boolean = false, val action: () -> Unit)
    data class IconItem(val icon: String, val selected: Boolean, val description: String, val action: () -> Unit)
    data class ChipItem(val label: String, val action: () -> Unit)

    private sealed class MenuEntry {
        data class ChipRowEntry(val chips: List<ChipItem>) : MenuEntry()
        data class TextItemEntry(val item: Item) : MenuEntry()
        data class IconRowEntry(val icons: MutableList<IconItem>) : MenuEntry()
    }

    private val entries = mutableListOf<MenuEntry>()
    private var popup: PopupWindow? = null
    private val d = context.resources.displayMetrics.density

    private data class HitTarget(
        val view: View,
        val selected: Boolean,
        val isChip: Boolean,
        val action: () -> Unit
    )
    private val hitTargets = mutableListOf<HitTarget>()
    private var hoveredTarget: HitTarget? = null
    private var scrollContainer: ScrollView? = null
    private val screenLoc = IntArray(2)
    private val scrollLoc = IntArray(2)

    fun chipRow(chips: List<Pair<String, () -> Unit>>) = apply {
        if (chips.isNotEmpty()) {
            entries += MenuEntry.ChipRowEntry(chips.map { ChipItem(it.first, it.second) })
        }
    }
    fun item(title: String, selected: Boolean = false, action: () -> Unit) = apply {
        entries += MenuEntry.TextItemEntry(Item(title, selected, action))
    }
    fun iconItem(icon: String, selected: Boolean, description: String, action: () -> Unit) = apply {
        val ic = IconItem(icon, selected, description, action)
        val last = entries.lastOrNull()
        if (last is MenuEntry.IconRowEntry) {
            last.icons += ic
        } else {
            entries += MenuEntry.IconRowEntry(mutableListOf(ic))
        }
    }

    val isShowing: Boolean get() = popup?.isShowing == true
    fun dismiss() = popup?.dismiss()

    private fun divider(): View = View(context).apply {
        setBackgroundColor(if (theme.isDark) 0x26FFFFFF else 0x16000000)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, (0.75f * d).toInt())).apply {
            val mh = (10 * d).toInt()
            setMargins(mh, (2 * d).toInt(), mh, (4 * d).toInt())
        }
    }

    /** Builds the card (also used directly by screenshot tests). */
    fun buildContent(): LinearLayout {
        hitTargets.clear()
        hoveredTarget = null
        scrollContainer = null
        val panelColor = if (theme.isDark) 0xFC2C2C2E.toInt() else 0xFCFFFFFF.toInt()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(panelColor)
                cornerRadius = 26f * d
                setStroke(maxOf(1, (0.7f * d).toInt()), if (theme.isDark) 0x29FFFFFF else 0x14000000)
            }
            elevation = 18f * d
            val p = (8 * d).toInt()
            setPadding(p, p, p, p)
        }
        for ((index, entry) in entries.withIndex()) {
            when (entry) {
                is MenuEntry.ChipRowEntry -> {
                    if (index > 0 && entries[index - 1] !is MenuEntry.ChipRowEntry) {
                        root.addView(divider())
                    }
                    val bar = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (42 * d).toInt()).apply {
                            bottomMargin = (4 * d).toInt()
                        }
                    }
                    for (chip in entry.chips) bar.addView(chipButton(chip))
                    root.addView(bar)
                    val next = entries.getOrNull(index + 1)
                    if (next != null && next !is MenuEntry.ChipRowEntry) {
                        root.addView(divider())
                    }
                }
                is MenuEntry.TextItemEntry -> {
                    root.addView(row(entry.item))
                }
                is MenuEntry.IconRowEntry -> {
                    val bar = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (54 * d).toInt())
                    }
                    for (ic in entry.icons) bar.addView(iconButton(ic))
                    root.addView(bar)
                }
            }
        }
        return root
    }

    private fun pill(selected: Boolean) = if (!selected) null else GradientDrawable().apply {
        setColor(if (theme.isDark) 0x24FFFFFF else ColorMath.withAlpha(0xFF787880.toInt(), 0x29))
        cornerRadius = 22f * d
    }

    private fun hoverPill(isChip: Boolean) = GradientDrawable().apply {
        setColor(if (theme.isDark) 0xFF0A84FF.toInt() else 0xFF007AFF.toInt())
        cornerRadius = (if (isChip) 14f else 22f) * d
    }

    private fun chipNormalBg() = GradientDrawable().apply {
        setColor(if (theme.isDark) 0x1EFFFFFF else ColorMath.withAlpha(0xFF787880.toInt(), 0x1C))
        cornerRadius = 14f * d
    }

    private fun applyTargetVisual(target: HitTarget, hovered: Boolean) {
        val v = target.view
        v.background = when {
            hovered -> hoverPill(target.isChip)
            target.isChip -> chipNormalBg()
            else -> pill(target.selected)
        }
        when (v) {
            is TextView -> v.setTextColor(if (hovered) android.graphics.Color.WHITE else theme.textPrimary)
            is ImageView -> v.setColorFilter(if (hovered) android.graphics.Color.WHITE else theme.textPrimary)
        }
    }

    private fun findHitTarget(screenX: Float, screenY: Float): HitTarget? {
        var clipLeft = Float.NEGATIVE_INFINITY
        var clipTop = Float.NEGATIVE_INFINITY
        var clipRight = Float.POSITIVE_INFINITY
        var clipBottom = Float.POSITIVE_INFINITY
        val sc = scrollContainer
        if (sc != null) {
            if (sc.width <= 0 || sc.height <= 0) return null
            sc.getLocationOnScreen(scrollLoc)
            clipLeft = scrollLoc[0].toFloat()
            clipTop = scrollLoc[1].toFloat()
            clipRight = clipLeft + sc.width
            clipBottom = clipTop + sc.height
            if (screenX < clipLeft || screenX > clipRight || screenY < clipTop || screenY > clipBottom) {
                return null
            }
        }
        for (target in hitTargets) {
            val v = target.view
            if (v.width <= 0 || v.height <= 0) continue
            v.getLocationOnScreen(screenLoc)
            val left = maxOf(screenLoc[0].toFloat(), clipLeft)
            val top = maxOf(screenLoc[1].toFloat(), clipTop)
            val right = minOf(screenLoc[0].toFloat() + v.width, clipRight)
            val bottom = minOf(screenLoc[1].toFloat() + v.height, clipBottom)
            if (left >= right || top >= bottom) continue
            if (screenX >= left && screenX <= right && screenY >= top && screenY <= bottom) {
                return target
            }
        }
        return null
    }

    /**
     * Tracks a finger sliding directly from a long-pressed key (Emoji/Globe/Period)
     * onto the open menu without lifting (iOS-style hold-and-slide selection).
     * Returns true when the highlighted item changed (for subtle haptic feedback).
     */
    fun updateHover(screenX: Float, screenY: Float): Boolean {
        if (!isShowing) return false
        val next = findHitTarget(screenX, screenY)
        if (next === hoveredTarget) return false
        hoveredTarget?.let { applyTargetVisual(it, hovered = false) }
        hoveredTarget = next
        next?.let { applyTargetVisual(it, hovered = true) }
        return next != null
    }

    /**
     * Called on ACTION_UP after a long-press opened this menu.
     * If the finger is over an item, executes it and dismisses the menu (returns true);
     * otherwise leaves the menu open for normal tap selection (returns false).
     */
    @Suppress("UNUSED_PARAMETER")
    fun commitHover(screenX: Float, screenY: Float): Boolean {
        if (!isShowing) return false
        // Only an item the finger actually slid onto (onActiveMenuMove) is chosen. Re-hit-testing
        // the release point here picked whatever item the freshly opened menu happened to cover
        // under a finger that never moved (small / landscape / one-handed keyboards), so a plain
        // hold-and-release on Globe switched language and closed the menu instead of keeping it open.
        val chosen = hoveredTarget ?: return false
        hoveredTarget = null
        popup?.dismiss()
        chosen.action()
        return true
    }

    fun clearHover() {
        hoveredTarget?.let { applyTargetVisual(it, hovered = false) }
        hoveredTarget = null
    }

    private fun row(item: Item): View = TextView(context).apply {
        text = tr(item.title)
        textSize = 17f
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        setTextColor(theme.textPrimary)
        gravity = Gravity.CENTER_VERTICAL
        val ph = (16 * d).toInt()
        setPadding(ph, 0, ph, 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (48 * d).toInt()).apply {
            bottomMargin = (2 * d).toInt()
        }
        background = pill(item.selected)
        isClickable = true
        setOnClickListener { popup?.dismiss(); item.action() }
        hitTargets += HitTarget(this, item.selected, isChip = false, action = item.action)
    }

    private fun chipButton(chip: ChipItem): View = TextView(context).apply {
        text = chip.label
        textSize = if (chip.label.length > 2) 13.5f else 17f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(theme.textPrimary)
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, (38 * d).toInt(), 1f).apply {
            val m = (2 * d).toInt()
            setMargins(m, 0, m, 0)
        }
        background = chipNormalBg()
        isClickable = true
        setOnClickListener { popup?.dismiss(); chip.action() }
        hitTargets += HitTarget(this, selected = false, isChip = true, action = chip.action)
    }

    private fun iconButton(ic: IconItem): View = ImageView(context).apply {
        layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
            val m = (4 * d).toInt(); setMargins(m, 0, m, 0)
        }
        val id = context.resources.getIdentifier(ic.icon, "drawable", context.packageName)
        if (id != 0) setImageResource(id)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = (9 * d).toInt()
        setPadding(p, p, p, p)
        setColorFilter(theme.textPrimary)
        contentDescription = ic.description
        background = pill(ic.selected)
        setOnClickListener { popup?.dismiss(); ic.action() }
        hitTargets += HitTarget(this, ic.selected, isChip = false, action = ic.action)
    }

    /**
     * Shows the card above [anchorView]-relative rect ([anchorLeft], [anchorTop]),
     * left-aligned with it like the iOS globe menu, clamped to the anchor view.
     */
    fun show(anchorView: View, anchorLeft: Float, anchorTop: Float, widthDp: Int = 250, alignRight: Boolean = false, below: Boolean = false) {
        if (anchorView.windowToken == null) return
        val content = buildContent()
        val w = (widthDp * d).toInt()
        content.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val screenW = context.resources.displayMetrics.widthPixels
        val screenH = context.resources.displayMetrics.heightPixels
        val margin = (8 * d).toInt()
        val maxPopupH = (screenH - margin * 3).coerceAtLeast((140 * d).toInt())
        val rawH = content.measuredHeight
        val popupContent: View
        val h: Int
        if (rawH > maxPopupH) {
            val sv = ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, 26f * d)
                    }
                }
                clipToOutline = true
                addView(content, ViewGroup.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            scrollContainer = sv
            popupContent = sv
            h = maxPopupH
        } else {
            scrollContainer = null
            popupContent = content
            h = rawH
        }
        // Never focusable: a focusable popup takes window focus from the app's text field, and
        // Android then hides the keyboard (and the menu with it), over and over.
        popup = PopupWindow(popupContent, w, h, false).apply {
            isFocusable = false
            isOutsideTouchable = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            setOnDismissListener { open.remove(this@JboardContextMenu) }
            elevation = 18f * d
            isClippingEnabled = false
        }
        val loc = IntArray(2)
        anchorView.getLocationInWindow(loc)
        var x = loc[0] + anchorLeft.toInt() - (if (alignRight) w else 0)
        val screenMaxX = (screenW - w - margin).coerceAtLeast(margin)
        val anchorMaxX = (loc[0] + anchorView.width - w - margin).coerceAtLeast(loc[0] + margin)
        val maxX = minOf(anchorMaxX, screenMaxX).coerceAtLeast(margin)
        val minX = (loc[0] + margin).coerceIn(margin, maxX)
        x = x.coerceIn(minX, maxX)
        val rawY = if (below) loc[1] + anchorTop.toInt() + margin else loc[1] + anchorTop.toInt() - h - margin
        val y = rawY.coerceIn(margin, (screenH - h - margin).coerceAtLeast(margin))
        try {
            popup?.showAtLocation(anchorView, Gravity.NO_GRAVITY, x, y)
            open.add(this)
        } catch (_: Exception) {
        }
    }

    /** The popup itself, for tests. */
    fun popupForTest(): PopupWindow? = popup
    fun titlesForTest(): List<String> = entries.filterIsInstance<MenuEntry.TextItemEntry>().map { it.item.title }
    fun chipsForTest(): List<String> = entries.filterIsInstance<MenuEntry.ChipRowEntry>().flatMap { it.chips }.map { it.label }

    companion object {
        private val open = java.util.Collections.newSetFromMap(java.util.WeakHashMap<JboardContextMenu, Boolean>())

        /** Closes any open menu (the keyboard is hiding, or a page changed). */
        fun dismissAll() {
            for (m in open.toList()) try { m.popup?.dismiss() } catch (_: Exception) {}
            open.clear()
        }

        fun anyOpenForTest(): Boolean = open.any { it.isShowing }
        fun lastForTest(): JboardContextMenu? = open.lastOrNull()

        /** Forwards continuous hold-and-slide finger movement to the active popup menu. */
        fun onActiveMenuMove(screenX: Float, screenY: Float): Boolean {
            val active = open.lastOrNull { it.isShowing } ?: return false
            return active.updateHover(screenX, screenY)
        }

        /** Commits the hovered menu item on finger release, or keeps menu open if released outside. */
        fun onActiveMenuUp(screenX: Float, screenY: Float): Boolean {
            val active = open.lastOrNull { it.isShowing } ?: return false
            return active.commitHover(screenX, screenY)
        }

        fun clearActiveHover() {
            for (m in open.toList()) m.clearHover()
        }
    }
}
