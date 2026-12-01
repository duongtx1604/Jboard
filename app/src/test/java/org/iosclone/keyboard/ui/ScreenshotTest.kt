package org.iosclone.keyboard.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.clipboard.ClipboardDatabase
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.iosclone.keyboard.dictionary.AutocorrectResult
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayout
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.layout.OneHandedMode
import org.iosclone.keyboard.service.LiquidGlassPanelDrawable
import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.KeyStyle
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.theme.ThemeEngine
import org.iosclone.keyboard.theme.ThemePreset
import org.iosclone.keyboard.view.ClipboardDrawerView
import org.iosclone.keyboard.view.EmojiPickerView
import org.iosclone.keyboard.view.IOSContextMenu
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.Duration

/**
 * Renders the real keyboard views (same drawing code the IME uses) to PNGs in
 * docs/screenshots. The blurry "wallpaper" stands in for app content behind the glass.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class ScreenshotTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val light = ThemeEngine.apply(ThemeColors.Light, AppearanceConfig())
    private val dark = ThemeEngine.apply(ThemeColors.Dark, AppearanceConfig())
    private val widthPx get() = (393 * ctx.resources.displayMetrics.density).toInt()

    private fun layout(mode: KeyboardMode = KeyboardMode.LOWERCASE, multi: Boolean = false, build: KeyboardLayout.() -> Unit = {}) =
        KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, mode, emojiInRow = multi).apply {
            barLeftKey = if (multi) KeyType.GLOBE else KeyType.EMOJI
            spaceTag = if (multi) "EN" else null
            build()
        }

    private fun predictions(s: KeyboardScene) =
        s.strip.setSuggestions(AutocorrectResult("boys", "kids", "girls", true, ""))

    @Test fun keyboardLight() {
        val s = KeyboardScene(ctx, light, layout()); predictions(s); s.layoutAt(widthPx)
        Shots.save("01_keyboard_light", s.render())
    }

    @Test fun keyboardWithGlobeAndShift() {
        val s = KeyboardScene(ctx, light, layout(KeyboardMode.UPPERCASE, multi = true))
        s.strip.setSuggestions(AutocorrectResult("I", "The", "I'm", true, ""))
        s.layoutAt(widthPx)
        Shots.save("02_keyboard_globe_shift", s.render())
    }

    @Test fun accentBar() {
        val s = KeyboardScene(ctx, light, layout()); s.keyboard.preferences.keyPopupsEnabled = false
        s.layoutAt(widthPx)
        val (x, y) = s.keyCenter("e")
        s.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        s.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, 500, MotionEvent.ACTION_MOVE, x - 30 * s.d, y, 0))
        Shots.save("03_accents", s.render())
    }

    @Test fun keyboardDark() {
        val s = KeyboardScene(ctx, dark, layout(multi = true)); predictions(s); s.layoutAt(widthPx)
        Shots.save("04_keyboard_dark", s.render())
    }

    @Test fun trackpad() {
        val s = KeyboardScene(ctx, light, layout()); s.layoutAt(widthPx)
        s.strip.setSuggestions(AutocorrectResult("The", "I", "I'm", true, ""))
        val (x, y) = s.keyCenter("space")
        s.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        s.strip.showLoupe("semantic memory and life", "long learning")
        Shots.save("05_trackpad", s.render())
    }

    @Test fun dictation() {
        val s = KeyboardScene(ctx, light, layout()); s.layoutAt(widthPx)
        s.keyboard.dictationActive = true
        s.strip.setDictationStatus("Listening…")
        Shots.save("06_dictation", s.render())
    }

    /** A full-size panel (emoji / clipboard) in the glass background. */
    private fun panelShot(theme: ThemeColors, view: View): Bitmap {
        val ref = KeyboardScene(ctx, theme, layout()); ref.layoutAt(widthPx)
        val h = ref.panel.measuredHeight
        val d = ctx.resources.displayMetrics.density
        val panel = FrameLayout(ctx).apply {
            background = LiquidGlassPanelDrawable(d).apply { fillColor = theme.keyboardBackground; highlightColor = theme.panelHighlight }
            view.setPadding(0, 0, 0, (20 * d).toInt())
            addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, h))
        }
        val top = (56 * d).toInt()
        val root = FrameLayout(ctx).apply { addView(panel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, h).apply { topMargin = top }) }
        root.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h + top, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, widthPx, h + top)
        // second pass so post{}-based cell sizing settles
        shadowOf(Looper.getMainLooper()).idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h + top, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, widthPx, h + top)
        val bmp = Bitmap.createBitmap(widthPx, h + top, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        Backdrop.draw(c, widthPx, h + top, theme.isDark)
        root.draw(c)
        return bmp
    }

    @Test fun emojiKeyboard() {
        val picker = EmojiPickerView(ctx).apply { applyTheme(light) }
        Shots.save("07_emoji", panelShot(light, picker))
    }

    @Test fun clipboard() {
        ClipboardDatabase(ctx).apply {
            addClip("Meet at 7 at the usual place?")
            val pinned = addClip("https://github.com/qxmcu/ios-keyboard-android")
            setPinned(pinned, true)
            addClip("Order #48213 — arriving Thursday")
            addClip("482913")
            addClip("john.appleseed@example.com")
            addClip("Don't forget the charger 🔌")
        }
        val drawer = ClipboardDrawerView(ctx).apply { bindHelper(ClipboardManagerHelper(ctx)); applyTheme(light) }
        Shots.save("08_clipboard", panelShot(light, drawer))
    }

    @Test fun writingTools() {
        val prefs = org.iosclone.keyboard.settings.KeyboardPreferences(ctx)
        prefs.geminiApiKey = ""
        prefs.writingToolsSetupDeclined = false
        val src = "i has went to the store yesterday and buyed some apple. it were realy good"
        val setup = org.iosclone.keyboard.writingtools.WritingToolsPanelView(ctx).apply { applyTheme(light); open(src) }
        Shots.save("20_writing_tools_setup", panelShot(light, setup))
        prefs.writingToolsSetupDeclined = true
        val menu = org.iosclone.keyboard.writingtools.WritingToolsPanelView(ctx).apply { applyTheme(light); open(src) }
        Shots.save("21_writing_tools", panelShot(light, menu))
        val res = org.iosclone.keyboard.writingtools.WritingToolsPanelView(ctx).apply { applyTheme(light); open(src) }
        res.run(org.iosclone.keyboard.writingtools.WritingToolsPanelView.Tool.PROOFREAD)
        repeat(20) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle() }
        Shots.save("22_writing_tools_result", panelShot(light, res))
        val darkMenu = org.iosclone.keyboard.writingtools.WritingToolsPanelView(ctx).apply { applyTheme(dark); open(src) }
        Shots.save("23_writing_tools_dark", panelShot(dark, darkMenu))
    }

    @Test fun clipboardEmpty() {
        ClipboardDatabase(ctx).clearAll()
        val drawer = ClipboardDrawerView(ctx).apply { bindHelper(ClipboardManagerHelper(ctx)); applyTheme(dark) }
        Shots.save("25_clipboard_empty", panelShot(dark, drawer))
        val lightDrawer = ClipboardDrawerView(ctx).apply { bindHelper(ClipboardManagerHelper(ctx)); applyTheme(light) }
        Shots.save("27_clipboard_empty_light", panelShot(light, lightDrawer))
    }

    @Test fun clipboardDark() {
        ClipboardDatabase(ctx).apply {
            addClip("See you at 8!")
            addClip("+1 (415) 555-0132")
            setPinned(addClip("https://apple.com/ios"), true)
        }
        val drawer = ClipboardDrawerView(ctx).apply { bindHelper(ClipboardManagerHelper(ctx)); applyTheme(dark) }
        Shots.save("24_clipboard_dark", panelShot(dark, drawer))
    }

    @Test fun globeMenu() {
        val s = KeyboardScene(ctx, light, layout(KeyboardMode.UPPERCASE, multi = true)); s.layoutAt(widthPx, extraTopDp = 150f)
        val menu = IOSContextMenu(ctx, light)
            .item("Keyboard Settings…") {}
            .item("English (US)", selected = true) {}
            .item("Spanish (Español)") {}
            .item("Emoji") {}
            .item("Clipboard") {}
            .item("Keyboard Feedback…") {}
            .iconItem("ic_kb_left", false, "") {}
            .iconItem("ic_kb_full", true, "") {}
            .iconItem("ic_kb_right", false, "") {}
            .buildContent()
        val w = (250 * s.d).toInt()
        menu.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        menu.layout(0, 0, w, menu.measuredHeight)
        val globe = s.keyboard.layout!!.globeButtonBounds
        val kbTop = s.panel.top + s.keyboard.top
        Shots.save("09_globe_menu", s.render { c ->
            c.save()
            c.translate(12 * s.d, kbTop + globe.top - menu.measuredHeight - 6 * s.d)
            menu.draw(c)
            c.restore()
        })
    }

    @Test fun customThemes() {
        val ocean = ThemeEngine.apply(ThemeColors.Light, AppearanceConfig(customEnabled = true, preset = ThemePreset.OCEAN))
        val s1 = KeyboardScene(ctx, ocean, layout()); s1.keyboard.appearance = AppearanceConfig(customEnabled = true, preset = ThemePreset.OCEAN)
        predictions(s1); s1.layoutAt(widthPx)
        val sunsetCfg = AppearanceConfig(customEnabled = true, preset = ThemePreset.SUNSET)
        val s2 = KeyboardScene(ctx, ThemeEngine.apply(ThemeColors.Dark, sunsetCfg), layout()); s2.keyboard.appearance = sunsetCfg
        predictions(s2); s2.layoutAt(widthPx)
        Shots.save("10_theme_ocean", s1.render())
        Shots.save("11_theme_sunset_dark", s2.render())
    }

    @Test fun perKeyStyles() {
        // A generated "photo" for the space bar to show custom PNG keys.
        val img = Bitmap.createBitmap(300, 90, Bitmap.Config.ARGB_8888)
        Backdrop.draw(Canvas(img), 300, 90, false)
        val f = File(ctx.filesDir, "space.png"); FileOutputStream(f).use { img.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val cfg = AppearanceConfig(customEnabled = true, preset = ThemePreset.STOCK, perKey = mapOf(
            "space" to KeyStyle(imagePath = f.absolutePath, glass = true),
            "return" to KeyStyle(tint = 0xFF34C759.toInt(), tintStrength = 0.85f),
            "q" to KeyStyle(tint = 0xFFFF2D55.toInt(), tintStrength = 0.6f),
            "w" to KeyStyle(tint = 0xFFFF9500.toInt(), tintStrength = 0.6f),
            "e" to KeyStyle(tint = 0xFFFFCC00.toInt(), tintStrength = 0.6f),
            "r" to KeyStyle(tint = 0xFF34C759.toInt(), tintStrength = 0.6f),
            "t" to KeyStyle(tint = 0xFF5AC8FA.toInt(), tintStrength = 0.6f),
            "y" to KeyStyle(tint = 0xFF007AFF.toInt(), tintStrength = 0.6f),
            "u" to KeyStyle(tint = 0xFFAF52DE.toInt(), tintStrength = 0.6f)
        ))
        val s = KeyboardScene(ctx, ThemeEngine.apply(ThemeColors.Light, cfg), layout()); s.keyboard.appearance = cfg
        predictions(s); s.layoutAt(widthPx)
        Shots.save("12_custom_keys", s.render())
    }

    @Test fun numbersAndOneHanded() {
        val s = KeyboardScene(ctx, light, layout(KeyboardMode.NUMERIC)); s.layoutAt(widthPx)
        Shots.save("13_numbers", s.render())
        val o = KeyboardScene(ctx, light, layout { oneHandedMode = OneHandedMode.LEFT_DOCKED }); predictions(o); o.layoutAt(widthPx)
        Shots.save("14_one_handed", o.render())
    }

    @Test fun solidBackgroundOption() {
        val solid = ThemeEngine.apply(ThemeColors.Light, AppearanceConfig(glassBackground = false))
        val s = KeyboardScene(ctx, solid, layout()); predictions(s); s.layoutAt(widthPx)
        Shots.save("15_solid_background", s.render())
    }

    @Test @Config(qualifiers = "w840dp-h600dp-land-xhdpi")
    fun foldableSplit() {
        val w = (840 * ctx.resources.displayMetrics.density).toInt()
        val s = KeyboardScene(ctx, light, layout { split = true; barShowsLayoutMenu = true }.let {
            KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE, split = true).apply {
                split = true; barShowsLayoutMenu = true; barLeftKey = KeyType.EMOJI; autoNarrow = true
            }
        })
        predictions(s); s.layoutAt(w)
        Shots.save("16_foldable_split", s.render())
    }

    @Test @Config(qualifiers = "w1024dp-h768dp-land-mdpi")
    fun tablet() {
        val w = 1024
        val s = KeyboardScene(ctx, light, layout(multi = true) { barShowsLayoutMenu = true; autoNarrow = true }); predictions(s); s.layoutAt(w)
        Shots.save("17_tablet", s.render())
    }
}
