package com.jboard.keyboard.settings.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jboard.keyboard.audio.AudioHapticFeedback
import com.jboard.keyboard.i18n.tr
import com.jboard.keyboard.settings.CustomFonts
import com.jboard.keyboard.settings.KeyCustomizationActivity
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.AppearanceStore
import com.jboard.keyboard.theme.KeyboardBackgrounds
import com.jboard.keyboard.theme.ThemeFile
import com.jboard.keyboard.theme.ThemeMode
import com.jboard.keyboard.theme.ThemePreset
import com.jboard.keyboard.view.Motion

internal val FEEL_SOUND_PACKS: List<Pair<String, String>> = listOf(
    "ios" to "Jboard",
    "soft" to "Soft",
    "typewriter" to "Typewriter",
    "mechanical" to "Mechanical",
    "bubble" to "Bubble"
)

internal val FEEL_HAPTIC_PATTERNS: List<Pair<String, String>> = listOf(
    "ios" to "Jboard Tick",
    "crisp" to "Crisp",
    "soft" to "Soft",
    "strong" to "Strong",
    "double" to "Double Tap",
    "custom" to "Custom"
)

internal val FEEL_ANIMATION_OPTIONS: List<Pair<String, String>> = listOf(
    "ios" to "Classic (Letter Preview)",
    "bounce" to "Bounce",
    "glow" to "Glow",
    "classic" to "Classic Android"
)

internal val FEEL_ANIMATION_SPEEDS: List<Pair<String, String>> = listOf(
    "normal" to "Normal (Jboard)",
    "fast" to "Fast",
    "slow" to "Slow",
    "off" to "Off"
)

private val ACCENT_COLOR_ELEMENT_IDS = setOf("returnKeyBlue", "accentBlue", "gestureTrailColor")

/** Character Preview (`keyPopupsEnabled`) is active only when Typing Animation is Classic (`"ios"`). */
internal fun isCharacterPreviewEnabledForAnimation(keyPressAnimation: String): Boolean =
    keyPressAnimation == "ios"

internal fun characterPreviewSubtitle(keyPressAnimation: String): String =
    if (isCharacterPreviewEnabledForAnimation(keyPressAnimation)) {
        "Show the enlarged letter above your finger"
    } else {
        "Only available when Typing Animation is set to Classic (Letter Preview)"
    }

internal fun blueAccentsInterlockSubtitle(config: AppearanceConfig, blueAccents: Boolean): String {
    val hasColourEditorAccent = config.customEnabled &&
        (config.colorsLight.keys.any { it in ACCENT_COLOR_ELEMENT_IDS } ||
            config.colorsDark.keys.any { it in ACCENT_COLOR_ELEMENT_IDS })
    return when {
        hasColourEditorAccent ->
            "Overrides Custom Preset accents, but Colour Editor accent overrides take priority over Blue Accents"
        config.customEnabled && config.preset != ThemePreset.STOCK ->
            if (blueAccents) {
                "Overrides your Custom Preset's action key and accent colour with classic Jboard blue"
            } else {
                "Using your Custom Preset's accent colour. Turn on to force classic Jboard blue (overridden by Colour Editor)"
            }
        else ->
            "Classic Jboard blue for the action key, active icons and swipe trail (overrides Custom Preset; overridden by Colour Editor)"
    }
}

internal fun backgroundOverGlassTintNote(hasBackgroundPicture: Boolean, config: AppearanceConfig): String? =
    if (hasBackgroundPicture && config.glassBackground && config.glassTint != 0) {
        "Your Background Picture covers the Frosted Glass background and Glass Tint. Adjust Picture Dimming to balance contrast."
    } else if (hasBackgroundPicture) {
        "Your Background Picture sits behind the keys and overrides Glass Tint. Adjust Picture Dimming for readability."
    } else {
        null
    }

internal fun studioToast(context: android.content.Context, text: String) =
    Toast.makeText(context, tr(text), Toast.LENGTH_SHORT).show()

/**
 * Full-screen Style Studio with a pinned live [KeyboardPreview] (compact/scrollable on screens
 * shorter than 500dp) unifying Theme, Blue Accents, Frosted Glass, Custom Look, Background
 * Picture, Colour Editor, Individual Key Customization, and Theme File Save / Load / Share.
 */
