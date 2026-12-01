package org.iosclone.keyboard.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.iosclone.keyboard.dictionary.Trie
import org.iosclone.keyboard.layout.KeyDefinition
import org.iosclone.keyboard.layout.KeyboardLayout
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.layout.OneHandedMode
import org.iosclone.keyboard.service.KeyboardActionListener
import org.iosclone.keyboard.service.LiquidGlassPanelDrawable
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.view.IOSKeyboardView
import org.iosclone.keyboard.view.SuggestionStripView
import java.io.File
import java.io.FileOutputStream

/** Records everything the keyboard view reports, and mirrors the service's strip wiring. */
class RecordingListener(private val strip: SuggestionStripView? = null) : KeyboardActionListener {
    val events = mutableListOf<String>()
    override fun onKey(key: KeyDefinition) { events += "key:${key.keyType}" }
    override fun onText(text: String, touchX: Float, touchY: Float) { events += "text:$text" }
    override fun onDelete() { events += "delete" }
    override fun onShiftToggle() { events += "shift" }
    override fun onModeChange(mode: KeyboardMode) { events += "mode:$mode" }
    override fun onLanguageSwitch() { events += "globe" }
    override fun onLanguageSelected(language: LanguageLayout) { events += "lang:$language" }
    override fun onOneHandedModeChange(oneHandedMode: OneHandedMode) { events += "onehand:$oneHandedMode" }
    override fun onEmojiPickerRequested() { events += "emoji" }
    override fun onCursorMoved(deltaSteps: Int) { events += "cursor:$deltaSteps" }
    override fun onGlideTypingCompleted(candidates: List<String>) { events += "glide:${candidates.firstOrNull()}" }
    override fun getDictionaryTrie(): Trie? = null
    override fun onGlobeLongPress(anchor: RectF) { events += "globeMenu" }
    override fun onLayoutMenuRequested(anchor: RectF) { events += "layoutMenu" }
    override fun onCursorMovedVertical(lines: Int) { events += "lines:$lines" }
    override fun onAccentBar(items: List<String>?, selectedIndex: Int) {
        events += if (items == null) "accent:hide" else "accent:${items[selectedIndex]}"
        strip?.showAccentBar(items, selectedIndex)
    }
    override fun accentIndexAt(screenX: Float): Int? = strip?.accentIndexAtScreenX(screenX)
    override fun onTrackpadStateChanged(active: Boolean) { events += "trackpad:$active" }
}

/** Builds the keyboard exactly like the service does (glass panel → bar → keys). */
class KeyboardScene(val context: Context, val theme: ThemeColors, layout: KeyboardLayout, bottomInsetDp: Float = 20f) {
    val d = context.resources.displayMetrics.density
    val strip = SuggestionStripView(context).apply { applyTheme(theme) }
    val keyboard = IOSKeyboardView(context).apply {
        applyTheme(theme)
        this.layout = layout
        setBottomInset((bottomInsetDp * d).toInt())
    }
    val listener = RecordingListener(strip).also { keyboard.actionListener = it }
    val panelDrawable = LiquidGlassPanelDrawable(d).apply {
        fillColor = theme.keyboardBackground
        highlightColor = theme.panelHighlight
    }
    val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = panelDrawable
        addView(strip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (46 * d).toInt()))
        addView(keyboard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
    val root = FrameLayout(context).apply {
        addView(panel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    /** Puts [view] where the prediction bar is (Translate mode). */
    fun replaceStrip(view: View) {
        panel.removeView(strip)
        panel.addView(view, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    fun layoutAt(widthPx: Int, extraTopDp: Float = 56f) {
        panel.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = panel.measuredHeight + (extraTopDp * d).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, widthPx, h)
    }

    /** Key centre in keyboard-view coordinates. */
    fun keyCenter(label: String): Pair<Float, Float> {
        val k = keyboard.layout!!.rows.flatten().first { it.label == label }
        return k.bounds.centerX() to k.bounds.centerY()
    }

    fun render(extra: ((Canvas) -> Unit)? = null): Bitmap {
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        Backdrop.draw(c, root.width, root.height, theme.isDark)
        root.draw(c)
        extra?.invoke(c)
        return bmp
    }
}

object Backdrop {
    /** Soft "wallpaper" behind the glass so the translucency reads in screenshots. */
    fun draw(c: Canvas, w: Int, h: Int, dark: Boolean) {
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
            if (dark) intArrayOf(0xFF1B1B2E.toInt(), 0xFF2E2238.toInt(), 0xFF0E1A24.toInt())
            else intArrayOf(0xFFFFF4C2.toInt(), 0xFFFFE07A.toInt(), 0xFFD9EBC8.toInt()),
            null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        // Blurred "flowers / photo" blobs, like content seen through the system blur.
        val blobs = if (dark) listOf(0x996A3FD8.toInt(), 0x993FA7D8.toInt(), 0x99D83F8C.toInt())
        else listOf(0xCCFFC400.toInt(), 0xB3FFE25A.toInt(), 0x9958B368.toInt(), 0xCCFFB000.toInt())
        val rnd = java.util.Random(7)
        val bp = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 9) {
            val cx = rnd.nextFloat() * w; val cy = rnd.nextFloat() * h; val r = (0.12f + rnd.nextFloat() * 0.22f) * w
            val col = blobs[i % blobs.size]
            bp.shader = android.graphics.RadialGradient(cx, cy, r, intArrayOf(col, col and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, bp)
        }
    }
}

object Shots {
    val dir: File by lazy {
        File(System.getProperty("screenshots.dir") ?: "build/screenshots").apply { mkdirs() }
    }

    fun save(name: String, bmp: Bitmap): File {
        val f = File(dir, "$name.png")
        // Keep the repo light: README-sized copies (max 900 px wide).
        val out = if (bmp.width > 900) Bitmap.createScaledBitmap(bmp, 900, bmp.height * 900 / bmp.width, true) else bmp
        FileOutputStream(f).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    /** Places several screenshots side by side (for the README). */
    fun row(bitmaps: List<Bitmap>, gap: Int = 24): Bitmap {
        val w = bitmaps.sumOf { it.width } + gap * (bitmaps.size - 1)
        val h = bitmaps.maxOf { it.height }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        var x = 0f
        for (b in bitmaps) { c.drawBitmap(b, x, (h - b.height).toFloat(), null); x += b.width + gap }
        return out
    }
}
