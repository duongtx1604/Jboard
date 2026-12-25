package com.jboard.keyboard.settings.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jboard.keyboard.i18n.tr
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.service.FrostedGlassPanelDrawable
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.ColorSet
import com.jboard.keyboard.theme.ColorSets
import com.jboard.keyboard.theme.Fill
import com.jboard.keyboard.theme.PanelArtPainter
import com.jboard.keyboard.theme.ThemeCatalog
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.theme.ThemeEngine
import com.jboard.keyboard.theme.ThemeLibrary
import com.jboard.keyboard.theme.ThemeMode
import com.jboard.keyboard.theme.ThemeSpec
import com.jboard.keyboard.view.JboardKeyboardView
import com.jboard.keyboard.view.SuggestionStripView

/** Draws a keyboard type in some colours with the keyboard's own views, so a picture of it can't be wrong. */
object ThemePreviewRenderer {
    fun colors(type: ThemeSpec, set: ColorSet?, dark: Boolean): ThemeColors = set?.colors(dark)
        ?: if (type.model != null) type.colors(dark) else ThemeEngine.apply(type.colors(dark), AppearanceConfig(glassTransparency = 0f))

    fun render(context: Context, type: ThemeSpec, set: ColorSet?, dark: Boolean, numberRow: Boolean = false): Bitmap {
        val d = context.resources.displayMetrics.density
        val width = (384f * d).toInt()
        val model = type.model
        val colors = colors(type, set, dark)
        val strip = SuggestionStripView(context).apply {
            this.model = model
            applyTheme(colors)
            setTopBarSlots(TopBarSlotCatalog.ACTION_DICTATION, TopBarSlotCatalog.ACTION_NONE, TopBarSlotCatalog.ACTION_NONE, TopBarSlotCatalog.ACTION_CLIPBOARD)
        }
        val keys = JboardKeyboardView(context).apply {
            previewMode = true
            previewRowCount = if (numberRow) 5 else 4
            applyTheme(colors)
            layout = KeyboardLayoutFactory.createLayout(
                LanguageLayout.VIETNAMESE, KeyboardMode.LOWERCASE, showNumberRow = numberRow,
                showCommaKey = model != null, showPeriodKey = model != null, globeInRow = model != null, model = model
            ).apply {
                if (model != null) barHeightDp = 0f else barLeftKey = com.jboard.keyboard.layout.KeyType.EMOJI
                barShowsMic = false
            }
        }
        val exact = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val stripH = ((model?.stripDp ?: 46f) * d).toInt()
        strip.measure(exact, View.MeasureSpec.makeMeasureSpec(stripH, View.MeasureSpec.EXACTLY))
        strip.layout(0, 0, width, stripH)
        keys.measure(exact, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        keys.layout(0, 0, width, keys.measuredHeight)
        val bmp = Bitmap.createBitmap(width, stripH + keys.measuredHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        FrostedGlassPanelDrawable(d).apply {
            cornerRadius = 0f; fillColor = colors.keyboardBackground; gradient = colors.backgroundFill; art = colors.art; highlightColor = colors.panelHighlight
            setBounds(0, 0, bmp.width, bmp.height)
        }.draw(c)
        strip.draw(c)
        c.translate(0f, stripH.toFloat())
        keys.draw(c)
        return bmp
    }
}

/** The fill as a Compose brush for an area of [size]. */
internal fun Fill.brush(size: Size): Brush {
    if (!isGradient) return SolidColor(Color(colors[0]))
    val l = line()
    return Brush.linearGradient(colors.map { Color(it) }, Offset(l[0] * size.width, l[1] * size.height), Offset(l[2] * size.width, l[3] * size.height))
}

/** A tiny keyboard in [colors]: enough to tell sets apart at a glance. */
@Composable
internal fun MiniKeyboard(colors: ThemeColors, modifier: Modifier = Modifier) {
    val artPainter = remember(colors.art) { PanelArtPainter() }
    androidx.compose.foundation.Canvas(modifier) {
        drawRect(Color(if (colors.isDark) 0xFF000000 else 0xFFFFFFFF))
        drawRect((colors.backgroundFill ?: Fill.of(colors.keyboardBackground)).brush(size))
        // Half size: a tile is about a third as wide as the keyboard, and thinner lines would blur together.
        colors.art?.let { a -> drawIntoCanvas { artPainter.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt(), density * 0.5f, a) } }
        val u = size.width / 34f
        val h = (size.height - u * 7f) / 4f
        val r = CornerRadius(if (colors.cornerDp >= 0f) minOf(colors.cornerDp / 5f * u, h / 2f) else u * 1.1f)
        fun key(x: Float, y: Float, w: Float, fill: Fill?, plain: Int) {
            val s = Size(w, h)
            val f = fill ?: Fill.of(plain)
            if (f.isGradient && colors.spreadKeys) drawRoundRect(f.brush(size), Offset(x, y), s, r)
            else translate(x, y) { drawRoundRect(f.brush(s), Offset.Zero, s, r) }
        }
        val w = u * 4f; val g = u * 0.9f
        for ((row, n) in listOf(6, 5).withIndex()) {
            val total = n * w + (n - 1) * g
            for (i in 0 until n) key((size.width - total) / 2f + i * (w + g), u * 2f + row * (h + u), w, colors.keyFill, colors.keyBackground)
        }
        val left = (size.width - 6 * w - 5 * g) / 2f
        val y3 = u * 2f + 2 * (h + u)
        key(left, y3, w * 1.4f, colors.functionFill, colors.modifierKeyBackground)
        for (i in 0 until 3) key(left + w * 1.4f + g + i * (w + g), y3, w, colors.keyFill, colors.keyBackground)
        key(size.width - left - w * 1.4f, y3, w * 1.4f, colors.functionFill, colors.modifierKeyBackground)
        val y4 = u * 2f + 3 * (h + u)
        key(left, y4, w * 1.4f, colors.functionFill, colors.modifierKeyBackground)
        key(left + w * 1.4f + g, y4, size.width - 2 * left - 2.8f * w - 2 * g, colors.keyFill, colors.keyBackground)
        key(size.width - left - w * 1.4f, y4, w * 1.4f, colors.actionFill, if (colors.actionAlways) colors.returnKeyBlue else colors.modifierKeyBackground)
    }
}

/** Two or three choices side by side; one tap picks. */
@Composable
internal fun ChoiceBar(options: List<String>, selected: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    val dark = isSystemInDarkTheme()
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(if (dark) Color(0xFF1C1C1E) else Color(0xFFE3E3E8)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for ((i, o) in options.withIndex()) Box(
            Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                .background(if (i != selected) Color.Transparent else if (dark) Color(0xFF48484A) else Color.White)
                .clickable { if (i != selected) onPick(i) }.padding(vertical = 9.dp, horizontal = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(o, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (dark) IOSDarkText else IOSLightText)
        }
    }
}

@Composable
internal fun StudioHeader(title: String, left: String, leftOn: Boolean, onLeft: () -> Unit, onDone: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val accent = glassAccent(dark)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(left, fontSize = 16.sp, color = if (leftOn) accent else accent.copy(alpha = 0.3f), maxLines = 1,
            modifier = Modifier.widthIn(min = 64.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled = leftOn, onClick = onLeft).padding(8.dp))
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (dark) IOSDarkText else IOSLightText, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Text("Done", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = accent, textAlign = TextAlign.End, maxLines = 1,
            modifier = Modifier.widthIn(min = 64.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onDone).padding(8.dp))
    }
}

/** Header, the live keyboard, then [content] scrolling under it (all of it scrolls on short screens). */
@Composable
internal fun StudioScaffold(tag: String, header: @Composable () -> Unit, preview: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val dark = isSystemInDarkTheme()
    val short = LocalConfiguration.current.screenHeightDp < 560
    Column(
        Modifier.fillMaxSize().background(if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)).systemBarsPadding().keepTapsInside().testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        header()
        if (!short) Box(Modifier.widthIn(max = 520.dp)) { preview() }
        Column(
            Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (short) preview()
            content()
        }
    }
}

