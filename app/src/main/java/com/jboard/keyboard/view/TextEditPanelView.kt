package com.jboard.keyboard.view

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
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
    private val titleView = TextView(context)
    private lateinit var closeButton: View

    private val normalButtons = mutableListOf<TextView>()
    private lateinit var selectButton: TextView

    companion object {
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
        setPadding(ui.dp(10f), ui.dp(8f), ui.dp(10f), ui.dp(10f))

        // Header bar with title and Close button
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleView.apply {
            text = tr("Text Editing")
            textSize = 15f
            typeface = ui.semibold
            includeFontPadding = false
        }
        header.addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = ui.dp(4f)
        })

        closeButton = buildCloseButton()
        header.addView(closeButton)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, ui.dp(36f)).apply {
            bottomMargin = ui.dp(6f)
        })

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
                makeActionButton("↑", tr("Cursor Up"), TAG_ARROW_UP, 20f) {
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
            isClickable = true
            isFocusable = true
            setOnClickListener {
                setSelecting(!isSelecting)
                onSelectToggle?.invoke(isSelecting)
            }
        }
        val row2 = createRow().apply {
            addView(
                makeActionButton("←", tr("Cursor Left"), TAG_ARROW_LEFT, 20f) {
                    onMoveCursor?.invoke(Direction.LEFT, isSelecting)
                },
                cellParams(endMargin = true)
            )
            addView(selectButton, cellParams(endMargin = true))
            addView(
                makeActionButton("→", tr("Cursor Right"), TAG_ARROW_RIGHT, 20f) {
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
                makeActionButton("↓", tr("Cursor Down"), TAG_ARROW_DOWN, 20f) {
                    onMoveCursor?.invoke(Direction.DOWN, isSelecting)
                },
                cellParams(endMargin = true)
            )
            addView(
                makeActionButton("⌫", tr("Backspace"), TAG_BACKSPACE, 19f) {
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

    fun setSelecting(active: Boolean) {
        isSelecting = active
        styleSelectButton()
    }

    fun applyTheme(newTheme: ThemeColors) {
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
        val icon = ui.icon("ic_xmark")
        return if (icon != null) {
            ImageView(context).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                val p = ui.dp(8f)
                setPadding(p, p, p, p)
                contentDescription = tr("Close")
                tag = TAG_CLOSE
                isClickable = true
                isFocusable = true
                layoutParams = LayoutParams(ui.dp(32f), ui.dp(32f))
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
                layoutParams = LayoutParams(ui.dp(32f), ui.dp(32f))
                setOnClickListener { onClose?.invoke() }
            }
        }
    }

    private fun styleCloseButton() {
        val bg = RippleDrawable(
            ColorStateList.valueOf(ui.pressColor()),
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ui.cardColor())
            },
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
            }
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

    private fun makeActionButton(
        label: String,
        description: String,
        buttonTag: String,
        textSizeSp: Float,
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
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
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
