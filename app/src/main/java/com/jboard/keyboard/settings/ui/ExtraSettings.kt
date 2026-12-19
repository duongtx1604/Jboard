package com.jboard.keyboard.settings.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jboard.keyboard.dictionary.ImportedDictionaries
import com.jboard.keyboard.i18n.tr
import com.jboard.keyboard.layout.CustomLayouts
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.ColorMath
import com.jboard.keyboard.theme.KeyboardBackgrounds
import com.jboard.keyboard.theme.ThemeElements
import com.jboard.keyboard.theme.ThemeEngine
import com.jboard.keyboard.theme.ThemeFile
import com.jboard.keyboard.theme.ThemeMode
import com.jboard.keyboard.view.ToolCatalog
import kotlinx.coroutines.launch

/**
 * 1.6.3 settings: incognito, link & email keys, the toolbar's editing keys, clipboard
 * clean-up, space bar text, Material You, the colour editor, theme files, background
 * pictures, landscape size, popups, custom layouts and word lists. Every one starts off
 * (or as before), so nothing changes until it's used.
 */
class SettingsDialogs(
    val sheet: (JboardActionSheetSpec) -> Unit,
    val alert: (IOSAlertSpec) -> Unit,
    /** A full-screen sheet over the whole Settings screen (null closes it). */
    val overlay: ((@Composable () -> Unit)?) -> Unit = {}
) {
    fun close() = overlay(null)
}

private fun toast(context: android.content.Context, text: String) =
    Toast.makeText(context, tr(text), Toast.LENGTH_SHORT).show()

// ------------------------------------------------------------------ Keyboard tab

/** Colours & Background: Colour Editor, theme files and background pictures. */
@Composable
fun LookExtrasSection(prefs: KeyboardPreferences, config: AppearanceConfig, dialogs: SettingsDialogs, onChange: (AppearanceConfig) -> Unit) {
    val context = LocalContext.current
    var hasPortrait by remember { mutableStateOf(KeyboardBackgrounds.has(context, false)) }
    var hasLandscape by remember { mutableStateOf(KeyboardBackgrounds.has(context, true)) }
    var dim by remember { mutableIntStateOf(prefs.backgroundDim) }
    var pickLandscape by remember { mutableStateOf(false) }
    val imageLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (KeyboardBackgrounds.save(context, uri, pickLandscape)) {
            if (pickLandscape) hasLandscape = true else hasPortrait = true
            prefs.backgroundStamp = System.currentTimeMillis(); PreviewTick.bump()
        } else dialogs.alert(IOSAlertSpec(title = "Couldn't Use This Picture", message = "Pick a JPG, PNG or WebP picture.", confirmText = "OK"))
    }
    val saveLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.openOutputStream(uri)?.use { it.write(ThemeFile.export(config, prefs.themeMode.name, prefs.blueAccents).toByteArray()) }
            toast(context, "Theme saved")
        } catch (_: Exception) { toast(context, "Couldn't save the theme") }
    }
    val loadLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = try { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } catch (_: Exception) { null }
        val loaded = text?.let { ThemeFile.import(it, config) }
        if (loaded == null) dialogs.alert(IOSAlertSpec(title = "Not a Theme File", message = "Pick a theme saved with Save Theme to File.", confirmText = "OK"))
        else {
            loaded.themeMode?.let { m -> runCatching { ThemeMode.valueOf(m) }.getOrNull()?.let { prefs.themeMode = it } }
            loaded.blueAccents?.let { prefs.blueAccents = it }
            onChange(loaded.config)
            toast(context, "Theme loaded")
        }
    }

    JboardSectionHeader(title = "Colours & Background")
    JboardGroupedCard {
        val count = config.colorsLight.size + config.colorsDark.size
        JboardSettingsActionRow(
            title = "Colour Editor",
            subtitle = "Pick any colour, with transparency, for each part of the keyboard, separately for light and dark",
            trailingText = if (count > 0) "$count" else null,
            onClick = { dialogs.overlay { ColorEditorSheet(prefs, config, onChange) { dialogs.close() } } }
        )
        JboardSettingsActionRow(
            title = "Background Picture",
            subtitle = "Your own picture behind the keys",
            trailingText = if (hasPortrait) "On" else "None",
            onClick = {
                pickLandscape = false
                if (!hasPortrait) imageLauncher.launch(arrayOf("image/*"))
                else dialogs.sheet(JboardActionSheetSpec("Background Picture", listOf("Choose Another Picture", "Remove Picture")) { which ->
                    if (which == 0) imageLauncher.launch(arrayOf("image/*"))
                    else { KeyboardBackgrounds.remove(context, false); hasPortrait = false; prefs.backgroundStamp = System.currentTimeMillis(); PreviewTick.bump() }
                })
            }
        )
        JboardSettingsActionRow(
            title = "Landscape Picture",
            subtitle = "Used when the phone is sideways. None: the background picture is used",
            trailingText = if (hasLandscape) "On" else "None",
            onClick = {
                pickLandscape = true
                if (!hasLandscape) imageLauncher.launch(arrayOf("image/*"))
                else dialogs.sheet(JboardActionSheetSpec("Landscape Picture", listOf("Choose Another Picture", "Remove Picture")) { which ->
                    if (which == 0) imageLauncher.launch(arrayOf("image/*"))
                    else { KeyboardBackgrounds.remove(context, true); hasLandscape = false; prefs.backgroundStamp = System.currentTimeMillis(); PreviewTick.bump() }
                })
            }
        )
        if (hasPortrait || hasLandscape) JboardSettingsSliderRow(
            title = "Picture Dimming",
            value = dim.toFloat(),
            valueRange = 0f..80f,
            onValueChange = { dim = it.toInt(); prefs.backgroundDim = dim; PreviewTick.bump() },
            valueDisplay = "$dim%"
        )
        JboardSettingsActionRow(title = "Save Theme to File", subtitle = "Colours, glass and key styles as a .json file", onClick = { saveLauncher.launch("keyboard-theme.json") })
        JboardSettingsActionRow(title = "Load Theme from File", onClick = { loadLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) })
        JboardSettingsActionRow(
            title = "Share Theme",
            onClick = {
                try {
                    val dir = java.io.File(context.cacheDir, "share").apply { mkdirs() }
                    val f = java.io.File(dir, "keyboard-theme.json")
                    f.writeText(ThemeFile.export(config, prefs.themeMode.name, prefs.blueAccents))
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
                    val send = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, tr("Share Theme")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, ThemeFile.export(config, prefs.themeMode.name, prefs.blueAccents))
                    try { context.startActivity(Intent.createChooser(send, tr("Share Theme")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                }
            },
            showDivider = false
        )
    }
}

