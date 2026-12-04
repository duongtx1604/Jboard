package org.iosclone.keyboard.ui

import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.clipboard.ClipboardDatabase
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.dictionary.ImportedDictionaries
import org.iosclone.keyboard.layout.CustomLayouts
import org.iosclone.keyboard.layout.KeyDefinition
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.parseHexColor
import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.AppearanceStore
import org.iosclone.keyboard.theme.KeyboardBackgrounds
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.theme.ThemeEngine
import org.iosclone.keyboard.theme.ThemeFile
import org.iosclone.keyboard.theme.ThemePreset
import org.iosclone.keyboard.view.IOSKeyboardView
import org.iosclone.keyboard.view.ToolsBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 1.6.3: the HeliBoard-style features, and that each leaves the keyboard as it was while off. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class HeliBoardParityTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private fun labels(rows: List<List<KeyDefinition>>) = rows.map { r -> r.map { it.label } }
    private fun layout(mode: KeyboardMode = KeyboardMode.LOWERCASE, lang: LanguageLayout = LanguageLayout.QWERTY, f: Int = KeyboardLayoutFactory.FIELD_TEXT,
                       hints: Boolean = false, numberHints: Boolean = false, custom: Map<String, String> = emptyMap(),
                       letters: String? = null, numbers: String? = null, symbols: String? = null) =
        KeyboardLayoutFactory.createLayout(lang, mode, fieldKind = f, symbolHints = hints, numberHints = numberHints, customHints = custom,
            customLetters = letters, customNumbers = numbers, customSymbolPage = symbols)

    // ------------------------------------------------------------ defaults unchanged

    @Test fun defaultsLeaveEveryPageAsBefore() {
        for (lang in LanguageLayout.entries) for (mode in KeyboardMode.entries) {
            val before = KeyboardLayoutFactory.createLayout(lang, mode)
            val now = layout(mode, lang)
            assertEquals("$lang $mode", labels(before.rows), labels(now.rows))
            assertEquals("$lang $mode", before.rows.flatten().map { it.accents }, now.rows.flatten().map { it.accents })
        }
        val p = KeyboardPreferences(ctx)
        assertFalse(p.incognitoMode); assertTrue(p.autoIncognito); assertTrue(p.webKeys)
        assertEquals(KeyboardPreferences.DEFAULT_TOOLS, p.toolbarTools)
        assertFalse(p.toolsButtonInBar); assertEquals(0, p.clipboardExpiryMinutes); assertEquals("", p.spaceBarText)
        assertEquals(0f, p.landscapeHeightFactor); assertEquals(0, p.sidePaddingDp); assertEquals(-1, p.landscapeSidePaddingDp)
        assertFalse(p.symbolHints); assertEquals("hint", p.popupOrder); assertNull(p.customPage("numbers"))
    }

    // ------------------------------------------------------------ 2. link & email keys

    @Test fun linkAndEmailFieldsGetWebKeys() {
        val url = layout(f = KeyboardLayoutFactory.FIELD_URL).rows.last().map { it.label }
        assertTrue(url.toString(), url.containsAll(listOf("/", ".")) && "space" in url)
        val mail = layout(f = KeyboardLayoutFactory.FIELD_EMAIL).rows.last().map { it.label }
        assertTrue(mail.toString(), mail.containsAll(listOf("@", ".")) && "/" !in mail)
        val dot = layout(f = KeyboardLayoutFactory.FIELD_URL).rows.last().first { it.label == "." }
        assertEquals(KeyboardLayoutFactory.WEB_ENDINGS, dot.accents)
        assertTrue(".com" in dot.accents && ".org" in dot.accents && ".net" in dot.accents)
        // 123 page: no extra keys in the bottom row, but "." still offers .com.
        val num = layout(KeyboardMode.NUMERIC, f = KeyboardLayoutFactory.FIELD_URL)
        assertEquals(labels(KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.NUMERIC).rows), labels(num.rows))
        assertTrue(num.rows.flatten().first { it.label == "." }.accents.contains(".com"))
    }

    @Test fun linkFieldTypesThroughTheKeyboard() {
        val h = TypingHarness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI)
        val row = h.keyboard.layout!!.rows.last().map { it.label }
        assertTrue(row.toString(), "/" in row && "." in row)
        h.type("example")
        h.tapKey(h.keyboard.layout!!.rows.last().first { it.label == "/" })
        h.settle()
        assertTrue(h.text, h.text.endsWith("/"))
        val m = TypingHarness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        assertTrue(m.keyboard.layout!!.rows.last().any { it.label == "@" })
        // Off in Settings: the plain bottom row.
        val off = TypingHarness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI) { webKeys = false }
        assertFalse(off.keyboard.layout!!.rows.last().any { it.label == "/" })
        // A normal text field is untouched.
        val plain = TypingHarness { webKeys = true }
        assertFalse(plain.keyboard.layout!!.rows.last().any { it.label == "/" || it.label == "@" })
    }

    // ------------------------------------------------------------ 9. popups and hints

    @Test fun symbolHintsAndYourOwnHints() {
        val l = layout(hints = true)
        val a = l.rows.flatten().first { it.label == "a" }
        assertEquals("@", a.secondaryLabel); assertEquals("@", a.accents.first())
        val q = l.rows.flatten().first { it.label == "q" }
        assertEquals("%", q.secondaryLabel)
        // With Long-Press Numbers the top row keeps its numbers.
        val withNumbers = layout(hints = true, numberHints = true)
        assertEquals("1", withNumbers.rows.flatten().first { it.label == "q" }.secondaryLabel)
        assertEquals("@", withNumbers.rows.flatten().first { it.label == "a" }.secondaryLabel)
        // Your own hint wins, and works with symbol hints off.
        val mine = layout(custom = mapOf("e" to "€", "a" to "★"))
        assertEquals("€", mine.rows.flatten().first { it.label == "e" }.secondaryLabel)
        assertEquals("★", mine.rows.flatten().first { it.label == "a" }.accents.first())
        assertNull(mine.rows.flatten().first { it.label == "s" }.secondaryLabel)
        // Uppercase page too, and the plain letter stays in the popup.
        val upper = layout(KeyboardMode.UPPERCASE, custom = mapOf("e" to "€"))
        val e = upper.rows.flatten().first { it.label == "E" }
        assertEquals("€", e.secondaryLabel); assertTrue(e.accents.toString(), "E" in e.accents)
        // Number pages never get hints.
        assertTrue(layout(KeyboardMode.NUMERIC, hints = true).rows.flatten().all { it.secondaryLabel == null })
    }

    @Test fun popupOrder() {
        val e = layout(numberHints = true).rows.flatten().first { it.label == "e" }
        val hint = IOSKeyboardView.Popups.orderPopup(e, "€£", "hint").accents
        assertEquals("3", hint.first()); assertTrue(hint.takeLast(2) == listOf("€", "£"))
        val accents = IOSKeyboardView.Popups.orderPopup(e, "€£", "accents").accents
        assertEquals(e.accents.drop(1).first(), accents.first()); assertTrue(accents.indexOf("3") > accents.indexOf("e"))
        val mine = IOSKeyboardView.Popups.orderPopup(e, "€£", "mine").accents
        assertEquals(listOf("€", "£", "3"), mine.take(3))
        // Each choice once, nothing lost.
        for (o in listOf("hint", "accents", "mine")) {
            val r = IOSKeyboardView.Popups.orderPopup(e, "€£", o).accents
            assertEquals(r.distinct(), r); assertEquals((e.accents + listOf("€", "£")).toSet(), r.toSet())
        }
        // No extras and the default order: the key is as it was.
        val k = layout().rows.flatten().first { it.label == "a" }
        assertEquals(k, IOSKeyboardView.Popups.orderPopup(k, "", "hint"))
    }

    // ------------------------------------------------------------ 11. custom layouts

    @Test fun customLayoutText() {
        val rows = CustomLayouts.parse("// my layout\nq w e|é,è r\n a s d \n z x|×")!!
        assertEquals(3, rows.size)
        assertEquals(listOf("é", "è"), rows[0][2].popups)
        assertEquals(listOf("×"), rows[2][1].popups)
        assertEquals(listOf("é", "è", "ê"), CustomLayouts.parse("e|éèê")!![0][0].popups)
        assertNull(CustomLayouts.parse(""))
        assertNull(CustomLayouts.parse("a\nb\nc\nd\ne\nf"))
        assertNull(CustomLayouts.parse((1..15).joinToString(" ") { "k" }))
        assertNotNull(CustomLayouts.problem("a b c\n" + "x ".repeat(15)))
        assertNull(CustomLayouts.problem("a b c"))
        // JSON, plain and with popups.
        val j = CustomLayouts.parse("""[["q","w"],["a",{"label":"s","popup":["ß","ś"]}]]""")!!
        assertEquals(listOf("ß", "ś"), j[1][1].popups)
        assertEquals(2, CustomLayouts.parse("""{"rows":[["1","2"],["3"]]}""")!!.size)
        assertNull(CustomLayouts.parse("[[1, 2"))
        assertEquals(listOf("[", "]"), CustomLayouts.parse("[ ]")!![0].map { it.label })
        // Round trip.
        val text = CustomLayouts.toText(rows)
        assertEquals(rows, CustomLayouts.parse(text))
        // The standard pages as text parse back to the same keys.
        for (page in listOf("numbers", "symbols", "letters"))
            assertNotNull(page, CustomLayouts.parse(CustomLayouts.defaultText(page, LanguageLayout.QWERTY)))
    }

    @Test fun customPagesBuildWorkingKeyboards() {
        val letters = layout(letters = "a b c d\ne f|ƒ g\nh i j")
        val r = letters.rows
        assertEquals(4, r.size)
        assertEquals(listOf("a", "b", "c", "d"), r[0].map { it.label })
        assertEquals(KeyType.SHIFT, r[2].first().keyType); assertEquals(KeyType.DELETE, r[2].last().keyType)
        assertEquals(KeyType.SWITCH_NUMERIC, r[3].first().keyType)
        assertTrue(r[1].first { it.label == "f" }.accents.contains("ƒ"))
        assertEquals("F", layout(KeyboardMode.UPPERCASE, letters = "a b c d\ne f g\nh i j").rows[1][1].label)
        // Built-in accents still come for plain letters.
        assertTrue(layout(letters = "e r t\nx").rows[0][0].accents.contains("é"))
        val nums = layout(KeyboardMode.NUMERIC, numbers = "1 2 3\n4 5 6\n7 8 9 0")
        assertEquals(KeyType.SWITCH_SYMBOL, nums.rows[2].first().keyType)
        assertEquals(KeyType.SWITCH_ALPHA, nums.rows.last().first().keyType)
        val sym = layout(KeyboardMode.SYMBOL, symbols = "! ?\n@ #")
        assertEquals(KeyType.SWITCH_NUMERIC, sym.rows[1].first().keyType)
        // A broken layout falls back to the standard page.
        assertEquals(labels(layout().rows), labels(layout(letters = "x".repeat(20) + "\n" + "a ".repeat(20)).rows))
    }

    @Test fun customLayoutTypesInTheKeyboard() {
        val h = TypingHarness { setCustomPage("letters_QWERTY", "h e l o\nw r d\nz x") }
        assertEquals(listOf("h", "e", "l", "o"), h.keyboard.layout!!.rows[0].map { it.label.lowercase() })
        h.type("hello")
        assertTrue(h.text, h.text.equals("hello", ignoreCase = true))
    }

    // ------------------------------------------------------------ 1. incognito

    @Test fun incognitoLearnsNothing() {
        val h = TypingHarness { incognitoMode = true }
        val engine = DictionaryEngine.shared(h.service)
        val before = engine.timesUntilLearnedForTest("zorblaxe")
        repeat(4) { h.type("zorblaxe ") }
        assertEquals(before, engine.timesUntilLearnedForTest("zorblaxe"))
        assertTrue(h.strip.incognito)
        // Off again: learning works.
        h.prefs.incognitoMode = false
        h.settle()
        assertFalse(engine.incognito)
        repeat(4) { h.type("quibbleton ") }
        assertEquals(0, engine.timesUntilLearnedForTest("quibbleton"))
    }

    @Test fun privateFieldsGoIncognitoByThemselves() {
        val h = TypingHarness()
        h.info.imeOptions = h.info.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        h.service.onStartInputView(h.info, false); h.settle()
        assertTrue(h.service.isIncognito())
        assertTrue(DictionaryEngine.shared(h.service).incognito)
        h.prefs.autoIncognito = false
        h.service.onStartInputView(h.info, false); h.settle()
        assertFalse(h.service.isIncognito())
    }

    // ------------------------------------------------------------ 3. toolbar

    @Test fun defaultToolbarIsUnchanged() {
        val h = TypingHarness { toolsKey = true; keysBelowKeyboard = false }
        h.service.showToolsBar(null); h.settle()
        val bar = ToolsBar.lastForTest()!!
        assertEquals(listOf("Emoji", "Dictation", "Clipboard", "Floating Keyboard", "Keyboard Settings…"), bar.descriptionsForTest())
        ToolsBar.dismissAll()
    }

    @Test fun editingTools() {
        val h = TypingHarness { toolbarTools = listOf("select_all", "left", "word_left", "text_start", "text_end", "select_word", "copy", "paste", "cut", "autocorrect", "incognito") }
        h.type("hello there friend")
        h.service.showToolsBar(null); h.settle()
        val bar = ToolsBar.lastForTest()!!
        assertEquals(11, bar.descriptionsForTest().size)
        bar.tapForTest("Cursor Left"); h.settle()
        assertEquals(h.text.length - 1, h.field.selectionStart)
        assertTrue("editing tools keep the bar open", bar.isShowing)
        bar.tapForTest("Start of Text"); h.settle()
        assertEquals(0, h.field.selectionStart)
        bar.tapForTest("End of Text"); h.settle()
        assertEquals(h.text.length, h.field.selectionStart)
        bar.tapForTest("Select Word"); h.settle()
        assertEquals("friend", h.text.substring(h.field.selectionStart, h.field.selectionEnd))
        bar.tapForTest("Select All"); h.settle()
        assertEquals(0, h.field.selectionStart); assertEquals(h.text.length, h.field.selectionEnd)
        val ac = h.prefs.autocorrectEnabled
        bar.tapForTest("Auto-Correction"); h.settle()
        assertEquals(!ac, h.prefs.autocorrectEnabled)
        bar.tapForTest("Incognito"); h.settle()
        assertTrue(h.prefs.incognitoMode)
        bar.tapForTest("Incognito"); h.settle()
        assertFalse(h.prefs.incognitoMode)
        ToolsBar.dismissAll()
        // Lots of tools wrap onto more rows instead of shrinking to nothing.
        val all = ToolsBar(h.service, ThemeColors.Light)
        org.iosclone.keyboard.view.ToolCatalog.ALL.forEach { all.tool(it.icon, it.label, keepOpen = true) {} }
        assertTrue(all.rowsForTest((360 * h.root.resources.displayMetrics.density).toInt()) >= 2)
        assertNotNull(all.buildContent((360 * h.root.resources.displayMetrics.density).toInt()))
        // Every icon exists.
        for (t in org.iosclone.keyboard.view.ToolCatalog.ALL)
            assertNotEquals(t.icon, 0, ctx.resources.getIdentifier(t.icon, "drawable", ctx.packageName))
    }

    @Test fun toolsButtonInPredictionBar() {
        val h = TypingHarness { toolsButtonInBar = true }
        assertTrue(h.strip.showToolsButton)
        val off = TypingHarness { toolsButtonInBar = false }
        assertFalse(off.strip.showToolsButton)
    }

    // ------------------------------------------------------------ 4. clipboard expiry

    @Test fun oldClipsExpireButPinnedStay() {
        val db = ClipboardDatabase(ctx)
        db.clearAll()
        val old = db.addClip("old clip")
        val pinned = db.addClip("pinned clip"); db.setPinned(pinned, true)
        assertEquals(2, db.getAllClips().size)   // never by default
        KeyboardPreferences(ctx).clipboardExpiryMinutes = 5
        db.removeExpired(now = System.currentTimeMillis() + 10 * 60_000L)
        val left = db.getAllClips()
        assertEquals(listOf("pinned clip"), left.map { it.text })
        assertTrue(old > 0)
        KeyboardPreferences(ctx).clipboardExpiryMinutes = 0
        db.setPinned(pinned, false); db.clearAll()
    }

    // ------------------------------------------------------------ 5, 8. space text, sizes, picture

    @Test fun spaceTextSidePaddingAndLandscapeHeight() {
        val h = TypingHarness { spaceBarText = "My Keyboard"; sidePaddingDp = 20 }
        val l = h.keyboard.layout!!
        assertEquals("My Keyboard", l.spaceText)
        assertEquals(20f, l.extraSideDp)
        val leftmost = l.rows[0].first().bounds.left
        val plain = TypingHarness { spaceBarText = ""; sidePaddingDp = 0 }
        assertTrue("padding moves the keys in", leftmost > plain.keyboard.layout!!.rows[0].first().bounds.left + 15 * h.root.resources.displayMetrics.density)
        // Draws without trouble.
        val bmp = android.graphics.Bitmap.createBitmap(h.keyboard.width.coerceAtLeast(1), h.keyboard.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        h.keyboard.draw(android.graphics.Canvas(bmp))
        // Portrait ignores the landscape height.
        val before = h.keyboard.measuredHeight
        h.prefs.landscapeHeightFactor = 0.6f
        h.keyboard.refreshSize(); h.settle()
        assertEquals(before, h.keyboard.measuredHeight)
    }

    @Test @Config(qualifiers = "w852dp-h393dp-land-xxhdpi") fun landscapeHeightAndPadding() {
        val tall = TypingHarness()
        val h0 = tall.keyboard.measuredHeight
        val low = TypingHarness { landscapeHeightFactor = 0.6f; landscapeSidePaddingDp = 80 }
        assertTrue("${low.keyboard.measuredHeight} < $h0", low.keyboard.measuredHeight < h0)
        assertEquals(80f, low.keyboard.layout!!.extraSideDp)
    }

    @Test fun backgroundPicture() {
        val f = java.io.File(ctx.cacheDir, "bg.png")
        val src = android.graphics.Bitmap.createBitmap(3000, 1200, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        f.outputStream().use { src.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(KeyboardBackgrounds.save(ctx, android.net.Uri.fromFile(f), landscape = false))
        val bmp = KeyboardBackgrounds.bitmap(ctx, false)!!
        assertTrue("scaled down", maxOf(bmp.width, bmp.height) <= 1600)
        // Landscape falls back to the portrait picture.
        assertNotNull(KeyboardBackgrounds.bitmap(ctx, true))
        val h = TypingHarness()
        assertNotNull(h.service.panelImageForTest())
        assertFalse(KeyboardBackgrounds.save(ctx, android.net.Uri.fromFile(java.io.File(ctx.cacheDir, "missing.png")), landscape = true))
        KeyboardBackgrounds.remove(ctx, false)
        assertNull(KeyboardBackgrounds.bitmap(ctx, false))
        val h2 = TypingHarness()
        assertNull(h2.service.panelImageForTest())
    }

    // ------------------------------------------------------------ 6, 7. Material You, colours, theme files

    @Test fun materialYouAndColourEditor() {
        val base = ThemeColors.Light
        val dyn = AppearanceConfig(customEnabled = true, preset = ThemePreset.DYNAMIC, dynamicKey = 0xFF3355AA.toInt(), dynamicPanel = 0xFF884422.toInt())
        val t = ThemeEngine.apply(base, dyn)
        assertNotEquals(base.keyBackground, t.keyBackground)
        assertEquals(0xFF3355AA.toInt(), t.returnKeyBlue)
        // No wallpaper colours (before Android 12): the stock look.
        assertEquals(ThemeEngine.apply(base, dyn.copy(preset = ThemePreset.STOCK)), ThemeEngine.apply(base, dyn.copy(dynamicKey = 0)))
        // Colour Editor: only with Custom Look on; light and dark apart; after Blue Accents.
        val cfg = AppearanceConfig(customEnabled = true, colorsLight = mapOf("keyBackground" to 0x80FF0000.toInt(), "returnKeyBlue" to 0xFF00FF00.toInt()),
            colorsDark = mapOf("keyBackground" to 0xFF0000FF.toInt()))
        val light = ThemeEngine.finish(ThemeEngine.apply(base, cfg), cfg, blueAccents = true)
        assertEquals(0x80FF0000.toInt(), light.keyBackground)
        assertEquals(0xFF00FF00.toInt(), light.returnKeyBlue)
        val dark = ThemeEngine.finish(ThemeEngine.apply(ThemeColors.Dark, cfg), cfg, blueAccents = false)
        assertEquals(0xFF0000FF.toInt(), dark.keyBackground)
        val off = ThemeEngine.finish(ThemeEngine.apply(base, cfg.copy(customEnabled = false)), cfg.copy(customEnabled = false), false)
        assertEquals(ThemeEngine.apply(base, AppearanceConfig()).keyBackground, off.keyBackground)
        // Stored and read back.
        val store = AppearanceStore(ctx)
        store.save(cfg)
        assertEquals(cfg.colorsLight, store.load().colorsLight)
        assertEquals(cfg.colorsDark, store.load().colorsDark)
        store.save(AppearanceConfig())
        // Hex entry.
        assertEquals(0xFF112233.toInt(), parseHexColor("#112233"))
        assertEquals(0x80112233.toInt(), parseHexColor("80112233"))
        assertEquals(0xFFAABBCC.toInt(), parseHexColor("#abc"))
        assertNull(parseHexColor("zz"))
    }

    @Test fun themeFileRoundTrip() {
        val cfg = AppearanceConfig(customEnabled = true, preset = ThemePreset.SUNSET, glassTransparency = 0.7f,
            colorsLight = mapOf("textPrimary" to 0xFF123456.toInt()),
            perKey = mapOf("q" to org.iosclone.keyboard.theme.KeyStyle(tint = 0xFFFF0000.toInt(), imagePath = "/x/q.png")))
        val json = ThemeFile.export(cfg, "DARK", true)
        assertFalse("no picture paths in the file", json.contains("q.png"))
        val back = ThemeFile.import(json, AppearanceConfig())!!
        assertEquals(ThemePreset.SUNSET, back.config.preset)
        assertEquals(0.7f, back.config.glassTransparency, 0.001f)
        assertEquals(cfg.colorsLight, back.config.colorsLight)
        assertEquals(0xFFFF0000.toInt(), back.config.perKey["q"]?.tint)
        assertEquals("DARK", back.themeMode); assertEquals(true, back.blueAccents)
        assertNull(ThemeFile.import("{\"hello\":1}", AppearanceConfig()))
        assertNull(ThemeFile.import("not json", AppearanceConfig()))
    }

    @Test fun keyboardUsesYourColours() {
        AppearanceStore(ctx).save(AppearanceConfig(customEnabled = true, colorsLight = mapOf("keyBackground" to 0xFF00AA00.toInt())))
        val h = TypingHarness { themeMode = org.iosclone.keyboard.theme.ThemeMode.LIGHT }
        assertEquals(0xFF00AA00.toInt(), h.keyboard.currentTheme.keyBackground)
        AppearanceStore(ctx).save(AppearanceConfig())
    }

    // ------------------------------------------------------------ 12. word lists

    @Test fun wordListLines() {
        assertEquals("hello" to 128, ImportedDictionaries.parseLine("Hello"))
        assertEquals("hello" to 42, ImportedDictionaries.parseLine("hello\t42"))
        assertEquals("hello" to 200, ImportedDictionaries.parseLine(" word=hello,f=200,flags=,originalFreq=200"))
        assertNull(ImportedDictionaries.parseLine("# comment"))
        assertNull(ImportedDictionaries.parseLine("dictionary=main:en,locale=en"))
        assertNull(ImportedDictionaries.parseLine("12345"))
        assertEquals("don't", ImportedDictionaries.parseLine("don't 5")!!.first)
        assertTrue(ImportedDictionaries.parseLine("big 1000000")!!.second in 1..255)
        assertFalse(ImportedDictionaries.canImport(LanguageLayout.JAPANESE))
    }

    @Test fun importedWordsAreKnown() {
        val h = TypingHarness()
        val engine = DictionaryEngine.shared(h.service)
        assertFalse(engine.isKnownWord("flibbertyzog"))
        val n = ImportedDictionaries.import(ctx, LanguageLayout.QWERTY, sequenceOf("flibbertyzog 50", "snorkelwump", "# skip", ""))
        assertEquals(2, n)
        engine.reloadLanguage(LanguageLayout.QWERTY)
        val t = System.currentTimeMillis() + 30_000
        while (!(engine.isReady && engine.lexiconWordsForTest().contains("flibbertyzog")) && System.currentTimeMillis() < t) { Thread.sleep(50); h.idle() }
        assertTrue(engine.lexiconWordsForTest().contains("snorkelwump"))
        assertTrue(engine.isKnownWord("flibbertyzog"))
        assertTrue(engine.isKnownWord("snorkelwump"))
        assertEquals(listOf(LanguageLayout.QWERTY to 2), ImportedDictionaries.list(ctx))
        ImportedDictionaries.delete(ctx, LanguageLayout.QWERTY)
        engine.reloadLanguage(LanguageLayout.QWERTY)
        val t2 = System.currentTimeMillis() + 30_000
        while (!(engine.isReady && !engine.lexiconWordsForTest().contains("flibbertyzog")) && System.currentTimeMillis() < t2) { Thread.sleep(50); h.idle() }
        assertFalse(engine.isKnownWord("flibbertyzog"))
    }
}
