package com.jboard.keyboard.settings.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jboard.keyboard.i18n.tr
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.ThemeCatalog
import com.jboard.keyboard.theme.ThemeEngine
import com.jboard.keyboard.theme.ThemeLibrary
import com.jboard.keyboard.theme.ThemeMode
import com.jboard.keyboard.theme.ThemeSpec
import com.jboard.keyboard.view.JboardKeyboardView
import com.jboard.keyboard.view.SuggestionStripView

/** Draws a theme with the keyboard's own views, so a preview can't differ from the real thing. */
object ThemePreviewRenderer {
    fun render(context: Context, spec: ThemeSpec, dark: Boolean): Bitmap {
        val d = context.resources.displayMetrics.density
        val width = (384f * d).toInt()
        val model = spec.model
        val colors = if (model != null) spec.colors(dark) else ThemeEngine.apply(spec.colors(dark), AppearanceConfig(glassTransparency = 0f))
        val numberRow = spec.settings["show_number_row"] == true
        val extraKeys = model != null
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
                LanguageLayout.VIETNAMESE, KeyboardMode.LOWERCASE,
                showNumberRow = numberRow, showCommaKey = extraKeys, showPeriodKey = extraKeys,
                numberHints = spec.settings["long_press_numbers"] == true, globeInRow = extraKeys, model = model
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
        c.drawColor(colors.keyboardBackground)
        strip.draw(c)
        c.translate(0f, stripH.toFloat())
        keys.draw(c)
        return bmp
    }
}

/** Theme Store: every theme in the app, drawn live, applied with one tap. */
@Composable
fun ThemeStoreSheet(onApplied: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val accent = glassAccent(dark)
    val themes = remember { ThemeCatalog.all(context) }
    var active by remember { mutableStateOf(ThemeLibrary.activeId(context)) }
    var before by remember { mutableStateOf<ThemeLibrary.Before?>(null) }
    // Previews open in the look the keyboard has now.
    var previewDark by remember {
        mutableStateOf(when (KeyboardPreferences(context).themeMode) { ThemeMode.LIGHT -> false; ThemeMode.DARK -> true; ThemeMode.SYSTEM -> dark })
    }

    fun changed() {
        active = ThemeLibrary.activeId(context)
        PreviewTick.bump()
        onApplied()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (dark) Color(0xFF000000) else Color(0xFFF2F2F7))
            .systemBarsPadding()
            .keepTapsInside()
            .testTag("theme_store"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val undo = before
            Text(
                tr("Undo"), fontSize = 16.sp, color = if (undo == null) Color.Transparent else accent,
                modifier = Modifier.widthIn(min = 56.dp).clickable(enabled = undo != null) {
                    undo?.let { ThemeLibrary.undo(context, it) }
                    before = null
                    changed()
                }
            )
            Text(
                tr("Theme Store"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
            )
            Text(
                tr("Done"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = accent, textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 56.dp).clickable { onDone() }
            )
        }
        Column(
            modifier = Modifier.weight(1f).widthIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassCapsuleButton("Light", onClick = { previewDark = false }, prominent = !previewDark)
                GlassCapsuleButton("Dark", onClick = { previewDark = true }, prominent = previewDark)
            }
            for (spec in themes) ThemeCard(spec, previewDark, inUse = spec.id == active) {
                before = ThemeLibrary.apply(context, spec.id)
                changed()
                studioToast(context, tr("{0} is on").replace("{0}", tr(spec.name)))
            }
            Text(
                tr("Themes change the number row, comma and period keys and height too. Switch back to Jboard to get your own settings back."),
                fontSize = 13.sp, color = sub, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 24.dp)
            )
        }
    }
}

@Composable
private fun ThemeCard(spec: ThemeSpec, previewDark: Boolean, inUse: Boolean, onApply: () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(18.dp)
    val preview = remember(spec.id, previewDark) { ThemePreviewRenderer.render(context, spec, previewDark).asImageBitmap() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
            .border(if (inUse) 2.dp else 0.dp, if (inUse) glassAccent(dark) else Color.Transparent, shape)
            .testTag("theme_card_${spec.id}")
    ) {
        Image(preview, contentDescription = tr(spec.name), contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(tr(spec.name), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (dark) IOSDarkText else IOSLightText)
                Text(tr(spec.summary), fontSize = 13.sp, color = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary)
            }
            Box(modifier = Modifier.testTag("theme_apply_${spec.id}")) {
                if (inUse) Text(tr("In Use"), fontSize = 15.sp, color = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary)
                else GlassCapsuleButton("Apply", onClick = onApply, prominent = true)
            }
        }
    }
}
