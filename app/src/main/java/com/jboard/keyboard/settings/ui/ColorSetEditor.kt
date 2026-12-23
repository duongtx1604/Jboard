package com.jboard.keyboard.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.ColorMath
import com.jboard.keyboard.theme.ColorSet
import com.jboard.keyboard.theme.Fill
import com.jboard.keyboard.theme.Look
import com.jboard.keyboard.theme.ThemeMode

/** Soft to strong, one row: good starting points for any part of the keyboard. */
private val EditorPalette = listOf(
    0xFFFFFFFF, 0xFFF2F2F7, 0xFFC7C7CC, 0xFF8E8E93, 0xFF3A3A3C, 0xFF1C1C1E, 0xFF000000,
    0xFFFFD6DC, 0xFFFF6482, 0xFFD6294B, 0xFFFFDDB8, 0xFFFF9500, 0xFFB45309, 0xFFFFF0B3, 0xFFFFCC00, 0xFF8A6D00,
    0xFFCDF2D3, 0xFF34C759, 0xFF1F7A3A, 0xFFC4F1EC, 0xFF00C7BE, 0xFF0B6E69, 0xFFCFE6FF, 0xFF3A8DFF, 0xFF123E7C,
    0xFFE1D9FF, 0xFF8B6CF6, 0xFF3F2A8C, 0xFFF6D4F3, 0xFFD65DCB, 0xFF6B1F63
).map { it.toInt() }

/** What the colour picker is open for. */
private class Picking(val title: String, val start: Int, val onPick: (Int) -> Unit)

/**
 * Edits one of the user's colour sets with the keyboard live on top. The first page makes a
 * whole set from one colour; the others go part by part. Every part can stay on Auto.
 */
@Composable
fun ColorSetEditor(
    prefs: KeyboardPreferences,
    initial: ColorSet,
    startDark: Boolean,
    onChange: (ColorSet) -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit
) {
    var set by remember { mutableStateOf(initial) }
    var dark by remember { mutableStateOf(startDark) }
    var page by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf<Picking?>(null) }
    val look = set.look(dark)

    fun change(next: ColorSet) { set = next; onChange(next) }
    fun edit(f: (Look) -> Look) = change(set.with(dark, f(set.look(dark))))
    val pick: (Picking) -> Unit = { picking = it }

    Box(Modifier.fillMaxSize()) {
        StudioScaffold(
            tag = "color_set_editor",
            header = { StudioHeader("Customize", "Cancel", true, onLeft = onCancel, onDone = onDone) },
            preview = { TopBarKeyboardPreview(prefs, themeModeOverride = if (dark) ThemeMode.DARK else ThemeMode.LIGHT) }
        ) {
            ChoiceBar(listOf("Light", "Dark"), if (dark) 1 else 0) { dark = it == 1 }
            Pages(listOf("One Colour", "Background", "Keys", "Function Keys", "Action Key", "Text", "Effects"), page) { page = it }
            when (page) {
                0 -> OneColorPage(set, look, pick) { change(it) }
                1 -> FillPage("Background", look.background, auto = false, opaque = true, pick) { f -> edit { it.copy(background = f!!) } }
                2 -> {
                    FillPage("Keys", look.keys, auto = false, opaque = false, pick) { f -> edit { it.copy(keys = f!!) } }
                    if (look.keys.isGradient) JboardGroupedCard {
                        JboardSettingsToggleRow("Spread Over the Whole Keyboard", "Off: every key has its own gradient", set.spread, onCheckedChange = { change(set.copy(spread = it)) }, showDivider = false)
                    }
                }
                3 -> FillPage("Function Keys", look.functionKeys, auto = true, opaque = false, pick, start = Fill.of(set.colors(dark).modifierKeyBackground)) { f -> edit { it.copy(functionKeys = f) } }
                4 -> FillPage("Action Key", look.action, auto = true, opaque = false, pick, start = Fill.of(look.accent)) { f -> edit { it.copy(action = f) } }
                5 -> TextPage(set, look, dark, pick) { l -> edit { l } }
                6 -> EffectsPage(set) { change(it) }
            }
            GlassCapsuleButton(if (dark) "Copy to Light" else "Copy to Dark", onClick = { change(set.with(!dark, look)) })
        }
        picking?.let { p ->
            ColorPickerDialog(p.title, p.start, onCancel = { picking = null }) { c -> picking = null; p.onPick(c) }
        }
    }
}

/** The parts, as chips in one scrolling row. */
@Composable
private fun Pages(names: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((i, n) in names.withIndex()) GlassCapsuleButton(n, onClick = { onPick(i) }, prominent = i == selected, modifier = Modifier.testTag("editor_page_$i"))
    }
}

