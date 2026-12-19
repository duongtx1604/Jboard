package com.jboard.keyboard.settings.ui

import androidx.lifecycle.repeatOnLifecycle
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.jboard.keyboard.dictionary.AutocorrectResult
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayout
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.service.FrostedGlassPanelDrawable
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.KeyCustomizationActivity
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.AppearanceStore
import com.jboard.keyboard.theme.KeyboardTheme
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.theme.ThemeEngine
import com.jboard.keyboard.theme.ThemeMode
import com.jboard.keyboard.theme.ThemePreset
import com.jboard.keyboard.view.JboardKeyboardView
import com.jboard.keyboard.view.SuggestionStripView

/** Swatches offered for tints and label colours. */
val TintPalette = listOf(
    0xFF007AFF, 0xFF5AC8FA, 0xFF34C759, 0xFF30D158, 0xFFFFCC00, 0xFFFF9500,
    0xFFFF3B30, 0xFFFF2D55, 0xFFAF52DE, 0xFF5856D6, 0xFF8E8E93, 0xFF1C1C1E, 0xFFFFFFFF
).map { it.toInt() }

/**
 * Live keyboard preview (the real key renderer, not a picture). In [pickMode] a tap
 * selects a key for the per-key editor instead of typing.
 */
/** View tag key for the arrangement the preview last drew. */
private val R_ROWS = "preview_rows".hashCode() or 0x7F000000

internal fun previewCornerShape(prefs: KeyboardPreferences): RoundedCornerShape {
    val radiusDp = prefs.topCornerRadiusDp.coerceAtLeast(0).dp
    return if (prefs.floatingKeyboard) {
        RoundedCornerShape(radiusDp)
    } else {
        RoundedCornerShape(topStart = radiusDp, topEnd = radiusDp, bottomStart = 0.dp, bottomEnd = 0.dp)
    }
}

