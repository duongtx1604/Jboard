package org.iosclone.keyboard.view

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import org.iosclone.keyboard.theme.ColorMath
import org.iosclone.keyboard.theme.ThemeColors

/**
 * Tools bar (1.6.0): the ⋮ key's small vertical glass capsule. One round icon per tool
 * (next keyboard, emoji, dictation, translate, clipboard, floating keyboard, settings);
 * a tap closes the bar and opens that tool. It springs up from the key.
 */
class ToolsBar(private val context: Context, private val theme: ThemeColors) {
    data class Tool(val icon: String, val description: String, val action: () -> Unit)

    private val tools = mutableListOf<Tool>()
    private var popup: PopupWindow? = null
    private val d = context.resources.displayMetrics.density

    fun tool(icon: String, description: String, action: () -> Unit) = apply { tools += Tool(icon, description, action) }

    val isShowing: Boolean get() = popup?.isShowing == true
    fun dismiss() = popup?.dismiss()
    fun descriptionsForTest(): List<String> = tools.map { it.description }
    fun popupForTest(): PopupWindow? = popup

    /** Builds the capsule (also used by screenshot tests). */
    fun buildContent(): LinearLayout {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(if (theme.isDark) 0xFC2C2C2E.toInt() else 0xFCFFFFFF.toInt())
                cornerRadius = 30f * d
                setStroke(maxOf(1, (0.7f * d).toInt()), if (theme.isDark) 0x29FFFFFF else 0x14000000)
            }
            elevation = 18f * d
            val p = (6 * d).toInt()
            setPadding(p, p, p, p)
        }
        for (t in tools) root.addView(button(t))
        return root
    }

    private fun button(t: Tool): View = ImageView(context).apply {
        layoutParams = LinearLayout.LayoutParams((46 * d).toInt(), (46 * d).toInt()).apply { val m = (2 * d).toInt(); setMargins(0, m, 0, m) }
        val id = context.resources.getIdentifier(t.icon, "drawable", context.packageName)
        if (id != 0) setImageResource(id)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = (12 * d).toInt()
        setPadding(p, p, p, p)
        setColorFilter(theme.textPrimary)
        contentDescription = t.description
        background = RippleDrawable(
            ColorStateList.valueOf(if (theme.isDark) 0x33FFFFFF else ColorMath.withAlpha(0xFF787880.toInt(), 0x40)),
            null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
        isClickable = true
        setOnClickListener { popup?.dismiss(); t.action() }
    }

    /** Shows the bar above the key at ([keyLeft], [keyTop])–([keyRight]) in [anchorView], right-aligned with it. */
    fun show(anchorView: View, keyLeft: Float, keyTop: Float, keyRight: Float) {
        if (anchorView.windowToken == null || tools.isEmpty()) return
        val content = buildContent()
        content.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val w = content.measuredWidth; val h = content.measuredHeight
        // Never focusable: focus would leave the app's text field and Android would hide the keyboard.
        popup = PopupWindow(content, w, h, false).apply {
            isFocusable = false
            isOutsideTouchable = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            elevation = 18f * d
            isClippingEnabled = false
            setOnDismissListener { open.remove(this@ToolsBar) }
        }
        val loc = IntArray(2)
        anchorView.getLocationInWindow(loc)
        val margin = (6 * d).toInt()
        val keyCenter = (keyLeft + keyRight) / 2f
        val x = (loc[0] + keyCenter - w / 2f).toInt().coerceIn(loc[0] + margin, loc[0] + anchorView.width - w - margin)
        val y = (loc[1] + keyTop.toInt() - h - margin).coerceAtLeast(margin)
        try {
            popup?.showAtLocation(anchorView, Gravity.NO_GRAVITY, x, y)
            open.add(this)
            // Spring up from the key, like iOS menus.
            content.pivotX = w / 2f; content.pivotY = h.toFloat()
            content.scaleX = 0.6f; content.scaleY = 0.6f; content.alpha = 0f
            content.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(if (Motion.speed == 0f) 0L else (220f / Motion.speed).toLong().coerceAtMost(400L))
                .setInterpolator(android.view.animation.OvershootInterpolator(1.2f)).start()
        } catch (_: Exception) {
        }
    }

    companion object {
        private val open = java.util.Collections.newSetFromMap(java.util.WeakHashMap<ToolsBar, Boolean>())
        fun dismissAll() { for (b in open.toList()) try { b.popup?.dismiss() } catch (_: Exception) {}; open.clear() }
        fun lastForTest(): ToolsBar? = open.lastOrNull()
    }
}