/** Dedicated full-screen Size & Position Studio with a pinned live real keyboard preview. */
@Composable
fun SizePositionStudioSheet(
    prefs: KeyboardPreferences,
    appearance: AppearanceConfig,
    onDone: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val text = if (dark) IOSDarkText else IOSLightText

    var editLandscape by remember { mutableStateOf(false) }

    // Portrait sizing
    var keyHeight by remember { mutableFloatStateOf(prefs.keyboardHeightFactor) }
    var originalKeySize by remember { mutableStateOf(prefs.originalKeySize) }
    var widthPercent by remember { mutableIntStateOf(prefs.keyboardWidthPercent) }
    var widthManual by remember { mutableStateOf(prefs.keyboardWidthManual) }
    var horizontalBias by remember { mutableIntStateOf(prefs.keyboardHorizontalBias) }
    var side by remember { mutableIntStateOf(prefs.sidePaddingDp) }
    var bottomSpacing by remember { mutableIntStateOf(prefs.bottomSpacingDp) }
    var spaceBelow by remember { mutableIntStateOf(prefs.spaceBelowPercent) }
    var topPad by remember { mutableIntStateOf(prefs.topSpacingDp) }

    // Landscape sizing
    var landHeight by remember { mutableFloatStateOf(prefs.landscapeHeightFactor) }
    var landWidth by remember { mutableIntStateOf(prefs.landscapeWidthPercent) }
    var landBias by remember { mutableIntStateOf(prefs.landscapeHorizontalBias) }
    var landSide by remember { mutableIntStateOf(prefs.landscapeSidePaddingDp) }
    var landBottom by remember { mutableIntStateOf(prefs.landscapeBottomSpacingDp) }
    var landTop by remember { mutableIntStateOf(prefs.landscapeTopSpacingDp) }

    // Ergonomic modes
    var oneHanded by remember { mutableStateOf(prefs.oneHandedMode) }
    var oneHandedWidth by remember { mutableIntStateOf(prefs.oneHandedWidthPercent) }
    var splitKeyboard by remember { mutableStateOf(prefs.splitKeyboard) }
    var splitInLand by remember { mutableStateOf(prefs.splitInLandscape) }
    var splitGap by remember { mutableIntStateOf(prefs.splitGapPercent) }
    var floating by remember { mutableStateOf(prefs.floatingKeyboard) }
    var floatingWidth by remember { mutableIntStateOf(prefs.floatingWidthPercent) }
    var landFloatingWidth by remember { mutableIntStateOf(prefs.landscapeFloatingWidthPercent) }
    var floatingAlpha by remember { mutableIntStateOf(prefs.floatingAlphaPercent) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .systemBarsPadding()
            .keepTapsInside()
            .testTag("size_position_studio")
    ) {
        // Header: Reset | Title | Done
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = tr("Reset"),
                fontSize = 15.sp,
                color = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary,
                modifier = Modifier.clickable {
                    prefs.keyboardHeightFactor = 1.0f; keyHeight = 1.0f
                    prefs.originalKeySize = false; originalKeySize = false
                    prefs.resetKeyboardWidth(); widthPercent = 100; widthManual = false
                    prefs.keyboardHorizontalBias = 0; horizontalBias = 0
                    prefs.sidePaddingDp = 0; side = 0
                    prefs.bottomSpacingDp = 0; bottomSpacing = 0
                    prefs.spaceBelowPercent = 100; spaceBelow = 100
                    prefs.topSpacingDp = 6; topPad = 6
                    prefs.landscapeHeightFactor = 0f; landHeight = 0f
                    prefs.landscapeWidthPercent = 0; landWidth = 0
                    prefs.landscapeHorizontalBias = -101; landBias = -101
                    prefs.landscapeSidePaddingDp = -1; landSide = -1
                    prefs.landscapeBottomSpacingDp = -1; landBottom = -1
                    prefs.landscapeTopSpacingDp = -1; landTop = -1
                    prefs.oneHandedMode = com.jboard.keyboard.layout.OneHandedMode.NORMAL
                    oneHanded = com.jboard.keyboard.layout.OneHandedMode.NORMAL
                    prefs.oneHandedWidthPercent = 84; oneHandedWidth = 84
                    prefs.splitKeyboard = false; splitKeyboard = false
                    prefs.splitGapPercent = 24; splitGap = 24
                    prefs.floatingKeyboard = false; floating = false
                    prefs.floatingWidthPercent = 78; floatingWidth = 78
                    prefs.landscapeFloatingWidthPercent = 60; landFloatingWidth = 60
                    prefs.floatingAlphaPercent = 100; floatingAlpha = 100
                    PreviewTick.bump()
                }
            )
            Text(
                text = tr("Size & Position"),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = text,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            Text(
                text = tr("Done"),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = glassAccent(dark),
                modifier = Modifier.clickable { onDone() }
            )
        }

        // Pinned live real keyboard preview — stays visible while dragging sliders below!
        KeyboardPreview(
            prefs = prefs,
            config = appearance,
            sizeKey = listOf(
                keyHeight, widthPercent, horizontalBias, bottomSpacing, spaceBelow,
                oneHanded, oneHandedWidth, originalKeySize, side, topPad,
                splitKeyboard, splitGap, floating, floatingWidth, floatingAlpha,
                landHeight, landWidth, landBias, landSide, landBottom, landTop, editLandscape
            )
        )
        Spacer(Modifier.height(8.dp))

        // Scrollable controls
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            JboardGroupedCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for ((label, isLand) in listOf("Portrait" to false, "Landscape" to true)) {
                        val active = editLandscape == isLand
                        val activeBg = if (dark) Color(0xFF0A84FF) else Color(0xFF007AFF)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (active) activeBg
                                    else if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
                                )
                                .clickable { editLandscape = isLand }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tr(label),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                color = if (active) Color.White else text
                            )
                        }
                    }
                }
                if (!editLandscape) {
                    JboardSettingsSliderRow(
                        title = "Keyboard Height",
                        value = keyHeight * 100f,
                        valueRange = 70f..140f,
                        onValueChange = { keyHeight = it / 100f; prefs.keyboardHeightFactor = keyHeight; PreviewTick.bump() },
                        valueDisplay = "${(keyHeight * 100).toInt()}%"
                    )
                    JboardSettingsSliderRow(
                        title = "Keyboard Width",
                        value = widthPercent.toFloat(),
                        valueRange = 50f..100f,
                        onValueChange = {
                            widthPercent = it.toInt(); prefs.keyboardWidthPercent = widthPercent
                            widthManual = true; PreviewTick.bump()
                        },
                        valueDisplay = when {
                            widthPercent >= 100 && !widthManual -> "Auto"
                            widthPercent >= 100 -> "Full Width"
                            else -> "$widthPercent%"
                        }
                    )
                    if (widthPercent < 100) {
                        JboardSettingsSliderRow(
                            title = "Horizontal Position",
                            value = horizontalBias.toFloat(),
                            valueRange = -100f..100f,
                            onValueChange = { horizontalBias = it.toInt(); prefs.keyboardHorizontalBias = horizontalBias; PreviewTick.bump() },
                            valueDisplay = when {
                                horizontalBias < -10 -> "Left"
                                horizontalBias > 10 -> "Right"
                                else -> "Center"
                            }
                        )
                    }
                    JboardSettingsToggleRow(
                        title = "Original Key Size",
                        checked = originalKeySize,
                        onCheckedChange = { originalKeySize = it; prefs.originalKeySize = it; PreviewTick.bump() }
                    )
                    JboardSettingsSliderRow(
                        title = "Side Padding",
                        value = side.toFloat(),
                        valueRange = 0f..60f,
                        onValueChange = { side = it.toInt(); prefs.sidePaddingDp = side; PreviewTick.bump() },
                        valueDisplay = "${side}dp"
                    )
                    JboardSettingsSliderRow(
                        title = "Bottom Offset",
                        value = bottomSpacing.toFloat(),
                        valueRange = 0f..48f,
                        onValueChange = { bottomSpacing = it.toInt(); prefs.bottomSpacingDp = bottomSpacing; PreviewTick.bump() },
                        valueDisplay = "${bottomSpacing}dp"
                    )
                    JboardSettingsSliderRow(
                        title = "Space Below the Keys",
                        value = spaceBelow.toFloat(),
                        valueRange = 0f..100f,
                        onValueChange = { spaceBelow = it.toInt(); prefs.spaceBelowPercent = spaceBelow; PreviewTick.bump() },
                        valueDisplay = if (spaceBelow >= 100) "Normal" else if (spaceBelow <= 0) "None" else "$spaceBelow%"
                    )
                    JboardSettingsSliderRow(
                        title = "Top Padding (Hidden Bar)",
                        value = topPad.toFloat(),
                        valueRange = 0f..24f,
                        onValueChange = { topPad = it.toInt(); prefs.topSpacingDp = topPad; PreviewTick.bump() },
                        valueDisplay = "${topPad}dp",
                        showDivider = false
                    )
                } else {
                    JboardSettingsSliderRow(
                        title = "Landscape Height",
                        value = if (landHeight <= 0f) 45f else landHeight * 100f,
                        valueRange = 45f..140f,
                        onValueChange = { v -> landHeight = if (v < 50f) 0f else v / 100f; prefs.landscapeHeightFactor = landHeight },
                        valueDisplay = if (landHeight <= 0f) "Auto" else "${(landHeight * 100).toInt()}%"
                    )
                    JboardSettingsSliderRow(
                        title = "Landscape Width",
                        value = if (landWidth <= 0) 45f else landWidth.toFloat(),
                        valueRange = 45f..100f,
                        onValueChange = { v -> landWidth = if (v < 50f) 0 else v.toInt(); prefs.landscapeWidthPercent = landWidth },
                        valueDisplay = if (landWidth <= 0) "Auto" else "$landWidth%"
                    )
                    JboardSettingsSliderRow(
                        title = "Landscape Position",
                        value = if (landBias < -100) -110f else landBias.toFloat(),
                        valueRange = -110f..100f,
                        onValueChange = { v -> landBias = if (v < -100f) -101 else v.toInt(); prefs.landscapeHorizontalBias = landBias },
                        valueDisplay = when {
                            landBias < -100 -> "Auto"
                            landBias < -10 -> "Left"
                            landBias > 10 -> "Right"
                            else -> "Center"
                        }
                    )
                    JboardSettingsSliderRow(
                        title = "Landscape Side Padding",
                        value = if (landSide < 0) -10f else landSide.toFloat(),
                        valueRange = -10f..160f,
                        onValueChange = { v -> landSide = if (v < 0f) -1 else v.toInt(); prefs.landscapeSidePaddingDp = landSide },
                        valueDisplay = if (landSide < 0) "Auto" else "${landSide}dp"
                    )
                    JboardSettingsSliderRow(
                        title = "Landscape Bottom Offset",
                        value = if (landBottom < 0) -5f else landBottom.toFloat(),
                        valueRange = -5f..60f,
                        onValueChange = { v -> landBottom = if (v < 0f) -1 else v.toInt(); prefs.landscapeBottomSpacingDp = landBottom },
                        valueDisplay = if (landBottom < 0) "Auto" else "${landBottom}dp"
                    )
                    JboardSettingsSliderRow(
                        title = "Landscape Top Padding",
                        value = if (landTop < 0) -2f else landTop.toFloat(),
                        valueRange = -2f..24f,
                        onValueChange = { v -> landTop = if (v < 0f) -1 else v.toInt(); prefs.landscapeTopSpacingDp = landTop },
                        valueDisplay = if (landTop < 0) "Auto" else "${landTop}dp",
                        showDivider = false
                    )
                }
            }

            JboardSectionHeader(title = "Keyboard Modes")
            JboardGroupedCard {
                // Inline 3-way One-Handed selector (Off / Left / Right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = tr("One-Handed Keyboard"),
                        fontSize = 15.5.sp,
                        color = text,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val opts = listOf(
                            "Off" to com.jboard.keyboard.layout.OneHandedMode.NORMAL,
                            "Left" to com.jboard.keyboard.layout.OneHandedMode.LEFT_DOCKED,
                            "Right" to com.jboard.keyboard.layout.OneHandedMode.RIGHT_DOCKED
                        )
                        for ((lbl, mode) in opts) {
                            val on = oneHanded == mode
                            val activeBg = if (dark) Color(0xFF0A84FF) else Color(0xFF007AFF)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (on) activeBg else if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA))
                                    .clickable { oneHanded = mode; prefs.oneHandedMode = mode; PreviewTick.bump() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(tr(lbl), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = if (on) Color.White else text, maxLines = 1)
                            }
                        }
                    }
                }
                androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = (if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.55f))
                if (oneHanded != com.jboard.keyboard.layout.OneHandedMode.NORMAL) {
                    JboardSettingsSliderRow(
                        title = "One-Handed Width",
                        value = oneHandedWidth.toFloat(),
                        valueRange = 70f..92f,
                        onValueChange = { oneHandedWidth = it.toInt(); prefs.oneHandedWidthPercent = oneHandedWidth; PreviewTick.bump() },
                        valueDisplay = "$oneHandedWidth%"
                    )
                }
                JboardSettingsToggleRow(
                    title = "Split Keyboard",
                    subtitle = "Splits keys toward both thumbs on tablets, foldables, and wide landscape screens.",
                    checked = splitKeyboard,
                    onCheckedChange = { splitKeyboard = it; prefs.splitKeyboard = it; PreviewTick.bump() }
                )
                if (splitKeyboard) {
                    JboardSettingsToggleRow(
                        title = "Split in Phone Landscape",
                        checked = splitInLand,
                        onCheckedChange = { splitInLand = it; prefs.splitInLandscape = it }
                    )
                    JboardSettingsSliderRow(
                        title = "Split Center Gap",
                        value = splitGap.toFloat(),
                        valueRange = 10f..40f,
                        onValueChange = { splitGap = it.toInt(); prefs.splitGapPercent = splitGap; PreviewTick.bump() },
                        valueDisplay = "$splitGap%"
                    )
                }
                JboardSettingsToggleRow(
                    title = "Floating Keyboard",
                    subtitle = "Draggable keyboard on phones, landscape, and tablets. Tap ⤓ on the handle to dock back.",
                    checked = floating,
                    onCheckedChange = { floating = it; prefs.floatingKeyboard = it; PreviewTick.bump() },
                    showDivider = floating
                )
                if (floating) {
                    JboardSettingsSliderRow(
                        title = "Floating Width",
                        value = floatingWidth.toFloat(),
                        valueRange = 55f..100f,
                        onValueChange = { floatingWidth = it.toInt(); prefs.floatingWidthPercent = floatingWidth },
                        valueDisplay = "$floatingWidth%"
                    )
                    JboardSettingsSliderRow(
                        title = "Landscape Floating Width",
                        value = landFloatingWidth.toFloat(),
                        valueRange = 45f..95f,
                        onValueChange = { landFloatingWidth = it.toInt(); prefs.landscapeFloatingWidthPercent = landFloatingWidth },
                        valueDisplay = "$landFloatingWidth%"
                    )
                    JboardSettingsSliderRow(
                        title = "Floating Opacity",
                        value = floatingAlpha.toFloat(),
                        valueRange = 55f..100f,
                        onValueChange = { floatingAlpha = it.toInt(); prefs.floatingAlphaPercent = floatingAlpha },
                        valueDisplay = "$floatingAlpha%",
                        showDivider = false
                    )
                }
            }
        }
    }
}