internal fun applyPreviewPanelStyle(
    panel: FrostedGlassPanelDrawable,
    prefs: KeyboardPreferences,
    theme: ThemeColors,
    context: Context,
    previewLandscape: Boolean
) {
    val d = context.resources.displayMetrics.density
    panel.cornerRadius = prefs.topCornerRadiusDp.coerceAtLeast(0) * d
    panel.roundAllCorners = prefs.floatingKeyboard
    panel.fillColor = theme.keyboardBackground
    panel.highlightColor = theme.panelHighlight
    panel.image = com.jboard.keyboard.theme.KeyboardBackgrounds.bitmap(context, previewLandscape)
    panel.imageScrim = com.jboard.keyboard.theme.ColorMath.withAlpha(
        if (theme.isDark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(),
        prefs.backgroundDim * 255 / 100
    )
}

internal fun effectivePreviewSplit(
    prefs: KeyboardPreferences,
    previewLandscape: Boolean = false
): Boolean {
    val effectiveSplit = prefs.splitKeyboard && (!previewLandscape || prefs.splitInLandscape)
    return effectiveSplit && !prefs.floatingKeyboard
}

internal fun effectivePreviewOneHandedMode(
    prefs: KeyboardPreferences,
    previewLandscape: Boolean = false
): OneHandedMode {
    val split = effectivePreviewSplit(prefs, previewLandscape)
    return if (split || prefs.floatingKeyboard) OneHandedMode.NORMAL else prefs.oneHandedMode
}

internal fun effectivePreviewTopSpacingDp(
    prefs: KeyboardPreferences,
    previewLandscape: Boolean = false
): Int = if (previewLandscape && prefs.landscapeTopSpacingDp >= 0) {
    prefs.landscapeTopSpacingDp
} else {
    prefs.topSpacingDp
}

internal fun buildPreviewLayoutSpec(
    prefs: KeyboardPreferences,
    rows: List<String>?,
    previewLandscape: Boolean = false
): List<Any?> {
    val below = prefs.keysBelowKeyboard
    val tools = prefs.toolsKey && !below
    return listOf(
        rows,
        below,
        tools,
        prefs.showNumberRow,
        prefs.emojiKeyInRow,
        prefs.splitKeyboard,
        prefs.splitInLandscape,
        prefs.splitGapPercent,
        prefs.oneHandedMode,
        prefs.oneHandedWidthPercent,
        prefs.spaceBelowPercent,
        prefs.floatingKeyboard,
        prefs.floatingWidthPercent,
        prefs.landscapeFloatingWidthPercent,
        prefs.floatingAlphaPercent,
        previewLandscape,
        prefs.keyboardHeightFactor,
        prefs.bottomSpacingDp,
        prefs.topSpacingDp,
        prefs.topCornerRadiusDp,
        prefs.landscapeHeightFactor,
        prefs.landscapeWidthPercent,
        prefs.landscapeHorizontalBias,
        prefs.landscapeSidePaddingDp,
        prefs.landscapeBottomSpacingDp,
        prefs.landscapeTopSpacingDp
    )
}

internal fun createPreviewLayout(
    prefs: KeyboardPreferences,
    rows: List<String>?,
    previewLandscape: Boolean = false
): KeyboardLayout {
    val below = prefs.keysBelowKeyboard
    val tools = prefs.toolsKey && !below
    val split = effectivePreviewSplit(prefs, previewLandscape)
    val oneHanded = effectivePreviewOneHandedMode(prefs, previewLandscape)
    return KeyboardLayoutFactory.createLayout(
        LanguageLayout.QWERTY,
        KeyboardMode.LOWERCASE,
        oneHandedMode = oneHanded,
        showNumberRow = prefs.showNumberRow,
        customRows = rows,
        emojiInRow = !tools && (prefs.emojiKeyInRow || !below),
        dictationInRow = tools || (!below && prefs.dictationEnabled),
        split = split
    ).also { layout ->
        applyPreviewLayoutSettings(layout, prefs, previewLandscape)
    }
}

internal fun applyPreviewLayoutSettings(
    l: KeyboardLayout,
    prefs: KeyboardPreferences,
    previewLandscape: Boolean = false
) {
    val below = prefs.keysBelowKeyboard
    val tools = prefs.toolsKey && !below
    l.barLeftKey = if (!below) null else if (prefs.emojiKeyInRow) KeyType.GLOBE else KeyType.EMOJI
    l.micIsTools = tools
    l.barShowsMic = false
    l.barHeightDp = if (!below || (l.barLeftKey == null && !l.barShowsMic)) {
        14f * prefs.spaceBelowPercent / 100f
    } else {
        32f + 14f * prefs.spaceBelowPercent / 100f
    }
    l.keysBottomPaddingDp = 2f + 4f * prefs.spaceBelowPercent / 100f
    l.originalKeySize = prefs.originalKeySize
    val effectiveWidthPct = when {
        prefs.floatingKeyboard -> if (previewLandscape) prefs.landscapeFloatingWidthPercent else prefs.floatingWidthPercent
        previewLandscape && prefs.landscapeWidthPercent > 0 -> prefs.landscapeWidthPercent
        else -> prefs.keyboardWidthPercent
    }
    val effectiveBias = if (previewLandscape && prefs.landscapeHorizontalBias >= -100) {
        prefs.landscapeHorizontalBias
    } else {
        prefs.keyboardHorizontalBias
    }
    val effectiveSideDp = if (previewLandscape && prefs.landscapeSidePaddingDp >= 0) {
        prefs.landscapeSidePaddingDp
    } else {
        prefs.sidePaddingDp
    }
    l.widthFraction = effectiveWidthPct / 100f
    l.horizontalBias = effectiveBias / 100f
    l.oneHandedMode = effectivePreviewOneHandedMode(prefs, previewLandscape)
    l.oneHandedWidthFraction = prefs.oneHandedWidthPercent / 100f
    l.splitGapFraction = prefs.splitGapPercent / 100f
    l.spaceText = prefs.spaceBarText.takeIf { it.isNotBlank() }
    l.extraSideDp = effectiveSideDp.toFloat()
}

internal fun updatePreviewFrame(
    frame: FrameLayout,
    kv: JboardKeyboardView,
    prefs: KeyboardPreferences,
    previewLandscape: Boolean,
    applyTopSpacing: Boolean = true
) {
    val d = frame.resources.displayMetrics.density
    val topPadPx = if (applyTopSpacing) {
        (effectivePreviewTopSpacingDp(prefs, previewLandscape) * d).toInt()
    } else 0
    if (frame.paddingTop != topPadPx) {
        frame.setPadding(0, topPadPx, 0, 0)
    }
    kv.previewMode = true
    kv.previewLandscape = previewLandscape
    val rows = prefs.customLetterRows(LanguageLayout.QWERTY)?.takeIf { KeyboardLayoutFactory.isValidArrangement(LanguageLayout.QWERTY, it) }
    val spec = buildPreviewLayoutSpec(prefs, rows, previewLandscape)
    if (frame.getTag(R_ROWS) != spec) {
        frame.setTag(R_ROWS, spec)
        kv.layout = createPreviewLayout(prefs, rows, previewLandscape)
    }
    kv.layout?.let { l ->
        applyPreviewLayoutSettings(l, prefs, previewLandscape)
        kv.layout = l
    }
    kv.refreshSize()
}

internal fun configureTopBarPreviewStrip(
    strip: SuggestionStripView,
    prefs: KeyboardPreferences,
    theme: ThemeColors
) {
    strip.applyTheme(theme)
    strip.setTopBarSlots(prefs.topBarSlots)
    val active = HashSet<String>(3)
    if (prefs.incognitoMode) active.add(TopBarSlotCatalog.ACTION_INCOGNITO)
    if (prefs.oneHandedMode != OneHandedMode.NORMAL) active.add(TopBarSlotCatalog.ACTION_ONE_HANDED)
    if (prefs.floatingKeyboard) active.add(TopBarSlotCatalog.ACTION_FLOATING)
    strip.setActiveSlotActions(active)
    strip.incognito = prefs.incognitoMode
    if (prefs.predictiveTextEnabled) {
        strip.setSuggestions(
            AutocorrectResult(
                centerCandidate = "Tiếng Việt",
                leftCandidate = "Jboard",
                rightCandidate = "한국어",
                isExactMatch = false,
                rawTypedWord = "",
                isAutocorrectCandidate = false
            )
        )
    } else {
        strip.clearSuggestions()
    }
}

internal fun updateTopBarPreviewContainer(
    panel: FrostedGlassPanelDrawable,
    strip: SuggestionStripView,
    keyFrame: FrameLayout,
    kv: JboardKeyboardView,
    prefs: KeyboardPreferences,
    config: AppearanceConfig,
    theme: ThemeColors,
    previewLandscape: Boolean,
    showBar: Boolean
) {
    applyPreviewPanelStyle(panel, prefs, theme, keyFrame.context, previewLandscape)
    configureTopBarPreviewStrip(strip, prefs, theme)
    strip.visibility = if (showBar) View.VISIBLE else View.GONE
    kv.applyTheme(theme)
    kv.appearance = config
    kv.layout?.let {
        if (it.originalKeySize != prefs.originalKeySize) {
            it.originalKeySize = prefs.originalKeySize
            kv.requestLayout()
            kv.invalidate()
        }
    }
    com.jboard.keyboard.view.Motion.fontDir = com.jboard.keyboard.settings.CustomFonts.dir(keyFrame.context)
    com.jboard.keyboard.view.Motion.apply(prefs.animationSpeed, prefs.keyFont)
    kv.invalidate()
    updatePreviewFrame(keyFrame, kv, prefs, previewLandscape, applyTopSpacing = !showBar)
}

@Composable
fun KeyboardPreview(
    prefs: KeyboardPreferences,
    config: AppearanceConfig,
    selectedKeyId: String? = null,
    pickMode: Boolean = false,
    /** Changes whenever a size / position setting changes, so the preview redraws. */
    sizeKey: Any? = null,
    previewLandscape: Boolean = false,
    /** Optional ThemeMode override (e.g., Light/Dark toggle inside ColorEditorSheet). */
    themeModeOverride: ThemeMode? = null,
    onKeyPicked: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val themes = KeyboardTheme(context)
    // Settings outside AppearanceConfig (background picture, space bar text, side padding, corner radius).
    val tick = PreviewTick.value
    tick.hashCode()
    sizeKey.hashCode()
    val effectiveThemeMode = themeModeOverride ?: prefs.themeMode
    val theme = ThemeEngine.finish(ThemeEngine.apply(themes.resolveBase(effectiveThemeMode), config), config, prefs.blueAccents)
    val clipShape = previewCornerShape(prefs)
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(clipShape)
            .alpha(if (prefs.floatingKeyboard) prefs.floatingAlphaPercent / 100f else 1f),
        factory = { ctx ->
            val d = ctx.resources.displayMetrics.density
            val panel = FrostedGlassPanelDrawable(d).apply {
                cornerRadius = prefs.topCornerRadiusDp.coerceAtLeast(0) * d
                roundAllCorners = prefs.floatingKeyboard
            }
            FrameLayout(ctx).apply {
                background = panel
                tag = panel
                val kv = JboardKeyboardView(ctx).apply {
                    previewMode = true
                    this.previewLandscape = previewLandscape
                    preferences = prefs
                    layout = createPreviewLayout(prefs, null, previewLandscape)
                }
                addView(kv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            }
        },
        update = { frame ->
            val panel = frame.tag as FrostedGlassPanelDrawable
            // Background picture, corner radius, and dimming, as the keyboard draws them.
            tick.hashCode()
            applyPreviewPanelStyle(panel, prefs, theme, frame.context, previewLandscape)
            val kv = frame.getChildAt(0) as JboardKeyboardView
            kv.applyTheme(theme)
            kv.appearance = config
            kv.layout?.let { if (it.originalKeySize != prefs.originalKeySize) { it.originalKeySize = prefs.originalKeySize; kv.requestLayout(); kv.invalidate() } }
            kv.highlightedKeyId = selectedKeyId
            kv.onKeyPicked = if (pickMode) { k -> onKeyPicked(com.jboard.keyboard.theme.KeyIds.idFor(k)) } else null
            // Mirror the Size & Position settings (read sizeKey so Compose re-runs this block).
            sizeKey.hashCode()
            // The key font (built-in or imported) as the keyboard draws it.
            com.jboard.keyboard.view.Motion.fontDir = com.jboard.keyboard.settings.CustomFonts.dir(frame.context)
            com.jboard.keyboard.view.Motion.apply(prefs.animationSpeed, prefs.keyFont)
            kv.invalidate()
            // Your own arrangement from the Layout Editor (English keyboard), as the keyboard shows it.
            updatePreviewFrame(frame, kv, prefs, previewLandscape)
        }
    )
}

/**
 * Live unified preview combining the real [SuggestionStripView] (with the user's 4 configured
 * `topBarSlots`, active accent colors, and sample predictions) seamlessly stacked above the real
 * [JboardKeyboardView] inside a single rounded card matching `prefs.topCornerRadiusDp`.
 */
@Composable
fun TopBarKeyboardPreview(
    prefs: KeyboardPreferences,
    previewLandscape: Boolean = false,
    showBarOverride: Boolean? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tick = PreviewTick.value
    tick.hashCode()
    val config = remember(context, tick) { AppearanceStore(context).load() }
    val themes = remember(context) { KeyboardTheme(context) }
    val theme = ThemeEngine.finish(ThemeEngine.apply(themes.resolveBase(prefs.themeMode), config), config, prefs.blueAccents)
    val showBar = showBarOverride ?: prefs.showTopBar
    val clipShape = previewCornerShape(prefs)

    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(clipShape)
            .alpha(if (prefs.floatingKeyboard) prefs.floatingAlphaPercent / 100f else 1f),
        factory = { ctx ->
            val d = ctx.resources.displayMetrics.density
            val panel = FrostedGlassPanelDrawable(d).apply {
                cornerRadius = prefs.topCornerRadiusDp.coerceAtLeast(0) * d
                roundAllCorners = prefs.floatingKeyboard
            }
            LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = panel
                tag = panel
                val strip = SuggestionStripView(ctx)
                addView(
                    strip,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (44f * d).toInt()
                    )
                )
                val keyFrame = FrameLayout(ctx).apply {
                    val kv = JboardKeyboardView(ctx).apply {
                        previewMode = true
                        this.previewLandscape = previewLandscape
                        preferences = prefs
                        layout = createPreviewLayout(prefs, null, previewLandscape)
                    }
                    addView(kv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
                }
                addView(
                    keyFrame,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )
            }
        },
        update = { root ->
            tick.hashCode()
            val panel = root.tag as FrostedGlassPanelDrawable
            val strip = root.getChildAt(0) as SuggestionStripView
            val keyFrame = root.getChildAt(1) as FrameLayout
            val kv = keyFrame.getChildAt(0) as JboardKeyboardView
            updateTopBarPreviewContainer(
                panel = panel,
                strip = strip,
                keyFrame = keyFrame,
                kv = kv,
                prefs = prefs,
                config = config,
                theme = theme,
                previewLandscape = previewLandscape,
                showBar = showBar
            )
        }
    )
}

