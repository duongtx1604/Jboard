package org.iosclone.keyboard.view

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import org.iosclone.keyboard.clipboard.ClipboardEntry
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.iosclone.keyboard.theme.ThemeColors

/** What a clip looks like, for its leading icon. */
enum class ClipKind(val icon: String, val tint: Int, val label: String) {
    LINK("ic_link", 0xFF0A84FF.toInt(), "Link"),
    EMAIL("ic_mail", 0xFFFF9500.toInt(), "Email"),
    NUMBER("ic_number", 0xFF34C759.toInt(), "Number"),
    TEXT("ic_text_doc", 0xFF8E8E93.toInt(), "Text");

    companion object {
        private val url = Regex("""^(https?://|www\.)\S+$""", RegexOption.IGNORE_CASE)
        private val email = Regex("""^[\w.+-]+@[\w-]+\.[\w.-]+$""")
        private val number = Regex("""^[+\d][\d\s().\-/#]{2,}$""")

        fun of(text: String): ClipKind {
            val t = text.trim()
            return when {
                url.matches(t) -> LINK
                email.matches(t) -> EMAIL
                number.matches(t) && t.count { it.isDigit() } >= 3 -> NUMBER
                else -> TEXT
            }
        }
    }
}

/**
 * Clipboard history page shown in place of the keys. Styled like an iOS inset-grouped
 * list sitting on the Liquid Glass panel: a title bar with round glass buttons, Pinned
 * and Recent sections, typed icons (link / email / number / text) and relative times.
 * Tap a clip to paste it; hold for Pin / Copy / Delete.
 */
class ClipboardDrawerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var onClipSelected: ((String) -> Unit)? = null
    var onCloseRequested: (() -> Unit)? = null
    var historyEnabled: Boolean = true

    private var helper: ClipboardManagerHelper? = null
    private var theme: ThemeColors = ThemeColors.Light
    private val ui = GlassUi(context, theme)
    private val header = LinearLayout(context)
    private val list = LinearLayout(context)
    private val scroll = ScrollView(context)
    private val empty = LinearLayout(context)

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(ui.dp(18f), ui.dp(10f), ui.dp(12f), ui.dp(6f))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, ui.dp(56f)))

        val body = FrameLayout(context)
        list.orientation = VERTICAL
        list.setPadding(0, 0, 0, ui.dp(12f))
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.addView(list)
        body.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        empty.orientation = VERTICAL
        empty.gravity = Gravity.CENTER
        body.addView(empty, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun bindHelper(h: ClipboardManagerHelper) {
        helper = h
        refreshClips()
    }

    fun applyTheme(t: ThemeColors) {
        theme = t
        ui.theme = t
        refreshClips()
    }

    private fun buildHeader(hasClearable: Boolean) {
        header.removeAllViews()
        header.addView(ui.text("Clipboard", 21f, bold = true), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (hasClearable) header.addView(ui.circleButton("ic_trash", "Clear history") { confirmClear() })
        header.addView(ui.circleButton("ic_xmark", "Close") { onCloseRequested?.invoke() })
    }

    private fun confirmClear() {
        val loc = IntArray(2); header.getLocationInWindow(loc)
        val mine = IntArray(2); getLocationInWindow(mine)
        IOSContextMenu(context, theme)
            .item("Clear Unpinned Clips") { helper?.clearHistory(); refreshClips() }
            .item("Cancel") {}
            .show(this, (width - ui.dp(230f)).toFloat(), (loc[1] - mine[1] + header.height + ui.dp(140f)).toFloat(), widthDp = 220)
    }

    fun refreshClips() {
        val clips = helper?.getRecentClips().orEmpty()
        buildHeader(clips.any { !it.isPinned })
        list.removeAllViews()
        empty.removeAllViews()
        if (clips.isEmpty()) {
            scroll.visibility = View.GONE
            empty.visibility = View.VISIBLE
            empty.addView(ui.badge("ic_clipboard", theme.accentBlue, 52f).apply {
                (layoutParams as LayoutParams).bottomMargin = ui.dp(12f)
            })
            empty.addView(ui.text(if (historyEnabled) "Nothing Copied Yet" else "Clipboard History Is Off", 17f, bold = true).apply {
                gravity = Gravity.CENTER
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            empty.addView(ui.text(
                if (historyEnabled) "Text you copy shows up here, ready to paste." else "Turn it on in Keyboard Settings › Clipboard.",
                14f, theme.textSecondary
            ).apply { gravity = Gravity.CENTER; setPadding(ui.dp(32f), ui.dp(6f), ui.dp(32f), 0) },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            return
        }
        scroll.visibility = View.VISIBLE
        empty.visibility = View.GONE
        val pinned = clips.filter { it.isPinned }
        val recent = clips.filter { !it.isPinned }
        if (pinned.isNotEmpty()) section("Pinned", pinned)
        if (recent.isNotEmpty()) section("Recent", recent)
    }

    private fun section(title: String, clips: List<ClipboardEntry>) {
        list.addView(ui.caption(title))
        val group = LinearLayout(context).apply {
            orientation = VERTICAL
            background = ui.rounded(ui.cardColor(), 18f, ui.hairline())
            clipToOutline = true
        }
        clips.forEachIndexed { i, clip ->
            group.addView(row(clip))
            if (i < clips.lastIndex) group.addView(ui.separator(62f))
        }
        list.addView(group, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            setMargins(ui.dp(12f), 0, ui.dp(12f), ui.dp(4f))
        })
    }

    private fun row(clip: ClipboardEntry): View {
        val kind = ClipKind.of(clip.text)
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(14f), ui.dp(10f), ui.dp(14f), ui.dp(10f))
            minimumHeight = ui.dp(58f)
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ui.pressColor()), null,
                android.graphics.drawable.ColorDrawable(Color.WHITE)
            )
            addView(ui.badge(kind.icon, kind.tint, 32f))
            val texts = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(ui.dp(14f), 0, ui.dp(8f), 0)
            }
            texts.addView(ui.text(clip.text.trim().replace(Regex("\\s+"), " "), 15.5f).apply {
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(0f, 1.1f)
            })
            texts.addView(ui.text("${kind.label} · ${ago(clip.timestamp)}", 12.5f, theme.textSecondary).apply {
                setPadding(0, ui.dp(4f), 0, 0)
            })
            addView(texts, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            if (clip.isPinned) addView(ImageView(context).apply {
                setImageDrawable(ui.icon("ic_pin")); setColorFilter(theme.accentBlue)
                layoutParams = LayoutParams(ui.dp(15f), ui.dp(15f))
            })
            isClickable = true
            setOnClickListener { onClipSelected?.invoke(clip.text) }
            setOnLongClickListener { showClipMenu(it, clip); true }
        }
    }

    private fun ago(ts: Long): String {
        val now = System.currentTimeMillis()
        return if (now - ts < 60_000L) "Just now"
        else DateUtils.getRelativeTimeSpanString(ts, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
    }

    private fun showClipMenu(anchor: View, clip: ClipboardEntry) {
        val h = helper ?: return
        val loc = IntArray(2); anchor.getLocationInWindow(loc)
        val mine = IntArray(2); getLocationInWindow(mine)
        IOSContextMenu(context, theme)
            .item(if (clip.isPinned) "Unpin" else "Pin") { h.pinClip(clip.id, !clip.isPinned); refreshClips() }
            .item("Copy") { h.copyToClipboard(clip.text) }
            .item("Delete") { h.deleteClip(clip.id); refreshClips() }
            .show(this, (loc[0] - mine[0]).toFloat() + ui.dp(12f), (loc[1] - mine[1]).toFloat() + anchor.height / 2f, widthDp = 190)
    }
}