/** Legacy entry kept for compatibility if referenced elsewhere. */
@Composable
fun SizeExtrasSection(prefs: KeyboardPreferences) {
    // All Portrait/Landscape sizing & ergonomic modes now live inside SizePositionStudioSheet.
}

// ------------------------------------------------------------------ Colour editor

/** Every part of the keyboard with its colour; tap one to change it. Light and dark are separate. */
@Composable
fun ColorEditorSheet(prefs: KeyboardPreferences, config: AppearanceConfig, onChange: (AppearanceConfig) -> Unit, onDone: () -> Unit) = CompactDialogText {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    var editDark by remember { mutableStateOf(dark) }
    var cfg by remember { mutableStateOf(config) }
    var editing by remember { mutableStateOf<ThemeElements.Element?>(null) }
    val base = remember(cfg, editDark) {
        val b = if (editDark) com.jboard.keyboard.theme.ThemeColors.Dark else com.jboard.keyboard.theme.ThemeColors.Light
        ThemeEngine.finish(ThemeEngine.apply(b, cfg.copy(colorsLight = emptyMap(), colorsDark = emptyMap())), cfg.copy(colorsLight = emptyMap(), colorsDark = emptyMap()), prefs.blueAccents)
    }
    val map = if (editDark) cfg.colorsDark else cfg.colorsLight
    fun update(m: Map<String, Int>) {
        // Colours only show with Custom Look on (an untouched Jboard look otherwise).
        cfg = if (editDark) cfg.copy(colorsDark = m, customEnabled = true) else cfg.copy(colorsLight = m, customEnabled = true)
        onChange(cfg)
    }
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).tapOutsideToClose(onDone),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.systemBarsPadding().padding(8.dp).widthIn(max = 460.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside().testTag("color_editor")
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Colour Editor", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text, modifier = Modifier.weight(1f))
                Text("Done", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = glassAccent(dark), modifier = Modifier.clickable { onDone() })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, d) in listOf("Light" to false, "Dark" to true)) {
                    val on = editDark == d
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                            .background(if (on) glassAccent(dark) else if (dark) Color(0xFF2C2C2E) else Color(0xFFE9E9EE))
                            .clickable { editDark = d }.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(label, fontSize = 15.sp, color = if (on) Color.White else text) }
                }
            }
            Text(
                "Turns on Custom Look. Light colours show with a light keyboard, dark ones with a dark keyboard.",
                fontSize = 12.sp, color = sub, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp).verticalScroll(rememberScrollState())) {
                for (el in ThemeElements.ALL) {
                    val mine = map[el.id]
                    val c = mine ?: ThemeElements.get(base, el.id)
                    Row(
                        Modifier.fillMaxWidth().clickable { editing = el }.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Swatch(c, 28.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(el.label, fontSize = 16.sp, color = text)
                            Text(if (mine != null) hex(c) else tr("Theme colour"), fontSize = 12.sp, color = sub)
                        }
                        if (mine != null) Text("Reset", fontSize = 14.sp, color = glassAccent(dark), modifier = Modifier.clickable { update(map - el.id) }.padding(6.dp))
                    }
                }
                if (map.isNotEmpty()) Text(
                    "Reset All", fontSize = 16.sp, color = Color(0xFFFF3B30),
                    modifier = Modifier.fillMaxWidth().clickable { update(emptyMap()) }.padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }
        }
    }
    editing?.let { el ->
        ColorPickerDialog(
            title = el.label,
            initial = map[el.id] ?: ThemeElements.get(base, el.id),
            onCancel = { editing = null },
            onPick = { picked -> update(map + (el.id to picked)); editing = null }
        )
    }
}