/** Bump to redraw the Settings previews after a setting they show but don't observe changed. */
object PreviewTick {
    private val state = androidx.compose.runtime.mutableIntStateOf(0)
    val value: Int get() = state.intValue
    fun bump() { state.intValue++ }
}

@Composable
fun ColorSwatches(selected: Int?, allowNone: Boolean = false, onPick: (Int?) -> Unit) {
    val dark = isSystemInDarkTheme()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (allowNone) {
            val sel = selected == null
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (dark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7))
                    .border(if (sel) 2.5.dp else 1.dp, if (sel) glassAccent(isSystemInDarkTheme()) else Color(0x33000000), CircleShape)
                    .clickable { onPick(null) },
                contentAlignment = Alignment.Center
            ) { Text("∅", fontSize = 15.sp, color = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary) }
        }
        for (c in TintPalette) {
            val sel = selected == c
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(if (sel) 3.dp else 1.dp, if (sel) glassAccent(isSystemInDarkTheme()) else Color(0x22000000), CircleShape)
                    .clickable { onPick(c) }
            )
        }
    }
}

@Composable
fun PresetPicker(selected: ThemePreset, dynamic: Pair<Int, Int> = 0 to 0, onPick: (ThemePreset) -> Unit) {
    val dark = isSystemInDarkTheme()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Material You only where the phone has wallpaper colours (Android 12+).
        for (p in ThemePreset.entries.filter { it != ThemePreset.DYNAMIC || dynamic.first != 0 }) {
            val sel = p == selected
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onPick(p) }) {
                val brush = when (p) {
                    ThemePreset.STOCK -> Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFD1D3D9)))
                    ThemePreset.CUSTOM -> Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red))
                    ThemePreset.DYNAMIC -> Brush.linearGradient(listOf(Color(dynamic.first), Color(dynamic.second)))
                    else -> Brush.linearGradient(listOf(Color(p.keyTint), Color(p.panelTint)))
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(brush)
                        .border(if (sel) 3.dp else 1.dp, if (sel) glassAccent(isSystemInDarkTheme()) else Color(0x22000000), RoundedCornerShape(14.dp))
                )
                Text(
                    p.title, fontSize = 12.sp,
                    color = if (sel) glassAccent(isSystemInDarkTheme()) else if (dark) IOSDarkTextSecondary else IOSLightTextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

/** "Keyboard Style" group of the main settings screen. */
@Composable
fun KeyboardStyleSection(prefs: KeyboardPreferences, config: AppearanceConfig, onChange: (AppearanceConfig) -> Unit) {
    val context = LocalContext.current
    JboardSectionHeader(title = "Keyboard Style")
    KeyboardPreview(prefs, config)
    androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
    JboardGroupedCard {
        JboardSettingsToggleRow(
            title = "Frosted Glass",
            subtitle = if (config.glassBackground) "See-through, blurred glass like Jboard 26" else "Off: solid keyboard background",
            checked = config.glassBackground,
            onCheckedChange = { onChange(config.copy(glassBackground = it)) },
            showDivider = true
        )
        if (config.glassBackground) {
            JboardSettingsSliderRow(
                title = "Glass Transparency",
                value = config.glassTransparency * 100f,
                valueRange = 0f..100f,
                onValueChange = { onChange(config.copy(glassTransparency = it / 100f)) },
                valueDisplay = "${(config.glassTransparency * 100).toInt()}%"
            )
            Text("Glass Tint", fontSize = 13.sp, color = IOSLightTextSecondary, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
            ColorSwatches(config.glassTint.takeIf { it != 0 }, allowNone = true) { c -> onChange(config.copy(glassTint = c ?: 0)) }
            if (config.glassTint != 0) {
                JboardSettingsSliderRow(
                    title = "Tint Strength",
                    value = config.glassTintStrength * 100f,
                    valueRange = 5f..90f,
                    onValueChange = { onChange(config.copy(glassTintStrength = it / 100f)) },
                    valueDisplay = "${(config.glassTintStrength * 100).toInt()}%"
                )
            }
            JboardSettingsToggleRow(
                title = "Blur Behind Keyboard",
                subtitle = if (android.os.Build.VERSION.SDK_INT >= 31) "Frosts the app behind the glass (Android 12+). Turn off to save a little battery."
                else "Needs Android 12 or newer; the glass stays frosted instead",
                checked = config.glassBlur,
                onCheckedChange = { onChange(config.copy(glassBlur = it)) }
            )
            if (config.glassBlur) BlurStatusLine()
        }
        JboardSettingsToggleRow(
            title = "Custom Look",
            subtitle = if (config.customEnabled) "Themes, tints and per-key styles are on"
            else "Off: the keyboard looks exactly like Jboard",
            checked = config.customEnabled,
            onCheckedChange = { onChange(config.copy(customEnabled = it, preset = if (it && config.preset == ThemePreset.STOCK) ThemePreset.OCEAN else config.preset)) },
            showDivider = config.customEnabled
        )
        if (config.customEnabled) {
            Text("Theme", fontSize = 13.sp, color = IOSLightTextSecondary, modifier = Modifier.padding(start = 16.dp, top = 10.dp))
            PresetPicker(config.preset, config.dynamicKey to config.dynamicPanel) { onChange(config.copy(preset = it)) }
            if (config.preset == ThemePreset.CUSTOM) {
                Text("Key Tint", fontSize = 13.sp, color = IOSLightTextSecondary, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
                ColorSwatches(config.keyTint) { c -> c?.let { onChange(config.copy(keyTint = it)) } }
                JboardSettingsSliderRow(
                    title = "Key Tint Strength",
                    value = config.keyTintStrength * 100f,
                    valueRange = 0f..90f,
                    onValueChange = { onChange(config.copy(keyTintStrength = it / 100f)) },
                    valueDisplay = "${(config.keyTintStrength * 100).toInt()}%"
                )
                Text("Background Tint", fontSize = 13.sp, color = IOSLightTextSecondary, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
                ColorSwatches(config.panelTint) { c -> c?.let { onChange(config.copy(panelTint = it)) } }
                JboardSettingsSliderRow(
                    title = "Background Tint Strength",
                    value = config.panelTintStrength * 100f,
                    valueRange = 0f..90f,
                    onValueChange = { onChange(config.copy(panelTintStrength = it / 100f)) },
                    valueDisplay = "${(config.panelTintStrength * 100).toInt()}%"
                )
            }
            JboardSettingsToggleRow(
                title = "Frosted Glass Keys",
                subtitle = "Glossy sheen and light rim on every key",
                checked = config.glassKeys,
                onCheckedChange = { onChange(config.copy(glassKeys = it)) }
            )
            JboardSettingsActionRow(
                title = "Customize Individual Keys",
                subtitle = "Tint, label colour or your own PNG on any key",
                trailingText = if (config.perKey.isEmpty()) null else "${config.perKey.size}",
                onClick = { context.startActivity(Intent(context, KeyCustomizationActivity::class.java)) },
                showDivider = false
            )
        }
    }
}

/** Classic-style list with checkmarks (several can be on) and a Done button. */
@Composable
fun IOSMultiSelectSheet(title: String, options: List<String>, selected: Set<Int>, onDone: (Set<Int>) -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    var picked by remember { mutableStateOf(selected) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .tapOutsideToClose { onDone(picked) },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .systemBarsPadding()
                .padding(8.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside()
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    color = if (dark) IOSDarkText else IOSLightText, modifier = Modifier.weight(1f))
                Text("Done", fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    color = glassAccent(dark), modifier = Modifier.clickable { onDone(picked) })
            }
            Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.6f).dp).verticalScroll(rememberScrollState())) {
                options.forEachIndexed { i, name ->
                    val on = i in picked
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { picked = if (on) picked - i else picked + i }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(name, fontSize = 16.sp, color = if (dark) IOSDarkText else IOSLightText, modifier = Modifier.weight(1f))
                        if (on) Text("✓", fontSize = 18.sp, color = glassAccent(dark))
                    }
                }
            }
        }
    }
}


