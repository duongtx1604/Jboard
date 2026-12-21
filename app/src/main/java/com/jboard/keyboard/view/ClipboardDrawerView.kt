package com.jboard.keyboard.view

import com.jboard.keyboard.i18n.tr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.AttributeSet
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.jboard.keyboard.clipboard.ClipboardEntry
import com.jboard.keyboard.clipboard.ClipboardManagerHelper
import com.jboard.keyboard.theme.ThemeColors
import java.lang.ref.WeakReference
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** What a clip looks like, for its leading icon. */
enum class ClipKind(val icon: String, val tint: Int, val tint2: Int, val label: String) {
    // Graphite glass badges in a few shades (the icon tells the kinds apart).
    LINK("ic_link", 0xFF2C2C2E.toInt(), 0xFF636366.toInt(), "Link"),
    EMAIL("ic_mail", 0xFF3A3A3C.toInt(), 0xFF7C7C80.toInt(), "Email"),
    CODE("ic_number", 0xFF48484A.toInt(), 0xFF8E8E93.toInt(), "Code"),
    PHONE("ic_number", 0xFF3A3A3C.toInt(), 0xFF7C7C80.toInt(), "Phone"),
    NUMBER("ic_number", 0xFF48484A.toInt(), 0xFF8E8E93.toInt(), "Number"),
    IMAGE("ic_text_doc", 0xFF2C2C2E.toInt(), 0xFF5A5A5E.toInt(), "Image"),
    TEXT("ic_text_doc", 0xFF8E8E93.toInt(), 0xFFAEAEB2.toInt(), "Text");

    companion object {
        private val url = Regex("""^(https?://|www\.)\S+$""", RegexOption.IGNORE_CASE)
        private val email = Regex("""^[\w.+-]+@[\w-]+\.[\w.-]+$""")
        private val number = Regex("""^[+\d][\d\s().,\-/#]{2,}$""")
        private val code = Regex("""^(?:\d{4,8}|[A-Z0-9]{6,8}|\d{3}[- ]\d{3})$""")
        private val phone = Regex("""^\+?[\d\s().\-]{7,}$""")
        private val scheme = Regex("^(?i)https?://")

        fun of(text: String): ClipKind {
            if (text.length > 2000) return TEXT // long copies are never a link / code / number
            val t = text.trim()
            return when {
                url.matches(t) -> LINK
                email.matches(t) -> EMAIL
                code.matches(t) && t.any { it.isDigit() } -> CODE
                phone.matches(t) && t.count { it.isDigit() } in 7..15 && (t.startsWith("+") || t.contains(' ') || t.contains('-') || t.contains('(')) -> PHONE
                number.matches(t) && t.count { it.isDigit() } >= 3 -> NUMBER
                else -> TEXT
            }
        }

        /** "https://www.github.com/user/repo" → ("github.com", "/user/repo"). */
        fun splitLink(t: String): Pair<String, String> {
            val noScheme = t.trim().replace(scheme, "").removePrefix("www.")
            val slash = noScheme.indexOf('/')
            return if (slash < 0) noScheme to "" else noScheme.substring(0, slash) to noScheme.substring(slash).trimEnd('/')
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
    var onMediaClipSelected: ((ClipboardEntry) -> Unit)? = null
    var onEditClipRequested: ((ClipboardEntry) -> Unit)? = null
    var onEditClipFinished: (() -> Unit)? = null
    var onCloseRequested: (() -> Unit)? = null
    var historyEnabled: Boolean = true

    private var helper: ClipboardManagerHelper? = null
    private var theme: ThemeColors = ThemeColors.Light
    private val ui = GlassUi(context, theme)
    private val header = LinearLayout(context)
    private val list = LinearLayout(context)
    private val scroll = ScrollView(context)
    private val empty = LinearLayout(context)
    private val editPanel = LinearLayout(context)
    private var editingClip: ClipboardEntry? = null
    private val editBuffer = StringBuilder()
    private var editTextView: android.widget.TextView? = null
    private val expandedClipIds = mutableSetOf<Long>()
    private val renderedSectionTitles = mutableListOf<String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastColumnCount = 0

    companion object {
        const val DEFAULT_CARD_HEIGHT_DP = 88f
        const val EXPANDED_CARD_HEIGHT_DP = 172f
        const val LANDSCAPE_CARD_HEIGHT_DP = 70f
        const val LANDSCAPE_EXPANDED_CARD_HEIGHT_DP = 124f
        const val LONG_CLIP_CHAR_THRESHOLD = 48
        const val THREE_COLUMN_MIN_WIDTH_DP = 480f
        const val ACTION_TARGET_SIZE_DP = 32f
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val thumbCache = LruCache<String, Bitmap>(16)
        private val thumbExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "jboard-clip-thumb").apply { isDaemon = true }
        }

        fun isLongClip(clip: ClipboardEntry): Boolean {
            if (clip.isImage) return false
            if (clip.isLargeText) return true
            val t = clip.text.trim()
            return t.length > LONG_CLIP_CHAR_THRESHOLD || t.count { it == '\n' } >= 2
        }
    }

