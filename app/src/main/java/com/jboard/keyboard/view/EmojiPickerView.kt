package com.jboard.keyboard.view

import com.jboard.keyboard.i18n.tr

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jboard.keyboard.emoji.DeviceDetector
import com.jboard.keyboard.emoji.EmojiCategory
import com.jboard.keyboard.emoji.EmojiData
import com.jboard.keyboard.emoji.EmojiItem
import com.jboard.keyboard.emoji.EmojiTextView
import com.jboard.keyboard.emoji.ZFontAutomator
import com.jboard.keyboard.theme.ThemeColors

/**
 * iOS 26 emoji keyboard: tr("Search Emoji") field on top, a horizontally scrolling grid
 * of all emoji, the category bar (ABC · recents · smileys … flags · delete) and the
 * globe / mic bar. Search is typed on the regular keyboard (see the service), the
 * results show in a single row under the search field.
 */
class EmojiPickerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var onEmojiSelected: ((String) -> Unit)? = null
    var onEmojiLarpRequested: ((String) -> Unit)? = null
    var onBackspaceClicked: (() -> Unit)? = null
    var onBackToAlphaClicked: (() -> Unit)? = null
    var onGlobeClicked: (() -> Unit)? = null
    var onDictationClicked: (() -> Unit)? = null
    var onSearchRequested: (() -> Unit)? = null
    var onSearchClosed: (() -> Unit)? = null
    var onRecentsChanged: ((List<String>) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val searchRow: LinearLayout
    private val searchPill: LinearLayout
    private val searchIcon: ImageView
    private val searchText: TextView
    private val searchClose: TextView
    private val recyclerView: RecyclerView
    private val gridManager: GridLayoutManager
    private val resultsManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
    private val categoryBar: LinearLayout
    private val backToAlphaBtn: TextView
    private val backspaceBtn: ImageView
    private val bottomBar: LinearLayout
    private val globeIconView: ImageView
    private val micIconView: ImageView

    private val barCategories = listOf(
        EmojiCategory.RECENTS, EmojiCategory.SMILEYS, EmojiCategory.ANIMALS, EmojiCategory.FOOD,
        EmojiCategory.ACTIVITIES, EmojiCategory.TRAVEL, EmojiCategory.OBJECTS, EmojiCategory.SYMBOLS,
        EmojiCategory.FLAGS
    )
    private val categoryIconViews = LinkedHashMap<EmojiCategory, ImageView>()
    /** iOS section title over the grid ("FREQUENTLY USED", "SMILEYS & PEOPLE" …). */
    private val sectionTitle: TextView
    private val sectionStart = LinkedHashMap<EmojiCategory, Int>()
    private val recentEmojis = mutableListOf<String>()
    private var currentCategory = EmojiCategory.SMILEYS
    private var currentTheme: ThemeColors = ThemeColors.Light
    private val adapter: EmojiRecyclerAdapter

    /** True while the search field is active (results in one row, keyboard below). */
    var isSearching = false
        private set
    var searchQuery = ""
        private set

    /** Bottom bar (globe / mic) visibility and the space reserved under it for the nav bar. */
    var showBottomBar: Boolean = true
        set(v) {
            field = v
            bottomBar.visibility = if (v && !isSearching) View.VISIBLE else View.GONE
        }

    var showMic = true
        set(v) { field = v; micIconView.visibility = if (v) View.VISIBLE else View.INVISIBLE }

    /** iOS: with one keyboard the globe would just repeat ABC, so only ABC is shown. */
    var showGlobe: Boolean = true
        set(v) { field = v; globeIconView.visibility = if (v) View.VISIBLE else View.INVISIBLE }

    /** A custom bottom-bar button tapped (Settings › Bottom Bar): run Top Bar action id. */
    var onBarActionClicked: ((String) -> Unit)? = null

    /** Custom bottom-bar actions for the left / right buttons; null keeps the built-in globe / mic. */
    var leftBarAction: String? = null
        private set
    var rightBarAction: String? = null
        private set

    fun setBarActions(left: String?, right: String?) {
        leftBarAction = left
        rightBarAction = right
        setBarIcon(globeIconView, left, "ic_globe", tr("Next keyboard"))
        setBarIcon(micIconView, right, "ic_dictation", tr("Dictate"))
    }

    private fun setBarIcon(view: ImageView, action: String?, builtIn: String, builtInLabel: String) {
        val name = action?.let { com.jboard.keyboard.settings.TopBarSlotCatalog.drawableNameFor(it) } ?: builtIn
        val id = context.resources.getIdentifier(name, "drawable", context.packageName)
        if (id != 0) view.setImageResource(id)
        view.contentDescription = action?.let { tr(com.jboard.keyboard.settings.TopBarSlotCatalog.actionFor(it).label) } ?: builtInLabel
    }

    init {
        EmojiData.init(context)
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)

        // 1. Search field
        searchRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val ph = (10 * d).toInt()
            setPadding(ph, (6 * d).toInt(), ph, (4 * d).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, (48 * d).toInt())
        }
        searchPill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            isClickable = true
            setOnClickListener { if (!isSearching) onSearchRequested?.invoke() }
        }
        searchIcon = ImageView(context).apply {
            layoutParams = LayoutParams((17 * d).toInt(), (17 * d).toInt()).apply { marginEnd = (7 * d).toInt() }
            val id = context.resources.getIdentifier("ic_search", "drawable", context.packageName)
            if (id != 0) setImageResource(id)
        }
        searchText = TextView(context).apply {
            text = tr("Search Emoji")
            textSize = 17f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.START
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        searchClose = TextView(context).apply {
            text = tr("Cancel")
            textSize = 16f
            visibility = View.GONE
            setPadding((12 * d).toInt(), (8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt())
            setOnClickListener { onSearchClosed?.invoke() }
        }
        searchPill.addView(searchIcon)
        searchPill.addView(searchText)
        searchRow.addView(searchPill)
        searchRow.addView(searchClose)
        addView(searchRow)

        // 2. Section title + emoji grid (horizontal, like iOS)
        sectionTitle = TextView(context).apply {
            textSize = 11.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.02f
            maxLines = 1
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), (2 * d).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        addView(sectionTitle)

        gridManager = GridLayoutManager(context, 4, GridLayoutManager.HORIZONTAL, false)
        recyclerView = RecyclerView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            layoutManager = gridManager
            setHasFixedSize(true)
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            isHorizontalScrollBarEnabled = false
            setPadding((6 * d).toInt(), 0, (6 * d).toInt(), 0)
            clipToPadding = false
        }
        adapter = EmojiRecyclerAdapter(
            onItemClick = { emoji -> onEmojiClicked(emoji) },
            onItemLongClick = { item, anchor -> showEmojiLarpPopup(item, anchor) }
        )
        recyclerView.adapter = adapter
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (isSearching || dx == 0) return
                val first = gridManager.findFirstVisibleItemPosition()
                if (first < 0) return
                val cat = sectionStart.entries.lastOrNull { it.value <= first }?.key ?: return
                val barCat = if (cat == EmojiCategory.PEOPLE) EmojiCategory.SMILEYS else cat
                setSectionTitle(cat)
                if (barCat != currentCategory) { currentCategory = barCat; updateCategoryIconHighlights() }
            }
        })
        addView(recyclerView)

        // 3. Category bar: ABC · categories · delete
        categoryBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, (40 * d).toInt())
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
        }
        backToAlphaBtn = TextView(context).apply {
            text = tr("ABC")
            textSize = 15f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            setOnClickListener { onBackToAlphaClicked?.invoke() }
        }
        categoryBar.addView(backToAlphaBtn)
        for (cat in barCategories) {
            val iv = ImageView(context).apply {
                layoutParams = LayoutParams(0, (30 * d).toInt(), 1f)
                val p = (5 * d).toInt()
                setPadding(p, p, p, p)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val id = context.resources.getIdentifier(cat.iconResName, "drawable", context.packageName)
                if (id != 0) setImageResource(id)
                contentDescription = cat.title
                setOnClickListener { selectCategory(cat) }
            }
            categoryIconViews[cat] = iv
            categoryBar.addView(iv)
        }
        backspaceBtn = ImageView(context).apply {
            layoutParams = LayoutParams((40 * d).toInt(), (30 * d).toInt())
            val p = (4 * d).toInt()
            setPadding(p, p, p, p)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val id = context.resources.getIdentifier("ic_backspace", "drawable", context.packageName)
            if (id != 0) setImageResource(id)
            contentDescription = tr("Delete")
            setOnClickListener { onBackspaceClicked?.invoke() }
        }
        categoryBar.addView(backspaceBtn)
        addView(categoryBar)

        // 4. Globe / mic bar
        bottomBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, (46 * d).toInt())
            setPadding((15 * d).toInt(), 0, (15 * d).toInt(), 0)
        }
        globeIconView = ImageView(context).apply {
            layoutParams = LayoutParams((27 * d).toInt(), (27 * d).toInt())
            val id = context.resources.getIdentifier("ic_globe", "drawable", context.packageName)
            if (id != 0) setImageResource(id)
            contentDescription = tr("Next keyboard")
            setOnClickListener {
                val action = leftBarAction
                if (action != null) onBarActionClicked?.invoke(action)
                else onGlobeClicked?.invoke() ?: onBackToAlphaClicked?.invoke()
            }
        }
        micIconView = ImageView(context).apply {
            layoutParams = LayoutParams((26 * d).toInt(), (26 * d).toInt())
            val id = context.resources.getIdentifier("ic_dictation", "drawable", context.packageName)
            if (id != 0) setImageResource(id)
            contentDescription = tr("Dictate")
            setOnClickListener {
                val action = rightBarAction
                if (action != null) onBarActionClicked?.invoke(action) else onDictationClicked?.invoke()
            }
        }
        bottomBar.addView(globeIconView)
        bottomBar.addView(View(context).apply { layoutParams = LayoutParams(0, 1, 1f) })
        bottomBar.addView(micIconView)
        addView(bottomBar)

        rebuildBrowseList()
        applyOrientationMetrics()
    }

    private fun isShortLandscape(): Boolean =
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
            resources.configuration.screenHeightDp < 500

    /** Compacts search & category bars in short landscape so the emoji grid has spacious rows. */
    fun applyOrientationMetrics() {
        val shortLand = isShortLandscape()
        val searchH = ((if (shortLand) 36f else 48f) * d).toInt()
        val catH = ((if (shortLand) 34f else 40f) * d).toInt()
        val ph = (10 * d).toInt()
        val pv = ((if (shortLand) 3f else 5f) * d).toInt()
        searchRow.setPadding(ph, pv, ph, pv)
        (searchRow.layoutParams as? LayoutParams)?.let { lp ->
            if (lp.height != searchH) { lp.height = searchH; searchRow.layoutParams = lp }
        }
        (categoryBar.layoutParams as? LayoutParams)?.let { lp ->
            if (lp.height != catH) { lp.height = catH; categoryBar.layoutParams = lp }
        }
        searchText.textSize = if (shortLand) 15f else 17f
        searchClose.textSize = if (shortLand) 14.5f else 16f
        searchClose.gravity = Gravity.CENTER_VERTICAL
        searchClose.includeFontPadding = false
        val closePv = ((if (shortLand) 2f else 8f) * d).toInt()
        searchClose.setPadding((10 * d).toInt(), closePv, (4 * d).toInt(), closePv)
    }

    /** Number of emoji currently listed (grid or search results). */
    fun itemCount(): Int = adapter.itemCount

    fun setRecents(list: List<String>) {
        recentEmojis.clear()
        recentEmojis.addAll(list)
        if (!isSearching) rebuildBrowseList()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { applyCellSize() }
    }

    /** iOS fits ~7½ columns; rows fill the grid height. */
    private fun applyCellSize() {
        val w = recyclerView.width - recyclerView.paddingLeft - recyclerView.paddingRight
        val h = recyclerView.height
        if (w <= 0 || h <= 0) return
        val cellW = (w / if (w / d > 560) 11.5f else 7.5f).toInt()
        val rows = if (isSearching) 1 else maxOf(3, minOf(6, (h / (cellW * 0.95f)).toInt()))
        if (!isSearching && gridManager.spanCount != rows) gridManager.spanCount = rows
        adapter.setCellSize(cellW, h / rows)
        // Frequently Used gets a page of its own: re-pad it when the page size changes.
        val page = rows * kotlin.math.ceil(w.toFloat() / cellW).toInt()
        if (!isSearching && page != pageSize) { pageSize = page; if (recentEmojis.isNotEmpty()) { rebuildBrowseList(); showFromStart() } }
    }

    /** Emoji cells that fit on one screen of the grid (rows × visible columns). */
    private var pageSize = 32

    private fun rebuildBrowseList() {
        sectionStart.clear()
        val all = ArrayList<EmojiItem>()
        val recents = recentEmojis.mapNotNull { u -> EmojiData.find(u) ?: EmojiItem(u, u, EmojiCategory.RECENTS) }
        if (recents.isNotEmpty()) {
            sectionStart[EmojiCategory.RECENTS] = 0
            all.addAll(recents.take(pageSize))
            // Empty cells fill the rest of the first page, so Frequently Used stands alone
            // and the full catalog starts when you scroll on.
            val rows = gridManager.spanCount.coerceAtLeast(1)
            val padTo = maxOf(pageSize, ((all.size + rows - 1) / rows) * rows)
            while (all.size < padTo) all.add(EmojiItem("", "", EmojiCategory.RECENTS))
        }
        val order = listOf(
            EmojiCategory.SMILEYS, EmojiCategory.PEOPLE, EmojiCategory.ANIMALS, EmojiCategory.FOOD,
            EmojiCategory.ACTIVITIES, EmojiCategory.TRAVEL, EmojiCategory.OBJECTS, EmojiCategory.SYMBOLS, EmojiCategory.FLAGS
        )
        for (cat in order) {
            val items = EmojiData.getEmojisForCategory(cat)
            if (items.isEmpty()) continue
            sectionStart[cat] = all.size
            all.addAll(items)
        }
        adapter.setItems(all)
        val first = gridManager.findFirstVisibleItemPosition().coerceAtLeast(0)
        setSectionTitle(sectionStart.entries.lastOrNull { it.value <= first }?.key ?: EmojiCategory.SMILEYS)
    }

    private fun selectCategory(category: EmojiCategory) {
        currentCategory = category
        updateCategoryIconHighlights()
        val target = if (category == EmojiCategory.RECENTS && !sectionStart.containsKey(EmojiCategory.RECENTS)) 0
        else sectionStart[category] ?: return
        gridManager.scrollToPositionWithOffset(target, 0)
        setSectionTitle(if (category == EmojiCategory.RECENTS && !sectionStart.containsKey(EmojiCategory.RECENTS)) EmojiCategory.SMILEYS else category)
    }

    private fun setSectionTitle(cat: EmojiCategory) {
        sectionTitle.text = tr(if (cat == EmojiCategory.SMILEYS || cat == EmojiCategory.PEOPLE) "Smileys & People" else cat.title).let { com.jboard.keyboard.i18n.I18n.upper(it) }
    }

    /**
     * Opening the emoji page, like iOS: it starts at Frequently Used (or the first smileys
     * when nothing is used yet), not wherever it was scrolled to last time.
     */
    fun showFromStart() {
        if (isSearching) return
        val first = if (sectionStart.containsKey(EmojiCategory.RECENTS)) EmojiCategory.RECENTS else EmojiCategory.SMILEYS
        currentCategory = first
        updateCategoryIconHighlights()
        gridManager.scrollToPositionWithOffset(0, 0)
        setSectionTitle(first)
    }

    // ---------------------------------------------------------------- search

    /** Switches to search mode: one row of results; typing happens on the main keyboard. */
    fun beginSearch() {
        isSearching = true
        searchQuery = ""
        recyclerView.layoutManager = resultsManager
        sectionTitle.visibility = View.GONE
        categoryBar.visibility = View.GONE
        bottomBar.visibility = View.GONE
        searchClose.visibility = View.VISIBLE
        updateSearchField()
        adapter.setItems(EmojiData.search("").take(0))
        post { applyCellSize() }
    }

    fun endSearch() {
        isSearching = false
        searchQuery = ""
        recyclerView.layoutManager = gridManager
        sectionTitle.visibility = View.VISIBLE
        categoryBar.visibility = View.VISIBLE
        bottomBar.visibility = if (showBottomBar) View.VISIBLE else View.GONE
        searchClose.visibility = View.GONE
        updateSearchField()
        rebuildBrowseList()
        post { applyCellSize() }
    }

    fun appendSearch(text: String) = setSearchQuery(searchQuery + text)
    fun deleteSearchChar() { if (searchQuery.isNotEmpty()) setSearchQuery(searchQuery.dropLast(1)) }

    fun setSearchQuery(q: String) {
        searchQuery = q
        updateSearchField()
        val results = if (q.isBlank()) emptyList() else EmojiData.search(q.trim())
        adapter.setItems(results)
        resultsManager.scrollToPosition(0)
    }

    private fun updateSearchField() {
        if (isSearching && searchQuery.isNotEmpty()) {
            searchText.text = searchQuery + "|"
            searchText.setTextColor(currentTheme.textPrimary)
        } else {
            searchText.text = if (isSearching) "|" else tr("Search Emoji")
            searchText.setTextColor(if (isSearching) currentTheme.accentBlue else currentTheme.textSecondary)
        }
    }

    // ---------------------------------------------------------------- misc

    private fun updateCategoryIconHighlights() {
        for ((cat, icon) in categoryIconViews) {
            val sel = cat == currentCategory
            icon.background = if (sel) GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(currentTheme.selectionFill)
            } else null
            icon.setColorFilter(if (sel) currentTheme.textPrimary else currentTheme.textSecondary)
        }
    }

    private fun onEmojiClicked(unicode: String) {
        // Saved now; the Frequently Used row updates next time the page opens (like iOS,
        // so the grid doesn't jump under your finger).
        onRecentsChanged?.invoke(listOf(unicode))
        onEmojiSelected?.invoke(unicode)
    }

    /** Tests: the section title shown over the grid. */
    fun sectionTitleForTest(): String = sectionTitle.text.toString()

    /** Tests: the emoji shown in the Frequently Used section, in order. */
    fun frequentlyUsedForTest(): List<String> = recentEmojis.toList()

    /** Tests: the bottom bar (globe / mic) visibility. */
    fun bottomBarVisibilityForTest(): Int = bottomBar.visibility

    private fun showEmojiLarpPopup(item: EmojiItem, anchor: View) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val density = resources.displayMetrics.density
        val rootContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = (12 * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(if (currentTheme.isDark) Color.parseColor("#E62C2C2E") else Color.parseColor("#F2FFFFFF"))
                cornerRadius = 16f * density
                setStroke((1.5f * density).toInt(), if (currentTheme.isDark) 0x33FFFFFF else 0x1A000000)
            }
        }

        // Large Preview of Apple Emoji
        val previewTv = EmojiTextView(context).apply {
            text = item.unicode
            textSize = 38f
            gravity = Gravity.CENTER
            layoutParams = LayoutParams((64 * density).toInt(), (64 * density).toInt()).apply {
                bottomMargin = (8 * density).toInt()
            }
        }
        rootContainer.addView(previewTv)

        var currentSelectedVariant = item.unicode

        // If supports skin tone, show horizontal tone picker
        if (item.supportsSkinTone) {
            // All of Unicode's versions: 5 tones, or up to 25 mixed-tone pairs (👩🏻‍🤝‍👨🏿),
            // in rows of 6 (pairs: rows of 5, one per first person's tone).
            val all = listOf(item.unicode) + item.toneVariants
            val perRow = if (item.toneVariants.size > 5) 5 else 6
            val grid = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (10 * density).toInt()
                }
            }
            val rowsOf = if (item.toneVariants.size > 5) listOf(listOf(item.unicode)) + item.toneVariants.chunked(perRow) else all.chunked(perRow)
            for (chunk in rowsOf) {
                val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
                for (variant in chunk) {
                    val btn = EmojiTextView(context).apply {
                        text = variant
                        textSize = 24f
                        gravity = Gravity.CENTER
                        val size = (38 * density).toInt()
                        layoutParams = LayoutParams(size, size).apply { marginEnd = (4 * density).toInt() }
                        // Tap: type this version (iOS). Hold: pick it for the sticker below
                        // (the preview shows it and the popup stays open).
                        setOnClickListener {
                            currentSelectedVariant = variant
                            previewTv.text = variant
                            onEmojiClicked(variant)
                            dialog.dismiss()
                        }
                        setOnLongClickListener {
                            currentSelectedVariant = variant
                            previewTv.text = variant
                            for (i in 0 until grid.childCount) (grid.getChildAt(i) as? LinearLayout)?.let { r ->
                                for (j in 0 until r.childCount) r.getChildAt(j).background = null
                            }
                            background = GradientDrawable().apply {
                                setColor(if (currentTheme.isDark) 0x33FFFFFF else 0x1A000000); cornerRadius = 10f * density
                            }
                            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            true
                        }
                    }
                    row.addView(btn)
                }
                grid.addView(row)
            }
            rootContainer.addView(grid)
        }

        try {
            val token = anchor.windowToken ?: windowToken
            if (token != null) {
                dialog.window?.attributes?.token = token
                dialog.window?.setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
            }
        } catch (_: Throwable) {}

        val isNothing = DeviceDetector.isNothingPhone()
        val shortBrand = DeviceDetector.getShortBrandName()

        if (isNothing) {
            // Nothing Phone: "Larp?" Action Button (Inserts authentic Apple iOS PNG sticker)
            val larpBtn = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
                val padH = (16 * density).toInt()
                val padV = (8 * density).toInt()
                setPadding(padH, padV, padH, padV)
                background = GradientDrawable().apply {
                    setColor(currentTheme.accentBlue)
                    cornerRadius = 19f * density
                }
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, (38 * density).toInt())
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    onEmojiLarpRequested?.invoke(currentSelectedVariant)
                    dialog.dismiss()
                }
            }

            val larpText = TextView(context).apply {
                text = tr("🍎 Larp? (iOS Sticker)")
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(currentTheme.returnKeyText)
            }
            larpBtn.addView(larpText)
            rootContainer.addView(larpBtn)
        } else {
            // Non-Nothing device: 1-Tap zFont 3 Auto-Apply button + Insert Sticker option
            val applyBtn = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
                val padH = (16 * density).toInt()
                val padV = (8 * density).toInt()
                setPadding(padH, padV, padH, padV)
                background = GradientDrawable().apply {
                    setColor(currentTheme.accentBlue)
                    cornerRadius = 19f * density
                }
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, (38 * density).toInt()).apply {
                    bottomMargin = (8 * density).toInt()
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    // A keyboard can't show the app's dialogs reliably: hand over to Settings,
                    // which runs the same iOS emoji flow (glass dialogs, changes nothing if the
                    // phone already shows iOS emoji).
                    com.jboard.keyboard.settings.ui.IosEmojiStart.pending = true
                    try {
                        context.startActivity(android.content.Intent(context, com.jboard.keyboard.settings.SettingsActivity::class.java)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            .putExtra("apply_ios_emoji", true))
                    } catch (_: Exception) { com.jboard.keyboard.settings.ui.IosEmojiStart.pending = false }
                }
            }

            val applyText = TextView(context).apply {
                text = tr("🚀 Auto-Apply iOS Emojis ($shortBrand)")
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(currentTheme.returnKeyText)
            }
            applyBtn.addView(applyText)
            rootContainer.addView(applyBtn)

            val stickerBtn = TextView(context).apply {
                text = tr("🍎 Insert as iOS Sticker")
                textSize = 13f
                setTextColor(currentTheme.accentBlue)
                val pad = (6 * density).toInt()
                setPadding(pad, pad, pad, pad)
                setOnClickListener {
                    onEmojiLarpRequested?.invoke(currentSelectedVariant)
                    dialog.dismiss()
                }
            }
            rootContainer.addView(stickerBtn)
        }

        dialog.setContentView(rootContainer)
        try {
            dialog.show()
        } catch (_: Exception) {}
    }

    fun applyTheme(theme: ThemeColors) {
        currentTheme = theme
        searchPill.background = GradientDrawable().apply {
            setColor(if (theme.isDark) 0x29FFFFFF else 0x14000000)
            cornerRadius = 19f * d
        }
        searchIcon.setColorFilter(theme.textSecondary)
        sectionTitle.setTextColor(theme.textSecondary)
        searchClose.setTextColor(theme.accentBlue)
        backToAlphaBtn.setTextColor(theme.textPrimary)
        backspaceBtn.setColorFilter(theme.textPrimary)
        globeIconView.setColorFilter(theme.bottomIcon)
        micIconView.setColorFilter(theme.bottomIcon)
        updateSearchField()
        updateCategoryIconHighlights()
    }

    private class EmojiRecyclerAdapter(
        private val onItemClick: (String) -> Unit,
        private val onItemLongClick: (EmojiItem, View) -> Unit
    ) : RecyclerView.Adapter<EmojiRecyclerAdapter.ViewHolder>() {

        private val items = ArrayList<EmojiItem>()
        private var cellW = 0
        private var cellH = 0

        fun setItems(newItems: List<EmojiItem>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        fun setCellSize(w: Int, h: Int) {
            if (w == cellW && h == cellH) return
            cellW = w; cellH = h
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val tv = EmojiTextView(parent.context).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                layoutParams = RecyclerView.LayoutParams(1, 1)
            }
            return ViewHolder(tv)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            val d = holder.tv.resources.displayMetrics.density
            val w = if (cellW > 0) cellW else (48 * d).toInt()
            val h = if (cellH > 0) cellH else (48 * d).toInt()
            val lp = holder.tv.layoutParams
            if (lp.width != w || lp.height != h) { lp.width = w; lp.height = h; holder.tv.layoutParams = lp }
            holder.tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, minOf(w, h) * 0.66f)
            holder.tv.text = item.unicode
            if (item.unicode.isEmpty()) {
                holder.tv.setOnClickListener(null); holder.tv.setOnLongClickListener(null)
                holder.tv.isClickable = false; holder.tv.isLongClickable = false
                return
            }
            holder.tv.setOnClickListener { onItemClick(item.unicode) }
            holder.tv.setOnLongClickListener { onItemLongClick(item, holder.tv); true }
        }

        override fun getItemCount(): Int = items.size

        class ViewHolder(val tv: EmojiTextView) : RecyclerView.ViewHolder(tv)
    }
}