/**
 * Whether the blur really works on this phone right now, in plain words, so a see-through
 * keyboard is never a mystery: Android (or the phone maker) can switch window blur off.
 */
@Composable
internal fun BlurStatusLine() {
    val context = LocalContext.current
    var status by remember { mutableStateOf(blurStatusNow(context)) }
    var detail by remember { mutableStateOf("") }
    // Only while the screen is showing (no polling in the background).
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                status = blurStatusNow(context)
                detail = com.jboard.keyboard.service.JboardInputMethodService.running?.get()?.blurDebug ?: ""
                kotlinx.coroutines.delay(1000)
            }
        }
    }
    val (dot, text) = when (status) {
        com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.WORKING ->
            Color(0xFF34C759) to "Blur is on behind the keyboard."
        com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.WAITING ->
            Color(0xFFFF9F0A) to "Open the keyboard to check blur. Until it starts, the glass stays frosted."
        com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.OFF_BY_ANDROID ->
            Color(0xFFFF453A) to "Android has blur turned off right now, so the glass is frosted instead. Usually it's Power Saving, Reduce Transparency / Reduce Blur in Accessibility, or \"Allow window-level blurs\" in Developer options. Some phones don't allow it at all."
        com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.UNSUPPORTED ->
            Color(0xFF8E8E93) to "Blur needs Android 12 or newer. The glass stays frosted."
        com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.OFF_IN_SETTINGS ->
            Color(0xFF8E8E93) to "Blur is off."
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(dot))
        Column(Modifier.padding(start = 8.dp)) {
            Text(text, fontSize = 13.sp, color = IOSLightTextSecondary)
            if (status == com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.WAITING && detail.isNotEmpty())
                Text("Details: $detail", fontSize = 11.sp, color = IOSLightTextSecondary.copy(alpha = 0.7f))
        }
    }
}

private fun blurStatusNow(context: android.content.Context): com.jboard.keyboard.service.JboardInputMethodService.BlurStatus {
    if (android.os.Build.VERSION.SDK_INT < 31) return com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.UNSUPPORTED
    // The keyboard knows best what it's doing (HyperOS can report cross-window blur as off to
    // this screen while the keyboard is blurring fine).
    com.jboard.keyboard.service.JboardInputMethodService.running?.get()?.blurStatus()?.let { st ->
        if (st == com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.WORKING ||
            st == com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.OFF_IN_SETTINGS) return st
    }
    val wm = context.getSystemService(android.view.WindowManager::class.java)
    val allowed = try { wm?.isCrossWindowBlurEnabled == true } catch (_: Throwable) { false }
    if (!allowed) return com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.OFF_BY_ANDROID
    val ime = com.jboard.keyboard.service.JboardInputMethodService.running?.get() ?: return com.jboard.keyboard.service.JboardInputMethodService.BlurStatus.WAITING
    return ime.blurStatus()
}