    private fun isShortLandscape(): Boolean =
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
            resources.configuration.screenHeightDp < 500

    private fun defaultCardHeightDp(): Float =
        if (isShortLandscape()) LANDSCAPE_CARD_HEIGHT_DP else DEFAULT_CARD_HEIGHT_DP

    private fun expandedCardHeightDp(): Float =
        if (isShortLandscape()) LANDSCAPE_EXPANDED_CARD_HEIGHT_DP else EXPANDED_CARD_HEIGHT_DP

    private fun expandedMaxLines(): Int = if (isShortLandscape()) 4 else 7

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(ui.dp(16f), ui.dp(6f), ui.dp(10f), ui.dp(4f))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, ui.dp(46f)))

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
        editPanel.orientation = VERTICAL
        editPanel.visibility = View.GONE
        editPanel.setPadding(ui.dp(14f), ui.dp(6f), ui.dp(14f), ui.dp(8f))
        body.addView(editPanel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Inline Samsung-style editor above the live keyboard (no AlertDialog focus fight). */
    fun beginEdit(clip: ClipboardEntry) {
        editingClip = clip
        editBuffer.setLength(0)
        editBuffer.append(clip.text)
        scroll.visibility = View.GONE
        empty.visibility = View.GONE
        editPanel.visibility = View.VISIBLE
        renderEditPanel()
    }

    fun appendEditText(text: String) {
        if (editingClip == null) return
        editBuffer.append(text)
        updateEditPreview()
    }

    fun deleteEditChar() {
        if (editingClip == null || editBuffer.isEmpty()) return
        val last = editBuffer.length - 1
        val removeCount = if (last >= 1 && Character.isLowSurrogate(editBuffer[last])) 2 else 1
        editBuffer.delete(editBuffer.length - removeCount, editBuffer.length)
        updateEditPreview()
    }

    fun saveEdit(): Boolean {
        val clip = editingClip ?: return false
        val updated = editBuffer.toString().trim()
        val ok = if (updated.isNotEmpty()) helper?.updateClipText(clip.id, updated) == true else false
        endEdit()
        return ok
    }

    fun endEdit() {
        editingClip = null
        editBuffer.setLength(0)
        editPanel.visibility = View.GONE
        refreshClips()
    }

    private fun updateEditPreview() {
        val tv = editTextView ?: return
        val content = editBuffer.toString()
        tv.text = if (content.isEmpty()) "|" else "$content|"
    }

    private fun renderEditPanel() {
        header.removeAllViews()
        header.addView(ui.text(tr("Edit"), 18f, bold = true), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(ui.circleButton("ic_xmark", tr("Cancel")) {
            endEdit()
            onEditClipFinished?.invoke()
        })
        header.addView(android.widget.TextView(context).apply {
            text = tr("Save")
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(ui.dp(14f), ui.dp(6f), ui.dp(14f), ui.dp(6f))
            background = ui.rounded(theme.accentBlue, 16f)
            setOnClickListener {
                saveEdit()
                onEditClipFinished?.invoke()
            }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, ui.dp(34f)).apply { marginStart = ui.dp(8f) }
        })

        editPanel.removeAllViews()
        val tv = android.widget.TextView(context).apply {
            textSize = 15f
            setTextColor(theme.textPrimary)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.START
            setPadding(ui.dp(12f), ui.dp(8f), ui.dp(12f), ui.dp(8f))
            background = ui.rounded(ui.cardColor(), 12f, ui.hairline())
        }
        editTextView = tv
        updateEditPreview()
        editPanel.addView(tv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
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
        if (hasClearable) header.addView(ui.circleButton("ic_trash", tr("Clear history")) { confirmClear() })
        header.addView(ui.circleButton("ic_xmark", tr("Close")) { onCloseRequested?.invoke() })
    }

    private fun confirmClear() {
        val loc = IntArray(2); header.getLocationInWindow(loc)
        val mine = IntArray(2); getLocationInWindow(mine)
        JboardContextMenu(context, theme)
            .item("Clear Unpinned Clips") { helper?.clearHistory(); refreshClips() }
            .item("Cancel") {}
            .show(this, (width - ui.dp(230f)).toFloat(), (loc[1] - mine[1] + header.height + ui.dp(140f)).toFloat(), widthDp = 220)
    }

    fun refreshClips() {
        val shortLand = isShortLandscape()
        (header.layoutParams as? LayoutParams)?.let { lp ->
            val targetH = ui.dp(if (shortLand) 38f else 46f)
            if (lp.height != targetH) { lp.height = targetH; header.layoutParams = lp }
        }
        val clips = helper?.getRecentClips().orEmpty()
        expandedClipIds.retainAll(clips.map { it.id }.toSet())
        renderedSectionTitles.clear()
        buildHeader(clips.any { !it.isPinned })
        list.removeAllViews()
        empty.removeAllViews()
        if (clips.isEmpty()) {
            scroll.visibility = View.GONE
            empty.visibility = View.VISIBLE
            if (!shortLand) {
                empty.addView(ClipboardEmptyArt(context, theme), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = ui.dp(6f)
                })
            }
            empty.addView(ui.text(if (historyEnabled) tr("Nothing Copied Yet") else tr("Clipboard History Is Off"), if (shortLand) 16f else 19f, bold = true).apply {
                gravity = Gravity.CENTER; letterSpacing = -0.01f
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            empty.addView(ui.text(
                if (historyEnabled) tr("Copy text in any app and it’s here, ready to paste.") else tr("Turn it on in Keyboard Settings › Clipboard."),
                if (shortLand) 13f else 14f, theme.textSecondary
            ).apply { gravity = Gravity.CENTER; setPadding(ui.dp(24f), ui.dp(4f), ui.dp(24f), 0) },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            if (historyEnabled) {
                val tips = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
                tips.addView(tip("ic_pin", tr("Hold to pin"), ClipKind.CODE.tint))
                tips.addView(tip("ic_link", tr("Links & codes"), ClipKind.LINK.tint).apply {
                    (layoutParams as LayoutParams).marginStart = ui.dp(8f)
                })
                empty.addView(tips, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ui.dp(if (shortLand) 8f else 16f)
                })
            }
            return
        }
        scroll.visibility = View.VISIBLE
        empty.visibility = View.GONE
        lastColumnCount = columnCount()
        val recent = clips.filter { !it.isPinned }
        val pinned = clips.filter { it.isPinned }
        // Recent clips appear first; Pinned clips are placed at the bottom as requested.
        if (recent.isNotEmpty()) section("Recent", recent)
        if (pinned.isNotEmpty()) section("Pinned", pinned)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && w != oldw && editingClip == null && helper != null) {
            val cols = columnCount()
            if (cols != lastColumnCount) {
                post { if (editingClip == null && columnCount() != lastColumnCount) refreshClips() }
            }
        }
    }

    private fun availableWidthDp(): Float {
        val px = when {
            width > 0 -> width
            measuredWidth > 0 -> measuredWidth
            (layoutParams?.width ?: 0) > 0 -> layoutParams.width
            else -> 0
        }
        return if (px > 0) px / ui.d else resources.configuration.screenWidthDp.toFloat()
    }

    private fun columnCount(): Int = if (availableWidthDp() >= THREE_COLUMN_MIN_WIDTH_DP) 3 else 2

    fun columnCountForTest(): Int = columnCount()
    fun isClipExpandedForTest(id: Long): Boolean = id in expandedClipIds
    fun sectionTitlesForTest(): List<String> = renderedSectionTitles.toList()

    /** Small glass capsule with an icon: a hint on the empty page. */
    private fun tip(icon: String, label: String, tint: Int) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ui.dp(10f), ui.dp(6f), ui.dp(12f), ui.dp(6f))
        background = ui.rounded(ui.cardColor(), 14f, ui.hairline())
        addView(ImageView(context).apply {
            setImageDrawable(ui.icon(icon)); setColorFilter(tint)
            layoutParams = LayoutParams(ui.dp(14f), ui.dp(14f)).apply { marginEnd = ui.dp(6f) }
        })
        addView(ui.text(label, 13f, theme.textPrimary))
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    }

    private fun section(title: String, clips: List<ClipboardEntry>) {
        renderedSectionTitles.add(title)
        list.addView(ui.caption(tr(title)))
        val cols = columnCount()
        lastColumnCount = cols
        val gap = ui.dp(8f)
        val sidePad = ui.dp(10f)
        clips.chunked(cols).forEach { rowClips ->
            val rowLayout = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.TOP
                setPadding(sidePad, 0, sidePad, gap)
            }
            rowClips.forEachIndexed { idx, clip ->
                val expanded = !clip.isImage && clip.id in expandedClipIds
                val cardHeight = ui.dp(if (expanded) expandedCardHeightDp() else defaultCardHeightDp())
                val card = if (clip.isImage && clip.mediaPath != null) imageCard(clip) else textCard(clip, expanded)
                rowLayout.addView(card, LayoutParams(0, cardHeight, 1f).apply {
                    if (idx > 0) marginStart = gap
                })
            }
            repeat(cols - rowClips.size) {
                rowLayout.addView(View(context), LayoutParams(0, 1, 1f).apply {
                    marginStart = gap
                })
            }
            list.addView(rowLayout, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private fun decodeThumbBitmap(path: String, targetW: Int, targetH: Int): Bitmap? = try {
        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, opts)
        var sample = 1
        while (opts.outWidth / sample > targetW * 2 || opts.outHeight / sample > targetH * 2) sample *= 2
        android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: Exception) { null }

    private fun imageCard(clip: ClipboardEntry): View {
        val path = clip.mediaPath!!
        val targetW = ui.dp(180f)
        val targetH = ui.dp(defaultCardHeightDp())
        val cachedBmp = thumbCache.get(path)
        return FrameLayout(context).apply {
            tag = "clip_card_${clip.id}"
            background = ui.rounded(ui.cardColor(), 14f, ui.hairline())
            clipToOutline = true
            isClickable = true

            val iv = ImageView(context).apply {
                tag = path
                if (cachedBmp != null) {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(cachedBmp)
                } else {
                    setImageDrawable(ui.icon("ic_text_doc"))
                    setColorFilter(theme.textSecondary)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                }
            }
            addView(iv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

            if (cachedBmp == null) {
                val ivRef = WeakReference(iv)
                thumbExecutor.execute {
                    val bmp = thumbCache.get(path) ?: decodeThumbBitmap(path, targetW, targetH)?.also {
                        thumbCache.put(path, it)
                    }
                    if (bmp != null) {
                        mainHandler.post {
                            val target = ivRef.get() ?: return@post
                            if (target.tag == path) {
                                target.clearColorFilter()
                                target.scaleType = ImageView.ScaleType.CENTER_CROP
                                target.setImageBitmap(bmp)
                            }
                        }
                    }
                }
            }

            val scrim = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(0x99000000.toInt())
                setPadding(ui.dp(8f), 0, ui.dp(4f), 0)
            }
            scrim.addView(ui.text(tr("Image") + " · " + ago(clip.timestamp), 11f, Color.WHITE).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            scrim.addView(cardAction("ic_pin", if (clip.isPinned) theme.accentBlue else Color.WHITE, tr(if (clip.isPinned) "Unpin" else "Pin")) {
                helper?.pinClip(clip.id, !clip.isPinned)
                refreshClips()
            })
            scrim.addView(cardAction("ic_trash", Color.WHITE, tr("Delete")) {
                helper?.deleteClip(clip.id)
                refreshClips()
            })
            addView(scrim, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, ui.dp(ACTION_TARGET_SIZE_DP), Gravity.BOTTOM))

            setOnClickListener { onMediaClipSelected?.invoke(clip) }
            setOnLongClickListener { showClipMenu(it, clip); true }
        }
    }

    private fun textCard(clip: ClipboardEntry, expanded: Boolean): View {
        val kind = if (clip.isLargeText) ClipKind.TEXT else ClipKind.of(clip.text)
        val isLong = isLongClip(clip)
        return LinearLayout(context).apply {
            tag = "clip_card_${clip.id}"
            orientation = VERTICAL
            setPadding(ui.dp(10f), ui.dp(if (isShortLandscape()) 6f else 8f), ui.dp(6f), ui.dp(2f))
            background = ui.rounded(ui.cardColor(), 14f, ui.hairline())
            clipToOutline = true
            foreground = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ui.pressColor()), null,
                android.graphics.drawable.ColorDrawable(Color.WHITE)
            )

            val topRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.TOP
            }
            val textBody = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(0, 0, ui.dp(2f), 0)
            }
            val preview = if (expanded) {
                clip.text.take(1200).trim()
            } else {
                clip.text.take(400).trim().replace(WHITESPACE_REGEX, " ")
            }
            if (kind == ClipKind.LINK && !expanded) {
                val (host, path) = ClipKind.splitLink(preview)
                textBody.addView(ui.text(host, 13.5f, bold = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                if (path.isNotEmpty()) {
                    textBody.addView(ui.text(path, 12f, theme.textSecondary).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.MIDDLE
                        setPadding(0, ui.dp(1f), 0, 0)
                    })
                }
            } else {
                textBody.addView(ui.text(preview, if (expanded) 13f else 13.5f).apply {
                    tag = "clip_text_${clip.id}"
                    maxLines = if (expanded) expandedMaxLines() else 2
                    ellipsize = TextUtils.TruncateAt.END
                    setLineSpacing(0f, 1.12f)
                    if (kind == ClipKind.CODE) {
                        letterSpacing = 0.1f
                        typeface = android.graphics.Typeface.create(typeface, android.graphics.Typeface.BOLD)
                    }
                })
            }
            topRow.addView(textBody, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

            if (isLong) {
                val chevron = android.widget.TextView(context).apply {
                    tag = "clip_expand_${clip.id}"
                    text = if (expanded) "▴" else "▾"
                    textSize = 16f
                    gravity = Gravity.CENTER
                    setTextColor(if (expanded) theme.accentBlue else theme.textSecondary)
                    contentDescription = tr(if (expanded) "Collapse" else "Expand")
                    isClickable = true
                    setOnClickListener {
                        if (clip.id in expandedClipIds) expandedClipIds.remove(clip.id) else expandedClipIds.add(clip.id)
                        refreshClips()
                    }
                }
                topRow.addView(chevron, LayoutParams(ui.dp(26f), ui.dp(26f)))
            }
            addView(topRow, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

            val footer = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            footer.addView(ui.text(ago(clip.timestamp), 11f, theme.textSecondary).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            footer.addView(cardAction("ic_pin", if (clip.isPinned) theme.accentBlue else theme.textSecondary, tr(if (clip.isPinned) "Unpin" else "Pin")) {
                helper?.pinClip(clip.id, !clip.isPinned)
                refreshClips()
            })
            if (!clip.isLargeText) {
                footer.addView(cardAction("ic_text_doc", theme.textSecondary, tr("Edit")) {
                    onEditClipRequested?.invoke(clip)
                })
            }
            footer.addView(cardAction("ic_trash", theme.textSecondary, tr("Delete")) {
                helper?.deleteClip(clip.id)
                refreshClips()
            })
            addView(footer, LayoutParams(LayoutParams.MATCH_PARENT, ui.dp(ACTION_TARGET_SIZE_DP)))

            isClickable = true
            setOnClickListener { withFullText(clip) { onClipSelected?.invoke(it) } }
            setOnLongClickListener { showClipMenu(it, clip); true }
        }
    }

    /**
     * Hands [use] the clip's whole text. A large clip lives in a file: it is read on the background
     * thread (inline under Robolectric), so the history list never loads more than previews.
     */
    private fun withFullText(clip: ClipboardEntry, use: (String) -> Unit) {
        if (!clip.isLargeText) { use(clip.text); return }
        if ("robolectric".equals(android.os.Build.FINGERPRINT, ignoreCase = true)) { use(clip.fullText()); return }
        thumbExecutor.execute {
            val text = clip.fullText()
            mainHandler.post { use(text) }
        }
    }

    private fun cardAction(icon: String, tint: Int, desc: String, onClick: () -> Unit): View = ImageView(context).apply {
        setImageDrawable(ui.icon(icon))
        setColorFilter(tint)
        contentDescription = desc
        val p = ui.dp(8f)
        setPadding(p, p, p, p)
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(ui.pressColor()), null,
            android.graphics.drawable.ColorDrawable(Color.WHITE)
        )
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LayoutParams(ui.dp(ACTION_TARGET_SIZE_DP), ui.dp(ACTION_TARGET_SIZE_DP)).apply { marginStart = ui.dp(2f) }
    }

    private fun ago(ts: Long): String {
        val now = System.currentTimeMillis()
        return if (now - ts < 60_000L) tr("Just now")
        else DateUtils.getRelativeTimeSpanString(ts, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
    }

    private fun showClipMenu(anchor: View, clip: ClipboardEntry) {
        val h = helper ?: return
        val loc = IntArray(2); anchor.getLocationInWindow(loc)
        val mine = IntArray(2); getLocationInWindow(mine)
        val menu = JboardContextMenu(context, theme)
            .item(if (clip.isPinned) tr("Unpin") else tr("Pin")) { h.pinClip(clip.id, !clip.isPinned); refreshClips() }
        if (!clip.isImage && !clip.isLargeText) {
            menu.item(tr("Edit")) { onEditClipRequested?.invoke(clip) }
        }
        menu.item(tr("Copy")) { withFullText(clip) { h.copyToClipboard(it) } }
            .item(tr("Delete")) { h.deleteClip(clip.id); refreshClips() }
            .show(this, (loc[0] - mine[0]).toFloat() + ui.dp(12f), (loc[1] - mine[1]).toFloat() + anchor.height / 2f, widthDp = 190)
    }
}
