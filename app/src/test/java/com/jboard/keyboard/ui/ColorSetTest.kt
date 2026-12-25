package com.jboard.keyboard.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ShareSetup
import com.jboard.keyboard.settings.ui.SettingsDialogs
import com.jboard.keyboard.settings.ui.ThemePreviewRenderer
import com.jboard.keyboard.settings.ui.ThemesSheet
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.AppearanceStore
import com.jboard.keyboard.theme.ColorSet
import com.jboard.keyboard.theme.ColorSet.Companion.contrast
import com.jboard.keyboard.theme.ColorSet.Companion.opaque
import com.jboard.keyboard.theme.ColorSets
import com.jboard.keyboard.theme.Fill
import com.jboard.keyboard.theme.KeyboardTheme
import com.jboard.keyboard.theme.ColorMath
import com.jboard.keyboard.theme.PanelArt
import com.jboard.keyboard.theme.PanelArtPainter
import com.jboard.keyboard.theme.ThemeCatalog
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.theme.ThemeFile
import com.jboard.keyboard.theme.ThemeLibrary
import com.jboard.keyboard.theme.ThemeMode
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Not 34: AppLanguageTest opens the real Settings screen in that sandbox without a Compose rule, and a rule
// that starts there later never gets idle. With both in one JVM (as in CI) every test here timed out.
@Config(sdk = [35], qualifiers = "w384dp-h853dp-xxhdpi")
class ColorSetTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store get() = context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)

    @Before fun clean() { store.edit().clear().commit() }
    @After fun off() { store.edit().clear().commit() }

    private fun mine(id: String = "my_1", name: String = "Test") = ColorSet.fromOneColor(id, name, 0xFF00AA66.toInt(), gradient = true)

    // ---------------------------------------------------------------- the sets in the app

    @Test fun everyBuiltInSetCanBeRead() {
        val all = ColorSets.builtIn(context)
        assertEquals(44, all.size)
        assertEquals("every drawing is used once", PanelArt.Kind.entries.toSet(), all.mapNotNull { it.art }.toSet())
        assertEquals(PanelArt.Kind.entries.size, all.count { it.art != null })
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertTrue(all.count { it.isGradient } >= 10 && all.count { !it.isGradient } >= 10)
        val bad = mutableListOf<String>()
        for (s in all) {
            assertEquals("${s.id} names", setOf("vi", "ko"), s.names.keys)
            assertFalse(s.isCustom)
            for (dark in listOf(false, true)) check(s, dark, bad)
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    /** Letters against the key at every corner of the gradients, not only on average. */
    private fun check(s: ColorSet, dark: Boolean, bad: MutableList<String>) {
        val c = s.colors(dark); val l = s.look(dark)
        fun need(what: String, min: Double, text: Int, fills: List<Int>) {
            val worst = fills.minOf { contrast(text, it) }
            if (worst < min) bad += "${s.id} ${if (dark) "dark" else "light"} $what %.2f < $min".format(worst)
        }
        // Also right on a line of the drawing, where it is strongest.
        val papers = l.background.colors.flatMap { p ->
            val a = c.art ?: return@flatMap listOf(p)
            val lit = ColorMath.mix(p, a.lines.colors.first(), PanelArt.GLOW)
            listOf(p) + a.lines.colors.map { ColorMath.mix(lit, it, a.strength) }
        }
        val keys = papers.flatMap { p -> l.keys.colors.map { opaque(it, p) } }
        val fn = c.functionFill?.colors ?: listOf(c.modifierKeyBackground)
        need("letters", 4.5, c.textPrimary, keys)
        need("function keys", 4.5, c.modifierText, papers.flatMap { p -> fn.map { opaque(it, p) } })
        need("suggestions", 4.5, c.suggestionStripText, papers)
        need("return", 3.0, c.returnKeyText, papers.flatMap { p -> (c.actionFill?.colors ?: listOf(c.returnKeyBlue)).map { opaque(it, p) } })
        need("popup", 4.5, c.textPrimary, listOf(c.popupBackground))
    }

    @Test fun aSetFromAnyOneColourCanBeRead() {
        val bad = mutableListOf<String>()
        for (h in 0 until 360 step 20) for ((sat, v) in listOf(0f to 1f, 0f to 0f, 0.3f to 1f, 1f to 1f, 1f to 0.4f)) for (g in listOf(false, true)) {
            val s = ColorSet.fromOneColor("my_$h-$sat-$v-$g", "x", Color.HSVToColor(floatArrayOf(h.toFloat(), sat, v)), g)
            assertEquals(g, s.isGradient)
            for (dark in listOf(false, true)) check(s, dark, bad)
        }
        assertTrue(bad.take(20).joinToString("\n"), bad.isEmpty())
    }

    @Test fun previewsOfEverySet() {
        val types = ThemeCatalog.all(context)
        for (dark in listOf(false, true)) {
            val sets = ColorSets.builtIn(context)
            val w = 384; val h = 250
            val sheet = Bitmap.createBitmap(w * 4, h * ((sets.size + 3) / 4), Bitmap.Config.ARGB_8888)
            val c = Canvas(sheet)
            for ((i, s) in sets.withIndex()) {
                val b = ThemePreviewRenderer.render(context, types[i % 3], s, dark, numberRow = false)
                val x = i % 4 * w; val y = i / 4 * h
                c.drawBitmap(b, null, android.graphics.Rect(x + 4, y + 4, x + w - 4, y + 4 + (w - 8) * b.height / b.width), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                b.recycle()
            }
            java.io.File("build/reports/screenshots").apply { mkdirs() }.resolve("color_sets_${if (dark) "dark" else "light"}.png")
                .outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    // ---------------------------------------------------------------- model

    @Test fun jsonKeepsEverything() {
        val s = mine().copy(corners = 12, shadow = false, gloss = true, spread = true, transparency = 0.35f).let {
            it.with(true, it.dark.copy(keys = Fill(listOf(0x40FF0000, 0x4000FF00, 0x400000FF), 135), functionKeys = Fill.of(0xFF111111.toInt()),
                action = Fill.of(0xFFFF0000.toInt(), 0xFF00FF00.toInt()), functionText = 0xFFABCDEF.toInt(), hint = 0x80FFFFFF.toInt(), barText = 0xFF010203.toInt(), popup = 0xFF333333.toInt(), trail = 0x55667788))
        }
        assertEquals(s, ColorSet.fromJson(JSONObject(s.toJson().toString())))
    }

    @Test fun aDrawingIsKeptAndAnUnknownOneIsLeftOut() {
        val s = mine().copy(art = PanelArt.Kind.LOTUS).let { it.with(false, it.light.copy(lines = Fill.of(Color.RED, Color.BLUE))) }
        assertEquals(s, ColorSet.fromJson(JSONObject(s.toJson().toString())))
        assertEquals("without its own colours it follows the accent", listOf(s.dark.accent), s.colors(true).art!!.lines.colors)
        assertEquals(s.copy(art = null), ColorSet.fromJson(s.toJson().put("art", "from_a_newer_version")))
    }

    @Test fun everyDrawingStartsInTheUpperRightAndFadesOut() {
        for (kind in PanelArt.Kind.entries) {
            val b = Bitmap.createBitmap(1152, 870, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
            PanelArtPainter().draw(Canvas(b), b.width, b.height, 3f, PanelArt(kind, Fill.of(Color.WHITE)))
            fun light(x0: Int, y0: Int): Int { var n = 0; for (x in x0 until x0 + 300 step 2) for (y in y0 until y0 + 300 step 2) n += Color.red(b.getPixel(x, y)); return n }
            val corner = light(852, 0); val far = light(0, 570)
            assertTrue("$kind corner $corner, far $far", corner > 0 && corner > far * 3)
            b.recycle()
        }
    }

    @Test fun badSetsAreSkippedAndGoodOnesStay() {
        assertThrows(Exception::class.java) { ColorSet.fromJson(JSONObject("""{"id":"my_x","name":"x"}""")) }
        assertThrows(Exception::class.java) { ColorSet.fromJson(mine().toJson().apply { getJSONObject("light").getJSONObject("bg").put("c", org.json.JSONArray()) }) }
        store.edit().putString("color_sets", "[{\"id\":\"my_0\"},${mine().toJson()},7]").putString("color_set", "my_0").commit()
        assertEquals(listOf("my_1"), ColorSets.mine(context).map { it.id })
        assertNull(ColorSets.active(context))
        store.edit().putString("color_sets", "broken").commit()
        assertTrue(ColorSets.mine(context).isEmpty())
    }

    @Test fun gradientsRunTheWayTheyPoint() {
        val f = Fill.of(Color.BLACK, Color.WHITE)
        fun lum(c: Int) = Color.red(c)
        assertTrue(lum(f.at(0.5f, 0f)) < 5 && lum(f.at(0.5f, 1f)) > 250)
        f.copy(angle = 90).let { assertTrue(lum(it.at(0f, 0.5f)) < 5 && lum(it.at(1f, 0.5f)) > 250 && lum(it.at(0.5f, 0f)) in 120..135) }
        f.copy(angle = 45).let { assertTrue(lum(it.at(0f, 0f)) < 5 && lum(it.at(1f, 1f)) > 250) }
        f.copy(angle = 135).let { assertTrue(lum(it.at(0f, 1f)) < 5 && lum(it.at(1f, 0f)) > 250) }
    }

    // ---------------------------------------------------------------- on the keyboard

    @Test fun everySetWorksOnEveryTypeAndOnlyChangesColours() {
        val plain = store.all.toMap()
        for (type in listOf("jboard", "classic", "rounded")) {
            ThemeLibrary.applyType(context, type)
            val settings = store.all.filterKeys { it !in setOf("color_set", "background_hidden") }
            for (s in ColorSets.builtIn(context)) {
                ThemeLibrary.applyColors(context, s.id)
                assertEquals(settings, store.all.filterKeys { it !in setOf("color_set", "background_hidden") })
                assertEquals(type, ThemeLibrary.activeId(context))
                assertEquals(s.colors(false), KeyboardTheme(context).resolveTheme(ThemeMode.LIGHT))
                assertEquals(s.colors(true), KeyboardTheme(context).resolveTheme(ThemeMode.DARK))
            }
            ThemeLibrary.applyColors(context, null)
        }
        ThemeLibrary.applyType(context, "jboard")
        assertEquals(plain, store.all.filterKeys { it != "background_hidden" })
        assertFalse(store.getBoolean("background_hidden", true))
    }

    @Test fun tintsAndGlassDoNotLeakIntoASet() {
        AppearanceStore(context).save(AppearanceConfig(customEnabled = true, keyTint = Color.RED, glassTint = Color.RED, colorsLight = mapOf("keyBackground" to Color.GREEN)))
        val stock = KeyboardTheme(context).resolveTheme(ThemeMode.LIGHT)
        ThemeLibrary.applyColors(context, "ocean")
        val t = KeyboardTheme(context)
        assertEquals(ColorSets.find(context, "ocean")!!.colors(false), t.resolveTheme(ThemeMode.LIGHT))
        assertFalse(t.appearance().glassBackground)
        ThemeLibrary.applyColors(context, null)
        assertEquals("the user's own look comes back", stock, KeyboardTheme(context).resolveTheme(ThemeMode.LIGHT))
    }

    @Test fun keysAndPanelAreReallyDrawnAsGradients() {
        val set = mine().let { it.copy(light = it.light.copy(background = Fill.of(Color.RED, Color.BLUE), keys = Fill(listOf(Color.WHITE, Color.YELLOW), 0))) }
        for (t in ThemeCatalog.all(context)) {
            val b = ThemePreviewRenderer.render(context, t, set, false)
            val top = b.getPixel(1, 4); val bottom = b.getPixel(1, b.height - 4)
            assertTrue("${t.id} panel top", Color.red(top) > 200 && Color.blue(top) < 60)
            assertTrue("${t.id} panel bottom", Color.blue(bottom) > 200 && Color.red(bottom) < 60)
            // Down the middle of Q's left side: white at its top, yellow at its bottom.
            val x = (if (t.model == null) 8 else 12) * 3
            val key = (0 until b.height / 2).map { b.getPixel(x, it) }.filter { Color.red(it) > 245 && Color.green(it) > 245 }
            assertTrue("${t.id} key", key.isNotEmpty() && Color.blue(key.first()) > 180 && key.any { Color.blue(it) < 60 })
            b.recycle()
        }
    }

    @Test fun theStockLookIsUntouched() {
        for (c in listOf(ThemeColors.Light, ThemeColors.Dark)) {
            assertFalse(c.themed || c.actionAlways || c.spreadKeys)
            assertNull(c.keyFill ?: c.backgroundFill ?: c.functionFill ?: c.actionFill)
            assertEquals(c, c.forPanels())
        }
    }

    // ---------------------------------------------------------------- own sets

    @Test fun deletingTheSetInUseGoesBackToDefault() {
        assertTrue(ColorSets.save(context, mine()))
        ThemeLibrary.applyColors(context, "my_1")
        assertNotNull(ColorSets.active(context))
        ColorSets.delete(context, "my_1")
        assertNull(ColorSets.active(context))
        assertTrue(ColorSets.mine(context).isEmpty())
    }

    @Test fun thereIsALimit() {
        repeat(ColorSets.MAX_MINE) { assertTrue(ColorSets.save(context, mine("my_$it"))) }
        assertFalse(ColorSets.save(context, mine("my_more")))
        assertTrue("replacing still works", ColorSets.save(context, mine("my_3", "Again")))
        assertEquals(ColorSets.MAX_MINE, ColorSets.mine(context).size)
    }

    @Test fun aShareLinkBringsTheSetAndKeepsTheReceiversOwn() {
        ColorSets.save(context, mine("my_1", "Sent")); ColorSets.save(context, mine("my_2", "Private"))
        ThemeLibrary.applyType(context, "rounded"); ThemeLibrary.applyColors(context, "my_1")
        val link = ShareSetup.exportLink(context)
        assertFalse(ShareSetup.exportJson(context).toString().contains("Private"))

        store.edit().clear().commit()
        ColorSets.save(context, mine("my_1", "Mine already"))
        val before = ShareSetup.apply(context, ShareSetup.parse(ShareSetup.findCode(link)!!)!!)
        assertEquals("rounded", ThemeLibrary.activeId(context))
        assertEquals("Sent", ColorSets.active(context)!!.name)
        assertNotEquals("my_1", ColorSets.active(context)!!.id)
        assertEquals("Mine already", ColorSets.find(context, "my_1")!!.name)
        ShareSetup.apply(context, before)
        assertEquals("jboard", ThemeLibrary.activeId(context))
        assertNull(ColorSets.active(context))
        assertEquals("Mine already", ColorSets.find(context, "my_1")!!.name)
    }

    @Test fun aThemeFileCarriesTypeAndColours() {
        ColorSets.save(context, mine()); ThemeLibrary.applyType(context, "classic"); ThemeLibrary.applyColors(context, "my_1")
        val json = ThemeFile.export(context, AppearanceConfig(), "SYSTEM", false)
        store.edit().clear().commit()
        ThemeFile.import(json, AppearanceConfig())!!.applyTheme(context)
        assertEquals("classic", ThemeLibrary.activeId(context))
        assertEquals(mine(), ColorSets.active(context))
        ThemeFile.import(ThemeFile.export(AppearanceConfig(), "SYSTEM", false), AppearanceConfig())!!.applyTheme(context)
        assertFalse("an older file shows its own look", ThemeLibrary.isThemed(context))
    }

    // ---------------------------------------------------------------- screens

    private fun open(): KeyboardPreferences {
        val prefs = KeyboardPreferences(context)
        compose.setContent { ThemesSheet(prefs, SettingsDialogs(sheet = {}, alert = {}), onApplied = {}, onDone = {}) }
        return prefs
    }
    private fun tap(tag: String) { compose.onNodeWithTag(tag).performScrollTo().performClick(); compose.waitForIdle() }
    private fun shot(name: String) {
        val b = compose.onNodeWithTag(if (name.startsWith("editor")) "color_set_editor" else "themes_sheet").captureToBitmap()
        java.io.File("build/reports/screenshots").apply { mkdirs() }.resolve("ui_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.captureToBitmap(): Bitmap {
        val n = fetchSemanticsNode()
        val root = (n.root as androidx.compose.ui.platform.ViewRootForTest).view
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    @Test fun oneTapAppliesAndUndoGoesBack() {
        open()
        shot("themes")
        tap("color_set_ocean")
        assertEquals("ocean", ColorSets.active(context)?.id)
        tap("keyboard_type_rounded")
        assertEquals("rounded" to "ocean", ThemeLibrary.activeId(context) to ColorSets.active(context)?.id)
        compose.onNodeWithText("Undo").performClick(); compose.waitForIdle()
        assertEquals("jboard" to "ocean", ThemeLibrary.activeId(context) to ColorSets.active(context)?.id)
        compose.onNodeWithText("Gradient").performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Snow").assertCountIs0()
        tap("color_set_sunset")
        shot("themes_gradient")
        assertEquals("sunset", ColorSets.active(context)?.id)
    }
    private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountIs0() = assertEquals(0, fetchSemanticsNodes().size)

    @Test fun customizingABuiltInSetMakesACopy() {
        open()
        tap("color_set_ocean")
        compose.onNodeWithText("Customize").performScrollTo().performClick(); compose.waitForIdle()
        val copy = ColorSets.active(context)!!
        assertTrue(copy.isCustom)
        assertEquals(ColorSets.find(context, "ocean")!!.light, copy.light)
        // Background: gradient, second colour, direction.
        tap("editor_page_1")
        compose.onNodeWithText("Gradient").performClick(); compose.waitForIdle()
        assertTrue(ColorSets.active(context)!!.light.background.isGradient)
        tap("swatch_FF8B6CF6"); tap("angle_90")
        shot("editor_background")
        val bg = ColorSets.active(context)!!.light.background
        assertEquals(0xFF8B6CF6.toInt() to 90, bg.colors[1] to bg.angle)
        assertEquals("dark side untouched", copy.dark, ColorSets.active(context)!!.dark)
        // Enter: automatic until picked, and back.
        tap("editor_page_4"); assertNull(ColorSets.active(context)!!.light.action)
        compose.onNodeWithText("Solid").performClick(); compose.waitForIdle()
        assertNotNull(ColorSets.active(context)!!.light.action)
        compose.onNodeWithText("Auto").performClick(); compose.waitForIdle()
        assertNull(ColorSets.active(context)!!.light.action)
        tap("editor_page_5"); shot("editor_text")
        tap("editor_page_6"); shot("editor_effects")
        compose.onNodeWithText("Copy to Dark").performScrollTo().performClick(); compose.waitForIdle()
        assertEquals(ColorSets.active(context)!!.light, ColorSets.active(context)!!.dark)
        compose.onNodeWithText("Done").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("themes_sheet").assertExists()
        assertEquals(1, ColorSets.mine(context).size)
        // Undo takes the whole edit back.
        compose.onNodeWithText("Undo").performClick(); compose.waitForIdle()
        assertEquals("ocean", ColorSets.active(context)?.id)
        assertTrue(ColorSets.mine(context).isEmpty())
    }

    @Test fun aNewSetFromOneColourThenRenameAndDelete() {
        open()
        compose.onNodeWithText("Mine").performClick(); compose.waitForIdle()
        tap("color_set_new")
        tap("swatch_FFFF9500")
        shot("editor_one_colour")
        assertEquals(ColorSet.fromOneColor("", "", 0xFFFF9500.toInt(), false).light, ColorSets.active(context)!!.light)
        compose.onNodeWithText("Done").performClick(); compose.waitForIdle()
        compose.onNodeWithText("Rename").performScrollTo().performClick(); compose.waitForIdle()
        compose.onNodeWithTag("set_name").performTextReplacement("Cam")
        compose.onNodeWithText("Save").performClick(); compose.waitForIdle()
        assertEquals("Cam", ColorSets.active(context)!!.name)
        compose.onNodeWithText("Delete").performScrollTo().performClick(); compose.waitForIdle()
        assertTrue(ColorSets.mine(context).isEmpty() && ColorSets.active(context) == null)
        compose.onNodeWithText("Undo").performClick(); compose.waitForIdle()
        assertEquals("Cam", ColorSets.active(context)!!.name)
    }

    @Test fun cancelInTheEditorLeavesNothingBehind() {
        open()
        tap("color_set_mint")
        compose.onNodeWithText("Customize").performScrollTo().performClick(); compose.waitForIdle()
        tap("editor_page_0"); tap("swatch_FFFF9500")
        compose.onNodeWithText("Cancel").performClick(); compose.waitForIdle()
        assertEquals("mint", ColorSets.active(context)?.id)
        assertTrue(ColorSets.mine(context).isEmpty())
    }
}