@Composable
private fun OneColorPage(set: ColorSet, look: Look, pick: (Picking) -> Unit, onSet: (ColorSet) -> Unit) {
    val gradient = look.background.isGradient
    fun make(color: Int, grad: Boolean) = onSet(
        ColorSet.fromOneColor(set.id, set.name, ColorMath.withAlpha(color, 0xFF), grad)
            .copy(corners = set.corners, shadow = set.shadow, gloss = set.gloss, transparency = set.transparency)
    )
    studioLabel("Pick one colour and the whole keyboard follows.")
    ChoiceBar(listOf("Solid", "Gradient"), if (gradient) 1 else 0) { make(look.accent, it == 1) }
    Swatches(look.accent, pick, "One Colour", opaque = true) { make(it, gradient) }
}

/** Solid or gradient, the colours, and the direction, for one part of the keyboard. */
@Composable
private fun FillPage(title: String, value: Fill?, auto: Boolean, opaque: Boolean, pick: (Picking) -> Unit, start: Fill = Fill.of(0xFFFFFFFF.toInt()), onFill: (Fill?) -> Unit) {
    val darkUi = isSystemInDarkTheme()
    val fill = value ?: start
    var stop by remember(title) { mutableIntStateOf(0) }
    val at = stop.coerceAtMost(fill.colors.lastIndex)
    fun setColor(c: Int) = onFill(fill.copy(colors = fill.colors.toMutableList().also { it[at] = if (opaque) ColorMath.withAlpha(c, 0xFF) else c }))

    val kinds = if (auto) listOf("Auto", "Solid", "Gradient") else listOf("Solid", "Gradient")
    val kind = (if (value == null) 0 else if (fill.isGradient) 2 else 1) - if (auto) 0 else 1
    ChoiceBar(kinds, kind) { i ->
        when (kinds[i]) {
            "Auto" -> onFill(null)
            "Solid" -> { stop = 0; onFill(Fill(listOf(fill.colors[0]))) }
            // The second colour starts as a neighbour of the first, so the gradient shows at once.
            else -> if (!fill.isGradient) { stop = 1; onFill(Fill(listOf(fill.colors[0], neighbour(fill.colors[0])))) } else onFill(fill)
        }
    }
    if (value == null) {
        Text("Follows the other colours.", fontSize = 13.sp, color = if (darkUi) IOSDarkTextSecondary else IOSLightTextSecondary)
        return
    }
    if (fill.isGradient) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((i, c) in fill.colors.withIndex()) ColorDot(c, i == at, 46, Modifier.testTag("stop_$i")) { stop = i }
            if (fill.colors.size < Fill.MAX_COLORS) GlassCapsuleButton("Add Colour", onClick = {
                stop = fill.colors.size; onFill(fill.copy(colors = fill.colors + neighbour(fill.colors.last())))
            }) else GlassCapsuleButton("Remove Colour", onClick = { onFill(fill.copy(colors = fill.colors.filterIndexed { i, _ -> i != at })); stop = 0 })
        }
    }
    Swatches(fill.colors[at], pick, title, opaque) { setColor(it) }
    if (fill.isGradient) {
        studioLabel("Direction")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((a, arrow) in listOf(0 to "↓", 45 to "↘", 90 to "→", 135 to "↗")) {
                GlassCapsuleButton(arrow, onClick = { onFill(fill.copy(angle = a)) }, prominent = fill.angle == a, modifier = Modifier.testTag("angle_$a"))
            }
            GlassCapsuleButton("Swap Colours", onClick = { onFill(fill.copy(colors = fill.colors.reversed())) })
        }
    }
}

@Composable
private fun TextPage(set: ColorSet, look: Look, dark: Boolean, pick: (Picking) -> Unit, onLook: (Look) -> Unit) {
    val shown = set.colors(dark)
    JboardGroupedCard {
        ColorRow("Key Text", look.text, look.text, pick, null) { onLook(look.copy(text = it!!)) }
        ColorRow("Accent", look.accent, look.accent, pick, null) { onLook(look.copy(accent = it!!)) }
        ColorRow("Function Key Text", look.functionText, shown.modifierText, pick) { onLook(look.copy(functionText = it)) }
        ColorRow("Hint Text", look.hint, shown.textSecondary, pick) { onLook(look.copy(hint = it)) }
        ColorRow("Prediction Text", look.barText, shown.suggestionStripText, pick) { onLook(look.copy(barText = it)) }
        ColorRow("Popups", look.popup, shown.popupBackground, pick) { onLook(look.copy(popup = it)) }
        ColorRow("Swipe Trail", look.trail, shown.gestureTrailColor, pick) { onLook(look.copy(trail = it)) }
    }
}

