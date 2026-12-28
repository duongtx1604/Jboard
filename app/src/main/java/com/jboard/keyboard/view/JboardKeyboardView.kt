package com.jboard.keyboard.view

import com.jboard.keyboard.i18n.tr

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.jboard.keyboard.audio.AudioHapticFeedback
import com.jboard.keyboard.audio.SoundType
import com.jboard.keyboard.gesture.GesturePathMatcher
import com.jboard.keyboard.gesture.GestureTrailRenderer
import com.jboard.keyboard.layout.KeyDefinition
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayout
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.service.KeyboardActionListener
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.ColorMath
import com.jboard.keyboard.theme.KeyIds
import com.jboard.keyboard.theme.KeyImageCache
import com.jboard.keyboard.theme.KeyStyle
import com.jboard.keyboard.theme.KeyboardTheme
import com.jboard.keyboard.theme.ThemeColors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The key area of the keyboard: draws the iOS 26/27 key pebbles straight onto the
 * canvas (no child views) and handles all touch input — taps, key repeat, the
 * space-bar trackpad, accent selection, glide typing and the globe/mic bar.
 *
 * Battery: nothing animates while idle. Drawing only happens on touch or state
 * changes, shaders and key images are cached, and no allocation happens per frame
 * except for the first draw after a layout or theme change.
 */
class JboardKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var actionListener: KeyboardActionListener? = null
    var audioHapticFeedback: AudioHapticFeedback? = null
    var preferences: KeyboardPreferences = KeyboardPreferences(context)

    /** Snapshot of measured letter key centers exported to JboardCore's spatial model. */
    data class KeyGridSnapshot(
        val language: com.jboard.keyboard.layout.LanguageLayout,
        val chars: CharArray,
        val centerX: FloatArray,
        val centerY: FloatArray,
        val keyWidth: Float,
        val keyHeight: Float
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is KeyGridSnapshot) return false
            return language == other.language &&
                chars.contentEquals(other.chars) &&
                centerX.contentEquals(other.centerX) &&
                centerY.contentEquals(other.centerY) &&
                keyWidth == other.keyWidth &&
                keyHeight == other.keyHeight
        }

        override fun hashCode(): Int {
            var result = language.hashCode()
            result = 31 * result + chars.contentHashCode()
            result = 31 * result + centerX.contentHashCode()
            result = 31 * result + centerY.contentHashCode()
            result = 31 * result + keyWidth.hashCode()
            result = 31 * result + keyHeight.hashCode()
            return result
        }
    }

    /**
     * Hook wired to JboardCore.nativeResolveTouch for Dynamic Hit-Target Resizing &
     * Adaptive Touch Offset. Invoked only for single-letter taps on letter pages when
     * at least one of [KeyboardPreferences.dynamicHitTarget] or
     * [KeyboardPreferences.adaptiveTouchOffset] is enabled.
     * Returning null or '\u0000' keeps [rawKey].
     */
    var touchResolver: ((x: Float, y: Float, rawKey: KeyDefinition, dynamicEnabled: Boolean, adaptiveEnabled: Boolean) -> Char?)? = null

    /**
     * Callback invoked after [KeyboardLayout.measure] with the measured letter key center grid.
     * Wired by JboardInputMethodService to JboardCore.nativeUpdateKeyGrid.
     */
    var onKeyGridMeasured: ((KeyGridSnapshot) -> Unit)? = null
        set(value) {
            field = value
            if (value != null) {
                lastKeyGrid?.let(value)
            }
        }

    private var lastKeyGrid: KeyGridSnapshot? = null

    /** Returns the most recently measured letter key center grid, or builds one from the current layout. */
    fun exportKeyGrid(): KeyGridSnapshot? {
        val current = layout ?: return lastKeyGrid
        return buildKeyGridSnapshot(current) ?: lastKeyGrid
    }

    private val themeResolver = KeyboardTheme(context)
    var currentTheme: ThemeColors = themeResolver.resolveTheme(preferences.themeMode)
        private set

    /** Per-key overrides (tint / image / glass) — ignored in stock mode. */
    var appearance: AppearanceConfig = AppearanceConfig()
        set(value) {
            field = value
            imageShaders.clear()
            invalidateGridCache()
            invalidate()
        }

    /** Settings preview: taps pick a key instead of typing. */
    var previewMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (previewLandscape) refreshSize() else invalidateGridCache()
            }
        }
    /** Settings preview: when true alongside [previewMode], use landscape height and bottom spacing. */
    var previewLandscape: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (previewMode) refreshSize()
            }
        }
    /** Themes previews: draw this many rows at 100% height, whatever the user's settings are. */
    var previewRowCount: Int? = null
    var onKeyPicked: ((KeyDefinition) -> Unit)? = null
    var highlightedKeyId: String? = null
        set(value) { if (field != value) { field = value; invalidateGridCache(); invalidate() } }

    /**
     * Layout Editor (preview only): hold a letter and drag it onto another; on release the
     * two are swapped by this callback. The dragged letter floats under the finger in a
     * glass bubble and the key it would land on is outlined.
     */
    var onKeySwap: ((KeyDefinition, KeyDefinition) -> Unit)? = null
    private var dragKey: KeyDefinition? = null
    private var dragTarget: KeyDefinition? = null
    private var dragX = 0f
    private var dragY = 0f
    private val dragGlass = GlassBubble(resources.displayMetrics.density)
    private val dragText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val dragRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dragDim = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dragRect = RectF()

    /** Tests: the letter being dragged and where it would land. */
    val dragForTest: Pair<String?, String?> get() = dragKey?.label to dragTarget?.label

    private fun dragEdit(event: MotionEvent): Boolean {
        val l = layout ?: return false
        fun letterAt(x: Float, y: Float) = l.findKeyAt(x, y)?.takeIf { it.keyType == KeyType.CHARACTER && it.label.isNotBlank() }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragKey = letterAt(event.x, event.y) ?: return false
                dragTarget = null; dragX = event.x; dragY = event.y
                parent?.requestDisallowInterceptTouchEvent(true)
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragKey == null) return false
                dragX = event.x; dragY = event.y
                val t = letterAt(event.x, event.y)?.takeIf { it !== dragKey }
                if (t !== dragTarget) { dragTarget = t; if (t != null) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val a = dragKey; val b = dragTarget
                dragKey = null; dragTarget = null
                parent?.requestDisallowInterceptTouchEvent(false)
                if (a != null && b != null) onKeySwap?.invoke(a, b)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { dragKey = null; dragTarget = null; invalidate() }
        }
        return true
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        val k = dragKey ?: return
        val l = layout ?: return
        val d = density
        val t = currentTheme
        val radius = keyRadius(l, d)
        // The key it came from turns into an empty slot.
        dragDim.color = com.jboard.keyboard.theme.ColorMath.withAlpha(t.keyboardBackground or 0xFF000000.toInt(), 0xD9)
        canvas.drawRoundRect(k.bounds, radius, radius, dragDim)
        dragTarget?.let { tk ->
            dragRing.color = t.accentBlue; dragRing.strokeWidth = 2.5f * d
            dragRect.set(tk.bounds); dragRect.inset(-1.5f * d, -1.5f * d)
            canvas.drawRoundRect(dragRect, radius + 1.5f * d, radius + 1.5f * d, dragRing)
        }
        // The letter, lifted into a glass bubble above the finger.
        val size = k.bounds.height() * 1.25f
        val cx = dragX.coerceIn(size / 2f, width - size / 2f)
        val cy = (dragY - k.bounds.height() * 0.95f).coerceAtLeast(size / 2f)
        dragRect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
        dragGlass.draw(canvas, dragRect, t)
        dragText.color = t.textPrimary
        dragText.textSize = size * 0.5f
        dragText.typeface = Motion.keyTypeface
        val fm = dragText.fontMetrics
        canvas.drawText(k.label, cx, cy - (fm.ascent + fm.descent) / 2f, dragText)
    }

    /** Mic in the bar is drawn on a dark disc while dictation runs (iOS). */
    var dictationActive: Boolean = false
        set(value) { if (field != value) { field = value; invalidateGridCache(); invalidate() } }

    var bottomInset: Float = 0f

    fun setBottomInset(insetPx: Int) {
        val newInset = insetPx.toFloat()
        if (bottomInset != newInset) {
            bottomInset = newInset
            invalidateGridCache()
            requestLayout()
            invalidate()
        }
    }

    var layout: KeyboardLayout? = null
        set(value) {
            field = value
            value?.rowGapDp = rowGapDp()
            if (width > 0 && height > 0 && value != null) measureAndPushKeyGrid(value, width.toFloat(), height.toFloat())
            invalidateGridCache()
            // Re-measure whenever anything that decides the keyboard's height changed
            // (rows, bar, Keyboard Height, Bottom Offset, screen size) — not only rows.
            if (sizeKey() != measuredSizeKey) requestLayout()
            invalidate()
        }

    /** Inputs of the last onMeasure; a different value means the height must change. */
    private var measuredSizeKey: String? = null

    private fun sizeKey(): String {
        val c = resources.configuration
        return "${fixedRowCount()}|${layout?.barHeightDp}|${layout?.keysBottomPaddingDp}|${heightFactor()}|${preferences.originalKeySize}|" +
            "${layout?.model?.id}|$previewRowCount|${effectiveBottomSpacingDp()}|$bottomInset|${c.screenWidthDp}x${c.screenHeightDp}|${c.orientation}|$previewMode|$previewLandscape"
    }

    /** Call after size settings change so the next frame uses them. */
    fun refreshSize() {
        layout?.rowGapDp = rowGapDp()
        if (sizeKey() != measuredSizeKey) requestLayout()
        layout?.let { if (width > 0 && height > 0) measureAndPushKeyGrid(it, width.toFloat(), height.toFloat()) }
        invalidateGridCache()
        invalidate()
    }

    private fun measureAndPushKeyGrid(l: KeyboardLayout, w: Float, h: Float) {
        l.measure(w, h, density, effectiveBottomInset())
        val snapshot = buildKeyGridSnapshot(l) ?: return
        lastKeyGrid = snapshot
        onKeyGridMeasured?.invoke(snapshot)
    }

    private fun buildKeyGridSnapshot(l: KeyboardLayout): KeyGridSnapshot? {
        if (l.mode != KeyboardMode.LOWERCASE && l.mode != KeyboardMode.UPPERCASE && l.mode != KeyboardMode.CAPS_LOCK) {
            return null
        }
        val chars = ArrayList<Char>(36)
        val cxList = ArrayList<Float>(36)
        val cyList = ArrayList<Float>(36)
        val seen = HashSet<Char>(48)
        var widthSum = 0f
        var heightSum = 0f
        for (row in l.rows) {
            for (key in row) {
                if (key.keyType != KeyType.CHARACTER || key.label.length != 1) continue
                val ch = key.label[0]
                if (!ch.isLetter()) continue
                val b = key.bounds
                if (b.isEmpty) continue
                val lower = ch.lowercaseChar()
                if (!seen.add(lower)) continue
                chars.add(lower)
                cxList.add(b.centerX())
                cyList.add(b.centerY())
                widthSum += b.width()
                heightSum += b.height()
            }
        }
        val n = chars.size
        if (n == 0) return null
        val charArr = CharArray(n) { chars[it] }
        val cxArr = FloatArray(n) { cxList[it] }
        val cyArr = FloatArray(n) { cyList[it] }
        val kw = (widthSum / n).coerceAtLeast(1f)
        val kh = (if (l.rowHeight > 0f) l.rowHeight else (heightSum / n)).coerceAtLeast(1f)
        return KeyGridSnapshot(
            language = l.language,
            chars = charArr,
            centerX = cxArr,
            centerY = cyArr,
            keyWidth = kw,
            keyHeight = kh
        )
    }

    /**
     * Resolves a touch point using [touchResolver] (Dynamic Hit-Target & Adaptive Touch Offset)
     * for single-letter keys on letter pages, while keeping modifiers, Spacebar Trackpad,
     * preview mode, and non-letter pages purely geometric.
     */
    internal fun resolveKeyAt(l: KeyboardLayout, x: Float, y: Float): KeyDefinition? {
        val rawKey = l.findKeyAt(x, y) ?: return null
        if (previewMode) return rawKey
        if (rawKey.keyType != KeyType.CHARACTER || rawKey.label.length != 1 || !rawKey.label[0].isLetter()) {
            return rawKey
        }
        if (l.mode != KeyboardMode.LOWERCASE && l.mode != KeyboardMode.UPPERCASE && l.mode != KeyboardMode.CAPS_LOCK) {
            return rawKey
        }
        val dynamicOn = preferences.dynamicHitTarget
        val adaptiveOn = preferences.adaptiveTouchOffset
        if (!dynamicOn && !adaptiveOn) return rawKey
        val resolver = touchResolver ?: return rawKey
        val resolvedChar = resolver(x, y, rawKey, dynamicOn, adaptiveOn) ?: return rawKey
        if (resolvedChar == '\u0000') return rawKey
        val targetLower = resolvedChar.lowercaseChar()
        if (targetLower == rawKey.label[0].lowercaseChar()) return rawKey
        for (row in l.rows) {
            for (k in row) {
                if (k.keyType == KeyType.CHARACTER && k.label.length == 1 && k.label[0].lowercaseChar() == targetLower) {
                    return k
                }
            }
        }
        return rawKey
    }

    private val density get() = resources.displayMetrics.density

    // Paints
    private val keyBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillShaders = java.util.IdentityHashMap<com.jboard.keyboard.theme.Fill, android.graphics.Shader>()
    private val fillMatrix = android.graphics.Matrix()

    /** The shape of one key in [fill], over the key or (spread) over the whole keyboard. */
    private fun drawFill(canvas: Canvas, b: RectF, radius: Float, fill: com.jboard.keyboard.theme.Fill) {
        val shader = fillShaders[fill] ?: fill.unitShader().also { fillShaders[fill] = it }
        if (currentTheme.spreadKeys) fillMatrix.setScale(width.toFloat(), height.toFloat())
        else { fillMatrix.setScale(b.width(), b.height()); fillMatrix.postTranslate(b.left, b.top) }
        shader.setLocalMatrix(fillMatrix)
        keyBgPaint.color = Color.BLACK
        keyBgPaint.shader = shader
        canvas.drawRoundRect(b, radius, radius, keyBgPaint)
        keyBgPaint.shader = null
    }

    /** A key's surface: its gradient (darkened or lightened while pressed), or [plain]. */
    private fun drawSurface(canvas: Canvas, b: RectF, radius: Float, fill: com.jboard.keyboard.theme.Fill?, plain: Int, pressed: Boolean) {
        if (fill == null) keyBgPaint.color = plain
        else {
            drawFill(canvas, b, radius, fill)
            if (!pressed) return
            keyBgPaint.color = ColorMath.withAlpha(currentTheme.textPrimary, 0x33)
        }
        canvas.drawRoundRect(b, radius, radius, keyBgPaint)
    }

    /** Key corners: a colour set's own, else Jboard's. */
    private fun keyRadius(l: KeyboardLayout, d: Float): Float =
        if (currentTheme.cornerDp >= 0f) minOf(currentTheme.cornerDp * d, l.rowHeight / 2f) else (l.rowHeight * 0.205f).coerceIn(6f * d, 11f * d)
    private val keyShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val spaceTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }

    private val shadowRect = RectF()
    private val tmpRect = RectF()
    private val tagTypeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)

    // Caches
    private val iconCache = HashMap<String, Drawable>()
    private val iconTints = HashMap<String, Int>()
    private val glassShaders = HashMap<Long, Pair<Shader, Shader>>()
    private val imageShaders = HashMap<String, Pair<String, BitmapShader>>()

    // Offscreen static key-grid bitmap cache: blits all unpressed keys in 1 GPU draw call.
    private var gridCacheBitmap: Bitmap? = null
    private var gridCacheCanvas: Canvas? = null
    private var gridCacheDirty: Boolean = true

    private fun invalidateGridCache() {
        gridCacheDirty = true
    }

    private fun releaseGridCache() {
        gridCacheBitmap?.recycle()
        gridCacheBitmap = null
        gridCacheCanvas = null
        gridCacheDirty = true
    }

    // Popups (magnifier is drawn by the overlay above the prediction bar)
    var popupOverlay: KeyPopupOverlayView? = null
    private val magnifierPopup = KeyMagnifierPopup()

    // Glide typing
    private val gestureTrailRenderer = GestureTrailRenderer()
    private val gestureMatcher = GesturePathMatcher()
    private val gestureStrokePoints = mutableListOf<com.jboard.keyboard.gesture.GesturePoint>()

    // Touch state
    private var pressedKey: KeyDefinition? = null
    internal val pressedKeyForTest: KeyDefinition? get() = pressedKey
    /** Key the finger first landed on, and when (quick taps type this one). */
    private var downKey: KeyDefinition? = null
    private var downAt = 0L
    private var lastDrawnPressed: KeyDefinition? = null
    /** Keys still springing back / fading after release (fast typing has several). */
    private val released = java.util.IdentityHashMap<KeyDefinition, Long>()

    /** The iOS letter preview; Bounce, Glow and Classic Android replace it (it would cover the key). */
    private fun letterPreviewOn() = preferences.keyPopupsEnabled &&
        layout?.mode != KeyboardMode.NUMPAD &&
        (previewMode || preferences.keyPressAnimation == "ios")

    companion object {
        /** Upper bound on buffered swipe points (thinned 2:1 when reached; Rust resamples to 256). */
        const val MAX_GLIDE_POINTS = 2048
        /** The small keys beside the space bar. */
        private val MATH_SIGNS = setOf('+', '×', '÷', '=', '<', '>')
        private val SIDE_PUNCTUATION = setOf(",", ".", "<", ">", "/", "@")
        /** How far a key dips with the Bounce animation (subtle: 7%). */
        const val BOUNCE_DOWN = 0.93f
    }
    private val glowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val glowRect = RectF()

    /** Tests: the scale a key is drawn at right now (Bounce animation). */
    fun keyScaleForTest(key: KeyDefinition): Float {
        if (preferences.keyPressAnimation != "bounce") return 1f
        if (key === pressedKey) return BOUNCE_DOWN
        val since = Motion.progressMs(android.os.SystemClock.uptimeMillis() - (released[key] ?: return 1f))
        return if (since < 320) (1f - (1f - BOUNCE_DOWN) * kotlin.math.exp(-16f * since / 1000f) * kotlin.math.cos(26f * since / 1000f)) else 1f
    }
    private var isGliding = false
    private var downX = 0f
    private var downY = 0f

    // Key repeat
    private var backspaceRepeatCount = 0
    /** True strictly while DELETE is actively held and firing key-repeat ticks (never on manual taps). */
    val isBackspaceRepeating: Boolean
        get() = pressedKey?.keyType == KeyType.DELETE && backspaceRepeatCount > 0
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (pressedKey?.keyType == KeyType.DELETE) {
                backspaceRepeatCount++
                actionListener?.onDelete()
                playFeedback(SoundType.DELETE)
                mainHandler.postDelayed(this, if (backspaceRepeatCount > 15) 35L else 70L)
            }
        }
    }

    /** Words selected by dragging left from ⌫ (-1 = not swiping). */
    private var deleteSwipeWords = -1
    private var spaceLanguageSwiped = false
    private var longPressConsumed = false

    // Space-bar trackpad
    var isTrackpadMode = false
        private set(value) {
            if (field != value) {
                field = value
                invalidateGridCache()
            }
        }
    /** Trackpad with a second finger resting on the keys: the moving finger selects. */
    var isTrackpadSelecting = false
        private set
    private var trackpadLastX = 0f
    private var trackpadLastY = 0f
    private var trackpadDx = 0f
    private var trackpadDy = 0f

    // Accent bar (long-press)
    private var accentItems: List<String>? = null
    private var accentBaseIndex = 0
    private var accentSelected = 0
    private var accentStartX = 0f

    private val mainHandler = Handler(Looper.getMainLooper())
    private val longPressRunnable = Runnable { onLongPress() }

    init {
        isFocusable = true
        isHapticFeedbackEnabled = true
        setBackgroundColor(Color.TRANSPARENT)
        for (name in listOf(
            "ic_shift", "ic_shift_filled", "ic_shift_caps", "ic_backspace", "ic_globe", "ic_dictation", "ic_translate", "ic_more_vert",
            "ic_emoji", "ic_return", "ic_chevron_right", "ic_more"
        )) {
            val id = context.resources.getIdentifier(name, "drawable", context.packageName)
            if (id != 0) ContextCompat.getDrawable(context, id)?.mutate()?.let { iconCache[name] = it }
        }
    }

    /** Drops pending long-press / key-repeat callbacks (called when the keyboard hides). */
    fun cancelPendingTouchWork() {
        mainHandler.removeCallbacksAndMessages(null)
        endAccentBar()
        if (isTrackpadMode) { isTrackpadMode = false; actionListener?.onTrackpadStateChanged(false) }
        pressedKey = null
        isGliding = false
        spaceLanguageSwiped = false
        longPressConsumed = false
        popupOverlay?.hideMagnifier()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacksAndMessages(null)
        releaseGridCache()
        super.onDetachedFromWindow()
    }

    fun applyTheme(theme: ThemeColors) {
        currentTheme = theme
        iconTints.clear()
        glassShaders.clear()
        fillShaders.clear()
        invalidateGridCache()
        invalidate()
    }

    // ---------------------------------------------------------------- measuring

    private fun isLandscapeMode(): Boolean =
        if (previewMode) previewLandscape
        else resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    private fun isWide() = resources.configuration.smallestScreenWidthDp >= 600
    private fun isShortLandscape(): Boolean {
        if (!isLandscapeMode()) return false
        val c = resources.configuration
        val landHeightDp = if (previewMode && previewLandscape) minOf(c.screenWidthDp, c.screenHeightDp) else c.screenHeightDp
        return landHeightDp < 500
    }

    /** Gap between rows: shrinks with Keyboard Height so a lower keyboard keeps its keys tall. */
    private fun rowGapDp(): Float = when {
        isShortLandscape() -> 7f
        isWide() -> 9f
        else -> if (preferences.originalKeySize) 11f else 10f
    } * heightFactor().coerceIn(0.55f, 1f)

    /** Keyboard Height, or Landscape Height when the phone is sideways and one is set. */
    private fun heightFactor(): Float {
        if (previewRowCount != null) return 1f
        val l = preferences.landscapeHeightFactor
        return if (isLandscapeMode() && l > 0f) l else preferences.keyboardHeightFactor
    }

    /** iOS key height for this device class, in dp. */
    private fun targetRowHeightDp(): Float {
        val hDp = resources.configuration.screenHeightDp
        return when {
            isShortLandscape() -> 34f
            isWide() -> if (isLandscapeMode()) 50f else 54f
            hDp > 850 -> if (preferences.originalKeySize) 46f else 44f
            hDp > 740 -> if (preferences.originalKeySize) 44f else 43f
            else -> 41f
        }
    }

    private fun effectiveBottomSpacingDp(): Int =
        if (isLandscapeMode() && preferences.landscapeBottomSpacingDp >= 0) preferences.landscapeBottomSpacingDp
        else preferences.bottomSpacingDp

    private fun effectiveBottomInset(): Float = bottomInset + effectiveBottomSpacingDp() * density

    /** Canonical row count locked by settings so switching layouts (ABC / 123 / Numpad / Cheonjiin) never changes keyboard height. */
    private fun fixedRowCount(): Int = previewRowCount ?: if (preferences.showNumberRow) 5 else 4

    /** Exact keyboard height in pixels derived strictly from current height settings. */
    fun computeFixedKeyboardHeightPx(): Int {
        val l = layout
        val rows = fixedRowCount()
        l?.model?.let { m ->
            // Sideways phones have no room for full-height keys: same shrink as Jboard's own.
            val shrink = if (isShortLandscape()) targetRowHeightDp() / m.rowDp else 1f
            return (m.keysHeightDp(rows) * shrink * heightFactor() * density + effectiveBottomInset()).roundToInt()
        }
        val rowH = targetRowHeightDp() * density
        val gap = rowGapDp() * density
        val keysHeight = rows * rowH + (rows - 1) * gap + 8f * density + (l?.keysBottomPaddingDp ?: 6f) * density
        val bar = (l?.barHeightDp ?: 46f) * density
        return (keysHeight * heightFactor() + bar + effectiveBottomInset()).roundToInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, computeFixedKeyboardHeightPx())
        measuredSizeKey = sizeKey()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        glassShaders.clear()
        imageShaders.clear()
        releaseGridCache()
        layout?.let {
            it.rowGapDp = rowGapDp()
            measureAndPushKeyGrid(it, w.toFloat(), h.toFloat())
        }
    }

    // ---------------------------------------------------------------- drawing

    private fun ensureGridCache(l: KeyboardLayout, radius: Float, d: Float): Bitmap? {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return null
        var bmp = gridCacheBitmap
        if (bmp == null || bmp.isRecycled || bmp.width != w || bmp.height != h) {
            bmp?.takeIf { !it.isRecycled }?.recycle()
            bmp = try {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            } catch (_: OutOfMemoryError) {
                null
            } ?: return null
            gridCacheBitmap = bmp
            gridCacheCanvas = Canvas(bmp)
            gridCacheDirty = true
        }
        if (gridCacheDirty) {
            bmp.eraseColor(Color.TRANSPARENT)
            val c = gridCacheCanvas ?: Canvas(bmp).also { gridCacheCanvas = it }
            for (row in l.rows) {
                for (key in row) {
                    drawKey(c, l, key, pressed = false, radius, d)
                }
            }
            drawBar(c, l, d, allowPressed = false)
            if (l.oneHandedMode != OneHandedMode.NORMAL && !l.oneHandedSideButtonBounds.isEmpty) {
                drawOneHandedControls(c, l, d)
            }
            gridCacheDirty = false
        }
        return bmp
    }

    private fun drawOneHandedControls(canvas: Canvas, l: KeyboardLayout, d: Float) {
        val b = l.oneHandedSideButtonBounds
        canvas.save()
        if (l.oneHandedMode == OneHandedMode.RIGHT_DOCKED) canvas.rotate(180f, b.centerX(), b.centerY())
        drawIcon(canvas, "ic_chevron_right", b.centerX(), b.centerY(), 22f * d, currentTheme.textSecondary)
        canvas.restore()

        val swap = l.oneHandedSwapButtonBounds
        if (!swap.isEmpty) {
            drawLabel(canvas, "⇄", swap, currentTheme.textSecondary, 18f * d)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = layout ?: return
        val d = density
        val radius = keyRadius(l, d)

        // Key Press Animation (Settings): Bounce dips the key and springs it back,
        // Glow lights it up and fades out. iOS (default) draws nothing extra.
        val anim = if (previewMode) "ios" else preferences.keyPressAnimation
        val useGridCache = (anim == "ios" || anim == "classic") && !previewMode
        if (useGridCache) {
            val cached = ensureGridCache(l, radius, d)
            if (cached != null) {
                val pk = if (isTrackpadMode) null else pressedKey
                if (pk === l.barLeftKeyDefinition && !l.globeButtonBounds.isEmpty) {
                    val b = l.globeButtonBounds
                    canvas.save()
                    canvas.clipOutRect(b.left, b.top, b.right, b.bottom)
                    canvas.drawBitmap(cached, 0f, 0f, null)
                    canvas.restore()
                    val k = (l.barHeightDp / 46f).coerceIn(0.74f, 1f)
                    drawIcon(canvas, barLeftIcon(l), b.centerX(), b.centerY(), 27f * d * k, currentTheme.textSecondary)
                } else if (pk === l.barRightKeyDefinition && !l.dictationButtonBounds.isEmpty && !barRightShowsActiveMic(l)) {
                    val b = l.dictationButtonBounds
                    canvas.save()
                    canvas.clipOutRect(b.left, b.top, b.right, b.bottom)
                    canvas.drawBitmap(cached, 0f, 0f, null)
                    canvas.restore()
                    val k = (l.barHeightDp / 46f).coerceIn(0.74f, 1f)
                    drawIcon(canvas, barRightIcon(l), b.centerX(), b.centerY(), 26f * d * k, currentTheme.textSecondary)
                } else if (pk != null && !pk.bounds.isEmpty) {
                    val b = pk.bounds
                    canvas.save()
                    canvas.clipOutRect(b.left - 1f, b.top - 1f, b.right + 1f, b.bottom + (if (l.model != null) 3f else 2f) * d)
                    canvas.drawBitmap(cached, 0f, 0f, null)
                    canvas.restore()
                    drawKey(canvas, l, pk, pressed = true, radius, d)
                } else {
                    canvas.drawBitmap(cached, 0f, 0f, null)
                }

                if (isGliding && preferences.gestureTypingEnabled) {
                    if (preferences.showGlideTrail) gestureTrailRenderer.draw(canvas, currentTheme.gestureTrailColor, 8f * d)
                }
                if (popupOverlay == null && !previewMode) {
                    val p = pressedKey
                    if (p != null && letterPreviewOn() && !isGliding && !isTrackpadMode && accentItems == null) {
                        magnifierPopup.model = l.model; magnifierPopup.modelTypeface = modelTypeface()
                        magnifierPopup.draw(canvas, p, currentTheme, d, width.toFloat())
                        if (magnifierPopup.isAnimating()) postInvalidateOnAnimation()
                    }
                }
                return
            }
        }

        val now = android.os.SystemClock.uptimeMillis()
        val cur = if (isTrackpadMode || isGliding) null else pressedKey
        lastDrawnPressed?.let { if (it !== cur) released[it] = now }
        lastDrawnPressed = cur
        released.entries.removeIf { now - it.value > 400 }
        var animating = false
        for (row in l.rows) for (key in row) {
            val pressed = key === pressedKey && !isTrackpadMode
            // iOS: the letter preview does the work. Classic Android: just the key's own
            // press highlight, no preview bubble and no movement.
            if (anim == "ios" || anim == "classic" || key.keyType == KeyType.SPACE && isTrackpadMode) {
                drawKey(canvas, l, key, pressed, radius, d); continue
            }
            val sinceRelease = released[key]?.let { Motion.progressMs(now - it) } ?: Long.MAX_VALUE
            val b = key.bounds
            if (anim == "glow") {
                val a = when { key === cur -> 1f; sinceRelease < 260 -> 1f - sinceRelease / 260f; else -> 0f }
                if (a > 0f) {
                    if (key !== cur) animating = true
                    glowPaint.color = currentTheme.gestureTrailColor
                    glowPaint.alpha = (55 * a).toInt()
                    val g = 3.5f * d * a
                    glowRect.set(b.left - g, b.top - g, b.right + g, b.bottom + g)
                    canvas.drawRoundRect(glowRect, radius + g, radius + g, glowPaint)
                }
                drawKey(canvas, l, key, pressed, radius, d)
            } else {
                val scale = when {
                    key === cur -> BOUNCE_DOWN
                    sinceRelease < 320 -> {
                        animating = true
                        val t = sinceRelease / 1000f
                        (1f - (1f - BOUNCE_DOWN) * kotlin.math.exp(-16f * t) * kotlin.math.cos(26f * t))
                    }
                    else -> 1f
                }
                if (scale != 1f) {
                    canvas.save(); canvas.scale(scale, scale, b.centerX(), b.centerY())
                    drawKey(canvas, l, key, pressed, radius, d)
                    canvas.restore()
                } else drawKey(canvas, l, key, pressed, radius, d)
            }
        }
        if (animating) postInvalidateOnAnimation()

        drawBar(canvas, l, d)

        if (l.oneHandedMode != OneHandedMode.NORMAL && !l.oneHandedSideButtonBounds.isEmpty) {
            drawOneHandedControls(canvas, l, d)
        }

        if (isGliding && preferences.gestureTypingEnabled) {
            if (preferences.showGlideTrail) gestureTrailRenderer.draw(canvas, currentTheme.gestureTrailColor, 8f * d)
        }

        // Without an overlay (settings preview) the magnifier is drawn here.
        if (popupOverlay == null && !previewMode) {
            val p = pressedKey
            if (p != null && letterPreviewOn() && !isGliding && !isTrackpadMode && accentItems == null) {
                magnifierPopup.model = l.model; magnifierPopup.modelTypeface = modelTypeface()
                        magnifierPopup.draw(canvas, p, currentTheme, d, width.toFloat())
                if (magnifierPopup.isAnimating()) postInvalidateOnAnimation()
            }
        }
    }

    private fun styleFor(key: KeyDefinition): KeyStyle? =
        if (appearance.isStock) null else appearance.perKey[KeyIds.idFor(key)]

    /** The store theme's font, or the user's own Key Font when one is picked; null without a theme. */
    fun modelTypeface(medium: Boolean = false): Typeface? {
        val m = layout?.model ?: return null
        if (preferences.keyFont != "system") return Motion.keyTypeface
        return if (medium) com.jboard.keyboard.theme.ModelFonts.medium(context, m) else com.jboard.keyboard.theme.ModelFonts.regular(context, m)
    }

    private fun drawModelText(canvas: Canvas, text: String, cx: Float, cy: Float, color: Int, size: Float, lift: Float = 0f, medium: Boolean = false, bold: Boolean = false) {
        textPaint.color = color
        textPaint.textSize = size
        textPaint.typeface = if (com.jboard.keyboard.emoji.EmojiTextView.isEmoji(text))
            com.jboard.keyboard.emoji.EmojiTextView.getBundledTypeface(context) ?: Motion.keyTypeface else modelTypeface(medium) ?: Motion.keyTypeface
        textPaint.isFakeBoldText = bold
        val fm = textPaint.fontMetrics
        canvas.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f - lift, textPaint)
        textPaint.isFakeBoldText = false
    }

    /** An icon at its own dp size (28 dp for the wide ⌫), scaled with the keys. */
    private fun drawModelIcon(canvas: Canvas, m: com.jboard.keyboard.theme.KeyboardModel, what: String, cx: Float, cy: Float, sizeDp: Float, scale: Float, color: Int) =
        drawIcon(canvas, m.icon(what), cx, cy, sizeDp * density * scale, color)

    /** A key in a store theme's shape. */
    private fun drawModelKey(canvas: Canvas, l: KeyboardLayout, m: com.jboard.keyboard.theme.KeyboardModel, key: KeyDefinition, pressed: Boolean, d: Float) {
        val b = key.bounds
        val t = currentTheme
        val style = styleFor(key)
        // Labels shrink with a lower keyboard, and grow only a little with a taller one.
        val scale = (l.rowHeight / (m.rowDp * d)).coerceIn(0.6f, 1.15f)
        val lastRow = l.rows.last()
        val inBottomRow = lastRow.any { it === key }
        val pill = m.pillEnds && inBottomRow &&
            (key.keyType == KeyType.RETURN || key.keyType == KeyType.SWITCH_NUMERIC || key.keyType == KeyType.SWITCH_ALPHA)
        val radius = if (t.cornerDp >= 0f) minOf(t.cornerDp * d, b.height() / 2f) else if (pill) minOf(b.width(), b.height()) / 2f else m.radiusDp * d

        if (isTrackpadMode) {
            keyBgPaint.color = t.keyBackground
            canvas.drawRoundRect(b, radius, radius, keyBgPaint)
            return
        }
        val isNumpad = l.mode == KeyboardMode.NUMPAD
        val isNumpadDigit = isNumpad && key.keyType == KeyType.CHARACTER && key.label.length == 1 && key.label[0].isDigit()
        val plainFunction = m.commaFirst && inBottomRow && (key.keyType == KeyType.GLOBE || key.keyType == KeyType.BAR_ACTION)
        val action = (t.actionAlways || isNumpad) && key.keyType == KeyType.RETURN
        val function = !action && (
            (isNumpad && !isNumpadDigit) ||
                (!isNumpad && (
                    key.isModifier() && !plainFunction ||
                        m.commaFirst && inBottomRow && key.keyType == KeyType.CHARACTER && key.label in SIDE_PUNCTUATION
                    ))
            )

        if (m.softShadow && Color.alpha(t.keyShadow) != 0) {
            // Six faint layers: darkest right under the key, gone after about 2 dp.
            keyShadowPaint.color = t.keyShadow
            for (i in 6 downTo 1) {
                keyShadowPaint.alpha = Color.alpha(t.keyShadow) * (8 - i) / 24
                shadowRect.set(b.left, b.top + i * 0.36f * d, b.right, b.bottom + i * 0.36f * d)
                canvas.drawRoundRect(shadowRect, radius, radius, keyShadowPaint)
            }
        }
        var surface = when {
            action -> if (pressed) ColorMath.mix(t.returnKeyBlue, t.returnKeyText, 0.2f) else t.returnKeyBlue
            function -> if (pressed) t.modifierKeyBackgroundPressed else t.modifierKeyBackground
            pressed -> t.keyBackgroundPressed
            else -> t.keyBackground
        }
        if (style?.tint != null) surface = ColorMath.mix(surface, style.tint, style.tintStrength + if (pressed) 0.15f else 0f)
        val fill = if (style?.tint != null) null else if (action) t.actionFill else if (function) t.functionFill else t.keyFill
        drawSurface(canvas, b, radius, fill, surface, pressed)
        style?.imagePath?.let { path -> imageShaderFor(key, path)?.let { shader ->
            imagePaint.shader = shader
            imagePaint.alpha = if (pressed) 170 else 255
            canvas.drawRoundRect(b, radius, radius, imagePaint)
        } }
        if ((t.glassKeys && (t.themed || !appearance.isStock)) || (style != null && style.glass && (style.tint != null || style.imagePath != null))) drawGlass(canvas, b, radius, d)
        if (previewMode && highlightedKeyId != null && highlightedKeyId == KeyIds.idFor(key)) {
            highlightPaint.color = t.accentBlue
            highlightPaint.strokeWidth = 2.5f * d
            tmpRect.set(b); tmpRect.inset(-1.5f * d, -1.5f * d)
            canvas.drawRoundRect(tmpRect, radius + 1.5f * d, radius + 1.5f * d, highlightPaint)
        }
        if (style?.hideLabel == true) return

        var fg = style?.textColor ?: when {
            style?.tint != null -> ColorMath.contrastText(ColorMath.withAlpha(surface, 0xFF))
            action -> t.returnKeyText
            function && t.modifierText != 0 -> t.modifierText
            else -> t.textPrimary
        }
        if (pressed && m.dimPressedLabel && !function && key.keyType == KeyType.CHARACTER) fg = ColorMath.withAlpha(fg, 0x4C)
        val cx = b.centerX(); val cy = b.centerY()
        when (key.keyType) {
            KeyType.SHIFT -> {
                val on = l.mode == KeyboardMode.UPPERCASE || l.mode == KeyboardMode.CAPS_LOCK
                val icon = if (l.mode == KeyboardMode.CAPS_LOCK) "shift_caps" else if (on) "shift_on" else "shift"
                drawModelIcon(canvas, m, icon, cx, cy, 24f, scale, if (on && t.shiftActive != 0 && style?.textColor == null) t.shiftActive else fg)
            }
            KeyType.DELETE -> drawModelIcon(canvas, m, "backspace", cx, cy, if (m.pillEnds) 28f else 24f, scale, fg)
            KeyType.GLOBE -> drawModelIcon(canvas, m, "globe", cx, cy, 24f, scale, fg)
            KeyType.EMOJI -> drawModelIcon(canvas, m, "emoji", cx, cy, 24f, scale, fg)
            KeyType.DICTATION -> drawIcon(canvas, if (l.micIsTools) "ic_more_vert" else if (l.micIsTranslate) "ic_translate" else "ic_dictation", cx, cy, 22f * d * scale, fg)
            KeyType.BAR_ACTION -> if (key.label == TopBarSlotCatalog.ACTION_NUMPAD) {
                val size = 14f * d * scale
                drawModelText(canvas, "1 2", cx, cy - size * 0.5f, fg, size, medium = true, bold = true)
                drawModelText(canvas, "3 4", cx, cy + size * 0.5f, fg, size, medium = true, bold = true)
            } else TopBarSlotCatalog.drawableNameFor(key.label)?.let { drawIcon(canvas, it, cx, cy, 22f * d * scale, fg) }
            KeyType.RETURN -> when (l.returnKeyLabel.lowercase()) {
                "return", "↵" -> drawModelIcon(canvas, m, "return", cx, cy, 24f, scale, fg)
                "search" -> drawIcon(canvas, "ic_search", cx, cy, 22f * d * scale, fg)
                else -> drawModelText(canvas, tr(l.returnKeyLabel), cx, cy, fg, 14.5f * d * scale, medium = true)
            }
            KeyType.SPACE -> {
                val custom = l.spaceText?.takeIf { it.isNotBlank() }
                if (key === lastRow.firstOrNull { it.keyType == KeyType.SPACE }) {
                    textPaint.textSize = m.spaceDp * d * scale
                    textPaint.typeface = modelTypeface() ?: Motion.keyTypeface
                    spaceTextPaint.set(textPaint)
                    val shown = TextUtils.ellipsize(custom ?: spaceLabel(l.language), spaceTextPaint, (b.width() - 16f * d).coerceAtLeast(0f), TextUtils.TruncateAt.END)
                    drawModelText(canvas, shown.toString(), cx, cy, fg, m.spaceDp * d * scale)
                } else {
                    val label = if (isNumpad) "␣" else key.label.ifBlank { "␣" }
                    val size = (if (isNumpad) m.symbolDp * 1.05f else m.switchDp) * d * scale
                    drawModelText(canvas, label, cx, cy, fg, size)
                }
            }
            KeyType.SWITCH_NUMERIC, KeyType.SWITCH_ALPHA, KeyType.SWITCH_SYMBOL -> {
                // The page key in ⇧'s place is a bit larger and bolder than its 123 pill.
                val pageKey = m.pillEnds && !inBottomRow
                val size = if (!pageKey) m.switchDp else if (key.keyType == KeyType.SWITCH_SYMBOL) m.switchDp * 1.22f else m.switchDp * 1.08f
                drawModelText(canvas, key.label, cx, cy, fg, size * d * scale, (if (pageKey) m.symbolLiftDp else m.switchLiftDp) * d * scale, medium = true, bold = pageKey)
            }
            else -> {
                if (isNumpadDigit) {
                    val digitSize = maxOf(m.digitDp * 1.18f, 25f) * d * scale
                    val sub = key.secondaryLabel
                    if (sub != null) {
                        drawModelText(canvas, key.label, cx, cy, fg, digitSize, lift = l.rowHeight * 0.14f)
                        tagPaint.color = t.textSecondary
                        tagPaint.textSize = (l.rowHeight * 0.20f).coerceIn(9.5f * d, 12.5f * d)
                        tagPaint.typeface = modelTypeface(medium = true) ?: tagTypeface
                        tagPaint.textAlign = Paint.Align.CENTER
                        val fm = tagPaint.fontMetrics
                        canvas.drawText(sub, cx, cy + l.rowHeight * 0.27f - (fm.ascent + fm.descent) / 2f, tagPaint)
                        tagPaint.textAlign = Paint.Align.RIGHT
                    } else {
                        drawModelText(canvas, key.label, cx, cy, fg, digitSize)
                    }
                } else {
                    val punctuation = inBottomRow && key.label in SIDE_PUNCTUATION
                    val shape = key.label[0] in '\u25A0'..'\u26FF' || key.label[0] == '《' || key.label[0] == '》'
                    val numberRow = l.rows.size >= 5 && l.rows.first().any { it === key }
                    val size = when {
                        isNumpad -> m.symbolDp * 1.05f
                        punctuation -> m.commaDp
                        key.label.length > 1 -> m.letterDp * 0.75f
                        numberRow || key.label[0].isDigit() -> m.digitDp
                        key.label[0].isUpperCase() -> m.capitalDp
                        key.label[0].isLetter() || key.label[0] in MATH_SIGNS -> m.letterDp
                        shape -> m.symbolDp * 0.78f
                        else -> m.symbolDp
                    } * d * scale
                    val lift = if (isNumpad) 0f
                        else if (key.label.length == 1 && key.label[0].isUpperCase()) m.capitalLiftDp * d * scale
                        else if (key.label.length == 1 && key.label[0].isLetter()) m.letterLiftDp * d * scale
                        else if (punctuation) 0f else m.symbolLiftDp * d * scale
                    val face = !isNumpad && punctuation && key.label == "," && m.commaEmoji && lastRow.none { it.keyType == KeyType.SWITCH_ALPHA }
                    if (face) {
                        drawModelIcon(canvas, m, "emoji", cx, cy - 8.1f * d * scale, 13.2f, scale, fg)
                        drawModelText(canvas, key.label, cx, cy + 3f * d * scale, fg, size)
                    } else drawModelText(canvas, if (key.label == "-" && !m.pillEnds && !isNumpad) "–" else key.label, cx, cy, fg, size, lift, bold = shape)
                    key.secondaryLabel?.let { hint ->
                        tagPaint.color = t.textSecondary
                        tagPaint.textSize = 10.2f * d * scale
                        tagPaint.typeface = modelTypeface(medium = true) ?: tagTypeface
                        tagPaint.textAlign = Paint.Align.CENTER
                        canvas.drawText(hint, b.right - 4.6f * d, b.top + 10.7f * d * scale, tagPaint)
                        tagPaint.textAlign = Paint.Align.RIGHT
                    }
                }
            }
        }
    }

    private var spaceLabelFor: com.jboard.keyboard.layout.LanguageLayout? = null
    private var spaceLabelText = ""
    /** The keyboard's language in its own words ("Tiếng Việt", "한국어"). */
    private fun spaceLabel(lang: com.jboard.keyboard.layout.LanguageLayout): String {
        if (spaceLabelFor != lang) {
            val loc = java.util.Locale.forLanguageTag(lang.localeCode.replace('_', '-'))
            spaceLabelText = loc.getDisplayLanguage(loc).replaceFirstChar { if (it.isLowerCase()) it.titlecase(loc) else it.toString() }
            spaceLabelFor = lang
        }
        return spaceLabelText
    }

    private fun drawKey(canvas: Canvas, l: KeyboardLayout, key: KeyDefinition, pressed: Boolean, radius: Float, d: Float) {
        val b = key.bounds
        if (b.isEmpty) return
        l.model?.let { drawModelKey(canvas, l, it, key, pressed, d); return }
        val t = currentTheme
        val retLabel = l.returnKeyLabel.lowercase()
        val isNumpad = l.mode == KeyboardMode.NUMPAD
        val isNumpadDigit = isNumpad && key.keyType == KeyType.CHARACTER && key.label.length == 1 && key.label[0].isDigit()
        val isFunctionKey = if (isNumpad) (!isNumpadDigit && key.keyType != KeyType.RETURN) else key.isModifier()
        val blueReturn = key.keyType == KeyType.RETURN && (isNumpad || t.actionAlways || retLabel == "search" || retLabel == "go" || retLabel == "send" || retLabel == "insert")
        val style = styleFor(key)

        if (isTrackpadMode) {
            keyBgPaint.color = t.trackpadKey
            canvas.drawRoundRect(b, radius, radius, keyBgPaint)
            return
        }

        // Soft contact shadow under the pebble
        keyShadowPaint.color = t.keyShadow
        shadowRect.set(b.left, b.top + 1f * d, b.right, b.bottom + 1f * d)
        canvas.drawRoundRect(shadowRect, radius, radius, keyShadowPaint)

        var surface = when {
            blueReturn -> if (pressed && t.themed) ColorMath.mix(t.returnKeyBlue, t.returnKeyText, 0.2f) else t.returnKeyBlue
            pressed -> if (isFunctionKey) t.modifierKeyBackgroundPressed else t.keyBackgroundPressed
            isFunctionKey -> t.modifierKeyBackground
            else -> t.keyBackground
        }
        if (style?.tint != null && !blueReturn) {
            val a = ColorMath.alpha(surface).coerceAtMost(if (style.glass) 0xE0 else 0xFF)
            surface = ColorMath.withAlpha(ColorMath.mix(surface, style.tint, style.tintStrength + if (pressed) 0.15f else 0f), a)
        }
        val fill = if (style?.tint != null && !blueReturn) null else if (blueReturn) t.actionFill else if (isFunctionKey) t.functionFill else t.keyFill
        drawSurface(canvas, b, radius, fill, surface, pressed)

        // User image, clipped to the pebble
        style?.imagePath?.let { path -> imageShaderFor(key, path)?.let { shader ->
            imagePaint.shader = shader
            imagePaint.alpha = if (pressed) 170 else 255
            canvas.drawRoundRect(b, radius, radius, imagePaint)
        } }

        // Liquid Glass sheen + rim on tinted / image keys
        val glass = (t.glassKeys && (t.themed || !appearance.isStock)) || (style != null && style.glass && (style.tint != null || style.imagePath != null))
        if (glass) drawGlass(canvas, b, radius, d)

        if (previewMode && highlightedKeyId != null && highlightedKeyId == KeyIds.idFor(key)) {
            highlightPaint.color = t.accentBlue
            highlightPaint.strokeWidth = 2.5f * d
            tmpRect.set(b); tmpRect.inset(-1.5f * d, -1.5f * d)
            canvas.drawRoundRect(tmpRect, radius + 1.5f * d, radius + 1.5f * d, highlightPaint)
        }

        if (style?.hideLabel == true) return
        val fg = style?.textColor ?: when {
            blueReturn -> t.returnKeyText
            style?.tint != null -> ColorMath.contrastText(ColorMath.withAlpha(surface, 0xFF))
            t.modifierText != 0 && isFunctionKey ->
                if (t.shiftActive != 0 && key.keyType == KeyType.SHIFT && (l.mode == KeyboardMode.UPPERCASE || l.mode == KeyboardMode.CAPS_LOCK)) t.shiftActive else t.modifierText
            else -> t.textPrimary
        }
        val iconSize = (l.rowHeight * 0.5f).coerceIn(18f * d, 26f * d)
        when (key.keyType) {
            KeyType.SHIFT -> {
                val icon = when (l.mode) {
                    KeyboardMode.CAPS_LOCK -> "ic_shift_caps"
                    KeyboardMode.UPPERCASE -> "ic_shift_filled"
                    else -> "ic_shift"
                }
                drawIcon(canvas, icon, b.centerX(), b.centerY(), iconSize, fg)
            }
            KeyType.DELETE -> drawIcon(canvas, "ic_backspace", b.centerX(), b.centerY(), iconSize, fg)
            KeyType.GLOBE -> drawIcon(canvas, "ic_globe", b.centerX(), b.centerY(), iconSize, fg)
            KeyType.EMOJI -> drawIcon(canvas, "ic_emoji", b.centerX(), b.centerY(), iconSize * 1.02f, fg)
            KeyType.DICTATION -> drawIcon(canvas, if (l.micIsTools) "ic_more_vert" else if (l.micIsTranslate) "ic_translate" else "ic_dictation", b.centerX(), b.centerY(), iconSize, fg)
            KeyType.RETURN -> {
                if (retLabel == "return" || l.returnKeyLabel == "↵") {
                    drawIcon(canvas, "ic_return", b.centerX(), b.centerY(), iconSize, fg)
                } else {
                    drawLabel(canvas, tr(l.returnKeyLabel), b, fg, (l.rowHeight * 0.37f).coerceAtMost(17f * d))
                }
            }
            KeyType.SPACE -> {
                val lastRow = l.rows.lastOrNull()
                if (lastRow == null || lastRow.none { it === key }) {
                    val label = if (isNumpad) "␣" else key.label.ifBlank { "␣" }
                    val size = if (isNumpad) (l.rowHeight * 0.44f).coerceAtMost(21f * d) else (l.rowHeight * 0.37f).coerceAtMost(17f * d)
                    drawLabel(canvas, label, b, fg, size)
                } else {
                    val isPrimarySpace = key === lastRow.firstOrNull { it.keyType == KeyType.SPACE }
                    // Your own space bar text (Settings), centred like a label.
                    l.spaceText?.takeIf { it.isNotBlank() && isPrimarySpace }?.let { txt ->
                        val size = (l.rowHeight * 0.34f).coerceAtMost(15f * d)
                        // The key's own label colour, softened, so it stays readable on any key colour.
                        textPaint.color = (fg and 0x00FFFFFF) or ((Color.alpha(fg) * 0.7f).toInt() shl 24)
                        textPaint.textSize = size
                        textPaint.typeface = Motion.keyTypeface
                        spaceTextPaint.set(textPaint)
                        val shown = TextUtils.ellipsize(
                            txt,
                            spaceTextPaint,
                            (b.width() - 16f * d).coerceAtLeast(0f),
                            TextUtils.TruncateAt.END
                        )
                        val fm = textPaint.fontMetrics
                        canvas.drawText(shown, 0, shown.length, b.centerX(), b.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
                    }
                    val tag = l.spaceTag
                    if (!tag.isNullOrEmpty() && isPrimarySpace) {
                        tagPaint.color = t.textSecondary
                        tagPaint.textSize = 9.5f * d
                        tagPaint.typeface = tagTypeface
                        canvas.drawText(tag, b.right - 8f * d, b.bottom - 6f * d, tagPaint)
                    }
                }
            }
            KeyType.SWITCH_NUMERIC, KeyType.SWITCH_ALPHA, KeyType.SWITCH_SYMBOL ->
                drawLabel(canvas, key.label, b, fg, (l.rowHeight * 0.39f).coerceAtMost(18f * d))
            else -> {
                if (isNumpadDigit) {
                    val size = (l.rowHeight * 0.56f).coerceAtMost(27f * d)
                    val sub = key.secondaryLabel
                    if (sub != null) {
                        drawLabel(canvas, key.label, b, fg, size, lift = l.rowHeight * 0.14f)
                        tagPaint.color = t.textSecondary
                        tagPaint.textSize = (l.rowHeight * 0.20f).coerceIn(9.5f * d, 12.5f * d)
                        tagPaint.typeface = tagTypeface
                        tagPaint.textAlign = Paint.Align.CENTER
                        val fm = tagPaint.fontMetrics
                        val subY = b.centerY() + l.rowHeight * 0.27f - (fm.ascent + fm.descent) / 2f
                        canvas.drawText(sub, b.centerX(), subY, tagPaint)
                        tagPaint.textAlign = Paint.Align.RIGHT
                    } else {
                        drawLabel(canvas, key.label, b, fg, size)
                    }
                } else if (isNumpad) {
                    drawLabel(canvas, key.label, b, fg, (l.rowHeight * 0.48f).coerceAtMost(23f * d))
                } else {
                    val size = if (key.label.length > 1) l.rowHeight * 0.4f else (l.rowHeight * 0.54f).coerceAtMost(25f * d)
                    // Lowercase letters sit a touch high on iOS (optical centring on x-height).
                    val lift = if (key.label.length == 1 && key.label[0].isLowerCase()) 1.2f * d else 0f
                    drawLabel(canvas, key.label, b, fg, size, lift)
                    // Long-press number hint (Settings › Long-Press for Numbers).
                    key.secondaryLabel?.let { hint ->
                        tagPaint.color = t.textSecondary
                        tagPaint.textSize = 10f * d
                        tagPaint.typeface = tagTypeface
                        tagPaint.textAlign = Paint.Align.RIGHT
                        canvas.drawText(hint, b.right - 4f * d, b.top + 12f * d, tagPaint)
                    }
                }
            }
        }
    }

    private fun drawGlass(canvas: Canvas, b: RectF, radius: Float, d: Float) {
        val cacheKey = (b.top.toLong() shl 32) or (b.bottom.toLong() and 0xffffffffL)
        val (sheen, rim) = glassShaders.getOrPut(cacheKey) {
            Pair(
                LinearGradient(0f, b.top, 0f, b.bottom,
                    intArrayOf(0x66FFFFFF, 0x14FFFFFF, 0x00FFFFFF, 0x0F000000),
                    floatArrayOf(0f, 0.45f, 0.7f, 1f), Shader.TileMode.CLAMP),
                LinearGradient(0f, b.top, 0f, b.bottom,
                    intArrayOf(0xCCFFFFFF.toInt(), 0x33FFFFFF, 0x59FFFFFF),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            )
        }
        glassPaint.shader = sheen
        canvas.drawRoundRect(b, radius, radius, glassPaint)
        rimPaint.shader = rim
        rimPaint.strokeWidth = 1f * d
        tmpRect.set(b); tmpRect.inset(0.5f * d, 0.5f * d)
        canvas.drawRoundRect(tmpRect, radius, radius, rimPaint)
    }

    private fun imageShaderFor(key: KeyDefinition, path: String): BitmapShader? {
        val b = key.bounds
        val id = KeyIds.idFor(key) + "@" + b.left.toInt() + "," + b.top.toInt()
        val sig = "$path:${b.width().toInt()}x${b.height().toInt()}"
        imageShaders[id]?.let { if (it.first == sig) return it.second }
        val bmp: Bitmap = KeyImageCache.get(path, b.width().toInt(), b.height().toInt()) ?: return null
        val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        // Center-crop the picture into the key.
        val scale = maxOf(b.width() / bmp.width, b.height() / bmp.height)
        val m = Matrix()
        m.setScale(scale, scale)
        m.postTranslate(b.left + (b.width() - bmp.width * scale) / 2f, b.top + (b.height() - bmp.height * scale) / 2f)
        shader.setLocalMatrix(m)
        imageShaders[id] = Pair(sig, shader)
        return shader
    }

    private fun drawLabel(canvas: Canvas, text: String, b: RectF, color: Int, size: Float, lift: Float = 0f) {
        textPaint.color = color
        textPaint.textSize = size
        // Emoji on a key (remapped key, Your Symbols row) use the iOS emoji font like the picker.
        textPaint.typeface = if (com.jboard.keyboard.emoji.EmojiTextView.isEmoji(text))
            com.jboard.keyboard.emoji.EmojiTextView.getBundledTypeface(context) ?: Motion.keyTypeface else Motion.keyTypeface
        val fm = textPaint.fontMetrics
        canvas.drawText(text, b.centerX(), b.centerY() - (fm.ascent + fm.descent) / 2f - lift, textPaint)
    }

    private fun drawIcon(canvas: Canvas, name: String, cx: Float, cy: Float, size: Float, tint: Int) {
        val dr = iconCache[name] ?: run {
            // Bottom-bar slots can show any Top Bar action icon: load it on first use.
            val id = context.resources.getIdentifier(name, "drawable", context.packageName)
            if (id == 0) return
            ContextCompat.getDrawable(context, id)?.mutate()?.also { iconCache[name] = it } ?: return
        }
        val half = (size / 2f).roundToInt()
        dr.setBounds(cx.roundToInt() - half, cy.roundToInt() - half, cx.roundToInt() + half, cy.roundToInt() + half)
        if (iconTints[name] != tint) { dr.setTint(tint); iconTints[name] = tint }
        dr.draw(canvas)
    }

    private fun barLeftIcon(l: KeyboardLayout): String =
        l.barLeftAction?.let { TopBarSlotCatalog.drawableNameFor(it) }
            ?: if (l.barLeftKey == KeyType.EMOJI) "ic_emoji" else "ic_globe"

    private fun barRightIcon(l: KeyboardLayout): String =
        l.barRightAction?.let { TopBarSlotCatalog.drawableNameFor(it) }
            ?: if (l.micIsTools) "ic_more_vert" else if (l.micIsTranslate) "ic_translate" else "ic_dictation"

    /** The right bar button is a mic and dictation is running: drawn as the filled "listening" disc. */
    private fun barRightShowsActiveMic(l: KeyboardLayout): Boolean =
        dictationActive && (l.barRightAction == null || l.barRightAction == TopBarSlotCatalog.ACTION_DICTATION)

    private fun drawBar(canvas: Canvas, l: KeyboardLayout, d: Float, allowPressed: Boolean = true) {
        val t = currentTheme
        // Icons shrink with a tighter bar (Space Below the Keys), never below 20 dp.
        val k = (l.barHeightDp / 46f).coerceIn(0.74f, 1f)
        if (!l.globeButtonBounds.isEmpty) {
            val b = l.globeButtonBounds
            val pressed = allowPressed && pressedKey === l.barLeftKeyDefinition
            if (l.barLeftAction == TopBarSlotCatalog.ACTION_DICTATION && dictationActive) {
                discPaint.color = t.dictationActiveFill
                canvas.drawCircle(b.centerX(), b.centerY(), 19f * d * k, discPaint)
                drawIcon(canvas, "ic_dictation", b.centerX(), b.centerY(), 24f * d * k, t.dictationActiveIcon)
            } else {
                drawIcon(canvas, barLeftIcon(l), b.centerX(), b.centerY(), 27f * d * k, if (pressed) t.textSecondary else t.bottomIcon)
            }
        }
        if (!l.dictationButtonBounds.isEmpty) {
            val b = l.dictationButtonBounds
            if (barRightShowsActiveMic(l)) {
                discPaint.color = t.dictationActiveFill
                canvas.drawCircle(b.centerX(), b.centerY(), 19f * d * k, discPaint)
                drawIcon(canvas, "ic_dictation", b.centerX(), b.centerY(), 24f * d * k, t.dictationActiveIcon)
            } else {
                val pressed = allowPressed && pressedKey === l.barRightKeyDefinition
                drawIcon(canvas, barRightIcon(l), b.centerX(), b.centerY(), 26f * d * k, if (pressed) t.textSecondary else t.bottomIcon)
            }
        }
        if (!l.layoutMenuButtonBounds.isEmpty) {
            val b = l.layoutMenuButtonBounds
            drawIcon(canvas, "ic_more", b.centerX(), b.centerY(), 26f * d, t.bottomIcon)
        }
    }

    // ---------------------------------------------------------------- touch

    /**
     * The key's long-press choices plus the user's own (Customize Keys › Long-Press
     * Characters), e.g. "€£¥" on e: built-in accents first, then theirs.
     */
    private fun withCustomAccents(key: KeyDefinition): KeyDefinition =
        Popups.orderPopup(key, preferences.customLongPress[com.jboard.keyboard.theme.KeyIds.idFor(key)].orEmpty(), preferences.popupOrder)

    object Popups {
        /**
         * A key's hold popup in the order picked in Settings › Popup Order: "hint" (the
         * number / symbol hint first, then accents, then yours: as before), "accents"
         * (accents first, the hint after) or "mine" (your characters first).
         */
        fun orderPopup(key: KeyDefinition, extra: String, order: String): KeyDefinition {
            if (key.keyType != KeyType.CHARACTER) return key
            val mine = extra.codePoints().toArray().map { String(Character.toChars(it)) }.filter { it.isNotBlank() }
            if (mine.isEmpty() && order == "hint") return key
            val hint = key.secondaryLabel?.takeIf { key.accents.firstOrNull() == it }
            val accents = key.accents.let { if (hint != null) it.drop(1) else it }.ifEmpty { listOf(key.label) }
            val parts = when (order) {
                "accents" -> listOf(accents, listOfNotNull(hint), mine)
                "mine" -> listOf(mine, listOfNotNull(hint), accents)
                else -> listOf(listOfNotNull(hint), accents, mine)
            }
            val all = parts.flatten().distinct()
            // The hint stays the default pick only while it's first.
            return key.copy(accents = all)
        }
    }

    private fun enterTrackpadMode() {
        isTrackpadMode = true
        trackpadLastX = downX; trackpadLastY = downY
        trackpadDx = 0f; trackpadDy = 0f
        popupOverlay?.hideMagnifier()
        longPressHaptic()
        actionListener?.onTrackpadStateChanged(true)
        invalidate()
    }

    private fun onLongPress() {
        val key = pressedKey?.let { withCustomAccents(it) } ?: return
        val l = layout ?: return
        when {
            key.keyType == KeyType.SPACE && preferences.spacebarTrackpadEnabled -> {
                enterTrackpadMode()
            }
            key.keyType == KeyType.GLOBE || key.keyType == KeyType.EMOJI ||
                (key.keyType == KeyType.BAR_ACTION && key.label == TopBarSlotCatalog.ACTION_LANGUAGE) -> {
                longPressConsumed = true
                longPressHaptic()
                val anchor = RectF(key.bounds)
                pressedKey = null
                invalidate()
                actionListener?.onGlobeLongPress(anchor)
            }
            l.mode != KeyboardMode.NUMPAD && key.keyType == KeyType.CHARACTER && key.label == "," && l.model?.commaEmoji == true && !previewMode &&
                l.rows.last().none { it.keyType == KeyType.SWITCH_ALPHA } -> {
                longPressConsumed = true
                popupOverlay?.hideMagnifier()
                longPressHaptic()
                pressedKey = null
                invalidate()
                actionListener?.onEmojiPickerRequested()
            }
            l.mode != KeyboardMode.NUMPAD && key.keyType == KeyType.CHARACTER && key.label == "." && !previewMode -> {
                longPressConsumed = true
                popupOverlay?.hideMagnifier()
                longPressHaptic()
                val anchor = RectF(key.bounds)
                pressedKey = null
                invalidate()
                actionListener?.onPeriodLongPress(anchor)
            }
            key.keyType == KeyType.SWITCH_NUMERIC && !previewMode -> {
                longPressConsumed = true
                popupOverlay?.hideMagnifier()
                longPressHaptic()
                pressedKey = null
                invalidate()
                actionListener?.onNumpadToggleRequested()
            }
            key.accents.size > 1 -> {
                val items = key.accents
                accentItems = items
                accentBaseIndex = items.indexOf(key.label).let { if (it < 0) 0 else it }
                // Long-press numbers: the number is picked unless the finger slides.
                if (key.secondaryLabel != null && items.firstOrNull() == key.secondaryLabel) accentBaseIndex = 0
                // Popup Order "Yours first": your first character is the default pick.
                if (preferences.popupOrder == "mine" && !preferences.customLongPress[com.jboard.keyboard.theme.KeyIds.idFor(key)].isNullOrEmpty()) accentBaseIndex = 0
                accentSelected = accentBaseIndex
                accentStartX = downX
                popupOverlay?.hideMagnifier()
                longPressHaptic()
                val overlay = popupOverlay
                if (overlay != null) {
                    overlay.showAccentPopup(key, this, items, accentSelected)
                } else {
                    actionListener?.onAccentBar(items, accentSelected)
                }
                invalidate()
            }
            key.accents.size == 1 -> {
                // Single alternative (e.g. "0" -> "°"): show it as a floating popup above the key.
                val items = listOf(key.label) + key.accents
                accentItems = items
                accentBaseIndex = 0; accentSelected = 1
                accentStartX = downX
                popupOverlay?.hideMagnifier()
                longPressHaptic()
                val overlay = popupOverlay
                if (overlay != null) {
                    overlay.showAccentPopup(key, this, items, accentSelected)
                } else {
                    actionListener?.onAccentBar(items, accentSelected)
                }
            }
            else -> Unit
        }
        if (l.rows.isEmpty()) return
    }

    private fun endAccentBar() {
        if (accentItems != null) {
            accentItems = null
            popupOverlay?.hideAccentPopup()
            actionListener?.onAccentBar(null, -1)
        }
    }

    private fun pressKey(key: KeyDefinition?) {
        pressedKey = key
        if (key == null) { popupOverlay?.hideMagnifier(); return }
        if (previewMode) return
        playFeedback(soundFor(key))
        if (key.keyType == KeyType.DELETE) {
            popupOverlay?.hideMagnifier()
            backspaceRepeatCount = 0
            deleteSwipeWords = -1
            // With swipe-to-delete on, a tap deletes on release (a drag may become a word swipe).
            if (!preferences.swipeToDeleteWords) actionListener?.onDelete()
            mainHandler.postDelayed(backspaceRepeatRunnable, 450L)
        } else {
            if (letterPreviewOn() && key.keyType == KeyType.CHARACTER) {
                popupOverlay?.showMagnifier(key, this) ?: magnifierPopup.onKeyDown(key)
            } else {
                popupOverlay?.hideMagnifier()
            }
            // Settings › Typing › Long-Press Delay (the space bar's trackpad is a touch quicker).
            val hold = preferences.longPressDelayMs.toLong()
            val delay = if (key.keyType == KeyType.SPACE) (hold - 50L).coerceAtLeast(200L) else hold
            mainHandler.postDelayed(longPressRunnable, delay)
        }
    }

    /** The finger being tracked; other fingers either already typed their key or are ignored. */
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    /** The tracked finger already typed its key (another finger came down / lifted first). */
    private var pointerDone = false
    private val viewScreenLoc = IntArray(2)

    /**
     * Multi-touch like iOS: fast two-thumb typing puts the next finger down before the last
     * one lifts. The new finger types the previous key straight away and becomes the one
     * tracked. (Ignoring it used to lose letters, and when the first finger lifted Android
     * made the second one "pointer 0", which looked like a long slide and started a glide.)
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (previewMode && onKeySwap != null) return dragEdit(event)
        fun single(action: Int, index: Int): Boolean {
            val ev = MotionEvent.obtain(event.downTime, event.eventTime, action, event.getX(index), event.getY(index), event.metaState)
            return try { onSingleTouch(ev) } finally { ev.recycle() }
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0); pointerDone = false
                return single(MotionEvent.ACTION_DOWN, 0)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Trackpad + a second finger held on the keys: select text (iOS).
                if (isTrackpadMode && !isTrackpadSelecting) {
                    isTrackpadSelecting = true
                    longPressHaptic()
                    actionListener?.onTrackpadSelecting(true)
                    return true
                }
                // A glide, the trackpad, the accent bar, a delete swipe, or a hold-and-slide context menu keep their finger.
                if (isGliding || isTrackpadMode || accentItems != null || deleteSwipeWords > 0 || longPressConsumed) return true
                val active = event.findPointerIndex(activePointerId)
                if (active >= 0 && !pointerDone) single(MotionEvent.ACTION_UP, active)
                activePointerId = event.getPointerId(event.actionIndex); pointerDone = false
                return single(MotionEvent.ACTION_DOWN, event.actionIndex)
            }
            MotionEvent.ACTION_MOVE -> {
                if (pointerDone) return true
                val i = event.findPointerIndex(activePointerId)
                return if (i >= 0) single(MotionEvent.ACTION_MOVE, i) else true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // The resting finger lifts: the selection stays, moving goes back to the caret.
                if (isTrackpadSelecting && event.getPointerId(event.actionIndex) != activePointerId) {
                    isTrackpadSelecting = false
                    actionListener?.onTrackpadSelecting(false)
                    return true
                }
                if (event.getPointerId(event.actionIndex) == activePointerId && !pointerDone) {
                    single(MotionEvent.ACTION_UP, event.actionIndex)
                    pointerDone = true
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val mine = event.getPointerId(event.actionIndex) == activePointerId && !pointerDone
                activePointerId = MotionEvent.INVALID_POINTER_ID; pointerDone = false
                return if (mine) single(MotionEvent.ACTION_UP, event.actionIndex) else true
            }
            else -> return onSingleTouch(event)
        }
    }

    private fun onSingleTouch(event: MotionEvent): Boolean {
        val l = layout ?: return false
        val x = event.x
        val y = event.y
        val d = density

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y
                isGliding = false
                spaceLanguageSwiped = false
                longPressConsumed = false
                gestureTrailRenderer.clear()
                gestureStrokePoints.clear()
                gestureStrokePoints.add(com.jboard.keyboard.gesture.GesturePoint(x, y, System.currentTimeMillis()))
                mainHandler.removeCallbacks(backspaceRepeatRunnable)
                mainHandler.removeCallbacks(longPressRunnable)

                // One-handed side strip: top expands to full, bottom swaps Left <-> Right (Samsung/Gboard style).
                if (!previewMode && l.oneHandedMode != OneHandedMode.NORMAL) {
                    if (l.oneHandedSideButtonBounds.contains(x, y)) {
                        playFeedback(SoundType.STANDARD)
                        actionListener?.onOneHandedModeChange(OneHandedMode.NORMAL)
                        return true
                    }
                    if (l.oneHandedSwapButtonBounds.contains(x, y)) {
                        playFeedback(SoundType.STANDARD)
                        val flipped = if (l.oneHandedMode == OneHandedMode.LEFT_DOCKED) OneHandedMode.RIGHT_DOCKED else OneHandedMode.LEFT_DOCKED
                        actionListener?.onOneHandedModeChange(flipped)
                        return true
                    }
                }
                pressKey(resolveKeyAt(l, x, y))
                downKey = pressedKey
                downAt = android.os.SystemClock.uptimeMillis()
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (longPressConsumed) {
                    // Thumb jitter while the menu opens is not a choice: only a real slide (> 12 dp
                    // from where the hold started) hovers menu items.
                    if (kotlin.math.hypot(x - downX, y - downY) <= 12f * d) return true
                    getLocationOnScreen(viewScreenLoc)
                    val screenX = viewScreenLoc[0] + event.x
                    val screenY = viewScreenLoc[1] + event.y
                    if (JboardContextMenu.onActiveMenuMove(screenX, screenY)) {
                        playFeedback(SoundType.STANDARD, soundToo = false)
                    }
                    return true
                }
                if (isTrackpadMode) {
                    trackpadDx += x - trackpadLastX
                    trackpadDy += y - trackpadLastY
                    trackpadLastX = x; trackpadLastY = y
                    val stepX = 9f * d
                    val stepY = 22f * d
                    if (abs(trackpadDx) >= stepX) {
                        val steps = (trackpadDx / stepX).toInt()
                        actionListener?.onCursorMoved(steps)
                        trackpadDx -= steps * stepX
                    }
                    if (abs(trackpadDy) >= stepY) {
                        val lines = (trackpadDy / stepY).toInt()
                        actionListener?.onCursorMovedVertical(lines)
                        trackpadDy -= lines * stepY
                    }
                    return true
                }

                val items = accentItems
                if (items != null) {
                    // The letter drawn under the finger wins (the bar is spread across the
                    // prediction bar, not centred on the key). Until the finger really moves,
                    // the pressed letter stays selected.
                    val moved = abs(x - accentStartX) > 10f * d
                    val under = if (moved) {
                        getLocationOnScreen(viewScreenLoc)
                        val screenX = viewScreenLoc[0] + event.x
                        popupOverlay?.accentIndexAtScreenX(screenX) ?: actionListener?.accentIndexAt(screenX)
                    } else null
                    val idx = under
                        ?: if (!moved) accentSelected
                        else (accentBaseIndex + ((x - accentStartX) / (30f * d)).roundToInt()).coerceIn(0, items.lastIndex)
                    if (idx != accentSelected) {
                        accentSelected = idx
                        playFeedback(SoundType.STANDARD, soundToo = false)
                        val overlay = popupOverlay
                        if (overlay != null) {
                            overlay.updateAccentSelection(idx)
                        } else {
                            actionListener?.onAccentBar(items, idx)
                        }
                    }
                    return true
                }

                if (previewMode) return true

                // Drag left from ⌫: select whole words to delete (release deletes them).
                val pk = pressedKey
                if (pk?.keyType == KeyType.DELETE && preferences.swipeToDeleteWords && backspaceRepeatCount == 0 &&
                    (deleteSwipeWords >= 0 || downX - x > 16f * d)) {
                    mainHandler.removeCallbacks(backspaceRepeatRunnable)
                    val pulled = downX - x
                    val words = if (pulled < 16f * d) 0 else ((pulled - 16f * d) / (24f * d)).toInt() + 1
                    if (words != deleteSwipeWords) {
                        deleteSwipeWords = words
                        playFeedback(SoundType.STANDARD, soundToo = false)
                        actionListener?.onDeleteSwipe(words)
                    }
                    return true
                }
                // Swipe along the space bar: dispatch cleanly on 3-mode spaceSwipeAction
                // ("language" / "cursor" / "off"), decoupled from long-press spacebarTrackpadEnabled.
                if (pk?.keyType == KeyType.SPACE) {
                    when (preferences.spaceSwipeAction) {
                        KeyboardPreferences.SPACE_SWIPE_CURSOR -> {
                            if (abs(x - downX) > 14f * d && abs(x - downX) > abs(y - downY)) {
                                mainHandler.removeCallbacks(longPressRunnable)
                                enterTrackpadMode()
                                return true
                            }
                        }
                        KeyboardPreferences.SPACE_SWIPE_LANGUAGE -> {
                            if (l.mode != KeyboardMode.NUMPAD && !spaceLanguageSwiped && abs(x - downX) >= 38f * d && abs(x - downX) > abs(y - downY) * 1.4f) {
                                mainHandler.removeCallbacks(longPressRunnable)
                                spaceLanguageSwiped = true
                                playFeedback(SoundType.STANDARD, soundToo = false)
                                actionListener?.onLanguageSwipe(if (x > downX) 1 else -1)
                                return true
                            }
                        }
                        KeyboardPreferences.SPACE_SWIPE_OFF -> {
                            // Ignore horizontal swipe; tap still types Space and long-press
                            // still opens trackpad if spacebarTrackpadEnabled is true.
                        }
                    }
                    // Never slide from space bar onto letter keys.
                    return true
                }

                if (isGliding) {
                    addGlidePoint(com.jboard.keyboard.gesture.GesturePoint(x, y, System.currentTimeMillis()))
                    gestureTrailRenderer.addPoint(x, y)
                    invalidate()
                    return true
                }

                // A glide is a deliberate drag: about a key's width, onto another key. (A thumb
                // rolling a little while tapping used to start one after half a key.)
                val dist = kotlin.math.hypot(x - downX, y - downY)
                val p = pressedKey
                val keyW = p?.bounds?.width() ?: (32f * d)
                if (dist > maxOf(keyW * 0.85f, 26f * d) && preferences.gestureTypingEnabled && p != null && p.keyType == KeyType.CHARACTER &&
                    p.label.length == 1 && p.label[0].isLetter() && l.findKeyAt(x, y).let { it != null && it !== p }
                ) {
                    isGliding = true
                    popupOverlay?.hideMagnifier()
                    mainHandler.removeCallbacks(longPressRunnable)
                    gestureTrailRenderer.addPoint(downX, downY)
                    gestureTrailRenderer.addPoint(x, y)
                    gestureStrokePoints.add(com.jboard.keyboard.gesture.GesturePoint(x, y, System.currentTimeMillis()))
                    invalidate()
                    return true
                }

                // A press that started on ⌫ stays on ⌫ (never slides onto a letter).
                if (pk?.keyType == KeyType.DELETE) return true
                // Guard Emoji, Globe, and Period keys against slight thumb jitter while holding
                // so long-press menus open reliably without accidentally triggering a tap on release.
                val dk = downKey
                val isMenuHoldKey = dk != null && (
                    dk.keyType == KeyType.EMOJI ||
                    dk.keyType == KeyType.GLOBE ||
                    (dk.keyType == KeyType.BAR_ACTION && dk.label == TopBarSlotCatalog.ACTION_LANGUAGE) ||
                    (dk.keyType == KeyType.CHARACTER && dk.label == ".")
                )
                if (isMenuHoldKey && kotlin.math.hypot(x - downX, y - downY) <= 18f * d) {
                    if (pressedKey !== dk) {
                        pressedKey = dk
                        invalidate()
                    }
                    return true
                }
                // Sliding to another key (iOS commits the key under the finger on release)
                val key = l.findKeyAt(x, y)
                if (key !== pressedKey) {
                    mainHandler.removeCallbacks(longPressRunnable)
                    mainHandler.removeCallbacks(backspaceRepeatRunnable)
                    pressedKey = key
                    if (key != null && key.keyType == KeyType.CHARACTER && letterPreviewOn()) {
                        popupOverlay?.showMagnifier(key, this) ?: magnifierPopup.onKeyDown(key)
                    } else {
                        popupOverlay?.hideMagnifier()
                    }
                    // Holding the key slid onto still opens its accents / number (Character Preview or not).
                    if (key != null && key.keyType == KeyType.CHARACTER) mainHandler.postDelayed(longPressRunnable, preferences.longPressDelayMs.toLong())
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(longPressRunnable)
                mainHandler.removeCallbacks(backspaceRepeatRunnable)
                popupOverlay?.hideMagnifier()

                if (longPressConsumed) {
                    getLocationOnScreen(viewScreenLoc)
                    val screenX = viewScreenLoc[0] + event.x
                    val screenY = viewScreenLoc[1] + event.y
                    JboardContextMenu.onActiveMenuUp(screenX, screenY)
                    longPressConsumed = false
                    pressedKey = null
                    invalidate()
                    return true
                }

                if (isTrackpadMode) {
                    isTrackpadMode = false
                    if (isTrackpadSelecting) { isTrackpadSelecting = false; actionListener?.onTrackpadSelecting(false) }
                    pressedKey = null
                    actionListener?.onTrackpadStateChanged(false)
                    invalidate()
                    return true
                }

                if (spaceLanguageSwiped) {
                    spaceLanguageSwiped = false
                    pressedKey = null
                    invalidate()
                    return true
                }

                if (deleteSwipeWords >= 0) {
                    actionListener?.onDeleteSwipeEnd(deleteSwipeWords > 0)
                    deleteSwipeWords = -1
                    pressedKey = null
                    invalidate()
                    return true
                }

                val items = accentItems
                if (items != null) {
                    val chosen = items.getOrNull(accentSelected)
                    endAccentBar()
                    if (chosen != null) actionListener?.onText(chosen)
                    pressedKey = null
                    invalidate()
                    return true
                }

                if (isGliding) {
                    isGliding = false
                    // A quick, short flick is a tap that slid, not a word: type the key it started on.
                    val pts = gestureStrokePoints
                    var length = 0f
                    for (i in 1 until pts.size) length += kotlin.math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
                    length += if (pts.isNotEmpty()) kotlin.math.hypot(pts[0].x - downX, pts[0].y - downY) else 0f
                    val start = pressedKey
                    val keyW = start?.bounds?.width() ?: (32f * density)
                    val ms = if (pts.size >= 2) pts.last().timestamp - pts.first().timestamp else 0L
                    if (start != null && length < keyW * 1.6f && ms < 220) {
                        gestureStrokePoints.clear(); gestureTrailRenderer.clear()
                        pressedKey = null
                        dispatchKeyAction(start, downX, downY)
                        invalidate()
                        return true
                    }
                    val candidates = decodeGlide(l)
                    if (candidates.isNotEmpty()) actionListener?.onGlideTypingCompleted(candidates)
                    gestureStrokePoints.clear()
                    gestureTrailRenderer.clear()
                    pressedKey = null
                    invalidate()
                    return true
                }

                var key = pressedKey
                // A quick tap whose finger rolled a little onto the next key types the key it
                // landed on (fast typing); a slower, deliberate slide still picks the new key.
                val dk = downKey
                if (dk != null && key !== dk && key?.keyType == KeyType.CHARACTER && dk.keyType == KeyType.CHARACTER &&
                    android.os.SystemClock.uptimeMillis() - downAt < 220 &&
                    kotlin.math.hypot(x - downX, y - downY) < dk.bounds.width() * 0.9f) key = dk
                pressedKey = null
                if (key != null) {
                    if (previewMode) onKeyPicked?.invoke(key)
                    else if (key.keyType != KeyType.DELETE) dispatchKeyAction(key, x, y)
                    else if (preferences.swipeToDeleteWords && backspaceRepeatCount == 0) actionListener?.onDelete()
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                JboardContextMenu.clearActiveHover()
                cancelPendingTouchWork()
                gestureStrokePoints.clear()
                gestureTrailRenderer.clear()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /**
     * Keeps a swipe's point list bounded (very long / slow swipes on 120 Hz screens): when it
     * reaches [MAX_GLIDE_POINTS], every other point is dropped (first and newest kept), so the
     * whole path stays represented and the end key is never lost. The Rust core resamples further.
     */
    private fun addGlidePoint(p: com.jboard.keyboard.gesture.GesturePoint) {
        if (gestureStrokePoints.size >= MAX_GLIDE_POINTS) {
            val thinned = gestureStrokePoints.filterIndexed { i, _ -> i % 2 == 0 }
            gestureStrokePoints.clear()
            gestureStrokePoints.addAll(thinned)
        }
        gestureStrokePoints.add(p)
    }

    /** Tests: bounded-glide helper. */
    internal fun addGlidePointForTest(x: Float, y: Float) = addGlidePoint(com.jboard.keyboard.gesture.GesturePoint(x, y, 0L))
    internal fun glidePointsForTest(): List<com.jboard.keyboard.gesture.GesturePoint> = gestureStrokePoints.toList()

    /** Shape decoder on letter pages; the simple key-sequence matcher for numbers/symbols. */
    private fun decodeGlide(l: KeyboardLayout): List<String> {
        val decoder = actionListener?.getGlideDecoder()
        val letters = l.mode == KeyboardMode.LOWERCASE || l.mode == KeyboardMode.UPPERCASE || l.mode == KeyboardMode.CAPS_LOCK
        if (letters && gestureStrokePoints.size >= 2) {
            val xs = FloatArray(gestureStrokePoints.size) { gestureStrokePoints[it].x }
            val ys = FloatArray(gestureStrokePoints.size) { gestureStrokePoints[it].y }
            val nativeResult = actionListener?.decodeNativeGlide(xs, ys, 3).orEmpty()
            if (nativeResult.isNotEmpty()) return nativeResult
            if (decoder != null) {
                val keyWidth = l.rows.flatten().firstOrNull { it.keyType == KeyType.CHARACTER && it.label.length == 1 && it.label[0].isLetter() }
                    ?.bounds?.width() ?: (32f * density)
                val result = decoder.decode(xs, ys, l.keyMatrix, keyWidth, context = actionListener?.getGlideContext())
                if (result.isNotEmpty()) return result
            }
        }
        return gestureMatcher.match(gestureStrokePoints, l, actionListener?.getDictionaryTrie())
    }

    private fun dispatchKeyAction(key: KeyDefinition, touchX: Float, touchY: Float) {
        val l = layout
        when (key.keyType) {
            KeyType.CHARACTER -> actionListener?.onText(key.label, touchX, touchY)
            KeyType.SHIFT -> actionListener?.onShiftToggle()
            KeyType.SWITCH_NUMERIC -> actionListener?.onModeChange(KeyboardMode.NUMERIC)
            KeyType.SWITCH_ALPHA -> actionListener?.onModeChange(KeyboardMode.LOWERCASE)
            KeyType.SWITCH_SYMBOL -> actionListener?.onModeChange(KeyboardMode.SYMBOL)
            KeyType.GLOBE -> actionListener?.onLanguageSwitch()
            KeyType.EMOJI -> actionListener?.onEmojiPickerRequested()
            KeyType.LAYOUT_MENU -> actionListener?.onLayoutMenuRequested(RectF(l?.layoutMenuButtonBounds ?: key.bounds))
            KeyType.BAR_ACTION -> actionListener?.onBarAction(key.label)
            else -> actionListener?.onKey(key)
        }
    }

    private fun soundFor(key: KeyDefinition) = when (key.keyType) {
        KeyType.DELETE -> SoundType.DELETE
        KeyType.RETURN, KeyType.SPACE -> SoundType.RETURN_SPACE
        else -> SoundType.STANDARD
    }

    private fun playFeedback(type: SoundType, soundToo: Boolean = true) {
        if (previewMode) return
        if (soundToo) audioHapticFeedback?.playKeystrokeSound(type, preferences.soundEnabled, preferences.soundVolume, this)
        audioHapticFeedback?.performHapticFeedback(type, preferences.hapticsEnabled, preferences.hapticsIntensity, this)
    }

    private fun longPressHaptic() {
        if (!previewMode) audioHapticFeedback?.performLongPressHaptic(preferences.hapticsEnabled, preferences.hapticsIntensity, this)
    }
}
