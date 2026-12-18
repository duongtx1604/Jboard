package org.iosclone.keyboard.view

import org.iosclone.keyboard.i18n.tr

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import org.iosclone.keyboard.theme.ColorMath
import org.iosclone.keyboard.theme.ThemeColors

/**
 * iOS 26 style popup menu (globe / emoji long-press, "⋯" on wide screens): a big
 * rounded glass card with plain text rows, the current choice on a gray pill and
 * an optional row of icon buttons (the one-handed keyboard positions).
 */
class IOSContextMenu(
    private val context: Context,
    private val theme: ThemeColors
) {
    data class Item(val title: String, val selected: Boolean = false, val action: () -> Unit)
    data class IconItem(val icon: String, val selected: Boolean, val description: String, val action: () -> Unit)
    data class ChipItem(val label: String, val action: () -> Unit)

    private val chipRows = mutableListOf<List<ChipItem>>()
    private val items = mutableListOf<Item>()
    private val iconItems = mutableListOf<IconItem>()
    private var popup: PopupWindow? = null
    private val d = context.resources.displayMetrics.density

    fun chipRow(chips: List<Pair<String, () -> Unit>>) = apply {
        if (chips.isNotEmpty()) chipRows += chips.map { ChipItem(it.first, it.second) }
    }
    fun item(title: String, selected: Boolean = false, action: () -> Unit) = apply { items += Item(title, selected, action) }
    fun iconItem(icon: String, selected: Boolean, description: String, action: () -> Unit) =
        apply { iconItems += IconItem(icon, selected, description, action) }

    val isShowing: Boolean get() = popup?.isShowing == true
    fun dismiss() = popup?.dismiss()

    /** Builds the card (also used directly by screenshot tests). */
    fun buildContent(): LinearLayout {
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
        if (chipRows.isNotEmpty()) {
            for (chips in chipRows) {
                val bar = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (42 * d).toInt()).apply {
                        bottomMargin = (4 * d).toInt()
                    }
                }
                for (chip in chips) bar.addView(chipButton(chip))
                root.addView(bar)
            }
            if (items.isNotEmpty() || iconItems.isNotEmpty()) {
                root.addView(View(context).apply {
                    setBackgroundColor(if (theme.isDark) 0x26FFFFFF else 0x16000000)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, (0.75f * d).toInt())).apply {
                        val mh = (10 * d).toInt()
                        setMargins(mh, (2 * d).toInt(), mh, (4 * d).toInt())
                    }
                })
            }
        }
        for (it in items) root.addView(row(it))
        if (iconItems.isNotEmpty()) {
            val bar = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (54 * d).toInt())
            }
            for (ic in iconItems) bar.addView(iconButton(ic))
            root.addView(bar)
        }
        return root
    }

    private fun pill(selected: Boolean) = if (!selected) null else GradientDrawable().apply {
        setColor(if (theme.isDark) 0x24FFFFFF else ColorMath.withAlpha(0xFF787880.toInt(), 0x29))
        cornerRadius = 22f * d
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
        background = GradientDrawable().apply {
            setColor(if (theme.isDark) 0x1EFFFFFF else ColorMath.withAlpha(0xFF787880.toInt(), 0x1C))
            cornerRadius = 14f * d
        }
        isClickable = true
        setOnClickListener { popup?.dismiss(); chip.action() }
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
        val h = content.measuredHeight
        // Never focusable: a focusable popup takes window focus from the app's text field, and
        // Android then hides the keyboard (and the menu with it), over and over.
        popup = PopupWindow(content, w, h, false).apply {
            isFocusable = false
            isOutsideTouchable = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            setOnDismissListener { open.remove(this@IOSContextMenu) }
            elevation = 18f * d
            isClippingEnabled = false
        }
        val loc = IntArray(2)
        anchorView.getLocationInWindow(loc)
        val margin = (8 * d).toInt()
        var x = loc[0] + anchorLeft.toInt() - (if (alignRight) w else 0)
        x = x.coerceIn(loc[0] + margin, loc[0] + anchorView.width - w - margin)
        val y = if (below) loc[1] + anchorTop.toInt() + margin else (loc[1] + anchorTop.toInt() - h - margin).coerceAtLeast(margin)
        try {
            popup?.showAtLocation(anchorView, Gravity.NO_GRAVITY, x, y)
            open.add(this)
        } catch (_: Exception) {
        }
    }

    /** The popup itself, for tests. */
    fun popupForTest(): PopupWindow? = popup
    fun titlesForTest(): List<String> = items.map { it.title }
    fun chipsForTest(): List<String> = chipRows.flatten().map { it.label }

    companion object {
        private val open = java.util.Collections.newSetFromMap(java.util.WeakHashMap<IOSContextMenu, Boolean>())

        /** Closes any open menu (the keyboard is hiding, or a page changed). */
        fun dismissAll() {
            for (m in open.toList()) try { m.popup?.dismiss() } catch (_: Exception) {}
            open.clear()
        }

        fun anyOpenForTest(): Boolean = open.any { it.isShowing }
        fun lastForTest(): IOSContextMenu? = open.lastOrNull()
    }
}
