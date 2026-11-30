package org.iosclone.keyboard.view

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.format.DateUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.iosclone.keyboard.clipboard.ClipboardEntry
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.iosclone.keyboard.theme.ThemeColors

/**
 * Clipboard history in the keyboard, styled like an iOS sheet: large title, Clear /
 * Done buttons and a two-column grid of glass cards. Tap a card to paste it, hold
 * it for Pin / Copy / Delete. Pinned clips stay at the top and survive "Clear".
 */
class ClipboardDrawerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var onClipSelected: ((String) -> Unit)? = null
    var onCloseRequested: (() -> Unit)? = null
    var historyEnabled: Boolean = true

    private val d = resources.displayMetrics.density
    private val title: TextView
    private val clearBtn: TextView
    private val doneBtn: TextView
    private val list: RecyclerView
    private val emptyView: LinearLayout
    private val emptyIcon: ImageView
    private val emptyTitle: TextView
    private val emptySubtitle: TextView
    private val adapter = ClipAdapter()

    private var helper: ClipboardManagerHelper? = null
    private var theme: ThemeColors = ThemeColors.Light

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((18 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, (52 * d).toInt())
        }
        title = TextView(context).apply {
            text = "Clipboard"
            textSize = 22f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        clearBtn = pillButton("Clear", bold = false) {
            helper?.clearHistory()
            refreshClips()
        }
        doneBtn = pillButton("Done", bold = true) { onCloseRequested?.invoke() }
        header.addView(title)
        header.addView(clearBtn)
        header.addView(doneBtn)
        addView(header)

        val body = FrameLayout(context).apply { layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f) }
        list = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 2)
            adapter = this@ClipboardDrawerView.adapter
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding((10 * d).toInt(), (2 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
            clipToPadding = false
        }
        body.addView(list, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        emptyView = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        emptyIcon = ImageView(context).apply {
            val id = context.resources.getIdentifier("ic_clipboard", "drawable", context.packageName)
            if (id != 0) setImageResource(id)
            layoutParams = LayoutParams((40 * d).toInt(), (40 * d).toInt()).apply { bottomMargin = (10 * d).toInt() }
        }
        emptyTitle = TextView(context).apply {
            text = "Nothing Copied Yet"
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        emptySubtitle = TextView(context).apply {
            text = "Text you copy will show up here."
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding((24 * d).toInt(), (4 * d).toInt(), (24 * d).toInt(), 0)
        }
        emptyView.addView(emptyIcon)
        emptyView.addView(emptyTitle)
        emptyView.addView(emptySubtitle)
        body.addView(emptyView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        addView(body)
    }

    private fun pillButton(label: String, bold: Boolean, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 15f
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        gravity = Gravity.CENTER
        setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, (34 * d).toInt()).apply { marginStart = (6 * d).toInt() }
        isClickable = true
        setOnClickListener { onClick() }
    }

    fun bindHelper(h: ClipboardManagerHelper) {
        helper = h
        refreshClips()
    }

    fun refreshClips() {
        val clips = helper?.getRecentClips().orEmpty()
        adapter.submit(clips)
        val empty = clips.isEmpty()
        emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        list.visibility = if (empty) View.GONE else View.VISIBLE
        clearBtn.visibility = if (clips.any { !it.isPinned }) View.VISIBLE else View.GONE
        if (!historyEnabled) {
            emptyTitle.text = "Clipboard History Is Off"
            emptySubtitle.text = "Turn it on in Keyboard Settings › Clipboard."
        } else {
            emptyTitle.text = "Nothing Copied Yet"
            emptySubtitle.text = "Text you copy will show up here."
        }
    }

    fun applyTheme(t: ThemeColors) {
        theme = t
        title.setTextColor(t.textPrimary)
        val pillColor = if (t.isDark) 0x29FFFFFF else 0x14000000
        for ((btn, color) in listOf(clearBtn to t.textPrimary, doneBtn to t.accentBlue)) {
            btn.setTextColor(color)
            btn.background = GradientDrawable().apply { setColor(pillColor); cornerRadius = 17f * d }
        }
        emptyIcon.setColorFilter(t.textSecondary)
        emptyTitle.setTextColor(t.textPrimary)
        emptySubtitle.setTextColor(t.textSecondary)
        adapter.notifyDataSetChanged()
    }

    private fun showClipMenu(anchor: View, clip: ClipboardEntry) {
        val h = helper ?: return
        val loc = IntArray(2); anchor.getLocationInWindow(loc)
        val mine = IntArray(2); getLocationInWindow(mine)
        IOSContextMenu(context, theme)
            .item(if (clip.isPinned) "Unpin" else "Pin") { h.pinClip(clip.id, !clip.isPinned); refreshClips() }
            .item("Copy") { h.copyToClipboard(clip.text) }
            .item("Delete") { h.deleteClip(clip.id); refreshClips() }
            .show(this, (loc[0] - mine[0]).toFloat(), (loc[1] - mine[1]).toFloat() + anchor.height / 2f, widthDp = 190)
    }

    private inner class ClipAdapter : RecyclerView.Adapter<ClipAdapter.VH>() {
        private val items = ArrayList<ClipboardEntry>()

        fun submit(newItems: List<ClipboardEntry>) {
            items.clear(); items.addAll(newItems); notifyDataSetChanged()
        }

        inner class VH(val card: LinearLayout, val text: TextView, val meta: TextView) : RecyclerView.ViewHolder(card)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val card = LinearLayout(parent.context).apply {
                orientation = VERTICAL
                val p = (12 * d).toInt()
                setPadding(p, (10 * d).toInt(), p, (9 * d).toInt())
                layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, (92 * d).toInt()).apply {
                    val m = (4 * d).toInt(); setMargins(m, m, m, m)
                }
                isClickable = true
            }
            val text = TextView(parent.context).apply {
                textSize = 14.5f
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            }
            val meta = TextView(parent.context).apply {
                textSize = 11.5f
                maxLines = 1
            }
            card.addView(text)
            card.addView(meta)
            return VH(card, text, meta)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val clip = items[position]
            holder.card.background = GradientDrawable().apply {
                setColor(theme.keyBackground)
                cornerRadius = 16f * d
                setStroke(maxOf(1, (0.7f * d).toInt()), if (theme.isDark) 0x1FFFFFFF else 0x0F000000)
            }
            holder.card.elevation = 0.6f * d
            holder.text.text = clip.text.trim()
            holder.text.setTextColor(theme.textPrimary)
            val now = System.currentTimeMillis()
            val ago = if (now - clip.timestamp < 60_000L) "Just now"
            else DateUtils.getRelativeTimeSpanString(clip.timestamp, now, DateUtils.MINUTE_IN_MILLIS)
            holder.meta.text = if (clip.isPinned) "Pinned · $ago" else ago
            holder.meta.setTextColor(if (clip.isPinned) theme.accentBlue else theme.textSecondary)
            holder.card.setOnClickListener { onClipSelected?.invoke(clip.text) }
            holder.card.setOnLongClickListener { showClipMenu(it, clip); true }
        }

        override fun getItemCount() = items.size
    }
}