@Composable
private fun Swatch(c: Int, size: androidx.compose.ui.unit.Dp) {
    // A checkerboard under the colour shows its transparency.
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFFCCCCCC), Color.White, Color(0xFFCCCCCC))))
            .border(1.dp, Color(0x33000000), CircleShape)
    ) { Box(Modifier.fillMaxSize().background(Color(c))) }
}

private fun hex(c: Int) = "#" + String.format("%08X", c)

/** "#RRGGBB" or "#AARRGGBB" (with or without #), or null. */
fun parseHexColor(s: String): Int? {
    val h = s.trim().removePrefix("#")
    if (!h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
    return when (h.length) {
        6 -> (0xFF000000 or h.toLong(16)).toInt()
        8 -> h.toLong(16).toInt()
        3 -> (0xFF000000 or h.map { "$it$it" }.joinToString("").toLong(16)).toInt()
        else -> null
    }
}

/** Hue, saturation, brightness and transparency sliders plus a hex field. */
@Composable
fun ColorPickerDialog(title: String, initial: Int, onCancel: () -> Unit, onPick: (Int) -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var s by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    var a by remember { mutableFloatStateOf(ColorMath.alpha(initial) / 255f) }
    val color = ColorMath.withAlpha(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)), (a * 255).toInt())
    var hexText by remember { mutableStateOf(hex(initial)) }
    var hexFocusedEdit by remember { mutableStateOf(false) }
    if (!hexFocusedEdit) hexText = hex(color)
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).tapOutsideToClose(onCancel),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.systemBarsPadding().imePadding().padding(20.dp).widthIn(max = 380.dp).fillMaxWidth()
                .clip(RoundedCornerShape(16.dp)).background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside().padding(16.dp).testTag("color_picker")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Swatch(color, 44.dp)
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text, modifier = Modifier.padding(start = 12.dp).weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            @Composable
            fun slider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, onV: (Float) -> Unit) {
                Row { Text(label, fontSize = 13.sp, color = sub, modifier = Modifier.weight(1f)); Text(shown, fontSize = 13.sp, color = sub) }
                IOSSlider(value = value, valueRange = range, onValueChange = { hexFocusedEdit = false; onV(it) }, dark = dark)
            }
            slider("Hue", h, 0f..360f, "${h.toInt()}°") { h = it }
            slider("Saturation", s * 100f, 0f..100f, "${(s * 100).toInt()}%") { s = it / 100f }
            slider("Brightness", v * 100f, 0f..100f, "${(v * 100).toInt()}%") { v = it / 100f }
            slider("Opacity", a * 100f, 0f..100f, "${(a * 100).toInt()}%") { a = it / 100f }
            Spacer(Modifier.height(8.dp))
            BasicTextField(
                value = hexText,
                onValueChange = { t ->
                    hexFocusedEdit = true
                    hexText = t.take(9)
                    parseHexColor(t)?.let { c ->
                        val x = FloatArray(3); android.graphics.Color.colorToHSV(c, x)
                        h = x[0]; s = x[1]; v = x[2]; a = ColorMath.alpha(c) / 255f
                    }
                },
                singleLine = true,
                textStyle = TextStyle(color = text, fontSize = 15.sp, fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .background(if (dark) Color(0xFF2C2C2E) else Color(0xFFEFEFF4)).padding(10.dp).testTag("hex_field")
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (dark) Color(0xFF2C2C2E) else Color(0xFFE9E9EE))
                    .clickable { onCancel() }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) { Text("Cancel", fontSize = 16.sp, color = text) }
                Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(glassAccent(dark))
                    .clickable { onPick(color) }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                    Text("Use Colour", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Typing tab

/** Privacy: Incognito and private fields. */
@Composable
fun PrivacySection(prefs: KeyboardPreferences) {
    var incognito by remember { mutableStateOf(prefs.incognitoMode) }
    var auto by remember { mutableStateOf(prefs.autoIncognito) }
    JboardSectionHeader(title = "Incognito")
    JboardGroupedCard {
        JboardSettingsToggleRow(
            title = "Incognito Mode",
            subtitle = "Learns nothing you type: no new words, no word history, no recent emoji. Also in the ⋮ toolbar",
            checked = incognito,
            onCheckedChange = { incognito = it; prefs.incognitoMode = it }
        )
        JboardSettingsToggleRow(
            title = "Private Fields Go Incognito",
            subtitle = "Turns Incognito on by itself in apps that ask for it, like private browser tabs",
            checked = auto,
            onCheckedChange = { auto = it; prefs.autoIncognito = it },
            showDivider = false
        )
    }
}

// ------------------------------------------------------------------ Tools tab

/** Toolbar: which tools the ⋮ bar shows (editing keys too), and a ⋮ in the prediction bar. */
@Composable
fun ToolbarSection(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    var tools by remember { mutableStateOf(prefs.toolbarTools) }
    var inBar by remember { mutableStateOf(prefs.toolsButtonInBar) }
    JboardSectionHeader(title = "Toolbar")
    JboardGroupedCard {
        JboardSettingsActionRow(
            title = "Toolbar Tools",
            subtitle = "Pick and order the ⋮ bar's tools: cut, copy, paste, select, arrows, word and page jumps, undo, autocorrect and more",
            trailingText = "${tools.size}",
            onClick = { dialogs.overlay { ToolbarToolsSheet(tools, onDone = { picked -> tools = picked; prefs.toolbarTools = picked; dialogs.close() }) } }
        )
        JboardSettingsToggleRow(
            title = "⋮ in the Prediction Bar",
            subtitle = "A ⋮ button next to the clipboard opens the toolbar, with or without the Tools key",
            checked = inBar,
            onCheckedChange = { inBar = it; prefs.toolsButtonInBar = it },
            showDivider = false
        )
    }
}

/** Every tool with a check mark; the picked ones can be moved up and down. */
@Composable
fun ToolbarToolsSheet(current: List<String>, onDone: (List<String>) -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    var picked by remember { mutableStateOf(current.filter { ToolCatalog.byId(it) != null }) }
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val context = LocalContext.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).tapOutsideToClose { onDone(picked) },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.systemBarsPadding().padding(8.dp).widthIn(max = 460.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside().testTag("toolbar_sheet")
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Toolbar Tools", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text, modifier = Modifier.weight(1f))
                Text("Reset", fontSize = 15.sp, color = glassAccent(dark), modifier = Modifier.clickable { picked = KeyboardPreferences.DEFAULT_TOOLS }.padding(end = 16.dp))
                Text("Done", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = glassAccent(dark), modifier = Modifier.clickable { onDone(picked) })
            }
            Text("Tap to add or remove. ↑ ↓ change the order. Editing tools keep the bar open.", fontSize = 12.sp, color = sub,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.6f).dp).verticalScroll(rememberScrollState())) {
                val ordered = picked.mapNotNull { ToolCatalog.byId(it) } + ToolCatalog.ALL.filter { it.id !in picked }
                for (item in ordered) {
                    val on = item.id in picked
                    val idx = picked.indexOf(item.id)
                    Row(
                        Modifier.fillMaxWidth().clickable { picked = if (on) picked - item.id else picked + item.id }
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val res = context.resources.getIdentifier(item.icon, "drawable", context.packageName)
                        if (res != 0) androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(res), null,
                            tint = if (on) text else sub, modifier = Modifier.size(22.dp))
                        Text(item.label, fontSize = 16.sp, color = if (on) text else sub, modifier = Modifier.padding(start = 12.dp).weight(1f))
                        if (on) {
                            Text("↑", fontSize = 19.sp, color = if (idx > 0) glassAccent(dark) else sub.copy(alpha = 0.3f),
                                modifier = Modifier.clickable(enabled = idx > 0) {
                                    picked = picked.toMutableList().also { java.util.Collections.swap(it, idx, idx - 1) }
                                }.padding(horizontal = 10.dp, vertical = 4.dp))
                            Text("↓", fontSize = 19.sp, color = if (idx < picked.lastIndex) glassAccent(dark) else sub.copy(alpha = 0.3f),
                                modifier = Modifier.clickable(enabled = idx < picked.lastIndex) {
                                    picked = picked.toMutableList().also { java.util.Collections.swap(it, idx, idx + 1) }
                                }.padding(horizontal = 10.dp, vertical = 4.dp))
                            Text("✓", fontSize = 18.sp, color = glassAccent(dark), modifier = Modifier.padding(start = 4.dp, end = 8.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Metadata for customizable items in the Hold Emoji / Globe Quick Menu. */
object GlobeMenuCatalog {
    data class Item(val id: String, val label: String, val icon: String)

    val ALL: List<Item> = listOf(
        Item("languages", "Languages", "ic_globe"),
        Item("settings", "Keyboard Settings…", "ic_settings"),
        Item("one_handed", "One-Handed Mode", "ic_onehand_left"),
        Item("clipboard", "Clipboard", "ic_clipboard"),
        Item("floating", "Floating Keyboard", "ic_float"),
        Item("incognito", "Incognito Mode", "ic_t_incognito"),
        Item("dictation", "Dictation", "ic_dictation"),
        Item("top_bar", "Top Bar", "ic_more_vert"),
        Item("undo", "Undo", "ic_undo"),
        Item("emoji", "Emoji", "ic_emoji"),
        Item("text_edit", "Text Editing", "ic_t_left")
    )

    fun byId(id: String): Item? = ALL.firstOrNull { it.id == id }
}

/** Metadata for customizable items in the Hold Period (.) Quick Menu. */
object PeriodMenuCatalog {
    data class Item(val id: String, val label: String, val icon: String)

    val ALL: List<Item> = listOf(
        Item("punctuation", "Quick Punctuation", "ic_more"),
        Item("clipboard", "Clipboard", "ic_clipboard"),
        Item("text_edit", "Text Editing", "ic_t_left"),
        Item("numpad", "Numpad", "ic_number"),
        Item("dictation", "Dictation", "ic_dictation"),
        Item("undo", "Undo", "ic_undo"),
        Item("top_bar", "Top Bar", "ic_more_vert"),
        Item("incognito", "Incognito Mode", "ic_t_incognito"),
        Item("settings", "Keyboard Settings…", "ic_settings"),
        Item("floating", "Floating Keyboard", "ic_float"),
        Item("one_handed", "One-Handed Mode", "ic_onehand_left"),
        Item("languages", "Languages", "ic_globe")
    )

    fun byId(id: String): Item? = ALL.firstOrNull { it.id == id }
}

/** Editor sheet for the Hold Period (.) Quick Menu: toggle items, reorder with ↑ ↓, or reset. */
@Composable
fun PeriodMenuEditorSheet(current: List<String>, onDone: (List<String>) -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    val activeBg = if (dark) Color(0xFF0A84FF) else Color(0xFF007AFF)
    var picked by remember {
        mutableStateOf(
            current.filter { PeriodMenuCatalog.byId(it) != null }
                .distinct()
                .ifEmpty { KeyboardPreferences.DEFAULT_PERIOD_MENU_ITEMS }
        )
    }
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val context = LocalContext.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).tapOutsideToClose { onDone(picked) },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.systemBarsPadding().padding(8.dp).widthIn(max = 460.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside().testTag("period_menu_sheet")
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Quick Menu (Hold Period .)"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                Text(
                    tr("Reset"),
                    fontSize = 15.sp,
                    color = activeBg,
                    modifier = Modifier.clickable { picked = KeyboardPreferences.DEFAULT_PERIOD_MENU_ITEMS }.padding(end = 16.dp)
                )
                Text(
                    tr("Done"),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = activeBg,
                    modifier = Modifier.clickable { onDone(picked) }
                )
            }
            Text(
                tr("Tap to add or remove. ↑ ↓ change the order. At least one item stays active."),
                fontSize = 12.sp,
                color = sub,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.6f).dp).verticalScroll(rememberScrollState())) {
                val ordered = picked.mapNotNull { PeriodMenuCatalog.byId(it) } +
                    KeyboardPreferences.ALL_PERIOD_MENU_ITEMS
                        .filter { it !in picked }
                        .mapNotNull { PeriodMenuCatalog.byId(it) }
                for (item in ordered) {
                    val on = item.id in picked
                    val idx = picked.indexOf(item.id)
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                picked = if (on) {
                                    if (picked.size > 1) picked - item.id else picked
                                } else {
                                    picked + item.id
                                }
                            }
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val res = context.resources.getIdentifier(item.icon, "drawable", context.packageName)
                        if (res != 0) androidx.compose.material3.Icon(
                            androidx.compose.ui.res.painterResource(res),
                            null,
                            tint = if (on) text else sub,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(tr(item.label), fontSize = 16.sp, color = if (on) text else sub, modifier = Modifier.padding(start = 12.dp).weight(1f))
                        if (on) {
                            Text(
                                "↑",
                                fontSize = 19.sp,
                                color = if (idx > 0) activeBg else sub.copy(alpha = 0.3f),
                                modifier = Modifier.clickable(enabled = idx > 0) {
                                    val m = picked.toMutableList()
                                    val t = m[idx - 1]; m[idx - 1] = m[idx]; m[idx] = t
                                    picked = m
                                }.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            Text(
                                "↓",
                                fontSize = 19.sp,
                                color = if (idx < picked.lastIndex) activeBg else sub.copy(alpha = 0.3f),
                                modifier = Modifier.clickable(enabled = idx < picked.lastIndex) {
                                    val m = picked.toMutableList()
                                    val t = m[idx + 1]; m[idx + 1] = m[idx]; m[idx] = t
                                    picked = m
                                }.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            Text("✓", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = activeBg, modifier = Modifier.padding(horizontal = 8.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Editor sheet for the Hold Emoji / Globe Quick Menu: toggle items, reorder with ↑ ↓, or reset. */
@Composable
fun GlobeMenuEditorSheet(current: List<String>, onDone: (List<String>) -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    var picked by remember {
        mutableStateOf(
            current.filter { GlobeMenuCatalog.byId(it) != null }
                .distinct()
                .ifEmpty { KeyboardPreferences.DEFAULT_GLOBE_MENU_ITEMS }
        )
    }
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val context = LocalContext.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).tapOutsideToClose { onDone(picked) },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.systemBarsPadding().padding(8.dp).widthIn(max = 460.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside().testTag("globe_menu_sheet")
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Quick Menu", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text, modifier = Modifier.weight(1f))
                Text(
                    "Reset",
                    fontSize = 15.sp,
                    color = glassAccent(dark),
                    modifier = Modifier.clickable { picked = KeyboardPreferences.DEFAULT_GLOBE_MENU_ITEMS }.padding(end = 16.dp)
                )
                Text(
                    "Done",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = glassAccent(dark),
                    modifier = Modifier.clickable { onDone(picked) }
                )
            }
            Text(
                "Tap to add or remove. ↑ ↓ change the order. At least one item stays active.",
                fontSize = 12.sp,
                color = sub,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.6f).dp).verticalScroll(rememberScrollState())) {
                val ordered = picked.mapNotNull { GlobeMenuCatalog.byId(it) } +
                    KeyboardPreferences.ALL_GLOBE_MENU_ITEMS
                        .filter { it !in picked }
                        .mapNotNull { GlobeMenuCatalog.byId(it) }
                for (item in ordered) {
                    val on = item.id in picked
                    val idx = picked.indexOf(item.id)
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                picked = if (on) {
                                    if (picked.size > 1) picked - item.id else picked
                                } else {
                                    picked + item.id
                                }
                            }
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val res = context.resources.getIdentifier(item.icon, "drawable", context.packageName)
                        if (res != 0) androidx.compose.material3.Icon(
                            androidx.compose.ui.res.painterResource(res),
                            null,
                            tint = if (on) text else sub,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(item.label, fontSize = 16.sp, color = if (on) text else sub, modifier = Modifier.padding(start = 12.dp).weight(1f))
                        if (on) {
                            Text(
                                "↑",
                                fontSize = 19.sp,
                                color = if (idx > 0) glassAccent(dark) else sub.copy(alpha = 0.3f),
                                modifier = Modifier.clickable(enabled = idx > 0) {
                                    picked = picked.toMutableList().also { java.util.Collections.swap(it, idx, idx - 1) }
                                }.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                            Text(
                                "↓",
                                fontSize = 19.sp,
                                color = if (idx < picked.lastIndex) glassAccent(dark) else sub.copy(alpha = 0.3f),
                                modifier = Modifier.clickable(enabled = idx < picked.lastIndex) {
                                    picked = picked.toMutableList().also { java.util.Collections.swap(it, idx, idx + 1) }
                                }.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                            Text("✓", fontSize = 18.sp, color = glassAccent(dark), modifier = Modifier.padding(start = 4.dp, end = 8.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Clipboard › Delete Old Items. */
@Composable
fun ClipboardExpiryRow(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    var minutes by remember { mutableIntStateOf(prefs.clipboardExpiryMinutes) }
    val choices = listOf(0 to "Never", 5 to "After 5 Minutes", 15 to "After 15 Minutes", 60 to "After 1 Hour", 1440 to "After 1 Day", 10080 to "After 1 Week")
    JboardSettingsActionRow(
        title = "Delete Old Clipboard Items",
        subtitle = "Pinned items always stay",
        trailingText = choices.firstOrNull { it.first == minutes }?.second ?: "${minutes} min",
        onClick = {
            dialogs.sheet(JboardActionSheetSpec("Delete Old Clipboard Items", choices.map { it.second }, choices.indexOfFirst { it.first == minutes }) { which ->
                minutes = choices[which].first; prefs.clipboardExpiryMinutes = minutes
            })
        }
    )
}

// ------------------------------------------------------------------ Languages tab

/** Keys & Popups: space bar text, link & email keys, symbol hints, popup order, custom layouts. */
@Composable
fun KeysPopupsSection(
    prefs: KeyboardPreferences, dialogs: SettingsDialogs,
    popupDelay: Int = prefs.longPressDelayMs, onPopupDelay: (Int) -> Unit = { prefs.longPressDelayMs = it },
    symbolHints: Boolean = prefs.symbolHints, onSymbolHints: (Boolean) -> Unit = { prefs.symbolHints = it },
    onQuickSymbols: () -> Unit = {}
) {
    var spaceText by remember { mutableStateOf(prefs.spaceBarText) }
    var webKeys by remember { mutableStateOf(prefs.webKeys) }
    var hints by remember(symbolHints) { mutableStateOf(symbolHints) }
    var order by remember { mutableStateOf(prefs.popupOrder) }
    var layoutsTick by remember { mutableIntStateOf(0) }
    val orders = listOf("hint" to "Hint First", "accents" to "Accents First", "mine" to "Yours First")
    val context = LocalContext.current
    JboardSectionHeader(title = "Keys & Popups")
    JboardGroupedCard {
        // Fewer taps (Reddit): numbers and symbols one hold away on the letters, with quick popups.
        JboardSettingsActionRow(
            title = "Numbers & Symbols on Letters",
            subtitle = "One tap: hold q–p for 1–0 and the other letters for symbols like @ # & ( ) ! ?, with popups after 200 ms",
            showChevron = false,
            onClick = {
                prefs.longPressNumbers = true
                prefs.symbolHints = true
                prefs.longPressDelayMs = 200
                hints = true
                onSymbolHints(true)
                onPopupDelay(200)
                onQuickSymbols()
                toast(context, "Numbers and symbols are now on the letter keys")
            }
        )
        JboardSettingsSliderRow(
            title = "Popup Delay",
            value = popupDelay.toFloat(),
            valueRange = 100f..900f,
            onValueChange = { onPopupDelay((it / 25f).toInt() * 25) },
            valueDisplay = "$popupDelay ms"
        )
        JboardSettingsActionRow(
            title = "Space Bar Text",
            subtitle = spaceText.ifBlank { "Your own word on the space bar (empty like Jboard)" },
            onClick = {
                dialogs.alert(IOSAlertSpec(title = "Space Bar Text", message = "Up to 24 characters. Leave empty for a plain space bar.",
                    inputInitial = spaceText, inputHint = "space", confirmText = "Save", dismissText = "Cancel") { v ->
                    prefs.spaceBarText = v.trim(); spaceText = prefs.spaceBarText; PreviewTick.bump()
                })
            }
        )
        JboardSettingsToggleRow(
            title = "Link & Email Keys",
            subtitle = "Address fields get / and . next to the space bar, email fields @ and . (like Jboard). Hold . for .com, .org, .net…",
            checked = webKeys,
            onCheckedChange = { webKeys = it; prefs.webKeys = it }
        )
        JboardSettingsToggleRow(
            title = "Symbol Hints",
            subtitle = "Small symbols on the letter keys; hold a key for its symbol (Gboard style)",
            checked = hints,
            onCheckedChange = { hints = it; onSymbolHints(it) }
        )
        JboardSettingsActionRow(
            title = "Popup Order",
            subtitle = "What comes first when you hold a key. Set a key's own hint in Customize Keys",
            trailingText = orders.firstOrNull { it.first == order }?.second,
            onClick = {
                dialogs.sheet(JboardActionSheetSpec("Popup Order", orders.map { it.second }, orders.indexOfFirst { it.first == order }) { which ->
                    order = orders[which].first; prefs.popupOrder = order
                })
            }
        )
        JboardSettingsActionRow(
            title = "Custom Layouts",
            subtitle = "Your own letters, 123 and #+= pages from text or a JSON file",
            trailingText = if (layoutsTick >= 0 && customPages(prefs).isNotEmpty()) "Custom" else "Standard",
            onClick = { dialogs.overlay { CustomLayoutsSheet(prefs, dialogs) { dialogs.close(); layoutsTick++ } } },
            showDivider = false
        )
    }
}

private fun customPages(prefs: KeyboardPreferences): List<String> =
    (listOf("numbers", "symbols") + LanguageLayout.entries.map { "letters_" + it.name }).filter { prefs.customPage(it) != null }

/** The three pages of the current keyboard, each editable, importable, exportable and resettable. */
@Composable
fun CustomLayoutsSheet(prefs: KeyboardPreferences, dialogs: SettingsDialogs, onDone: () -> Unit) = CompactDialogText {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val lang = prefs.activeLanguage
    var tick by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf("numbers") }
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val t = try { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } catch (_: Exception) { null }
        val problem = t?.let { CustomLayouts.problem(it) } ?: "Couldn't open that file."
        if (t != null && CustomLayouts.problem(t) == null) { prefs.setCustomPage(target, t); tick++; toast(context, "Layout imported") }
        else dialogs.alert(IOSAlertSpec(title = "Couldn't Use This Layout", message = problem, confirmText = "OK"))
    }
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val body = prefs.customPage(target) ?: CustomLayouts.defaultText(target.substringBefore('_'), lang)
        try { context.contentResolver.openOutputStream(uri)?.use { it.write(body.toByteArray()) }; toast(context, "Layout saved") } catch (_: Exception) {}
    }
    val pages = listOf("letters_" + lang.name to tr("Letters ({0})").replace("{0}", lang.shortName), "numbers" to tr("123 Page"), "symbols" to tr("#+= Page"))
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).tapOutsideToClose(onDone),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.systemBarsPadding().padding(8.dp).widthIn(max = 460.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside().testTag("custom_layouts")
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Custom Layouts", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text, modifier = Modifier.weight(1f))
                Text("Done", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = glassAccent(dark), modifier = Modifier.clickable { onDone() })
            }
            Text(
                "One row per line, keys split by spaces. Add a key's hold popup after a bar: e|é,è,ê. Shift, delete and the bottom row are added for you. JSON works too.",
                fontSize = 12.sp, color = sub, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            tick.hashCode()
            for ((page, name) in pages) {
                val custom = prefs.customPage(page) != null
                Row(
                    Modifier.fillMaxWidth().clickable {
                        target = page
                        val opts = listOf("Edit", "Import from File", "Save to File") + if (custom) listOf("Use Standard Layout") else emptyList()
                        dialogs.sheet(JboardActionSheetSpec(name, opts) { which ->
                            when (which) {
                                0 -> editing = page
                                1 -> importLauncher.launch(arrayOf("text/plain", "application/json", "application/octet-stream", "*/*"))
                                2 -> exportLauncher.launch("$page.txt")
                                3 -> { prefs.setCustomPage(page, null); tick++ }
                            }
                        })
                    }.padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(name, fontSize = 16.sp, color = text, modifier = Modifier.weight(1f))
                    Text(if (custom) "Custom" else "Standard", fontSize = 15.sp, color = sub)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    editing?.let { page ->
        LayoutTextEditor(
            title = pages.firstOrNull { it.first == page }?.second ?: page,
            initial = prefs.customPage(page) ?: CustomLayouts.defaultText(page.substringBefore('_'), lang),
            onCancel = { editing = null },
            onSave = { t -> prefs.setCustomPage(page, t); editing = null; tick++ }
        )
    }
}

/** A text box for a layout, checked as you type. */
@Composable
fun LayoutTextEditor(title: String, initial: String, onCancel: () -> Unit, onSave: (String) -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    var value by remember { mutableStateOf(initial) }
    val problem = CustomLayouts.problem(value)
    val text = if (dark) IOSDarkText else IOSLightText
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).tapOutsideToClose(onCancel),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.systemBarsPadding().imePadding().padding(16.dp).widthIn(max = 460.dp).fillMaxWidth()
                .clip(RoundedCornerShape(16.dp)).background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside().padding(16.dp).testTag("layout_editor_text")
        ) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text)
            Spacer(Modifier.height(10.dp))
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                textStyle = TextStyle(color = text, fontSize = 15.sp, fontFamily = FontFamily.Monospace, lineHeight = 22.sp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 260.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (dark) Color(0xFF2C2C2E) else Color(0xFFEFEFF4)).padding(10.dp).testTag("layout_text")
            )
            Text(problem ?: tr("Looks good."), fontSize = 12.sp, color = if (problem != null) Color(0xFFFF3B30) else Color(0xFF34C759),
                modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (dark) Color(0xFF2C2C2E) else Color(0xFFE9E9EE))
                    .clickable { onCancel() }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) { Text("Cancel", fontSize = 16.sp, color = text) }
                Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (problem == null) glassAccent(dark) else Color(0xFF8E8E93))
                    .clickable(enabled = problem == null) { onSave(value) }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                    Text("Save", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
    }
}

/** Word Lists: import a list of words for a keyboard language, see and delete them. */
@Composable
fun WordListsSection(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    val context = LocalContext.current
    var lists by remember { mutableStateOf(ImportedDictionaries.list(context)) }
    var target by remember { mutableStateOf(prefs.activeLanguage) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val lang = target
        scope.launch {
            val n = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.useLines { ImportedDictionaries.import(context, lang, it) } ?: 0
                } catch (_: Exception) { -1 }
            }
            if (n > 0) {
                lists = ImportedDictionaries.list(context)
                com.jboard.keyboard.dictionary.DictionaryEngine.shared(context).reloadLanguage(lang)
                dialogs.alert(IOSAlertSpec(title = "Word List Added", message = tr("{0} words for {1}.").replace("{0}", "%,d".format(n)).replace("{1}", lang.shortName), confirmText = "OK"))
            } else dialogs.alert(IOSAlertSpec(title = "No Words Found", message = "Use a text file with one word per line (a number after each word is fine), or an Android dictionary .txt file.", confirmText = "OK"))
        }
    }
    JboardSectionHeader(title = "Word Lists")
    JboardGroupedCard {
        JboardSettingsActionRow(
            title = "Import Word List",
            subtitle = "Add your own words to a keyboard: a text file, one word per line. Hindi and Thai use it for autocorrect too",
            onClick = {
                val langs = prefs.enabledLanguages.filter { ImportedDictionaries.canImport(it) }.ifEmpty { LanguageLayout.entries.filter { ImportedDictionaries.canImport(it) } }
                dialogs.sheet(JboardActionSheetSpec("Import Word List", langs.map { it.localName }) { which ->
                    target = langs[which]
                    launcher.launch(arrayOf("text/plain", "text/*", "application/octet-stream", "*/*"))
                })
            },
            showDivider = lists.isNotEmpty()
        )
        lists.forEachIndexed { i, (lang, n) ->
            JboardSettingsActionRow(
                title = lang.localName,
                subtitle = tr("{0} words").replace("{0}", "%,d".format(n)),
                trailingText = "Delete",
                showChevron = false,
                onClick = {
                    dialogs.alert(IOSAlertSpec(title = tr("Delete {0}?").replace("{0}", lang.shortName), confirmText = "Delete", dismissText = "Cancel", destructive = true) {
                        ImportedDictionaries.delete(context, lang)
                        lists = ImportedDictionaries.list(context)
                        com.jboard.keyboard.dictionary.DictionaryEngine.shared(context).reloadLanguage(lang)
                    })
                },
                showDivider = i < lists.lastIndex
            )
        }
    }
}

// ------------------------------------------------------------------ Jboard extensions

/** Clears persisted per-key Adaptive Touch Offset calibration files and signals the IME process. */
object TouchOffsetResetter {
    private const val OFFSETS_FILE = "touch_offsets.json"
    const val PREF_RESET_AT = "touch_offsets_reset_at"

    fun reset(context: android.content.Context): Long {
        val candidates = listOf(
            java.io.File(context.filesDir, OFFSETS_FILE),
            java.io.File(java.io.File(context.filesDir, "jboard_core"), OFFSETS_FILE)
        )
        for (f in candidates) {
            if (f.exists()) runCatching { f.delete() }
        }
        val now = System.currentTimeMillis()
        context.getSharedPreferences("jboard_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .putLong(PREF_RESET_AT, now)
            .apply()
        return now
    }
}

/** Dynamic Hit-Target Resizing & Adaptive Touch Offset (+ Reset) in the Typing tab. */
@Composable
fun TouchAccuracySection(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    val context = LocalContext.current
    var dynamicHitTarget by remember { mutableStateOf(prefs.dynamicHitTarget) }
    var adaptiveOffset by remember { mutableStateOf(prefs.adaptiveTouchOffset) }
    JboardSectionHeader(title = "Touch Accuracy")
    JboardGroupedCard {
        JboardSettingsToggleRow(
            title = "Dynamic Hit-Target Resizing",
            subtitle = "Invisibly expands likely next-letter touch targets based on the word you are typing",
            checked = dynamicHitTarget,
            onCheckedChange = {
                dynamicHitTarget = it
                prefs.dynamicHitTarget = it
            }
        )
        JboardSettingsToggleRow(
            title = "Adaptive Touch Offset",
            subtitle = "Learns your personal thumb landing offset per key on-device",
            checked = adaptiveOffset,
            onCheckedChange = {
                adaptiveOffset = it
                prefs.adaptiveTouchOffset = it
            }
        )
        JboardSettingsActionRow(
            title = "Reset Learned Touch Offsets",
            subtitle = "Clears your learned per-key thumb offset calibration",
            titleColor = Color(0xFFFF3B30),
            showChevron = false,
            showDivider = false,
            onClick = {
                dialogs.alert(
                    IOSAlertSpec(
                        title = "Reset Learned Touch Offsets?",
                        message = "Your per-key thumb offset calibration will be cleared and start fresh.",
                        confirmText = "Reset",
                        dismissText = "Cancel",
                        destructive = true,
                        onConfirm = {
                            TouchOffsetResetter.reset(context)
                            toast(context, "Learned touch offsets reset")
                        }
                    )
                )
            }
        )
    }
}

/** Vietnamese Telex tone placement toggle in the Languages tab. */
@Composable
fun VietnameseTelexSection(prefs: KeyboardPreferences) {
    var modernIosTone by remember { mutableStateOf(prefs.viModernIosTone) }
    JboardSectionHeader(title = "Vietnamese Telex")
    JboardGroupedCard {
        JboardSettingsToggleRow(
            title = "Vietnamese Tone Style (Modern Jboard)",
            subtitle = if (modernIosTone) "Modern Jboard placement: hoà, khoẻ, thuỷ" else "Classic placement: hòa, khỏe, thủy",
            checked = modernIosTone,
            onCheckedChange = {
                modernIosTone = it
                prefs.viModernIosTone = it
            },
            showDivider = false
        )
    }
}

/** Korean 2-beolsik tense consonant shortcuts in the Languages tab. */
@Composable
fun KoreanKeyboardSection(prefs: KeyboardPreferences) {
    var longPressTense by remember { mutableStateOf(prefs.koreanLongPressTense) }
    var doubleTapTense by remember { mutableStateOf(prefs.koreanDoubleTapTense) }
    JboardSectionHeader(title = "Korean (2-Beolsik)")
    JboardGroupedCard {
        JboardSettingsToggleRow(
            title = "Long-Press for Tense Consonants",
            subtitle = "Hold ㅂ ㅈ ㄷ ㄱ ㅅ ㅐ ㅔ to type ㅃ ㅉ ㄸ ㄲ ㅆ ㅒ ㅖ",
            checked = longPressTense,
            onCheckedChange = {
                longPressTense = it
                prefs.koreanLongPressTense = it
            }
        )
        JboardSettingsToggleRow(
            title = "Double-Tap for Tense Consonants",
            subtitle = "Tap ㅂ ㅈ ㄷ ㄱ ㅅ twice quickly to type ㅃ ㅉ ㄸ ㄲ ㅆ",
            checked = doubleTapTense,
            onCheckedChange = {
                doubleTapTense = it
                prefs.koreanDoubleTapTense = it
            },
            showDivider = false
        )
    }
}

/** Text Replacement with global & per-shortcut Instant Expand plus SAF JSON Export/Import. */
@Composable
fun TextReplacementSection(
    prefs: KeyboardPreferences,
    replacements: com.jboard.keyboard.dictionary.TextReplacementManager,
    dialogs: SettingsDialogs
) {
    val context = LocalContext.current
    var globalInstant by remember { mutableStateOf(prefs.globalInstantExpand) }
    var shortcutCount by remember { mutableIntStateOf(replacements.getAllEntries().size) }

    val exportJsonLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val userDb = com.jboard.keyboard.dictionary.UserDictionaryDb.getInstance(context)
            val payload = replacements.exportToJson(userDb)
            context.contentResolver.openOutputStream(uri)?.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            toast(context, "Shortcuts & dictionary exported")
        } catch (e: Exception) {
            toast(context, "Export failed: ${e.message}")
        }
    }

    val importJsonLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: error("Unable to read file")
            val userDb = com.jboard.keyboard.dictionary.UserDictionaryDb.getInstance(context)
            val summary = replacements.importFromJson(text, userDb)
            globalInstant = replacements.globalInstantExpand
            shortcutCount = replacements.getAllEntries().size
            toast(context, "Imported ${summary.shortcutsImported} shortcuts and ${summary.personalWordsImported} words")
        } catch (e: Exception) {
            dialogs.alert(
                IOSAlertSpec(
                    title = "Import Failed",
                    message = "Pick a valid Jboard JSON export file. (${e.message ?: "parse error"})",
                    confirmText = "OK"
                )
            )
        }
    }

    JboardSectionHeader(title = "Text Replacement & Backup")
    JboardGroupedCard {
        JboardSettingsActionRow(
            title = "Text Replacement",
            subtitle = "Manage shortcuts and per-shortcut Instant Expand",
            trailingText = "$shortcutCount",
            onClick = {
                dialogs.overlay {
                    TextReplacementSheet(
                        replacements = replacements,
                        dialogs = dialogs,
                        onChanged = { shortcutCount = replacements.getAllShortcuts().size },
                        onDone = {
                            shortcutCount = replacements.getAllShortcuts().size
                            dialogs.close()
                        }
                    )
                }
            }
        )
        JboardSettingsToggleRow(
            title = "Instant Expand Shortcuts",
            subtitle = "Expand all shortcuts immediately as you type, without waiting for Space or punctuation",
            checked = globalInstant,
            onCheckedChange = {
                globalInstant = it
                prefs.globalInstantExpand = it
            }
        )
        JboardSettingsActionRow(
            title = "Export Shortcuts & Dictionary (JSON)",
            subtitle = "Save Text Replacement rules and personal dictionary via Storage Access Framework",
            onClick = { exportJsonLauncher.launch("jboard-shortcuts-dictionary.json") }
        )
        JboardSettingsActionRow(
            title = "Import Shortcuts & Dictionary (JSON)",
            subtitle = "Restore shortcuts and personal dictionary from a JSON file",
            showDivider = false,
            onClick = { importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
        )
    }
}

/** Full-screen overlay to add/remove shortcuts with Language scope and Instant Expand. */
@Composable
fun TextReplacementSheet(
    replacements: com.jboard.keyboard.dictionary.TextReplacementManager,
    dialogs: SettingsDialogs,
    onChanged: () -> Unit,
    onDone: () -> Unit
) = CompactDialogText {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val activeBg = if (dark) Color(0xFF0A84FF) else Color(0xFF007AFF)
    val inactiveBg = if (dark) Color(0xFF2C2C2E) else Color(0xFFE9E9EE)

    var tick by remember { mutableIntStateOf(0) }
    val entries = remember(tick) { replacements.getAllEntries().sortedBy { it.shortcut } }

    // Inline Add Shortcut form state (replaces single-field alert so user can choose Language cleanly!)
    var showAddForm by remember { mutableStateOf(false) }
    var newShortcut by remember { mutableStateOf("") }
    var newPhrase by remember { mutableStateOf("") }
    var newLang by remember { mutableStateOf("vi") }
    var newInstant by remember { mutableStateOf(false) }

    val langChoices = listOf(
        com.jboard.keyboard.dictionary.TextReplacementManager.LANG_ALL to "All",
        "vi" to "Tiếng Việt",
        "en" to "English",
        "ko" to "한국어"
    )
    fun langBadge(lang: String): String = when (lang) {
        "vi" -> "VI"
        "en" -> "EN"
        "ko" -> "KO"
        else -> "ALL"
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).tapOutsideToClose(onDone),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.systemBarsPadding().padding(8.dp).widthIn(max = 460.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside().testTag("text_replacement_sheet")
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Text Replacement"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text, modifier = Modifier.weight(1f))
                Text(
                    tr(if (showAddForm) "Cancel" else "Add"),
                    fontSize = 16.sp,
                    color = activeBg,
                    modifier = Modifier.clickable {
                        showAddForm = !showAddForm
                        if (!showAddForm) { newShortcut = ""; newPhrase = ""; newInstant = false }
                    }.padding(end = 16.dp)
                )
                Text(tr("Done"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = activeBg, modifier = Modifier.clickable { onDone() })
            }

            if (showAddForm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7))
                        .padding(12.dp)
                ) {
                    Text(tr("Shortcut"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = sub)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 8.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (dark) Color(0xFF2C2C2E) else Color.White)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = newShortcut,
                            onValueChange = { newShortcut = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = text, fontSize = 15.sp),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(activeBg),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (newShortcut.isEmpty()) Text(tr("e.g. h or omw"), fontSize = 15.sp, color = sub)
                    }

                    Text(tr("Phrase"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = sub)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 10.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (dark) Color(0xFF2C2C2E) else Color.White)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = newPhrase,
                            onValueChange = { newPhrase = it },
                            singleLine = false,
                            maxLines = 3,
                            textStyle = androidx.compose.ui.text.TextStyle(color = text, fontSize = 15.sp),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(activeBg),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (newPhrase.isEmpty()) Text(tr("e.g. giờ or On my way!"), fontSize = 15.sp, color = sub)
                    }

                    Text(tr("Apply for language"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = sub)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for ((code, label) in langChoices) {
                            val selected = newLang == code
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) activeBg else inactiveBg)
                                    .clickable { newLang = code }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = tr(label),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    color = if (selected) Color.White else text
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (newInstant) activeBg else inactiveBg)
                                .clickable { newInstant = !newInstant }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                tr("Instant"),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (newInstant) Color.White else sub
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(activeBg)
                                .clickable {
                                    // Support both separate fields AND "h = giờ" pasted into the first field!
                                    val (s, p) = if (newPhrase.isBlank() && newShortcut.contains('=')) {
                                        val parts = newShortcut.split("=", limit = 2).map { it.trim() }
                                        parts[0] to parts.getOrElse(1) { "" }
                                    } else {
                                        newShortcut.trim() to newPhrase.trim()
                                    }
                                    if (s.isNotEmpty() && p.isNotEmpty()) {
                                        replacements.addOrUpdateShortcut(s, p, instant = newInstant, lang = newLang)
                                        tick++
                                        onChanged()
                                        newShortcut = ""
                                        newPhrase = ""
                                        newInstant = false
                                        showAddForm = false
                                        toast(context, tr("Shortcut saved"))
                                    } else {
                                        toast(context, tr("Enter both shortcut and phrase"))
                                    }
                                }
                                .padding(horizontal = 18.dp, vertical = 8.dp)
                        ) {
                            Text(tr("Save"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                }
            }

            Text(
                tr("Tap Instant on any shortcut to expand it immediately without pressing Space. Tap a shortcut to delete it."),
                fontSize = 12.sp,
                color = sub,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.50f).dp).verticalScroll(rememberScrollState())) {
                if (entries.isEmpty()) {
                    Text(
                        tr("No shortcuts yet. Tap Add to create one."),
                        fontSize = 14.sp,
                        color = sub,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    for (entry in entries) {
                        val isInstant = entry.instant
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    dialogs.alert(
                                        IOSAlertSpec(
                                            title = "Delete “${entry.shortcut}”?",
                                            message = entry.phrase,
                                            confirmText = "Delete",
                                            dismissText = "Cancel",
                                            destructive = true,
                                            onConfirm = {
                                                replacements.deleteShortcut(entry.shortcut)
                                                tick++
                                                onChanged()
                                            }
                                        )
                                    )
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(entry.shortcut, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = text)
                                    Box(
                                        Modifier
                                            .padding(start = 6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(inactiveBg)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(langBadge(entry.lang), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = sub)
                                    }
                                }
                                Text(entry.phrase, fontSize = 13.sp, color = sub, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                            Box(
                                Modifier.clip(RoundedCornerShape(14.dp))
                                    .background(if (isInstant) activeBg else inactiveBg)
                                    .clickable {
                                        replacements.addOrUpdateShortcut(
                                            entry.shortcut,
                                            entry.phrase,
                                            instant = !entry.instant,
                                            lang = entry.lang
                                        )
                                        tick++
                                        onChanged()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    tr("Instant"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isInstant) Color.White else sub
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
