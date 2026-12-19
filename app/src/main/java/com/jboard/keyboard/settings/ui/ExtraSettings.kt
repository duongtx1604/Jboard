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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jboard.keyboard.dictionary.ImportedDictionaries
import com.jboard.keyboard.i18n.tr
import com.jboard.keyboard.layout.CustomLayouts
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.OneHandedMode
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
    val overlay: ((@Composable () -> Unit)?) -> Unit = {},
    private val setOverlayBack: ((() -> Unit)?) -> Unit = {}
) {
    fun close() {
        setOverlayBack(null)
        overlay(null)
    }

    fun showOverlay(onBack: () -> Unit = { close() }, content: @Composable () -> Unit) {
        setOverlayBack(onBack)
        overlay(content)
    }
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

/** Exclusive 1-of-4 keyboard geometry mode in Size & Position Studio. */
internal enum class SizeStudioMode(val label: String) {
    NORMAL("Normal"),
    ONE_HANDED("One-Handed"),
    SPLIT("Split"),
    FLOATING("Floating")
}

internal const val SPLIT_NARROW_CHEONJIIN_NOTE =
    "Activates on tablets, foldables, and wide screens (600dp+). Narrow portrait phones and Korean Cheonjiin stay full-width automatically."

/** Resolves the active 1-of-4 mode following live IME precedence (Floating > Split > One-Handed > Normal). */
internal fun resolveSizeStudioMode(prefs: KeyboardPreferences): SizeStudioMode = when {
    prefs.floatingKeyboard -> SizeStudioMode.FLOATING
    prefs.splitKeyboard -> SizeStudioMode.SPLIT
    prefs.oneHandedMode != OneHandedMode.NORMAL -> SizeStudioMode.ONE_HANDED
    else -> SizeStudioMode.NORMAL
}

/**
 * Sets [mode] ON and cleanly clears all mutually-exclusive modes so no conflicting flags remain.
 */
internal fun applySizeStudioMode(
    prefs: KeyboardPreferences,
    mode: SizeStudioMode,
    preferredOneHandedSide: OneHandedMode = OneHandedMode.RIGHT_DOCKED
) {
    when (mode) {
        SizeStudioMode.NORMAL -> {
            prefs.floatingKeyboard = false
            prefs.splitKeyboard = false
            prefs.oneHandedMode = OneHandedMode.NORMAL
        }
        SizeStudioMode.ONE_HANDED -> {
            val side = if (preferredOneHandedSide != OneHandedMode.NORMAL) {
                preferredOneHandedSide
            } else {
                OneHandedMode.RIGHT_DOCKED
            }
            prefs.floatingKeyboard = false
            prefs.splitKeyboard = false
            prefs.oneHandedMode = side
        }
        SizeStudioMode.SPLIT -> {
            prefs.floatingKeyboard = false
            prefs.splitKeyboard = true
            prefs.oneHandedMode = OneHandedMode.NORMAL
        }
        SizeStudioMode.FLOATING -> {
            prefs.floatingKeyboard = true
            prefs.splitKeyboard = false
            prefs.oneHandedMode = OneHandedMode.NORMAL
        }
    }
}

internal fun isTopPaddingEnabled(showTopBar: Boolean): Boolean = !showTopBar

internal fun topPaddingInterlockSubtitle(showTopBar: Boolean): String =
    if (showTopBar) {
        "Disabled while Top Bar is shown. Turn off Show Top Bar in Top Bar Studio to adjust hidden-bar top padding."
    } else {
        "Extra padding above the top key row while Top Bar is hidden (0–32dp)"
    }

internal fun shouldShowCornerClipWarning(
    showTopBar: Boolean,
    topCornerRadiusDp: Int,
    topSpacingDp: Int
): Boolean = !showTopBar && topCornerRadiusDp >= 20 && topSpacingDp < 8

internal fun isDockedWidthPositionEnabled(mode: SizeStudioMode): Boolean =
    mode == SizeStudioMode.NORMAL

internal fun dockedWidthPositionInterlockSubtitle(mode: SizeStudioMode): String? = when (mode) {
    SizeStudioMode.NORMAL -> null
    SizeStudioMode.ONE_HANDED -> "Controlled by One-Handed Mode below — switch to Normal to adjust docked width & position"
    SizeStudioMode.SPLIT -> "Controlled by Split Keyboard below — switch to Normal to adjust docked width & position"
    SizeStudioMode.FLOATING -> "Controlled by Floating Keyboard below — switch to Normal to adjust docked width & position"
}

/** Resets every Portrait, Landscape, Corner Radius, Top Padding, and Mode preference cleanly. */
internal fun resetSizePositionPrefs(prefs: KeyboardPreferences) {
    prefs.keyboardHeightFactor = 1.0f
    prefs.originalKeySize = false
    prefs.resetKeyboardWidth()
    prefs.keyboardHorizontalBias = 0
    prefs.sidePaddingDp = 0
    prefs.bottomSpacingDp = 0
    prefs.spaceBelowPercent = 100
    prefs.topCornerRadiusDp = 26
    prefs.topSpacingDp = 14
    prefs.landscapeHeightFactor = 0f
    prefs.landscapeWidthPercent = 0
    prefs.landscapeHorizontalBias = -101
    prefs.landscapeSidePaddingDp = -1
    prefs.landscapeBottomSpacingDp = -1
    prefs.landscapeTopSpacingDp = -1
    prefs.oneHandedMode = OneHandedMode.NORMAL
    prefs.oneHandedWidthPercent = 84
    prefs.splitKeyboard = false
    prefs.splitInLandscape = true
    prefs.splitGapPercent = 24
    prefs.floatingKeyboard = false
    prefs.floatingWidthPercent = 92
    prefs.floatingX = 0.5f
    prefs.floatingBottomDp = 96
    prefs.landscapeFloatingWidthPercent = 60
    prefs.landscapeFloatingX = 0.5f
    prefs.landscapeFloatingBottomDp = 18
    prefs.floatingAlphaPercent = 100
}

/**
 * Slider row for Studio sheets supporting optional [subtitle] and disabled interlock dimming.
 */
@Composable
internal fun StudioSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    valueDisplay: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    showDivider: Boolean = true,
    modifier: Modifier = Modifier
) {
    val dark = isSystemInDarkTheme()
    val primaryText = (if (dark) IOSDarkText else IOSLightText).let {
        if (enabled) it else it.copy(alpha = 0.38f)
    }
    val secondaryText = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val separatorColor = if (dark) IOSDarkSeparator else IOSLightSeparator

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { if (!enabled) disabled() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 16.sp,
                    color = primaryText,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                )
                Text(
                    text = valueDisplay,
                    fontSize = 14.sp,
                    color = if (enabled) secondaryText else secondaryText.copy(alpha = 0.45f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 140.dp)
                )
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    fontSize = 12.5.sp,
                    color = secondaryText,
                    maxLines = 3,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                )
            }
            if (enabled) {
                IOSSlider(
                    value = value,
                    valueRange = valueRange,
                    onValueChange = onValueChange,
                    dark = dark,
                    modifier = Modifier.padding(top = 4.dp)
                )
            } else {
                // Non-interactive dimmed visual track matching IOSSlider geometry
                val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
                val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
                val fill = if (dark) Color(0xFFD1D1D6) else Color(0xFF3A3A3C)
                val groove = if (dark) Color(0x52787880) else Color(0x29787880)
                val thumb = 26.dp
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .fillMaxWidth()
                        .height(34.dp)
                        .alpha(0.38f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(thumb)) {
                        val thumbPx = thumb.toPx()
                        val h = 4.dp.toPx()
                        val cy = size.height / 2f
                        val start = thumbPx / 2f
                        val end = size.width - thumbPx / 2f
                        val x = start + (end - start) * fraction
                        drawRoundRect(
                            groove,
                            topLeft = androidx.compose.ui.geometry.Offset(start, cy - h / 2),
                            size = androidx.compose.ui.geometry.Size(end - start, h),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2)
                        )
                        drawRoundRect(
                            fill,
                            topLeft = androidx.compose.ui.geometry.Offset(start, cy - h / 2),
                            size = androidx.compose.ui.geometry.Size(x - start, h),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2)
                        )
                        drawCircle(
                            Color.White,
                            radius = thumbPx / 2f - 0.5.dp.toPx(),
                            center = androidx.compose.ui.geometry.Offset(x, cy)
                        )
                    }
                }
            }
        }
        if (showDivider) {
            androidx.compose.material3.HorizontalDivider(
                modifier = Modifier.padding(start = 16.dp),
                thickness = 0.5.dp,
                color = separatorColor.copy(alpha = 0.55f)
            )
        }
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
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val accent = glassAccent(dark)
    val activeChipText = if (dark) Color(0xFF1C1C1E) else Color.White
    val idleChipBg = if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)

    var editLandscape by remember { mutableStateOf(false) }

    // Portrait sizing & panel geometry
    var keyHeight by remember { mutableFloatStateOf(prefs.keyboardHeightFactor) }
    var originalKeySize by remember { mutableStateOf(prefs.originalKeySize) }
    var widthPercent by remember { mutableIntStateOf(prefs.keyboardWidthPercent) }
    var widthManual by remember { mutableStateOf(prefs.keyboardWidthManual) }
    var horizontalBias by remember { mutableIntStateOf(prefs.keyboardHorizontalBias) }
    var side by remember { mutableIntStateOf(prefs.sidePaddingDp) }
    var bottomSpacing by remember { mutableIntStateOf(prefs.bottomSpacingDp) }
    var spaceBelow by remember { mutableIntStateOf(prefs.spaceBelowPercent) }
    var topCornerRadius by remember { mutableIntStateOf(prefs.topCornerRadiusDp) }
    var topPad by remember { mutableIntStateOf(prefs.topSpacingDp) }

    // Landscape sizing
    var landHeight by remember { mutableFloatStateOf(prefs.landscapeHeightFactor) }
    var landWidth by remember { mutableIntStateOf(prefs.landscapeWidthPercent) }
    var landBias by remember { mutableIntStateOf(prefs.landscapeHorizontalBias) }
    var landSide by remember { mutableIntStateOf(prefs.landscapeSidePaddingDp) }
    var landBottom by remember { mutableIntStateOf(prefs.landscapeBottomSpacingDp) }
    var landTop by remember { mutableIntStateOf(prefs.landscapeTopSpacingDp) }

    // Exclusive 1-of-4 mode state
    var activeMode by remember { mutableStateOf(resolveSizeStudioMode(prefs)) }
    var lastOneHandedSide by remember {
        mutableStateOf(
            if (prefs.oneHandedMode != OneHandedMode.NORMAL) prefs.oneHandedMode else OneHandedMode.RIGHT_DOCKED
        )
    }
    var oneHanded by remember { mutableStateOf(prefs.oneHandedMode) }
    var oneHandedWidth by remember { mutableIntStateOf(prefs.oneHandedWidthPercent) }
    var splitKeyboard by remember { mutableStateOf(prefs.splitKeyboard) }
    var splitInLand by remember { mutableStateOf(prefs.splitInLandscape) }
    var splitGap by remember { mutableIntStateOf(prefs.splitGapPercent) }
    var floating by remember { mutableStateOf(prefs.floatingKeyboard) }
    var floatingWidth by remember { mutableIntStateOf(prefs.floatingWidthPercent) }
    var landFloatingWidth by remember { mutableIntStateOf(prefs.landscapeFloatingWidthPercent) }
    var floatingAlpha by remember { mutableIntStateOf(prefs.floatingAlphaPercent) }

    // Observe PreviewTick so external showTopBar changes refresh interlock state too.
    PreviewTick.value.hashCode()
    val showTopBar = prefs.showTopBar
    val dockedWidthPosEnabled = isDockedWidthPositionEnabled(activeMode)
    val dockedInterlockNote = dockedWidthPositionInterlockSubtitle(activeMode)
    val topPaddingEnabled = isTopPaddingEnabled(showTopBar)
    val showCornerClipWarning = shouldShowCornerClipWarning(showTopBar, topCornerRadius, topPad)

    fun selectMode(mode: SizeStudioMode) {
        applySizeStudioMode(prefs, mode, lastOneHandedSide)
        activeMode = mode
        oneHanded = prefs.oneHandedMode
        splitKeyboard = prefs.splitKeyboard
        floating = prefs.floatingKeyboard
        PreviewTick.bump()
    }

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
                text = "Reset",
                fontSize = 15.sp,
                color = sub,
                modifier = Modifier
                    .testTag("size_studio_reset")
                    .clickable {
                        resetSizePositionPrefs(prefs)
                        keyHeight = 1.0f
                        originalKeySize = false
                        widthPercent = 100
                        widthManual = false
                        horizontalBias = 0
                        side = 0
                        bottomSpacing = 0
                        spaceBelow = 100
                        topCornerRadius = 26
                        topPad = 14
                        landHeight = 0f
                        landWidth = 0
                        landBias = -101
                        landSide = -1
                        landBottom = -1
                        landTop = -1
                        activeMode = SizeStudioMode.NORMAL
                        oneHanded = OneHandedMode.NORMAL
                        oneHandedWidth = 84
                        splitKeyboard = false
                        splitInLand = true
                        splitGap = 24
                        floating = false
                        floatingWidth = 92
                        landFloatingWidth = 60
                        floatingAlpha = 100
                        PreviewTick.bump()
                    }
            )
            Text(
                text = "Size & Position",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = text,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            Text(
                text = "Done",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                modifier = Modifier.clickable { onDone() }
            )
        }

        val shortLandscape = LocalConfiguration.current.screenHeightDp < 500
        val previewContent: @Composable () -> Unit = {
            KeyboardPreview(
                prefs = prefs,
                config = appearance,
                sizeKey = listOf(
                    keyHeight, widthPercent, widthManual, horizontalBias, bottomSpacing, spaceBelow,
                    topCornerRadius, topPad, activeMode, oneHanded, oneHandedWidth, originalKeySize, side,
                    splitKeyboard, splitInLand, splitGap, floating, floatingWidth, landFloatingWidth, floatingAlpha,
                    landHeight, landWidth, landBias, landSide, landBottom, landTop, editLandscape
                ),
                previewLandscape = editLandscape
            )
            Spacer(Modifier.height(if (shortLandscape) 6.dp else 8.dp))
        }

        // Pin live preview on normal screens; in short landscape (< 500dp) scroll it with sliders so controls aren't crushed.
        if (!shortLandscape) {
            previewContent()
        }

        // Scrollable controls
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            if (shortLandscape) {
                previewContent()
            }
            JboardGroupedCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for ((label, isLand) in listOf("Portrait" to false, "Landscape" to true)) {
                        val active = editLandscape == isLand
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) accent else idleChipBg)
                                .clickable { editLandscape = isLand }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                color = if (active) activeChipText else text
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
                    StudioSliderRow(
                        title = "Keyboard Width",
                        subtitle = dockedInterlockNote,
                        value = widthPercent.toFloat(),
                        valueRange = 50f..100f,
                        enabled = dockedWidthPosEnabled,
                        onValueChange = {
                            widthPercent = it.toInt(); prefs.keyboardWidthPercent = widthPercent
                            widthManual = true; PreviewTick.bump()
                        },
                        valueDisplay = when {
                            !dockedWidthPosEnabled -> activeMode.label
                            widthPercent >= 100 && !widthManual -> "Auto"
                            widthPercent >= 100 -> "Full Width"
                            else -> "$widthPercent%"
                        },
                        modifier = Modifier.testTag("slider_keyboard_width")
                    )
                    if (widthManual && dockedWidthPosEnabled) {
                        JboardSettingsActionRow(
                            title = "Automatic Width",
                            subtitle = "Let the keyboard pick a comfortable width on wide screens (foldables, tablets, landscape)",
                            showChevron = false,
                            onClick = {
                                prefs.resetKeyboardWidth()
                                widthPercent = 100
                                widthManual = false
                                PreviewTick.bump()
                            }
                        )
                    }
                    if (widthPercent < 100 || !dockedWidthPosEnabled) {
                        StudioSliderRow(
                            title = "Horizontal Position",
                            subtitle = dockedInterlockNote,
                            value = horizontalBias.toFloat(),
                            valueRange = -100f..100f,
                            enabled = dockedWidthPosEnabled,
                            onValueChange = { horizontalBias = it.toInt(); prefs.keyboardHorizontalBias = horizontalBias; PreviewTick.bump() },
                            valueDisplay = when {
                                !dockedWidthPosEnabled -> activeMode.label
                                horizontalBias < -10 -> "Left"
                                horizontalBias > 10 -> "Right"
                                else -> "Center"
                            },
                            modifier = Modifier.testTag("slider_horizontal_position")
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
                    StudioSliderRow(
                        title = "Top Corner Radius",
                        subtitle = "Rounds the top corners of the keyboard panel (all 4 corners in Floating mode)",
                        value = topCornerRadius.toFloat(),
                        valueRange = 0f..32f,
                        onValueChange = {
                            topCornerRadius = it.toInt()
                            prefs.topCornerRadiusDp = topCornerRadius
                            PreviewTick.bump()
                        },
                        valueDisplay = "${topCornerRadius}dp",
                        modifier = Modifier.testTag("slider_top_corner_radius")
                    )
                    StudioSliderRow(
                        title = "Top Padding (Hidden Bar)",
                        subtitle = topPaddingInterlockSubtitle(showTopBar),
                        value = topPad.toFloat(),
                        valueRange = 0f..32f,
                        enabled = topPaddingEnabled,
                        onValueChange = {
                            topPad = it.toInt()
                            prefs.topSpacingDp = topPad
                            PreviewTick.bump()
                        },
                        valueDisplay = if (showTopBar) "Top Bar On" else "${topPad}dp",
                        showDivider = showCornerClipWarning,
                        modifier = Modifier.testTag("slider_top_padding")
                    )
                    if (showCornerClipWarning) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (dark) Color(0x2EFF9F0A) else Color(0x1FFF9500)
                                )
                                .border(
                                    0.7.dp,
                                    if (dark) Color(0x66FF9F0A) else Color(0x55FF9500),
                                    RoundedCornerShape(12.dp)
                                )
                                .padding(12.dp)
                                .testTag("corner_clip_warning")
                        ) {
                            Text(
                                text = "Large corner radius (${topCornerRadius}dp) with low top padding (${topPad}dp) can clip outer top-row keys while Top Bar is hidden.",
                                fontSize = 13.sp,
                                color = text
                            )
                            Spacer(Modifier.height(8.dp))
                            GlassCapsuleButton(
                                text = "Set Top Padding to 14dp",
                                prominent = true,
                                modifier = Modifier.testTag("fix_top_padding_14dp"),
                                onClick = {
                                    topPad = 14
                                    prefs.topSpacingDp = 14
                                    PreviewTick.bump()
                                }
                            )
                        }
                    }
                } else {
                    JboardSettingsSliderRow(
                        title = "Landscape Height",
                        value = if (landHeight <= 0f) 45f else landHeight * 100f,
                        valueRange = 45f..140f,
                        onValueChange = { v -> landHeight = if (v < 50f) 0f else v / 100f; prefs.landscapeHeightFactor = landHeight; PreviewTick.bump() },
                        valueDisplay = if (landHeight <= 0f) "Auto" else "${(landHeight * 100).toInt()}%"
                    )
                    StudioSliderRow(
                        title = "Landscape Width",
                        subtitle = dockedInterlockNote,
                        value = if (landWidth <= 0) 45f else landWidth.toFloat(),
                        valueRange = 45f..100f,
                        enabled = dockedWidthPosEnabled,
                        onValueChange = { v -> landWidth = if (v < 50f) 0 else v.toInt(); prefs.landscapeWidthPercent = landWidth; PreviewTick.bump() },
                        valueDisplay = when {
                            !dockedWidthPosEnabled -> activeMode.label
                            landWidth <= 0 -> "Auto"
                            else -> "$landWidth%"
                        }
                    )
                    StudioSliderRow(
                        title = "Landscape Position",
                        subtitle = dockedInterlockNote,
                        value = if (landBias < -100) -110f else landBias.toFloat(),
                        valueRange = -110f..100f,
                        enabled = dockedWidthPosEnabled,
                        onValueChange = { v -> landBias = if (v < -100f) -101 else v.toInt(); prefs.landscapeHorizontalBias = landBias; PreviewTick.bump() },
                        valueDisplay = when {
                            !dockedWidthPosEnabled -> activeMode.label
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
                        onValueChange = { v -> landSide = if (v < 0f) -1 else v.toInt(); prefs.landscapeSidePaddingDp = landSide; PreviewTick.bump() },
                        valueDisplay = if (landSide < 0) "Auto" else "${landSide}dp"
                    )
                    JboardSettingsSliderRow(
                        title = "Landscape Bottom Offset",
                        value = if (landBottom < 0) -5f else landBottom.toFloat(),
                        valueRange = -5f..60f,
                        onValueChange = { v -> landBottom = if (v < 0f) -1 else v.toInt(); prefs.landscapeBottomSpacingDp = landBottom; PreviewTick.bump() },
                        valueDisplay = if (landBottom < 0) "Auto" else "${landBottom}dp"
                    )
                    StudioSliderRow(
                        title = "Landscape Top Padding",
                        subtitle = topPaddingInterlockSubtitle(showTopBar),
                        value = if (landTop < 0) -2f else landTop.toFloat(),
                        valueRange = -2f..24f,
                        enabled = topPaddingEnabled,
                        onValueChange = { v -> landTop = if (v < 0f) -1 else v.toInt(); prefs.landscapeTopSpacingDp = landTop; PreviewTick.bump() },
                        valueDisplay = if (showTopBar) "Top Bar On" else if (landTop < 0) "Auto" else "${landTop}dp",
                        showDivider = false
                    )
                }
            }

            JboardSectionHeader(title = "Keyboard Mode")
            JboardGroupedCard {
                // Exclusive 1-of-4 Mode Selector: Normal | One-Handed | Split | Floating
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("mode_selector_row"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (mode in SizeStudioMode.entries) {
                        val selected = activeMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) accent else idleChipBg)
                                .clickable { selectMode(mode) }
                                .padding(horizontal = 4.dp, vertical = 9.dp)
                                .testTag("mode_pill_${mode.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) activeChipText else text,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                androidx.compose.material3.HorizontalDivider(
                    modifier = Modifier.padding(start = 16.dp),
                    thickness = 0.5.dp,
                    color = (if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.55f)
                )

                when (activeMode) {
                    SizeStudioMode.NORMAL -> {
                        Text(
                            text = "Standard docked keyboard. Use Keyboard Width and Horizontal Position above to customize sizing.",
                            fontSize = 13.sp,
                            color = sub,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .testTag("mode_note_normal")
                        )
                    }
                    SizeStudioMode.ONE_HANDED -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "One-Handed Side",
                                fontSize = 15.5.sp,
                                color = text,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val sides = listOf(
                                    "Left" to OneHandedMode.LEFT_DOCKED,
                                    "Right" to OneHandedMode.RIGHT_DOCKED
                                )
                                for ((lbl, sideMode) in sides) {
                                    val on = oneHanded == sideMode
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (on) accent else idleChipBg)
                                            .clickable {
                                                lastOneHandedSide = sideMode
                                                oneHanded = sideMode
                                                prefs.oneHandedMode = sideMode
                                                PreviewTick.bump()
                                            }
                                            .padding(horizontal = 14.dp, vertical = 7.dp)
                                            .testTag("one_handed_side_${lbl.lowercase()}")
                                    ) {
                                        Text(
                                            text = lbl,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (on) activeChipText else text,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        androidx.compose.material3.HorizontalDivider(
                            modifier = Modifier.padding(start = 16.dp),
                            thickness = 0.5.dp,
                            color = (if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.55f)
                        )
                        JboardSettingsSliderRow(
                            title = "One-Handed Width",
                            value = oneHandedWidth.toFloat(),
                            valueRange = 70f..92f,
                            onValueChange = {
                                oneHandedWidth = it.toInt()
                                prefs.oneHandedWidthPercent = oneHandedWidth
                                PreviewTick.bump()
                            },
                            valueDisplay = "$oneHandedWidth%",
                            showDivider = false
                        )
                    }
                    SizeStudioMode.SPLIT -> {
                        JboardSettingsToggleRow(
                            title = "Split in Phone Landscape",
                            subtitle = "Split keys toward both thumbs when holding your phone sideways",
                            checked = splitInLand,
                            onCheckedChange = {
                                splitInLand = it
                                prefs.splitInLandscape = it
                                PreviewTick.bump()
                            }
                        )
                        JboardSettingsSliderRow(
                            title = "Split Center Gap",
                            value = splitGap.toFloat(),
                            valueRange = 10f..40f,
                            onValueChange = {
                                splitGap = it.toInt()
                                prefs.splitGapPercent = splitGap
                                PreviewTick.bump()
                            },
                            valueDisplay = "$splitGap%",
                            showDivider = false
                        )
                        Text(
                            text = SPLIT_NARROW_CHEONJIIN_NOTE,
                            fontSize = 12.5.sp,
                            color = sub,
                            modifier = Modifier
                                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                                .testTag("split_mode_note")
                        )
                    }
                    SizeStudioMode.FLOATING -> {
                        JboardSettingsSliderRow(
                            title = "Floating Width",
                            value = floatingWidth.toFloat(),
                            valueRange = 55f..100f,
                            onValueChange = {
                                floatingWidth = it.toInt()
                                prefs.floatingWidthPercent = floatingWidth
                                PreviewTick.bump()
                            },
                            valueDisplay = "$floatingWidth%"
                        )
                        JboardSettingsSliderRow(
                            title = "Landscape Floating Width",
                            value = landFloatingWidth.toFloat(),
                            valueRange = 45f..95f,
                            onValueChange = {
                                landFloatingWidth = it.toInt()
                                prefs.landscapeFloatingWidthPercent = landFloatingWidth
                                PreviewTick.bump()
                            },
                            valueDisplay = "$landFloatingWidth%"
                        )
                        JboardSettingsSliderRow(
                            title = "Floating Opacity",
                            value = floatingAlpha.toFloat(),
                            valueRange = 55f..100f,
                            onValueChange = {
                                floatingAlpha = it.toInt()
                                prefs.floatingAlphaPercent = floatingAlpha
                                PreviewTick.bump()
                            },
                            valueDisplay = "$floatingAlpha%",
                            showDivider = false
                        )
                    }
                }
            }
        }
    }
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
                .fillMaxHeight(0.92f, keepShort = true)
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
            val shortScreen = LocalConfiguration.current.screenHeightDp < 500
            val previewBlock: @Composable () -> Unit = {
                Spacer(Modifier.height(10.dp))
                KeyboardPreview(
                    prefs = prefs,
                    config = cfg,
                    sizeKey = listOf(editDark, cfg.customEnabled, cfg.colorsLight, cfg.colorsDark, prefs.blueAccents),
                    themeModeOverride = if (editDark) ThemeMode.DARK else ThemeMode.LIGHT
                )
            }
            if (!shortScreen) {
                previewBlock()
            }
            Text(
                "Turns on Custom Look. Light colours show with a light keyboard, dark ones with a dark keyboard.",
                fontSize = 12.sp, color = sub, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (shortScreen) {
                    previewBlock()
                    Spacer(Modifier.height(6.dp))
                }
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

/** Toolbar: which tools the ⋮ bar shows (editing keys too). */
@Composable
fun ToolbarSection(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    var tools by remember { mutableStateOf(prefs.toolbarTools) }
    JboardSectionHeader(title = "Toolbar")
    JboardGroupedCard {
        JboardSettingsActionRow(
            title = "Toolbar Tools",
            subtitle = "Pick and order the ⋮ bar's tools: cut, copy, paste, select, arrows, word and page jumps, undo, autocorrect and more",
            trailingText = "${tools.size}",
            onClick = { dialogs.overlay { ToolbarToolsSheet(tools, onDone = { picked -> tools = picked; prefs.toolbarTools = picked; dialogs.close() }) } },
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

private data class QuickMenuEntry(val id: String, val label: String, val icon: String)

@Composable
private fun QuickMenuEditorSheet(
    title: String,
    testTag: String,
    current: List<String>,
    allIds: List<String>,
    defaultIds: List<String>,
    lookup: (String) -> QuickMenuEntry?,
    onDone: (List<String>) -> Unit
) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    val accent = glassAccent(dark)
    var picked by remember {
        mutableStateOf(
            current.filter { lookup(it) != null }
                .distinct()
                .ifEmpty { defaultIds }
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
                .keepTapsInside().testTag(testTag)
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = text,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Text(
                    "Reset",
                    fontSize = 15.sp,
                    color = accent,
                    modifier = Modifier.clickable { picked = defaultIds }.padding(end = 16.dp)
                )
                Text(
                    "Done",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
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
                val ordered = picked.mapNotNull(lookup) +
                    allIds.filter { it !in picked }.mapNotNull(lookup)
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
                                color = if (idx > 0) accent else sub.copy(alpha = 0.3f),
                                modifier = Modifier.clickable(enabled = idx > 0) {
                                    picked = picked.toMutableList().also { java.util.Collections.swap(it, idx, idx - 1) }
                                }.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                            Text(
                                "↓",
                                fontSize = 19.sp,
                                color = if (idx < picked.lastIndex) accent else sub.copy(alpha = 0.3f),
                                modifier = Modifier.clickable(enabled = idx < picked.lastIndex) {
                                    picked = picked.toMutableList().also { java.util.Collections.swap(it, idx, idx + 1) }
                                }.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                            Text("✓", fontSize = 18.sp, color = accent, modifier = Modifier.padding(start = 4.dp, end = 8.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Editor sheet for the Hold Period (.) Quick Menu: toggle items, reorder with ↑ ↓, or reset. */
@Composable
fun PeriodMenuEditorSheet(current: List<String>, onDone: (List<String>) -> Unit) {
    QuickMenuEditorSheet(
        title = "Quick Menu (Hold Period .)",
        testTag = "period_menu_sheet",
        current = current,
        allIds = KeyboardPreferences.ALL_PERIOD_MENU_ITEMS,
        defaultIds = KeyboardPreferences.DEFAULT_PERIOD_MENU_ITEMS,
        lookup = { id -> PeriodMenuCatalog.byId(id)?.let { QuickMenuEntry(it.id, it.label, it.icon) } },
        onDone = onDone
    )
}

/** Editor sheet for the Hold Emoji / Globe Quick Menu: toggle items, reorder with ↑ ↓, or reset. */
@Composable
fun GlobeMenuEditorSheet(current: List<String>, onDone: (List<String>) -> Unit) {
    QuickMenuEditorSheet(
        title = "Quick Menu",
        testTag = "globe_menu_sheet",
        current = current,
        allIds = KeyboardPreferences.ALL_GLOBE_MENU_ITEMS,
        defaultIds = KeyboardPreferences.DEFAULT_GLOBE_MENU_ITEMS,
        lookup = { id -> GlobeMenuCatalog.byId(id)?.let { QuickMenuEntry(it.id, it.label, it.icon) } },
        onDone = onDone
    )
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
            onClick = {
                val closeCustomLayouts = {
                    layoutsTick++
                    dialogs.close()
                }
                dialogs.showOverlay(onBack = closeCustomLayouts) {
                    CustomLayoutsSheet(prefs, dialogs, onDone = closeCustomLayouts)
                }
            },
            showDivider = false
        )
    }
}

internal fun customPages(prefs: KeyboardPreferences): List<String> =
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
    JboardSectionHeader(title = "Korean (2-Beolsik)")
    JboardGroupedCard {
        JboardSettingsToggleRow(
            title = "Long-Press for Tense Consonants",
            subtitle = "Hold ㅂ ㅈ ㄷ ㄱ ㅅ ㅐ ㅔ to type ㅃ ㅉ ㄸ ㄲ ㅆ ㅒ ㅖ",
            checked = longPressTense,
            onCheckedChange = {
                longPressTense = it
                prefs.koreanLongPressTense = it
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
                val closeReplacements = {
                    shortcutCount = replacements.getAllShortcuts().size
                    dialogs.close()
                }
                dialogs.showOverlay(onBack = closeReplacements) {
                    TextReplacementSheet(
                        replacements = replacements,
                        dialogs = dialogs,
                        onChanged = { shortcutCount = replacements.getAllShortcuts().size },
                        onDone = closeReplacements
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

/** Full-screen overlay to add/edit/remove shortcuts with Language scope and Instant Expand. */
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
    val activeBg = glassAccent(dark)
    val inactiveBg = if (dark) Color(0xFF2C2C2E) else Color(0xFFE9E9EE)

    var tick by remember { mutableIntStateOf(0) }
    val entries = remember(tick) { replacements.getAllEntries().sortedBy { it.shortcut } }

    // Inline Add / Edit Shortcut form state
    var showAddForm by remember { mutableStateOf(false) }
    var editingOriginalKey by remember { mutableStateOf<String?>(null) }
    var newShortcut by remember { mutableStateOf("") }
    var newPhrase by remember { mutableStateOf("") }
    var newLang by remember { mutableStateOf("") }
    var newInstant by remember { mutableStateOf(false) }

    fun resetForm() {
        editingOriginalKey = null
        newShortcut = ""
        newPhrase = ""
        newLang = ""
        newInstant = false
        showAddForm = false
    }

    val langChoices = listOf(
        "" to "All",
        "vi" to "Tiếng Việt",
        "en" to "English",
        "ko" to "한국어"
    )
    fun langChoiceKey(lang: String): String = when (lang) {
        "vi", "en", "ko" -> lang
        else -> ""
    }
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
                Text("Text Replacement", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text, modifier = Modifier.weight(1f))
                Text(
                    if (showAddForm) "Cancel" else "Add",
                    fontSize = 16.sp,
                    color = activeBg,
                    modifier = Modifier.clickable {
                        if (showAddForm) {
                            resetForm()
                        } else {
                            editingOriginalKey = null
                            newShortcut = ""
                            newPhrase = ""
                            newLang = ""
                            newInstant = false
                            showAddForm = true
                        }
                    }.padding(end = 16.dp)
                )
                Text("Done", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = activeBg, modifier = Modifier.clickable { onDone() })
            }

            if (showAddForm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7))
                        .padding(12.dp)
                        .testTag("shortcut_editor_form")
                ) {
                    Text(if (editingOriginalKey != null) "Edit Shortcut" else "Shortcut", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = sub)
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
                            modifier = Modifier.fillMaxWidth().testTag("shortcut_key_field")
                        )
                        if (newShortcut.isEmpty()) Text("e.g. h, omw, or my addr", fontSize = 15.sp, color = sub)
                    }

                    Text("Phrase", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = sub)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 6.dp)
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
                            modifier = Modifier.fillMaxWidth().testTag("shortcut_phrase_field")
                        )
                        if (newPhrase.isEmpty()) Text("e.g. giờ or On my way!", fontSize = 15.sp, color = sub)
                    }
                    Text(
                        "Tip: Multi-word triggers (e.g. \"my email\") work too, and \$|\$ sets where the cursor lands.",
                        fontSize = 11.5.sp,
                        color = sub,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    Text("Apply for language", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = sub)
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
                                    text = label,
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
                                "Instant",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (newInstant) Color.White else sub
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        val origKey = editingOriginalKey
                        if (origKey != null) {
                            Box(
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFFF3B30).copy(alpha = 0.14f))
                                    .clickable {
                                        dialogs.alert(
                                            IOSAlertSpec(
                                                title = "Delete “$origKey”?",
                                                message = newPhrase,
                                                confirmText = "Delete",
                                                dismissText = "Cancel",
                                                destructive = true,
                                                onConfirm = {
                                                    replacements.deleteShortcut(origKey)
                                                    tick++
                                                    onChanged()
                                                    resetForm()
                                                }
                                            )
                                        )
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text("Delete", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFFF3B30))
                            }
                        }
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
                                        val targetLang = newLang.ifBlank {
                                            com.jboard.keyboard.dictionary.TextReplacementManager.LANG_ALL
                                        }
                                        val orig = editingOriginalKey
                                        if (orig != null && !orig.equals(s, ignoreCase = true)) {
                                            replacements.deleteShortcut(orig)
                                        }
                                        replacements.addOrUpdateShortcut(s, p, instant = newInstant, lang = targetLang)
                                        tick++
                                        onChanged()
                                        resetForm()
                                        toast(context, "Shortcut saved")
                                    } else {
                                        toast(context, "Enter both shortcut and phrase")
                                    }
                                }
                                .padding(horizontal = 18.dp, vertical = 8.dp)
                        ) {
                            Text("Save", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                }
            }

            Text(
                "Tap a shortcut to edit or delete it. Supports multi-word triggers and \$|\$ cursor placement. Tap Instant to expand without Space.",
                fontSize = 12.sp,
                color = sub,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.50f).dp).verticalScroll(rememberScrollState())) {
                if (entries.isEmpty()) {
                    Text(
                        "No shortcuts yet. Tap Add to create one.",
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
                                    editingOriginalKey = entry.shortcut
                                    newShortcut = entry.shortcut
                                    newPhrase = entry.phrase
                                    newLang = langChoiceKey(entry.lang)
                                    newInstant = entry.instant
                                    showAddForm = true
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.Text(entry.shortcut, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = text)
                                    Box(
                                        Modifier
                                            .padding(start = 6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(inactiveBg)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        androidx.compose.material3.Text(langBadge(entry.lang), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = sub)
                                    }
                                }
                                androidx.compose.material3.Text(entry.phrase, fontSize = 13.sp, color = sub, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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
                                    "Instant",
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
