package com.jboard.keyboard.view

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.jboard.keyboard.i18n.tr
import com.jboard.keyboard.theme.ThemeColors

/**
 * In-keyboard Text Editing Panel styled cleanly for Light and Dark themes.
 *
 * Layout:
 *   Header:  [ Text Editing ]                                         (×)
 *   Body:    Left D-Pad (3x3)                   |  Right Actions (1x3)
 *            [ ⇤ Home ]  [  ↑   ]  [ End ⇥ ]    |  [   Cut   ]
 *            [   ←    ]  [Select]  [   →   ]    |  [   Copy  ]
 *            [Sel All ]  [  ↓   ]  [   ⌫   ]    |  [  Paste  ]
 */
class TextEditPanelView(
    context: Context,
    private var theme: ThemeColors = ThemeColors.Light
) : LinearLayout(context) {

    enum class Direction { LEFT, RIGHT, UP, DOWN }

    var onMoveCursor: ((direction: Direction, selecting: Boolean) -> Unit)? = null
    var onMoveLineStart: ((selecting: Boolean) -> Unit)? = null
    var onMoveLineEnd: ((selecting: Boolean) -> Unit)? = null
    var onSelectToggle: ((selecting: Boolean) -> Unit)? = null
    var onSelectAll: (() -> Unit)? = null
    var onCut: (() -> Unit)? = null
    var onCopy: (() -> Unit)? = null
    var onPaste: (() -> Unit)? = null
    var onBackspace: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null

    var isSelecting: Boolean = false
        private set

    private val ui = GlassUi(context, theme)
    private val basePadLeft = ui.dp(10f)
    private val basePadTop = ui.dp(8f)
    private val basePadRight = ui.dp(10f)
    private val basePadBottom = ui.dp(10f)
    private var lastAppliedTheme: ThemeColors? = null

    private val repeatHandler = Handler(Looper.getMainLooper())
    private var activeRepeatRunnable: Runnable? = null
    private var activeRepeatView: View? = null

    private val buttonAccessibilityDelegate = object : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(
            host: View,
            info: AccessibilityNodeInfoCompat
        ) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = "android.widget.Button"
        }
    }

    private val titleView = TextView(context)
    private lateinit var headerBar: LinearLayout
    private lateinit var closeButton: View

    private val normalButtons = mutableListOf<TextView>()
    private lateinit var selectButton: TextView

    companion object {
        const val REPEAT_INITIAL_DELAY_MS = 400L
        const val REPEAT_INTERVAL_MS = 60L

        const val TAG_ARROW_LEFT = "arrow_left"
        const val TAG_ARROW_RIGHT = "arrow_right"
        const val TAG_ARROW_UP = "arrow_up"
        const val TAG_ARROW_DOWN = "arrow_down"
        const val TAG_SELECT = "select"
        const val TAG_SELECT_ALL = "select_all"
        const val TAG_CUT = "cut"
        const val TAG_COPY = "copy"
        const val TAG_PASTE = "paste"
        const val TAG_HOME = "home"
        const val TAG_END = "end"
        const val TAG_BACKSPACE = "backspace"
        const val TAG_CLOSE = "close"
    }

    init {
        orientation = VERTICAL
        setPadding(0, 0, 0, 0)

        // Header bar with title and Close button
        headerBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleView.apply {
            text = tr("Text Editing")
            textSize = 15f
            typeface = ui.semibold
            includeFontPadding = false
        }
        headerBar.addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = ui.dp(4f)
        })

        closeButton = buildCloseButton()
        headerBar.addView(closeButton)
        addView(headerBar, LayoutParams(LayoutParams.MATCH_PARENT, ui.dp(48f)).apply {
            bottomMargin = ui.dp(6f)
        })
        applyOrientationMetrics()

        // Main horizontal body: D-pad grid (left) + Clipboard action stack (right)
        val body = LinearLayout(context).apply {
            orientation = HORIZONTAL
            isBaselineAligned = false
        }

        val dpadGrid = LinearLayout(context).apply {
            orientation = VERTICAL
        }

        // Row 1: Home (Start of Line) | Up | End (End of Line)
        val row1 = createRow().apply {
            addView(
                makeActionButton("⇤", tr("Start of Line"), TAG_HOME, 17f) {
                    onMoveLineStart?.invoke(isSelecting)
                },
                cellParams(endMargin = true)
            )
            addView(
                makeActionButton("↑", tr("Cursor Up"), TAG_ARROW_UP, 20f, repeatable = true) {
                    onMoveCursor?.invoke(Direction.UP, isSelecting)
                },
                cellParams(endMargin = true)
            )
            addView(
                makeActionButton("⇥", tr("End of Line"), TAG_END, 17f) {
                    onMoveLineEnd?.invoke(isSelecting)
                },
                cellParams(endMargin = false)
            )
        }

        // Row 2: Left | Select toggle | Right
        selectButton = TextView(context).apply {
            text = tr("Select")
            contentDescription = tr("Select")
            tag = TAG_SELECT
            textSize = 14f
            typeface = ui.semibold
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            val hPad = ui.dp(6f)
            setPadding(hPad, 0, hPad, 0)
            isClickable = true
            isFocusable = true
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfoCompat
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.ToggleButton"
                    info.isCheckable = true
                    info.isChecked = isSelecting
                }
            })
            setOnClickListener {
                setSelecting(!isSelecting)
                onSelectToggle?.invoke(isSelecting)
            }
        }
        val row2 = createRow().apply {
            addView(
                makeActionButton("←", tr("Cursor Left"), TAG_ARROW_LEFT, 20f, repeatable = true) {
                    onMoveCursor?.invoke(Direction.LEFT, isSelecting)
                },
                cellParams(endMargin = true)
            )
            addView(selectButton, cellParams(endMargin = true))
            addView(
                makeActionButton("→", tr("Cursor Right"), TAG_ARROW_RIGHT, 20f, repeatable = true) {
                    onMoveCursor?.invoke(Direction.RIGHT, isSelecting)
                },
                cellParams(endMargin = false)
            )
        }

        // Row 3: Select All | Down | Backspace
        val row3 = createRow().apply {
            addView(
                makeActionButton(tr("Select All"), tr("Select All"), TAG_SELECT_ALL, 13f) {
                    onSelectAll?.invoke()
                },
                cellParams(endMargin = true)
            )
            addView(
                makeActionButton("↓", tr("Cursor Down"), TAG_ARROW_DOWN, 20f, repeatable = true) {
                    onMoveCursor?.invoke(Direction.DOWN, isSelecting)
                },
                cellParams(endMargin = true)
            )
            addView(
                makeActionButton("⌫", tr("Backspace"), TAG_BACKSPACE, 19f, repeatable = true) {
                    onBackspace?.invoke()
                },
                cellParams(endMargin = false)
            )
        }

        dpadGrid.addView(row1, rowParams(bottomMargin = true))
        dpadGrid.addView(row2, rowParams(bottomMargin = true))
        dpadGrid.addView(row3, rowParams(bottomMargin = false))

        // Right column: Cut / Copy / Paste
        val actionColumn = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        actionColumn.addView(
            makeActionButton(tr("Cut"), tr("Cut"), TAG_CUT, 14.5f) { onCut?.invoke() },
            columnButtonParams(bottomMargin = true)
        )
        actionColumn.addView(
            makeActionButton(tr("Copy"), tr("Copy"), TAG_COPY, 14.5f) { onCopy?.invoke() },
            columnButtonParams(bottomMargin = true)
        )
        actionColumn.addView(
            makeActionButton(tr("Paste"), tr("Paste"), TAG_PASTE, 14.5f) { onPaste?.invoke() },
            columnButtonParams(bottomMargin = false)
        )

        body.addView(dpadGrid, LayoutParams(0, LayoutParams.MATCH_PARENT, 3f).apply {
            marginEnd = ui.dp(8f)
        })
        body.addView(actionColumn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.45f))

        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        applyTheme(theme)
    }

    fun applyOrientationMetrics() {
        val shortLand = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
            resources.configuration.screenHeightDp < 500
        (headerBar.layoutParams as? LayoutParams)?.let { lp ->
            val targetH = ui.dp(if (shortLand) 34f else 48f)
            val targetMargin = ui.dp(if (shortLand) 2f else 6f)
            if (lp.height != targetH || lp.bottomMargin != targetMargin) {
                lp.height = targetH
                lp.bottomMargin = targetMargin
                headerBar.layoutParams = lp
            }
        }
        titleView.textSize = if (shortLand) 13.5f else 15f
    }

    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        super.setPadding(
            left + basePadLeft,
            top + basePadTop,
            right + basePadRight,
            bottom + basePadBottom
        )
    }

    override fun onDetachedFromWindow() {
        cancelRepeat()
        super.onDetachedFromWindow()
    }

    fun setSelecting(active: Boolean) {
        isSelecting = active
        styleSelectButton()
    }

    fun applyTheme(newTheme: ThemeColors) {
        if (lastAppliedTheme == newTheme) return
        lastAppliedTheme = newTheme
        theme = newTheme
        ui.theme = newTheme
        setBackgroundColor(theme.keyboardBackground)
        titleView.setTextColor(theme.textPrimary)

        for (btn in normalButtons) {
            btn.setTextColor(theme.textPrimary)
            btn.background = cardDrawable(ui.cardColor())
        }
        styleSelectButton()
        styleCloseButton()
    }

    fun currentTheme(): ThemeColors = theme

    private fun buildCloseButton(): View {
        val touchSize = ui.dp(48f)
        val icon = ui.icon("ic_xmark")
        val view = if (icon != null) {
            ImageView(context).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                val p = ui.dp(16f)
                setPadding(p, p, p, p)
                contentDescription = tr("Close")
                tag = TAG_CLOSE
                isClickable = true
                isFocusable = true
                minimumWidth = touchSize
                minimumHeight = touchSize
                layoutParams = LayoutParams(touchSize, touchSize)
                setOnClickListener { onClose?.invoke() }
            }
        } else {
            TextView(context).apply {
                text = "✕"
                textSize = 16f
                typeface = ui.semibold
                gravity = Gravity.CENTER
                includeFontPadding = false
                contentDescription = tr("Close")
                tag = TAG_CLOSE
                isClickable = true
                isFocusable = true
                minimumWidth = touchSize
                minimumHeight = touchSize
                layoutParams = LayoutParams(touchSize, touchSize)
                setOnClickListener { onClose?.invoke() }
            }
        }
        ViewCompat.setAccessibilityDelegate(view, buttonAccessibilityDelegate)
        return view
    }

    private fun styleCloseButton() {
        val inset = ui.dp(8f)
        val bg = RippleDrawable(
            ColorStateList.valueOf(ui.pressColor()),
            InsetDrawable(
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ui.cardColor())
                },
                inset
            ),
            InsetDrawable(
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                },
                inset
            )
        )
        closeButton.background = bg
        when (val v = closeButton) {
            is ImageView -> v.setColorFilter(theme.textPrimary)
            is TextView -> v.setTextColor(theme.textPrimary)
        }
    }

    private fun styleSelectButton() {
        if (isSelecting) {
            selectButton.setTextColor(theme.returnKeyText)
            selectButton.background = cardDrawable(theme.accentBlue, withHairline = false)
        } else {
            selectButton.setTextColor(theme.textPrimary)
            selectButton.background = cardDrawable(ui.cardColor(), withHairline = true)
        }
        selectButton.isSelected = isSelecting
    }

    private fun cardDrawable(fillColor: Int, withHairline: Boolean = true): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(ui.pressColor()),
            ui.rounded(fillColor, 12f, if (withHairline) ui.hairline() else null),
            ui.rounded(Color.WHITE, 12f)
        )

    private fun startRepeat(view: View, action: () -> Unit) {
        cancelRepeat()
        activeRepeatView = view
        val runnable = object : Runnable {
            override fun run() {
                action()
                if (activeRepeatRunnable === this) {
                    repeatHandler.postDelayed(this, REPEAT_INTERVAL_MS)
                }
            }
        }
        activeRepeatRunnable = runnable
        repeatHandler.postDelayed(runnable, REPEAT_INITIAL_DELAY_MS)
    }

    private fun cancelRepeat() {
        activeRepeatRunnable?.let { repeatHandler.removeCallbacks(it) }
        activeRepeatRunnable = null
        activeRepeatView?.isPressed = false
        activeRepeatView = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeActionButton(
        label: String,
        description: String,
        buttonTag: String,
        textSizeSp: Float,
        repeatable: Boolean = false,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        contentDescription = description
        tag = buttonTag
        textSize = textSizeSp
        typeface = ui.semibold
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        val hPad = ui.dp(6f)
        setPadding(hPad, 0, hPad, 0)
        isClickable = true
        isFocusable = true
        ViewCompat.setAccessibilityDelegate(this, buttonAccessibilityDelegate)
        setOnClickListener { onClick() }
        if (repeatable) {
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startRepeat(v, onClick)
                        v.drawableHotspotChanged(event.x, event.y)
                        v.isPressed = true
                        onClick()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        cancelRepeat()
                        v.isPressed = false
                        true
                    }
                    else -> false
                }
            }
        }
        normalButtons.add(this)
    }

    private fun createRow() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        isBaselineAligned = false
    }

    private fun rowParams(bottomMargin: Boolean) = LayoutParams(
        LayoutParams.MATCH_PARENT,
        0,
        1f
    ).apply {
        if (bottomMargin) this.bottomMargin = ui.dp(6f)
    }

    private fun cellParams(endMargin: Boolean) = LayoutParams(
        0,
        LayoutParams.MATCH_PARENT,
        1f
    ).apply {
        if (endMargin) marginEnd = ui.dp(6f)
    }

    private fun columnButtonParams(bottomMargin: Boolean) = LayoutParams(
        LayoutParams.MATCH_PARENT,
        0,
        1f
    ).apply {
        if (bottomMargin) this.bottomMargin = ui.dp(6f)
    }
}