@Composable
internal fun studioLabel(text: String) = Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
    color = if (isSystemInDarkTheme()) IOSDarkTextSecondary else IOSLightTextSecondary, modifier = Modifier.padding(start = 2.dp, top = 6.dp))

/** Themes & Colours: pick a keyboard type, tap a colour set, done. Every tap applies at once. */
@Composable
fun ThemesSheet(prefs: KeyboardPreferences, dialogs: SettingsDialogs, onApplied: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    var mode by remember { mutableStateOf(prefs.themeMode) }
    val isDark = when (mode) { ThemeMode.LIGHT -> false; ThemeMode.DARK -> true; ThemeMode.SYSTEM -> systemDark }
    var typeId by remember { mutableStateOf(ThemeLibrary.activeId(context)) }
    var set by remember { mutableStateOf(ColorSets.active(context)) }
    var mine by remember { mutableStateOf(ColorSets.mine(context)) }
    var filter by remember { mutableStateOf(if (set?.isCustom == true) 3 else 0) }
    var before by remember { mutableStateOf<ThemeLibrary.Before?>(null) }
    var editing by remember { mutableStateOf<ColorSet?>(null) }
    var renaming by remember { mutableStateOf(false) }

    fun refresh() {
        typeId = ThemeLibrary.activeId(context); set = ColorSets.active(context); mine = ColorSets.mine(context)
        PreviewTick.bump()
        onApplied()
    }

    /** Opens the editor on the user's own copy, so a built-in set never changes. */
    fun customize(from: ColorSet?) {
        val start = when {
            from == null -> ColorSet.fromOneColor(ColorSets.newId(context), tr("My Colours"), 0xFF3A7AFE.toInt(), gradient = false)
            from.isCustom -> from
            else -> from.copy(id = ColorSets.newId(context), name = from.title(), names = emptyMap())
        }
        val snapshot = ThemeLibrary.snapshot(context)
        if (!ColorSets.save(context, start)) {
            dialogs.alert(IOSAlertSpec(title = "Too Many Colour Sets", message = "Delete one of your own first.", confirmText = "OK"))
            return
        }
        ThemeLibrary.applyColors(context, start.id)
        before = snapshot
        refresh()
        editing = start
    }

    val edited = editing
    if (edited != null) {
        val close = { editing = null; filter = 3; refresh() }
        BackHandler(onBack = close)
        ColorSetEditor(
            prefs = prefs, initial = edited, startDark = isDark,
            onChange = { ColorSets.save(context, it); PreviewTick.bump(); onApplied() },
            onCancel = { before?.let { ThemeLibrary.undo(context, it) }; before = null; editing = null; refresh() },
            onDone = close
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
        StudioScaffold(
            tag = "themes_sheet",
            header = {
                StudioHeader("Themes & Colours", "Undo", before != null, onLeft = {
                    before?.let { ThemeLibrary.undo(context, it) }
                    before = null
                    refresh()
                }, onDone = onDone)
            },
            preview = { TopBarKeyboardPreview(prefs) }
        ) {
            ChoiceBar(listOf("System", "Light", "Dark"), mode.let { listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK).indexOf(it) }) {
                mode = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)[it]
                prefs.themeMode = mode
                PreviewTick.bump()
                onApplied()
            }

            studioLabel("Keyboard Type")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (t in ThemeCatalog.all(context)) TypeCard(t, set, isDark, t.id == typeId, Modifier.weight(1f)) {
                    if (t.id != typeId) { before = ThemeLibrary.applyType(context, t.id); refresh() }
                }
            }

            // Above the sets, so it is in reach whatever is picked.
            val picked = set
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { studioLabel("Colours") }
                if (picked?.isCustom == true) {
                    GlassCapsuleButton("Rename", onClick = { renaming = true })
                    GlassCapsuleButton("Delete", onClick = {
                        before = ThemeLibrary.snapshot(context)
                        ColorSets.delete(context, picked.id)
                        ThemeLibrary.applyColors(context, null)
                        refresh()
                    })
                }
                GlassCapsuleButton("Customize", onClick = { customize(picked) }, prominent = true)
            }
            ChoiceBar(listOf("All", "Solid", "Gradient", "Mine"), filter) { filter = it }
            val sets = when (filter) {
                1 -> ColorSets.builtIn(context).filter { !it.isGradient }
                2 -> ColorSets.builtIn(context).filter { it.isGradient }
                3 -> mine
                else -> mine + ColorSets.builtIn(context)
            }
            // null = the type's own colours; a dashed + tile makes a new set.
            val tiles: List<Pair<String, ColorSet?>> = buildList {
                if (filter == 0) add("default" to null)
                if (filter == 3) add("new" to null)
                for (s in sets) add(s.id to s)
            }
            val type = ThemeCatalog.find(context, typeId) ?: ThemeCatalog.all(context).first()
            for (row in tiles.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((id, s) in row) {
                    if (id == "new") NewTile(Modifier.weight(1f)) { customize(null) }
                    else SetTile(s?.title() ?: tr("Default"), ThemePreviewRenderer.colors(type, s, isDark), selected = s?.id == set?.id, Modifier.weight(1f).testTag("color_set_$id")) {
                        if (s?.id != set?.id) { before = ThemeLibrary.applyColors(context, s?.id); refresh() }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            if (filter == 3 && mine.isEmpty()) Text("Tap + to make your own colours, or pick any set and tap Customize.", fontSize = 13.sp,
                color = if (systemDark) IOSDarkTextSecondary else IOSLightTextSecondary)
        }
        val current = set
        if (renaming && current != null) NameDialog(current.name, onCancel = { renaming = false }) { name ->
            renaming = false
            ColorSets.save(context, current.copy(name = name))
            refresh()
        }
    }
}