/** A part with one colour. Tap to pick; "Auto" (when [auto] isn't null) lets it follow again. */
@Composable
private fun ColorRow(title: String, value: Int?, shown: Int, pick: (Picking) -> Unit, auto: String? = "Auto", onColor: (Int?) -> Unit) {
    val dark = isSystemInDarkTheme()
    Row(
        Modifier.fillMaxWidth().clickable { pick(Picking(title, shown) { onColor(it) }) }.padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 16.sp, color = if (dark) IOSDarkText else IOSLightText, modifier = Modifier.weight(1f))
        if (auto != null) Text(auto, fontSize = 15.sp, fontWeight = if (value == null) FontWeight.SemiBold else FontWeight.Normal,
            color = if (value == null) (if (dark) IOSDarkTextSecondary else IOSLightTextSecondary) else glassAccent(dark),
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = value != null) { onColor(null) }.padding(horizontal = 10.dp, vertical = 6.dp))
        ColorDot(shown, false, 30) { pick(Picking(title, shown) { onColor(it) }) }
    }
}

@Composable
private fun EffectsPage(set: ColorSet, onSet: (ColorSet) -> Unit) = JboardGroupedCard {
    JboardSettingsToggleRow("Own Key Corners", "Off: the keyboard type decides", set.corners >= 0, onCheckedChange = { onSet(set.copy(corners = if (it) 8 else -1)) })
    if (set.corners >= 0) JboardSettingsSliderRow("Key Corners", set.corners.toFloat(), 0f..ColorSet.MAX_CORNERS.toFloat(),
        onValueChange = { onSet(set.copy(corners = it.toInt())) }, valueDisplay = "${set.corners} dp")
    JboardSettingsToggleRow("Key Shadows", checked = set.shadow, onCheckedChange = { onSet(set.copy(shadow = it)) })
    JboardSettingsToggleRow("Glossy Keys", checked = set.gloss, onCheckedChange = { onSet(set.copy(gloss = it)) })
    JboardSettingsSliderRow("Background Transparency", set.transparency * 100f, 0f..100f,
        onValueChange = { onSet(set.copy(transparency = (it / 5f).toInt() * 0.05f)) }, valueDisplay = "${(set.transparency * 100).toInt()}%", showDivider = false)
}

/** The picker first, then ready colours; the one in use is ringed. */
@Composable
private fun Swatches(selected: Int, pick: (Picking) -> Unit, title: String, opaque: Boolean, onColor: (Int) -> Unit) {
    val choose = { c: Int -> onColor(if (opaque) ColorMath.withAlpha(c, 0xFF) else c) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassCapsuleButton("Pick Any Colour", onClick = { pick(Picking(title, selected) { choose(it) }) }, modifier = Modifier.testTag("pick_any"))
        for (row in EditorPalette.chunked(8)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in row) ColorDot(c, c == selected, 36, Modifier.testTag("swatch_%08X".format(c))) { choose(c) }
        }
    }
}

@Composable
private fun ColorDot(color: Int, selected: Boolean, size: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    Box(
        modifier.size(size.dp).clip(CircleShape).clickable(onClick = onClick)
            .border(if (selected) 3.dp else 1.dp, if (selected) glassAccent(dark) else Color(0x55808080), CircleShape)
            .padding(if (selected) 5.dp else 1.dp).clip(CircleShape).background(Color.White).background(Color(color))
    )
}

private fun neighbour(c: Int): Int {
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(c, it) }
    if (hsv[1] < 0.06f) { hsv[0] = 215f; hsv[1] = 0.35f; hsv[2] = hsv[2].coerceAtLeast(0.35f) }
    else { hsv[0] = (hsv[0] + 40f) % 360f; hsv[1] = (hsv[1] + 0.12f).coerceAtMost(1f) }
    return android.graphics.Color.HSVToColor(android.graphics.Color.alpha(c), hsv)
}

@Composable
internal fun NameDialog(initial: String, onCancel: () -> Unit, onName: (String) -> Unit) {
    val dark = isSystemInDarkTheme()
    var name by remember { mutableStateOf(initial) }
    val text = if (dark) IOSDarkText else IOSLightText
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).tapOutsideToClose(onCancel).imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 360.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(if (dark) IOSDarkCardBackground else IOSLightCardBackground).keepTapsInside().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Rename", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text)
            BasicTextField(name, onValueChange = { name = it.take(ColorSet.MAX_NAME) }, singleLine = true, cursorBrush = SolidColor(text),
                textStyle = TextStyle(color = text, fontSize = 16.sp),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(if (dark) Color(0xFF2C2C2E) else Color(0xFFEFEFF4)).padding(12.dp).testTag("set_name"))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCapsuleButton("Cancel", onClick = onCancel)
                GlassCapsuleButton("Save", onClick = { name.trim().takeIf { it.isNotEmpty() }?.let(onName) }, prominent = true)
            }
        }
    }
}