@Composable
fun StyleStudioSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onThemeChanged: () -> Unit = {},
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val accent = glassAccent(dark)
    val sep = (if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.55f)

    val appearanceStore = remember(context) { AppearanceStore(context) }
    var config by remember { mutableStateOf(appearanceStore.load()) }
    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    var blueAccents by remember { mutableStateOf(prefs.blueAccents) }
    var hasPortrait by remember { mutableStateOf(KeyboardBackgrounds.has(context, false)) }
    var hasLandscape by remember { mutableStateOf(KeyboardBackgrounds.has(context, true)) }
    var backgroundDim by remember { mutableIntStateOf(prefs.backgroundDim) }
    var pickLandscape by remember { mutableStateOf(false) }
    var showColorEditor by remember { mutableStateOf(false) }

    // Refresh per-key styles if returning from KeyCustomizationActivity.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                config = appearanceStore.load()
                PreviewTick.bump()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    fun updateConfig(next: AppearanceConfig) {
        config = next
        appearanceStore.save(next)
        PreviewTick.bump()
        onThemeChanged()
    }

    val imageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (KeyboardBackgrounds.save(context, uri, pickLandscape)) {
            if (pickLandscape) hasLandscape = true else hasPortrait = true
            prefs.backgroundStamp = System.currentTimeMillis()
            PreviewTick.bump()
            onThemeChanged()
        } else {
            dialogs.alert(
                IOSAlertSpec(
                    title = "Couldn't Use This Picture",
                    message = "Pick a JPG, PNG or WebP picture.",
                    confirmText = "OK"
                )
            )
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(ThemeFile.export(context, config, prefs.themeMode.name, prefs.blueAccents).toByteArray())
            }
            studioToast(context, "Theme saved")
        } catch (_: Exception) {
            studioToast(context, "Couldn't save the theme")
        }
    }

    val loadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val json = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (_: Exception) {
            null
        }
        val loaded = json?.let { ThemeFile.import(it, config) }
        if (loaded == null) {
            dialogs.alert(
                IOSAlertSpec(
                    title = "Not a Theme File",
                    message = "Pick a theme saved with Save Theme to File.",
                    confirmText = "OK"
                )
            )
        } else {
            loaded.themeMode?.let { m ->
                runCatching { ThemeMode.valueOf(m) }.getOrNull()?.let {
                    themeMode = it
                    prefs.themeMode = it
                }
            }
            loaded.blueAccents?.let {
                blueAccents = it
                prefs.blueAccents = it
            }
            loaded.applyTheme(context)
            updateConfig(loaded.config)
            studioToast(context, "Theme loaded")
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bg)
                .systemBarsPadding()
                .keepTapsInside()
                .testTag("style_studio")
        ) {
            // Header: Reset | Style Studio | Done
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
                    modifier = Modifier.clickable {
                        dialogs.alert(
                            IOSAlertSpec(
                                title = "Reset Keyboard Style?",
                                message = "Restores default Theme, Frosted Glass, Custom Look, and Colour Editor settings.",
                                confirmText = "Reset",
                                dismissText = "Cancel",
                                destructive = true,
                                onConfirm = {
                                    themeMode = ThemeMode.SYSTEM
                                    prefs.themeMode = ThemeMode.SYSTEM
                                    blueAccents = false
                                    prefs.blueAccents = false
                                    KeyboardBackgrounds.remove(context, false)
                                    KeyboardBackgrounds.remove(context, true)
                                    hasPortrait = false
                                    hasLandscape = false
                                    backgroundDim = 25
                                    prefs.backgroundDim = 25
                                    prefs.backgroundStamp = System.currentTimeMillis()
                                    updateConfig(
                                        AppearanceConfig(
                                            dynamicKey = config.dynamicKey,
                                            dynamicPanel = config.dynamicPanel
                                        )
                                    )
                                }
                            )
                        )
                    }
                )
                Text(
                    text = "Style Studio",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                )
                Text(
                    text = "Done",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    modifier = Modifier.clickable { onDone() }
                )
            }

            val shortScreen = LocalConfiguration.current.screenHeightDp < 500
            val previewBlock: @Composable () -> Unit = {
                KeyboardPreview(
                    prefs = prefs,
                    config = config,
                    sizeKey = listOf(themeMode, blueAccents, hasPortrait, hasLandscape, backgroundDim, config)
                )
                Spacer(Modifier.height(if (shortScreen) 6.dp else 8.dp))
            }

            if (!shortScreen) {
                previewBlock()
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp)
            ) {
                if (shortScreen) {
                    previewBlock()
                }

                // 1. Theme & Blue Accents
                JboardSectionHeader(title = "Theme")
                JboardGroupedCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val modes = listOf(
                            "System" to ThemeMode.SYSTEM,
                            "Light" to ThemeMode.LIGHT,
                            "Dark" to ThemeMode.DARK
                        )
                        for ((label, mode) in modes) {
                            val active = themeMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (active) accent
                                        else if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
                                    )
                                    .clickable {
                                        themeMode = mode
                                        prefs.themeMode = mode
                                        PreviewTick.bump()
                                        onThemeChanged()
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    color = if (active) glassOnAccent(dark) else text
                                )
                            }
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 16.dp),
                        thickness = 0.5.dp,
                        color = sep
                    )
                    if (!com.jboard.keyboard.theme.ThemeLibrary.isThemed(context)) JboardSettingsToggleRow(
                        title = "Blue Accents",
                        subtitle = blueAccentsInterlockSubtitle(config, blueAccents),
                        checked = blueAccents,
                        onCheckedChange = {
                            blueAccents = it
                            prefs.blueAccents = it
                            PreviewTick.bump()
                            onThemeChanged()
                        },
                        showDivider = false
                    )
                }

                val themed = com.jboard.keyboard.theme.ThemeLibrary.isThemed(context)
                if (themed) Text(
                    "Colours and glass come from Themes & Colours. Pick the Jboard type with Default colours there to use the tints and glass here.",
                    fontSize = 13.sp, color = sub, modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp)
                )
                if (!themed) {
                // 2. Frosted Glass
                JboardSectionHeader(title = "Frosted Glass")
                JboardGroupedCard {
                    JboardSettingsToggleRow(
                        title = "Frosted Glass",
                        subtitle = if (config.glassBackground) "See-through, blurred glass like Jboard 26" else "Off: solid keyboard background",
                        checked = config.glassBackground,
                        onCheckedChange = { updateConfig(config.copy(glassBackground = it)) },
                        showDivider = config.glassBackground
                    )
                    if (config.glassBackground) {
                        JboardSettingsSliderRow(
                            title = "Glass Transparency",
                            value = config.glassTransparency * 100f,
                            valueRange = 0f..100f,
                            onValueChange = { updateConfig(config.copy(glassTransparency = it / 100f)) },
                            valueDisplay = "${(config.glassTransparency * 100).toInt()}%"
                        )
                        Text(
                            "Glass Tint",
                            fontSize = 13.sp,
                            color = sub,
                            modifier = Modifier.padding(start = 16.dp, top = 6.dp)
                        )
                        ColorSwatches(config.glassTint.takeIf { it != 0 }, allowNone = true) { c ->
                            updateConfig(config.copy(glassTint = c ?: 0))
                        }
                        if (config.glassTint != 0) {
                            JboardSettingsSliderRow(
                                title = "Tint Strength",
                                value = config.glassTintStrength * 100f,
                                valueRange = 5f..90f,
                                onValueChange = { updateConfig(config.copy(glassTintStrength = it / 100f)) },
                                valueDisplay = "${(config.glassTintStrength * 100).toInt()}%"
                            )
                        }
                        JboardSettingsToggleRow(
                            title = "Blur Behind Keyboard",
                            subtitle = if (android.os.Build.VERSION.SDK_INT >= 31) {
                                "Frosts the app behind the glass (Android 12+). Turn off to save a little battery."
                            } else {
                                "Needs Android 12 or newer; the glass stays frosted instead"
                            },
                            checked = config.glassBlur,
                            onCheckedChange = { updateConfig(config.copy(glassBlur = it)) },
                            showDivider = false
                        )
                        if (config.glassBlur) {
                            BlurStatusLine()
                        }
                    }
                }

                // 3. Custom Look
                JboardSectionHeader(title = "Custom Look")
                JboardGroupedCard {
                    JboardSettingsToggleRow(
                        title = "Custom Look",
                        subtitle = if (config.customEnabled) "Presets, Material You, tints and per-key styles are on"
                        else "Off: stock Jboard palette",
                        checked = config.customEnabled,
                        onCheckedChange = {
                            updateConfig(
                                config.copy(
                                    customEnabled = it,
                                    preset = if (it && config.preset == ThemePreset.STOCK) ThemePreset.OCEAN else config.preset
                                )
                            )
                        },
                        showDivider = config.customEnabled
                    )
                    if (config.customEnabled) {
                        Text(
                            "Preset",
                            fontSize = 13.sp,
                            color = sub,
                            modifier = Modifier.padding(start = 16.dp, top = 10.dp)
                        )
                        PresetPicker(config.preset, config.dynamicKey to config.dynamicPanel) {
                            updateConfig(config.copy(preset = it))
                        }
                        if (config.preset == ThemePreset.CUSTOM) {
                            Text(
                                "Key Tint",
                                fontSize = 13.sp,
                                color = sub,
                                modifier = Modifier.padding(start = 16.dp, top = 4.dp)
                            )
                            ColorSwatches(config.keyTint) { c ->
                                c?.let { updateConfig(config.copy(keyTint = it)) }
                            }
                            JboardSettingsSliderRow(
                                title = "Key Tint Strength",
                                value = config.keyTintStrength * 100f,
                                valueRange = 0f..90f,
                                onValueChange = { updateConfig(config.copy(keyTintStrength = it / 100f)) },
                                valueDisplay = "${(config.keyTintStrength * 100).toInt()}%"
                            )
                            Text(
                                "Background Tint",
                                fontSize = 13.sp,
                                color = sub,
                                modifier = Modifier.padding(start = 16.dp, top = 4.dp)
                            )
                            ColorSwatches(config.panelTint) { c ->
                                c?.let { updateConfig(config.copy(panelTint = it)) }
                            }
                            JboardSettingsSliderRow(
                                title = "Background Tint Strength",
                                value = config.panelTintStrength * 100f,
                                valueRange = 0f..90f,
                                onValueChange = { updateConfig(config.copy(panelTintStrength = it / 100f)) },
                                valueDisplay = "${(config.panelTintStrength * 100).toInt()}%"
                            )
                        }
                        JboardSettingsToggleRow(
                            title = "Frosted Glass Keys",
                            subtitle = "Glossy sheen and light rim on every key",
                            checked = config.glassKeys,
                            onCheckedChange = { updateConfig(config.copy(glassKeys = it)) },
                            showDivider = false
                        )
                    }
                }

                }

                // 4. Background Picture
                JboardSectionHeader(title = "Background Picture")
                JboardGroupedCard {
                    val hasAnyPic = hasPortrait || hasLandscape
                    JboardSettingsActionRow(
                        title = "Background Picture",
                        subtitle = "Your own picture behind the keys (covers Glass Tint while active)",
                        trailingText = if (hasPortrait) "On" else "None",
                        onClick = {
                            pickLandscape = false
                            if (!hasPortrait) {
                                imageLauncher.launch(arrayOf("image/*"))
                            } else {
                                dialogs.sheet(
                                    JboardActionSheetSpec(
                                        "Background Picture",
                                        listOf("Choose Another Picture", "Remove Picture")
                                    ) { which ->
                                        if (which == 0) {
                                            imageLauncher.launch(arrayOf("image/*"))
                                        } else {
                                            KeyboardBackgrounds.remove(context, false)
                                            hasPortrait = false
                                            prefs.backgroundStamp = System.currentTimeMillis()
                                            PreviewTick.bump()
                                            onThemeChanged()
                                        }
                                    }
                                )
                            }
                        }
                    )
                    JboardSettingsActionRow(
                        title = "Landscape Picture",
                        subtitle = "Used when the phone is sideways. None: falls back to Background Picture",
                        trailingText = if (hasLandscape) "On" else "None",
                        onClick = {
                            pickLandscape = true
                            if (!hasLandscape) {
                                imageLauncher.launch(arrayOf("image/*"))
                            } else {
                                dialogs.sheet(
                                    JboardActionSheetSpec(
                                        "Landscape Picture",
                                        listOf("Choose Another Picture", "Remove Picture")
                                    ) { which ->
                                        if (which == 0) {
                                            imageLauncher.launch(arrayOf("image/*"))
                                        } else {
                                            KeyboardBackgrounds.remove(context, true)
                                            hasLandscape = false
                                            prefs.backgroundStamp = System.currentTimeMillis()
                                            PreviewTick.bump()
                                            onThemeChanged()
                                        }
                                    }
                                )
                            }
                        },
                        showDivider = hasAnyPic
                    )
                    if (hasAnyPic) {
                        JboardSettingsSliderRow(
                            title = "Picture Dimming",
                            value = backgroundDim.toFloat(),
                            valueRange = 0f..80f,
                            onValueChange = {
                                backgroundDim = it.toInt()
                                prefs.backgroundDim = backgroundDim
                                PreviewTick.bump()
                                onThemeChanged()
                            },
                            valueDisplay = "$backgroundDim%",
                            showDivider = false
                        )
                        backgroundOverGlassTintNote(hasAnyPic, config)?.let { note ->
                            Text(
                                text = note,
                                fontSize = 12.5.sp,
                                color = sub,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                            )
                        }
                    }
                }

                // 5. Colour Editor, Per-Key Customization & Theme Files
                JboardSectionHeader(title = "Colours & Theme Files")
                JboardGroupedCard {
                    val colorCount = config.colorsLight.size + config.colorsDark.size
                    if (!themed) JboardSettingsActionRow(
                        title = "Colour Editor",
                        subtitle = "Pick any colour, with transparency, for each part of the keyboard (Light & Dark)",
                        trailingText = if (colorCount > 0) "$colorCount" else null,
                        onClick = { showColorEditor = true }
                    )
                    JboardSettingsActionRow(
                        title = "Customize Individual Keys",
                        subtitle = "Tint, label colour or your own PNG on any key",
                        trailingText = if (config.perKey.isEmpty()) null else "${config.perKey.size}",
                        onClick = { context.startActivity(Intent(context, KeyCustomizationActivity::class.java)) }
                    )
                    JboardSettingsActionRow(
                        title = "Save Theme to File",
                        subtitle = "Colours, glass and key styles as a .json file",
                        onClick = { saveLauncher.launch("keyboard-theme.json") }
                    )
                    JboardSettingsActionRow(
                        title = "Load Theme from File",
                        onClick = {
                            loadLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
                        }
                    )
                    JboardSettingsActionRow(
                        title = "Share Theme",
                        onClick = {
                            try {
                                val dir = java.io.File(context.cacheDir, "share").apply { mkdirs() }
                                val f = java.io.File(dir, "keyboard-theme.json")
                                f.writeText(ThemeFile.export(context, config, prefs.themeMode.name, prefs.blueAccents))
                                val uri = androidx.core.content.FileProvider.getUriForFile(
                                    context,
                                    context.packageName + ".fileprovider",
                                    f
                                )
                                val send = Intent(Intent.ACTION_SEND)
                                    .setType("application/json")
                                    .putExtra(Intent.EXTRA_STREAM, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                context.startActivity(
                                    Intent.createChooser(send, tr("Share Theme"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (_: Exception) {
                                val send = Intent(Intent.ACTION_SEND)
                                    .setType("text/plain")
                                    .putExtra(
                                        Intent.EXTRA_TEXT,
                                        ThemeFile.export(context, config, prefs.themeMode.name, prefs.blueAccents)
                                    )
                                try {
                                    context.startActivity(
                                        Intent.createChooser(send, tr("Share Theme"))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } catch (_: Exception) {}
                            }
                        },
                        showDivider = false
                    )
                }
            }
        }

        if (showColorEditor) {
            BackHandler { showColorEditor = false }
            ColorEditorSheet(
                prefs = prefs,
                config = config,
                onChange = { updateConfig(it) },
                onDone = { showColorEditor = false }
            )
        }
    }
}

/**
 * Full-screen Feel Studio with a pinned live [KeyboardPreview] + interactive Sound/Haptic test bar,
 * unifying Key Font, Jboard Emoji, Typing Animation, Character Preview (interlocked with `"ios"`),
 * Animation Speed, Keystroke Sounds (5 packs + preview), and Haptic Feedback (6 patterns + custom ms).
 */
@Composable
fun FeelStudioSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onOpenEmojiTools: () -> Unit = {},
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val accent = glassAccent(dark)
    val chipIdleBg = if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)

    val appearance = remember(context) { AppearanceStore(context).load() }
    val previewFeedback = remember(context) { AudioHapticFeedback(context) }
    DisposableEffect(previewFeedback) { onDispose { previewFeedback.release() } }

    var fontChoice by remember { mutableStateOf(prefs.keyFont) }
    var fontListTick by remember { mutableIntStateOf(0) }
    var showFontSheet by remember { mutableStateOf(false) }

    var animationChoice by remember { mutableStateOf(prefs.keyPressAnimation) }
    var keyPopups by remember { mutableStateOf(prefs.keyPopupsEnabled) }
    var speedChoice by remember { mutableStateOf(prefs.animationSpeed) }

    var soundEnabled by remember { mutableStateOf(prefs.soundEnabled) }
    var soundVolume by remember { mutableIntStateOf(prefs.soundVolume) }
    var soundPackChoice by remember { mutableStateOf(prefs.soundPack) }

    var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
    var hapticsIntensity by remember { mutableIntStateOf(prefs.hapticsIntensity) }
    var hapticPatternChoice by remember { mutableStateOf(prefs.hapticPattern) }
    var hapticCustomMs by remember { mutableIntStateOf(prefs.hapticCustomMs) }

    fun fontOptions(): List<FontOption> =
        Motion.FONTS.map { (id, name) -> FontOption(id, name, Motion.typefaceFor(id), false) } +
            CustomFonts.list(context).mapNotNull { f ->
                CustomFonts.load(f.file)?.let { FontOption(f.id, f.name, it, true) }
            }

    fun fontName(id: String): String =
        Motion.FONTS[id]
            ?: CustomFonts.fileFor(context, id)?.let { CustomFonts.displayName(it) }
            ?: "Default"

    val fontLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        when (val r = CustomFonts.import(context, uri)) {
            is CustomFonts.Result.Ok -> {
                fontChoice = r.font.id
                prefs.keyFont = r.font.id
                fontListTick++
                PreviewTick.bump()
            }
            is CustomFonts.Result.Failed -> dialogs.alert(
                IOSAlertSpec(
                    title = "Couldn't Use This Font",
                    message = when (r.problem) {
                        CustomFonts.Problem.NOT_A_FONT -> "That file isn't a font Android can use. Pick a .ttf or .otf font file."
                        CustomFonts.Problem.TOO_BIG -> "That font is over 10 MB. Pick a smaller font file."
                        CustomFonts.Problem.NO_LETTERS -> "That font doesn't have the letters the keys need (it may be a symbol or icon font)."
                        CustomFonts.Problem.UNREADABLE -> "Couldn't open that file. Try saving it to your phone first, then import it again."
                    },
                    confirmText = "OK"
                )
            )
        }
    }

    fun firePreview(sound: Boolean, haptic: Boolean) {
        previewFeedback.soundPack = soundPackChoice
        previewFeedback.hapticPattern = hapticPatternChoice
        previewFeedback.customPulseMs = hapticCustomMs
        previewFeedback.preview(
            sound = sound,
            haptic = haptic,
            volumePercent = soundVolume,
            intensityPercent = hapticsIntensity
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bg)
                .systemBarsPadding()
                .keepTapsInside()
                .testTag("feel_studio")
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Feel Studio",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Text(
                    text = "Done",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    modifier = Modifier.clickable { onDone() }
                )
            }

            val shortScreen = LocalConfiguration.current.screenHeightDp < 500
            val previewAndTestBar: @Composable () -> Unit = {
                KeyboardPreview(
                    prefs = prefs,
                    config = appearance,
                    sizeKey = listOf(fontChoice, animationChoice, speedChoice, keyPopups)
                )
                Spacer(Modifier.height(8.dp))
                // Interactive Sound & Haptic test bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("feel_test_bar"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val soundLabel = if (soundEnabled) "Test Sound" else "Sound Off"
                    val hapticLabel = if (hapticsEnabled) "Test Haptic" else "Haptic Off"
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (soundEnabled) chipIdleBg else chipIdleBg.copy(alpha = 0.5f))
                            .border(0.6.dp, glassEdge(dark), RoundedCornerShape(12.dp))
                            .clickable {
                                if (soundEnabled) firePreview(sound = true, haptic = false)
                                else studioToast(context, "Turn on Keystroke Sounds to test")
                            }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = soundLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (soundEnabled) text else sub,
                            maxLines = 1
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (hapticsEnabled) chipIdleBg else chipIdleBg.copy(alpha = 0.5f))
                            .border(0.6.dp, glassEdge(dark), RoundedCornerShape(12.dp))
                            .clickable {
                                if (hapticsEnabled) firePreview(sound = false, haptic = true)
                                else studioToast(context, "Turn on Haptic Feedback to test")
                            }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = hapticLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hapticsEnabled) text else sub,
                            maxLines = 1
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (soundEnabled || hapticsEnabled) accent else chipIdleBg.copy(alpha = 0.5f))
                            .clickable {
                                if (soundEnabled || hapticsEnabled) {
                                    firePreview(sound = soundEnabled, haptic = hapticsEnabled)
                                } else {
                                    studioToast(context, "Turn on Sound or Haptics to test")
                                }
                            }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Test Key",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (soundEnabled || hapticsEnabled) glassOnAccent(dark) else sub,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.height(if (shortScreen) 6.dp else 8.dp))
            }

            if (!shortScreen) {
                previewAndTestBar()
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp)
            ) {
                if (shortScreen) {
                    previewAndTestBar()
                }

                // 1. Key Font & Jboard Emoji
                JboardSectionHeader(title = "Typography & Emoji")
                JboardGroupedCard {
                    JboardSettingsActionRow(
                        title = "Key Font",
                        subtitle = "The lettering on the keys (built-in or custom .ttf / .otf)",
                        trailingText = fontName(fontChoice),
                        onClick = { showFontSheet = true }
                    )
                    JboardSettingsActionRow(
                        title = "Jboard Emoji",
                        subtitle = "In-keyboard color emoji font & system emoji tools",
                        trailingText = if (prefs.iosEmojiFont) "On" else "System",
                        onClick = onOpenEmojiTools,
                        showDivider = false
                    )
                }

                // 2. Typing Animation, Character Preview (Interlocked) & Animation Speed
                JboardSectionHeader(title = "Typing Motion")
                JboardGroupedCard {
                    JboardSettingsActionRow(
                        title = "Typing Animation",
                        subtitle = "What a key does when you tap it",
                        trailingText = FEEL_ANIMATION_OPTIONS.firstOrNull { it.first == animationChoice }?.second ?: "Classic (Letter Preview)",
                        onClick = {
                            dialogs.sheet(
                                JboardActionSheetSpec(
                                    title = "Typing Animation",
                                    options = FEEL_ANIMATION_OPTIONS.map { it.second },
                                    selectedIndex = FEEL_ANIMATION_OPTIONS.indexOfFirst { it.first == animationChoice }.coerceAtLeast(0)
                                ) { which ->
                                    animationChoice = FEEL_ANIMATION_OPTIONS[which].first
                                    prefs.keyPressAnimation = animationChoice
                                }
                            )
                        }
                    )
                    val previewAllowed = isCharacterPreviewEnabledForAnimation(animationChoice)
                    JboardSettingsToggleRow(
                        title = "Character Preview",
                        subtitle = characterPreviewSubtitle(animationChoice),
                        checked = keyPopups && previewAllowed,
                        enabled = previewAllowed,
                        onCheckedChange = {
                            keyPopups = it
                            prefs.keyPopupsEnabled = it
                        }
                    )
                    JboardSettingsActionRow(
                        title = "Animation Speed",
                        subtitle = "How fast keys, popups and menus animate",
                        trailingText = FEEL_ANIMATION_SPEEDS.firstOrNull { it.first == speedChoice }?.second ?: "Normal (Jboard)",
                        onClick = {
                            dialogs.sheet(
                                JboardActionSheetSpec(
                                    title = "Animation Speed",
                                    options = FEEL_ANIMATION_SPEEDS.map { it.second },
                                    selectedIndex = FEEL_ANIMATION_SPEEDS.indexOfFirst { it.first == speedChoice }.coerceAtLeast(0)
                                ) { which ->
                                    speedChoice = FEEL_ANIMATION_SPEEDS[which].first
                                    prefs.animationSpeed = speedChoice
                                    PreviewTick.bump()
                                }
                            )
                        },
                        showDivider = false
                    )
                }

                // 3. Keystroke Sounds (toggle + volume + 5 sound packs with preview)
                JboardSectionHeader(title = "Keystroke Sounds")
                JboardGroupedCard {
                    JboardSettingsToggleRow(
                        title = "Keystroke Sounds",
                        subtitle = "Low-latency tactile key clicks",
                        checked = soundEnabled,
                        onCheckedChange = {
                            soundEnabled = it
                            prefs.soundEnabled = it
                            if (it) firePreview(sound = true, haptic = false)
                        },
                        showDivider = soundEnabled
                    )
                    if (soundEnabled) {
                        JboardSettingsSliderRow(
                            title = "Sound Volume",
                            value = soundVolume.toFloat(),
                            valueRange = 10f..100f,
                            onValueChange = {
                                soundVolume = it.toInt()
                                prefs.soundVolume = soundVolume
                            },
                            valueDisplay = "$soundVolume%"
                        )
                        JboardSettingsActionRow(
                            title = "Sound Pack",
                            trailingText = FEEL_SOUND_PACKS.firstOrNull { it.first == soundPackChoice }?.second ?: "Jboard",
                            onClick = {
                                dialogs.sheet(
                                    JboardActionSheetSpec(
                                        title = "Sound Pack",
                                        options = FEEL_SOUND_PACKS.map { it.second },
                                        selectedIndex = FEEL_SOUND_PACKS.indexOfFirst { it.first == soundPackChoice }.coerceAtLeast(0)
                                    ) { which ->
                                        soundPackChoice = FEEL_SOUND_PACKS[which].first
                                        prefs.soundPack = soundPackChoice
                                        firePreview(sound = true, haptic = false)
                                    }
                                )
                            },
                            showDivider = false
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for ((id, label) in FEEL_SOUND_PACKS) {
                                val selected = soundPackChoice == id
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) accent else chipIdleBg)
                                        .clickable {
                                            soundPackChoice = id
                                            prefs.soundPack = id
                                            firePreview(sound = true, haptic = false)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (selected) glassOnAccent(dark) else text,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Haptic Feedback (toggle + intensity + 6 patterns + custom ms with preview)
                JboardSectionHeader(title = "Haptic Feedback")
                JboardGroupedCard {
                    JboardSettingsToggleRow(
                        title = "Haptic Feedback",
                        subtitle = "Crisp micro-click haptic feedback replication",
                        checked = hapticsEnabled,
                        onCheckedChange = {
                            hapticsEnabled = it
                            prefs.hapticsEnabled = it
                            if (it) firePreview(sound = false, haptic = true)
                        },
                        showDivider = hapticsEnabled
                    )
                    if (hapticsEnabled) {
                        JboardSettingsSliderRow(
                            title = "Haptic Intensity",
                            value = hapticsIntensity.toFloat(),
                            valueRange = 10f..100f,
                            onValueChange = {
                                hapticsIntensity = it.toInt()
                                prefs.hapticsIntensity = hapticsIntensity
                            },
                            valueDisplay = "$hapticsIntensity%"
                        )
                        JboardSettingsActionRow(
                            title = "Vibration Pattern",
                            trailingText = FEEL_HAPTIC_PATTERNS.firstOrNull { it.first == hapticPatternChoice }?.second ?: "Jboard Tick",
                            onClick = {
                                dialogs.sheet(
                                    JboardActionSheetSpec(
                                        title = "Vibration Pattern",
                                        options = FEEL_HAPTIC_PATTERNS.map { it.second },
                                        selectedIndex = FEEL_HAPTIC_PATTERNS.indexOfFirst { it.first == hapticPatternChoice }.coerceAtLeast(0)
                                    ) { which ->
                                        hapticPatternChoice = FEEL_HAPTIC_PATTERNS[which].first
                                        prefs.hapticPattern = hapticPatternChoice
                                        firePreview(sound = false, haptic = true)
                                    }
                                )
                            },
                            showDivider = false
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(start = 16.dp, end = 16.dp, bottom = if (hapticPatternChoice == "custom") 4.dp else 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for ((id, label) in FEEL_HAPTIC_PATTERNS) {
                                val selected = hapticPatternChoice == id
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) accent else chipIdleBg)
                                        .clickable {
                                            hapticPatternChoice = id
                                            prefs.hapticPattern = id
                                            firePreview(sound = false, haptic = true)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (selected) glassOnAccent(dark) else text,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (hapticPatternChoice == "custom") {
                            JboardSettingsSliderRow(
                                title = "Pulse Length",
                                value = hapticCustomMs.toFloat(),
                                valueRange = 4f..60f,
                                onValueChange = {
                                    hapticCustomMs = it.toInt()
                                    prefs.hapticCustomMs = hapticCustomMs
                                    firePreview(sound = false, haptic = true)
                                },
                                valueDisplay = "$hapticCustomMs ms",
                                showDivider = false
                            )
                        }
                    }
                }
            }
        }

        if (showFontSheet) {
            BackHandler { showFontSheet = false }
            val opts = remember(fontListTick) { fontOptions() }
            KeyFontSheet(
                fonts = opts,
                selected = fontChoice.takeIf { c -> opts.any { it.id == c } } ?: "system",
                onPick = { f ->
                    fontChoice = f.id
                    prefs.keyFont = f.id
                    PreviewTick.bump()
                },
                onDelete = { f ->
                    dialogs.alert(
                        IOSAlertSpec(
                            title = tr("Delete {0}?").replace("{0}", f.name),
                            message = if (f.id == fontChoice) "The keys go back to the Default font." else null,
                            confirmText = "Delete",
                            dismissText = "Cancel",
                            destructive = true
                        ) {
                            CustomFonts.list(context).firstOrNull { it.id == f.id }?.let {
                                CustomFonts.delete(context, it)
                            }
                            if (fontChoice == f.id) {
                                fontChoice = "system"
                                prefs.keyFont = "system"
                                PreviewTick.bump()
                            }
                            fontListTick++
                        }
                    )
                },
                onImport = {
                    fontLauncher.launch(
                        arrayOf(
                            "font/ttf",
                            "font/otf",
                            "font/sfnt",
                            "application/x-font-ttf",
                            "application/x-font-otf",
                            "application/font-sfnt",
                            "application/vnd.ms-opentype",
                            "application/octet-stream"
                        )
                    )
                },
                onDone = { showFontSheet = false }
            )
        }
    }
}