@Composable
private fun TypeCard(type: ThemeSpec, set: ColorSet?, dark: Boolean, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val context = LocalContext.current
    val picture = remember(type.id, set, dark) { ThemePreviewRenderer.render(context, type, set, dark).asImageBitmap() }
    Tile(type.name, selected, modifier.testTag("keyboard_type_${type.id}"), onClick) {
        Image(picture, contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SetTile(title: String, colors: ThemeColors, selected: Boolean, modifier: Modifier, onClick: () -> Unit) =
    Tile(title, selected, modifier, onClick) { MiniKeyboard(colors, Modifier.fillMaxWidth().height(62.dp)) }

@Composable
private fun NewTile(modifier: Modifier, onClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    Tile("New", false, modifier.testTag("color_set_new"), onClick) {
        Box(Modifier.fillMaxWidth().height(62.dp).background(if (dark) Color(0xFF1C1C1E) else Color(0xFFE3E3E8)), contentAlignment = Alignment.Center) {
            Text("+", fontSize = 28.sp, color = glassAccent(dark))
        }
    }
}

@Composable
private fun Tile(title: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit, picture: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.clip(shape).clickable(onClick = onClick).padding(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().border(if (selected) 2.5.dp else 0.5.dp, if (selected) glassAccent(dark) else Color(0x40808080), shape)
                .padding(if (selected) 4.dp else 0.dp).clip(RoundedCornerShape(if (selected) 8.dp else 12.dp))
        ) { picture() }
        Text(title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (dark) IOSDarkText else IOSLightText, modifier = Modifier.padding(top = 5.dp, bottom = 3.dp))
    }
}
