package com.jboard.keyboard.ui

import android.content.Context
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.dictionary.AutocorrectResult
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayout
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ui.ThemePreviewRenderer
import com.jboard.keyboard.theme.KeyboardModel
import com.jboard.keyboard.theme.KeyboardTheme
import com.jboard.keyboard.theme.ThemeCatalog
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.theme.ThemeLibrary
import com.jboard.keyboard.theme.ThemeMode
import com.jboard.keyboard.view.JboardKeyboardView
import com.jboard.keyboard.view.SuggestionStripView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h853dp-xxhdpi")
class KeyboardTypeTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store get() = context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)

    @Before fun clean() { store.edit().clear().commit() }
    @After fun off() { store.edit().clear().commit() }

    private fun managed() = store.all.filterKeys { it in ThemeLibrary.MANAGED }

    // ---------------------------------------------------------------- catalog

    @Test fun catalogIsCompleteAndSettingsAreManaged() {
        val all = ThemeCatalog.all(context)
        assertEquals(listOf("jboard", "classic", "rounded"), all.map { it.id })
        for (t in all.drop(1)) {
            assertNotNull(t.id, t.model)
            assertEquals("${t.id} must set every managed setting", ThemeLibrary.MANAGED.keys, t.settings.keys)
            for (dark in listOf(false, true)) {
                val c = t.colors(dark)
                assertEquals(dark, c.isDark)
                assertTrue("${t.id} text contrast", contrast(c.textPrimary, c.keyBackground) >= 7.0)
                assertTrue("${t.id} function contrast", contrast(c.modifierText, c.modifierKeyBackground) >= 7.0)
            }
        }
    }

    @Test fun brokenCatalogIsRejected() {
        assertThrows(Exception::class.java) { ThemeCatalog.parse("""{"types":[{"id":"x","name":"X","model":"nope"}]}""") }
        assertThrows(Exception::class.java) { ThemeCatalog.parse("""{"types":[{"id":"x","name":"X","model":"classic"}]}""") }
    }

    @Test fun everyModelIconAndFontShips() {
        for (m in listOf(KeyboardModel.CLASSIC, KeyboardModel.ROUNDED)) {
            val icons = m.tools.map { it.first } + listOf("shift", "shift_on", "shift_caps", "backspace", "globe", "return", "emoji")
            for (i in icons) assertTrue("${m.icon(i)} missing", context.resources.getIdentifier(m.icon(i), "drawable", context.packageName) != 0)
            m.fonts?.let { for (f in listOf(it.first, it.second)) context.assets.open(f).use { s -> assertTrue(s.available() > 10_000) } }
        }
        context.assets.open("themes/fonts/OFL.txt").close()
    }

    // ---------------------------------------------------------------- apply / restore

    @Test fun themeBLooksTheSameAfterThemeAAndJboardGetsItsSettingsBack() {
        store.edit().putBoolean("show_number_row", true).putFloat("keyboard_height_factor", 1.2f)
            .putInt("top_corner_radius_dp", 30).putString("key_font", "system").commit()
        val mine = managed()
        ThemeLibrary.applyType(context, "rounded")
        val alone = managed()
        ThemeLibrary.applyType(context, "classic")
        ThemeLibrary.applyType(context, "rounded")
        assertEquals(alone, managed())
        assertEquals("rounded", ThemeLibrary.activeId(context))
        ThemeLibrary.applyType(context, "jboard")
        assertEquals(mine, managed())
        assertNull(ThemeLibrary.active(context))
        assertTrue(ThemeLibrary.KEY_BASE !in store.all && ThemeLibrary.KEY_THEME !in store.all)
    }

    @Test fun undoRestoresEverythingIncludingEditsMadeUnderATheme() {
        ThemeLibrary.applyType(context, "classic")
        store.edit().putBoolean("show_comma_key", false).commit()
        val before = store.all.toMap()
        val undo = ThemeLibrary.applyType(context, "rounded")!!
        ThemeLibrary.undo(context, undo)
        assertEquals(before, store.all.toMap())
        val again = ThemeLibrary.applyType(context, "classic")!!
        ThemeLibrary.undo(context, again)
        assertEquals(before, store.all.toMap())
    }

    @Test fun unknownThemeIdFallsBackToJboard() {
        store.edit().putString("keyboard_theme", "gone").commit()
        assertEquals("jboard", ThemeLibrary.activeId(context))
        assertNull(ThemeLibrary.applyType(context, "gone"))
        assertEquals(ThemeColors.Light, KeyboardTheme(context).resolveBase(ThemeMode.LIGHT))
    }

    // ---------------------------------------------------------------- geometry, against the measured phone

    private fun layout(m: KeyboardModel, mode: KeyboardMode = KeyboardMode.LOWERCASE, lang: LanguageLayout = LanguageLayout.VIETNAMESE): KeyboardLayout {
        val l = KeyboardLayoutFactory.createLayout(lang, mode, showNumberRow = m === KeyboardModel.CLASSIC,
            showCommaKey = true, showPeriodKey = true, globeInRow = true, numberHints = m === KeyboardModel.ROUNDED, model = m)
        l.barHeightDp = 0f
        l.measure(1080f, m.keysHeightDp(l.rows.size) * S20, S20)
        return l
    }
    private fun KeyboardLayout.key(label: String) = rows.flatten().first { it.label == label }.bounds
    private fun near(what: String, want: Float, got: Float) = assertEquals(what, want, got, 2.5f)

    @Test fun classicKeysSitWhereTheyWereMeasured() {
        val l = layout(KeyboardModel.CLASSIC)
        assertEquals(750f, KeyboardModel.CLASSIC.keysHeightDp(5) * S20, 1f)
        near("1 left", 22f, l.key("1").left); near("1 top", 23f, l.key("1").top); near("1 height", 96f, l.key("1").height())
        near("q width", 91f, l.key("q").width()); near("w left", 127f, l.key("w").left); near("p right", 1058f, l.key("p").right)
        val last = l.rows.last()
        assertEquals(listOf(KeyType.SWITCH_NUMERIC, KeyType.GLOBE, KeyType.CHARACTER, KeyType.SPACE, KeyType.CHARACTER, KeyType.RETURN), last.map { it.keyType })
        near("!#1", 130f, last[0].bounds.width()); near("space", 419f, last[3].bounds.width()); near("enter", 143f, last[5].bounds.width())
        near("shift", 127f, l.rows[3].first().bounds.width()); near("z left", 180f, l.key("z").left)
    }

    @Test fun roundedKeysSitWhereTheyWereMeasured() {
        val l = layout(KeyboardModel.ROUNDED)
        assertEquals(593f, KeyboardModel.ROUNDED.keysHeightDp(4) * S20, 1f)
        near("q left", 13.5f, l.key("q").left); near("q top", 23f, l.key("q").top); near("q width", 92f, l.key("q").width())
        val last = l.rows.last()
        assertEquals(listOf("?123", ","), last.take(2).map { it.label })
        assertEquals(KeyType.GLOBE, last[2].keyType)
        near("?123", 146f, last[0].bounds.width()); near("enter", 146f, last.last().bounds.width()); near("row", 118f, last[0].bounds.height())
    }

    @Test fun symbolPagesAndRowsNeverOverlap() {
        for (m in listOf(KeyboardModel.CLASSIC, KeyboardModel.ROUNDED)) for (lang in LanguageLayout.entries) for (mode in KeyboardMode.entries) {
            val l = layout(m, mode, lang)
            for (row in l.rows) for ((a, b) in row.zipWithNext()) if (row.none { it.keyType == KeyType.DELETE && it.bounds.height() > l.rowHeight * 1.5f })
                assertTrue("${m.id} $lang $mode ${a.label}/${b.label}", a.bounds.isEmpty || b.bounds.isEmpty || a.bounds.right <= b.bounds.left + 0.5f)
        }
        val one = layout(KeyboardModel.CLASSIC, KeyboardMode.NUMERIC).rows.flatten().map { it.label }
        assertTrue(one.containsAll(listOf("1/2", "₫", "÷", "ABC")))
        val two = layout(KeyboardModel.ROUNDED, KeyboardMode.SYMBOL).rows.flatten().map { it.label }
        assertTrue(two.containsAll(listOf("?123", "¢", "$", "√", "<", ">")))
        assertTrue(layout(KeyboardModel.ROUNDED, KeyboardMode.NUMERIC).rows.last().any { it.label == "numpad" })
    }

    // ---------------------------------------------------------------- the bar above

    private fun strip(m: KeyboardModel) = SuggestionStripView(context).apply {
        model = m
        val d = resources.displayMetrics.density
        measure(View.MeasureSpec.makeMeasureSpec((384 * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((m.stripDp * d).toInt(), View.MeasureSpec.EXACTLY))
        layout(0, 0, measuredWidth, measuredHeight)
    }
    private fun tap(v: View, x: Float, y: Float) {
        for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) MotionEvent.obtain(0, 0, a, x, y, 0).let { v.dispatchTouchEvent(it); it.recycle() }
    }
    private val words = AutocorrectResult("chào", "ch", "cho", isExactMatch = false, rawTypedWord = "ch")

    @Test fun barShowsToolsThenWordsAndTheChevronGoesBack() {
        val s = strip(KeyboardModel.CLASSIC)
        val taps = mutableListOf<String>()
        s.onSlotTapped = { taps += it }
        assertEquals(KeyboardModel.CLASSIC.tools.map { it.first }, s.modelToolsForTest())
        for (i in 0..4) s.modelToolRectForTest(i).let { tap(s, it.centerX(), it.centerY()) }
        assertEquals(KeyboardModel.CLASSIC.tools.map { it.first }, taps)
        s.setSuggestions(words)
        assertEquals(listOf("show_tools", "tools"), s.modelToolsForTest())
        s.modelToolRectForTest(0).let { tap(s, it.centerX(), it.centerY()) }
        assertEquals(5, s.modelToolsForTest().size)
        s.setSuggestions(words.copy(rawTypedWord = "cha"))
        assertEquals("new words come back", 2, s.modelToolsForTest().size)
        s.model = null
        assertTrue(s.modelToolsForTest().isEmpty())
    }

    // ---------------------------------------------------------------- store screen

    @Test fun previewsUseEachThemesOwnColours() {
        for (t in ThemeCatalog.all(context)) for (dark in listOf(false, true)) {
            val b = ThemePreviewRenderer.render(context, t, null, dark)
            if (t.model != null) assertEquals("${t.id} $dark", t.colors(dark).keyboardBackground, b.getPixel(2, b.height - 3))
            java.io.File("build/reports/screenshots").apply { mkdirs() }.resolve("theme_${t.id}_${if (dark) "dark" else "light"}.png")
                .outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun theUsersNumberRowAndHeightStay() {
        for (on in listOf(true, false)) {
            store.edit().clear().putBoolean("show_number_row", on).putFloat("keyboard_height_factor", 1.15f).putBoolean("long_press_numbers", on).commit()
            for (id in listOf("classic", "rounded", "jboard")) {
                ThemeLibrary.applyType(context, id)
                val p = KeyboardPreferences(context)
                assertEquals(id, on, p.showNumberRow)
                assertEquals(on, store.getBoolean("long_press_numbers", !on))
                assertEquals(1.15f, store.getFloat("keyboard_height_factor", 0f))
            }
        }
    }

    @Test fun classicWithoutANumberRowStillHasEveryDigitAndSign() {
        fun page(mode: KeyboardMode, row: Boolean) = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, mode, showNumberRow = row,
            showCommaKey = true, showPeriodKey = true, globeInRow = true, model = KeyboardModel.CLASSIC).rows
        val full = (page(KeyboardMode.NUMERIC, true) + page(KeyboardMode.SYMBOL, true)).flatten().map { it.label }.toSet()
        val short = page(KeyboardMode.NUMERIC, false) to page(KeyboardMode.SYMBOL, false)
        assertEquals(4, short.first.size); assertEquals(4, short.second.size)
        assertTrue(short.first.flatten().map { it.label }.containsAll(('0'..'9').map { it.toString() }))
        val lost = full - (short.first + short.second).flatten().map { it.label }.toSet()
        assertTrue("lost without the number row: $lost", lost.none { it in "+×÷=/_<>[]!@#%^&*()-'\":;,?`~\\|{}" })
    }

    @Test fun theOldNamesMoveOverAndGiveSettingsBack() {
        store.edit().putString("keyboard_theme", "samsung").putString("keyboard_theme_base", """{"show_number_row":false,"keyboard_height_factor":1.1,"side_padding_dp":4,"blue_accents":true}""")
            .putBoolean("show_number_row", true).putBoolean("symbol_hints", false).putFloat("keyboard_height_factor", 1f).putBoolean("appearance_custom", false)
            .putInt("side_padding_dp", 0).putBoolean("show_comma_key", true).commit()
        KeyboardPreferences(context)
        assertEquals("classic", ThemeLibrary.activeId(context))
        assertEquals(false, store.getBoolean("show_number_row", true))
        assertEquals(1.1f, store.getFloat("keyboard_height_factor", 0f), 0.001f)
        assertEquals(true, store.getBoolean("blue_accents", false))
        assertTrue("symbol_hints" !in store.all && "appearance_custom" !in store.all)
        store.edit().putBoolean("show_number_row", true).commit()
        KeyboardPreferences(context)
        assertEquals("only once", true, store.getBoolean("show_number_row", false))
        ThemeLibrary.applyType(context, "jboard")
        assertEquals(4, store.getInt("side_padding_dp", -1))
        assertTrue("show_comma_key" !in store.all)
    }

    private fun contrast(a: Int, b: Int): Double {
        fun lum(c: Int) = Color.luminance(c).toDouble()
        val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    private companion object { const val S20 = 2.8125f }
}
