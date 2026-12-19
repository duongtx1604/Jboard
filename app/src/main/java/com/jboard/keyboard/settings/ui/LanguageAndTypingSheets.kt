package com.jboard.keyboard.settings.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jboard.keyboard.emoji.DeviceDetector
import com.jboard.keyboard.emoji.EmojiStickerHelper
import com.jboard.keyboard.emoji.EmojiTextView
import com.jboard.keyboard.emoji.ZFontAutomator
import com.jboard.keyboard.i18n.tr
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.Packs

// ------------------------------------------------------------------ Interlock helpers

internal fun shouldShowVniNumberRowBanner(
    viInputMethod: String,
    showNumberRow: Boolean,
    longPressNumbers: Boolean
): Boolean = viInputMethod == KeyboardPreferences.VI_INPUT_VNI && !showNumberRow && !longPressNumbers

internal fun enableNumberRowForVni(prefs: KeyboardPreferences) {
    prefs.showNumberRow = true
    PreviewTick.bump()
}

internal fun vietnameseToneStyleSubtitle(modernIosTone: Boolean): String =
    if (modernIosTone) {
        "Modern Jboard placement (applies to both Telex & VNI): hoà, khoẻ, thuỷ"
    } else {
        "Classic placement (applies to both Telex & VNI): hòa, khỏe, thủy"
    }

internal const val BILINGUAL_EN_VI_SUBTITLE: String =
    "Type English and Vietnamese together without switching (unlike Latin Multilingual Typing, keeps Telex/VNI active while fixing EN typos)"

internal fun isCheonjiinLayout(koLayoutStyle: String): Boolean =
    koLayoutStyle == KeyboardPreferences.KO_LAYOUT_CHEONJIIN

internal fun isKoreanTenseShortcutsEnabled(koLayoutStyle: String): Boolean =
    !isCheonjiinLayout(koLayoutStyle)

internal fun koreanLongPressTenseSubtitle(koLayoutStyle: String): String =
    if (isCheonjiinLayout(koLayoutStyle)) {
        "Disabled in Cheonjiin — 3×4 multi-tap cycles to tense consonants automatically"
    } else {
        "Hold ㅂ ㅈ ㄷ ㄱ ㅅ ㅐ ㅔ to type ㅃ ㅉ ㄸ ㄲ ㅆ ㅒ ㅖ"
    }

internal fun koreanDoubleTapTenseSubtitle(koLayoutStyle: String): String =
    if (isCheonjiinLayout(koLayoutStyle)) {
        "Disabled in Cheonjiin — 3×4 multi-tap cycles consonants automatically"
    } else {
        "Tap ㅂ ㅈ ㄷ ㄱ ㅅ twice quickly to type ㅃ ㅉ ㄸ ㄲ ㅆ"
    }

internal const val CHEONJIIN_INFO_BANNER_TEXT: String =
    "Cheonjiin uses a compact 3×4 multi-tap keypad that cycles consonants and tense forms on repeated taps. In Cheonjiin mode, 2-Beolsik tense shortcuts, Dedicated Number Row, Glide Typing, and Split Keyboard are ignored."

internal fun isDragSelectedTextEnabled(
    spacebarTrackpadEnabled: Boolean,
    spaceSwipeAction: String
): Boolean = spacebarTrackpadEnabled || spaceSwipeAction == KeyboardPreferences.SPACE_SWIPE_CURSOR

internal fun dragSelectedTextSubtitle(
    spacebarTrackpadEnabled: Boolean,
    spaceSwipeAction: String
): String = if (isDragSelectedTextEnabled(spacebarTrackpadEnabled, spaceSwipeAction)) {
    "With text selected, hold or slide the spacebar to move it (no copy or cut). Rest a second finger to select"
} else {
    "Disabled: turn on Spacebar Cursor Trackpad or set Spacebar Swipe Action to Move Cursor"
}

internal fun isSwipeUndoRedoEnabled(showTopBar: Boolean): Boolean = showTopBar

internal fun swipeUndoRedoSubtitle(showTopBar: Boolean): String =
    if (showTopBar) {
        "Swipe left across the top bar to undo, right to redo"
    } else {
        "Disabled: turn on Show Top Bar in Top Bar Studio to swipe the top bar for Undo and Redo"
    }

internal fun shouldShowSpaceSwipeSingleLanguageWarning(
    spaceSwipeAction: String,
    enabledLanguageCount: Int
): Boolean = spaceSwipeAction == KeyboardPreferences.SPACE_SWIPE_LANGUAGE && enabledLanguageCount <= 1

internal fun spaceSwipeActionSubtitle(
    spaceSwipeAction: String,
    enabledLanguageCount: Int
): String = when (spaceSwipeAction) {
    KeyboardPreferences.SPACE_SWIPE_LANGUAGE ->
        if (enabledLanguageCount <= 1) {
            "Swipe spacebar left/right to switch languages (add 2+ keyboards first). Hold spacebar still opens trackpad."
        } else {
            "Swipe spacebar left/right to switch between your $enabledLanguageCount languages. Hold spacebar still opens trackpad."
        }
    KeyboardPreferences.SPACE_SWIPE_CURSOR ->
        "Slide along the spacebar to move the cursor immediately, without holding first."
    else ->
        "Horizontal spacebar swipe is off. Hold spacebar still opens cursor trackpad when enabled."
}

// ------------------------------------------------------------------ Shared sub-sheet shell

@Composable
private fun SubSheetScaffold(
    title: String,
    testTag: String,
    onDone: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val text = if (dark) IOSDarkText else IOSLightText
    val accent = glassAccent(dark)

    BackHandler { onDone() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .systemBarsPadding()
            .keepTapsInside()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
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
                modifier = Modifier
                    .testTag("${testTag}_done")
                    .clickable { onDone() }
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            content = content
        )
    }
}

@Composable
private fun SubSheetWarningCard(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    actionTag: String? = null,
    onAction: (() -> Unit)? = null
) {
    val dark = isSystemInDarkTheme()
    val text = if (dark) IOSDarkText else IOSLightText
    val bg = if (dark) Color(0x2EFF9F0A) else Color(0x1FFF9500)
    val stroke = if (dark) Color(0x66FF9F0A) else Color(0x55FF9500)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(0.7.dp, stroke, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(
            text = message,
            fontSize = 13.sp,
            color = text
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(8.dp))
            GlassCapsuleButton(
                text = actionLabel,
                prominent = true,
                modifier = if (actionTag != null) Modifier.testTag(actionTag) else Modifier,
                onClick = onAction
            )
        }
    }
}

@Composable
private fun SubSheetInfoCard(
    message: String,
    modifier: Modifier = Modifier
) {
    val dark = isSystemInDarkTheme()
    val text = if (dark) IOSDarkText else IOSLightText
    val bg = if (dark) Color(0x280A84FF) else Color(0x1A007AFF)
    val stroke = if (dark) Color(0x550A84FF) else Color(0x44007AFF)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(0.7.dp, stroke, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(
            text = message,
            fontSize = 13.sp,
            color = text
        )
    }
}

// ------------------------------------------------------------------ 1. Vietnamese Settings Sheet

/**
 * Full-screen Vietnamese Settings sub-sheet:
 * - Vietnamese Input Method (Telex / VNI) with VNI Number Row interlock banner + 1-tap enable
 * - Vietnamese Tone Style (Modern Jboard) clarifying it applies to both Telex & VNI
 * - Bilingual EN + VI clarifying difference vs Latin Multilingual Typing
 */
@Composable
fun VietnameseSettingsSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onDone: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val sep = (if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.55f)

    var viInputMethod by remember { mutableStateOf(prefs.viInputMethod) }
    var showNumberRow by remember { mutableStateOf(prefs.showNumberRow) }
    var longPressNumbers by remember { mutableStateOf(prefs.longPressNumbers) }
    var viModernIosTone by remember { mutableStateOf(prefs.viModernIosTone) }
    var bilingualEnVi by remember { mutableStateOf(prefs.bilingualEnViEnabled) }

    val methods = remember {
        listOf(
            KeyboardPreferences.VI_INPUT_TELEX to "Telex",
            KeyboardPreferences.VI_INPUT_VNI to "VNI"
        )
    }

    SubSheetScaffold(
        title = "Vietnamese",
        testTag = "vietnamese_settings_sheet",
        onDone = onDone
    ) {
        JboardSectionHeader(title = "Vietnamese")
        JboardGroupedCard {
            JboardSettingsActionRow(
                title = "Vietnamese Input Method",
                subtitle = if (viInputMethod == KeyboardPreferences.VI_INPUT_VNI) {
                    "VNI uses number keys 1–9 for Vietnamese accents and diacritics"
                } else {
                    "Telex uses letter combinations (aw, aa, s, f, r, x, j) for Vietnamese accents"
                },
                trailingText = if (viInputMethod == KeyboardPreferences.VI_INPUT_VNI) "VNI" else "Telex",
                onClick = {
                    dialogs.sheet(
                        JboardActionSheetSpec(
                            title = "Vietnamese Input Method",
                            options = methods.map { it.second },
                            selectedIndex = methods.indexOfFirst { it.first == viInputMethod }.coerceAtLeast(0)
                        ) { which ->
                            viInputMethod = methods[which].first
                            prefs.viInputMethod = viInputMethod
                            showNumberRow = prefs.showNumberRow
                            longPressNumbers = prefs.longPressNumbers
                        }
                    )
                }
            )
            if (shouldShowVniNumberRowBanner(viInputMethod, showNumberRow, longPressNumbers)) {
                SubSheetWarningCard(
                    message = "VNI uses digits 1–9 to place tones and accents, but both Dedicated Number Row and Long-Press for Numbers are currently off. Turn on Number Row for fast 1-tap VNI typing.",
                    modifier = Modifier.testTag("vni_number_row_banner"),
                    actionLabel = "Turn on Number Row (1–0)",
                    actionTag = "vni_enable_number_row_btn",
                    onAction = {
                        enableNumberRowForVni(prefs)
                        showNumberRow = true
                    }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 16.dp),
                    thickness = 0.5.dp,
                    color = sep
                )
            }
            JboardSettingsToggleRow(
                title = "Vietnamese Tone Style (Modern Jboard)",
                subtitle = vietnameseToneStyleSubtitle(viModernIosTone),
                checked = viModernIosTone,
                onCheckedChange = {
                    viModernIosTone = it
                    prefs.viModernIosTone = it
                }
            )
            JboardSettingsToggleRow(
                title = "Bilingual EN + VI",
                subtitle = BILINGUAL_EN_VI_SUBTITLE,
                checked = bilingualEnVi,
                onCheckedChange = {
                    bilingualEnVi = it
                    prefs.bilingualEnViEnabled = it
                },
                showDivider = false
            )
        }
    }
}

// ------------------------------------------------------------------ 2. Korean Settings Sheet

/**
 * Full-screen Korean Settings sub-sheet:
 * - Korean Layout (2-Beolsik / Cheonjiin)
 * - Korean Hanja Suggestions
 * - Full Cheonjiin interlock: dims/disables BOTH Long-Press and Double-Tap for Tense Consonants
 *   and displays a clear info banner explaining 3×4 multi-tap cycling (ignoring Number Row, Glide, Split)
 */
@Composable
fun KoreanSettingsSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onDone: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val sep = (if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.55f)

    var koLayoutStyle by remember { mutableStateOf(prefs.koLayoutStyle) }
    var koHanjaSuggestions by remember { mutableStateOf(prefs.koHanjaSuggestions) }
    var koreanLongPressTense by remember { mutableStateOf(prefs.koreanLongPressTense) }
    var koDoubleTapTense by remember { mutableStateOf(prefs.koDoubleTapTense) }

    val layouts = remember {
        listOf(
            KeyboardPreferences.KO_LAYOUT_2BEOLSIK to "2-Beolsik",
            KeyboardPreferences.KO_LAYOUT_CHEONJIIN to "Cheonjiin"
        )
    }
    val isCheonjiin = isCheonjiinLayout(koLayoutStyle)
    val tenseEnabled = isKoreanTenseShortcutsEnabled(koLayoutStyle)

    SubSheetScaffold(
        title = "Korean",
        testTag = "korean_settings_sheet",
        onDone = onDone
    ) {
        JboardSectionHeader(title = "Korean")
        JboardGroupedCard {
            JboardSettingsActionRow(
                title = "Korean Layout",
                subtitle = "Choose standard 2-Beolsik or compact 3×4 Cheonjiin",
                trailingText = if (isCheonjiin) "Cheonjiin" else "2-Beolsik",
                onClick = {
                    dialogs.sheet(
                        JboardActionSheetSpec(
                            title = "Korean Layout",
                            options = layouts.map { it.second },
                            selectedIndex = layouts.indexOfFirst { it.first == koLayoutStyle }.coerceAtLeast(0)
                        ) { which ->
                            koLayoutStyle = layouts[which].first
                            prefs.koLayoutStyle = koLayoutStyle
                            PreviewTick.bump()
                        }
                    )
                }
            )
            if (isCheonjiin) {
                SubSheetInfoCard(
                    message = CHEONJIIN_INFO_BANNER_TEXT,
                    modifier = Modifier.testTag("cheonjiin_info_banner")
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 16.dp),
                    thickness = 0.5.dp,
                    color = sep
                )
            }
            JboardSettingsToggleRow(
                title = "Korean Hanja Suggestions",
                subtitle = "Suggest Hanja characters (漢字) for Korean words in the suggestion strip",
                checked = koHanjaSuggestions,
                onCheckedChange = {
                    koHanjaSuggestions = it
                    prefs.koHanjaSuggestions = it
                }
            )
            JboardSettingsToggleRow(
                title = "Long-Press for Tense Consonants",
                subtitle = koreanLongPressTenseSubtitle(koLayoutStyle),
                checked = koreanLongPressTense,
                enabled = tenseEnabled,
                onCheckedChange = {
                    koreanLongPressTense = it
                    prefs.koreanLongPressTense = it
                }
            )
            JboardSettingsToggleRow(
                title = "Double-Tap for Tense Consonants",
                subtitle = koreanDoubleTapTenseSubtitle(koLayoutStyle),
                checked = koDoubleTapTense,
                enabled = tenseEnabled,
                onCheckedChange = {
                    koDoubleTapTense = it
                    prefs.koDoubleTapTense = it
                },
                showDivider = false
            )
        }
    }
}

// ------------------------------------------------------------------ 3. Gestures Sheet

/**
 * Full-screen Gestures sub-sheet with full interlocks:
 * - Glide / Gesture Typing + conditional Show Swipe Trail (noting not used in Cheonjiin)
 * - Spacebar Swipe Action (Switch Language [with warning if <=1 language] / Move Cursor / Off)
 * - Spacebar Cursor Trackpad
 * - Drag Selected Text (disabled with explanation when !spacebarTrackpadEnabled && spaceSwipeAction != "cursor")
 * - Swipe Top Bar to Undo and Redo (disabled with explanation when !prefs.showTopBar)
 * - Swipe Left on ⌫ to Delete Words
 */
@Composable
fun GesturesSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onDone: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val sep = (if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.55f)

    var gestureTyping by remember { mutableStateOf(prefs.gestureTypingEnabled) }
    var showGlideTrail by remember { mutableStateOf(prefs.showGlideTrail) }
    var spaceSwipeAction by remember { mutableStateOf(prefs.spaceSwipeAction) }
    var spacebarTrackpad by remember { mutableStateOf(prefs.spacebarTrackpadEnabled) }
    var dragSelectedText by remember { mutableStateOf(prefs.dragSelectedText) }
    var swipeUndoRedo by remember { mutableStateOf(prefs.swipeUndoRedo) }
    var swipeToDeleteWords by remember { mutableStateOf(prefs.swipeToDeleteWords) }

    val enabledLanguageCount = prefs.enabledLanguages.size
    val showTopBar = prefs.showTopBar

    val spaceSwipeModes = remember {
        listOf(
            KeyboardPreferences.SPACE_SWIPE_LANGUAGE to "Switch Language",
            KeyboardPreferences.SPACE_SWIPE_CURSOR to "Move Cursor",
            KeyboardPreferences.SPACE_SWIPE_OFF to "Off"
        )
    }

    val dragEnabled = isDragSelectedTextEnabled(spacebarTrackpad, spaceSwipeAction)
    val undoEnabled = isSwipeUndoRedoEnabled(showTopBar)

    SubSheetScaffold(
        title = "Gestures",
        testTag = "gestures_sheet",
        onDone = onDone
    ) {
        JboardSectionHeader(title = "Glide Typing")
        JboardGroupedCard {
            JboardSettingsToggleRow(
                title = "Glide / Gesture Typing",
                subtitle = "Continuous swipe gestures across letters (not used in Cheonjiin 3×4 layout)",
                checked = gestureTyping,
                onCheckedChange = {
                    gestureTyping = it
                    prefs.gestureTypingEnabled = it
                },
                showDivider = gestureTyping
            )
            if (gestureTyping) {
                JboardSettingsToggleRow(
                    title = "Show Swipe Trail",
                    subtitle = "Draw a line behind your finger while gliding (not used in Cheonjiin)",
                    checked = showGlideTrail,
                    onCheckedChange = {
                        showGlideTrail = it
                        prefs.showGlideTrail = it
                    },
                    showDivider = false
                )
            }
        }

        JboardSectionHeader(title = "Spacebar & Cursor")
        JboardGroupedCard {
            JboardSettingsActionRow(
                title = "Spacebar Swipe Action",
                subtitle = spaceSwipeActionSubtitle(spaceSwipeAction, enabledLanguageCount),
                trailingText = spaceSwipeModes.firstOrNull { it.first == spaceSwipeAction }?.second ?: "Move Cursor",
                onClick = {
                    dialogs.sheet(
                        JboardActionSheetSpec(
                            title = "Spacebar Swipe Action",
                            options = spaceSwipeModes.map { it.second },
                            selectedIndex = spaceSwipeModes.indexOfFirst { it.first == spaceSwipeAction }.coerceAtLeast(0)
                        ) { which ->
                            spaceSwipeAction = spaceSwipeModes[which].first
                            prefs.spaceSwipeAction = spaceSwipeAction
                        }
                    )
                }
            )
            if (shouldShowSpaceSwipeSingleLanguageWarning(spaceSwipeAction, enabledLanguageCount)) {
                SubSheetWarningCard(
                    message = "Spacebar Swipe is set to Switch Language, but only 1 keyboard language is enabled. Add a 2nd keyboard in Keyboards to switch languages by swiping.",
                    modifier = Modifier.testTag("space_swipe_single_lang_warning")
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 16.dp),
                    thickness = 0.5.dp,
                    color = sep
                )
            }
            JboardSettingsToggleRow(
                title = "Spacebar Cursor Trackpad",
                subtitle = "Hold spacebar and drag to smoothly move cursor",
                checked = spacebarTrackpad,
                onCheckedChange = {
                    spacebarTrackpad = it
                    prefs.spacebarTrackpadEnabled = it
                }
            )
            JboardSettingsToggleRow(
                title = "Drag Selected Text",
                subtitle = dragSelectedTextSubtitle(spacebarTrackpad, spaceSwipeAction),
                checked = dragSelectedText,
                enabled = dragEnabled,
                onCheckedChange = {
                    dragSelectedText = it
                    prefs.dragSelectedText = it
                },
                showDivider = false
            )
        }

        JboardSectionHeader(title = "Editing Gestures")
        JboardGroupedCard {
            JboardSettingsToggleRow(
                title = "Swipe Top Bar to Undo and Redo",
                subtitle = swipeUndoRedoSubtitle(showTopBar),
                checked = swipeUndoRedo,
                enabled = undoEnabled,
                onCheckedChange = {
                    swipeUndoRedo = it
                    prefs.swipeUndoRedo = it
                }
            )
            JboardSettingsToggleRow(
                title = "Swipe Left on ⌫ to Delete Words",
                subtitle = "Drag left from delete to select whole words, let go to delete them",
                checked = swipeToDeleteWords,
                onCheckedChange = {
                    swipeToDeleteWords = it
                    prefs.swipeToDeleteWords = it
                },
                showDivider = false
            )
        }
    }
}

// ------------------------------------------------------------------ 4. Touch Accuracy Sheet

/**
 * Full-screen Touch Accuracy sub-sheet:
 * - Dynamic Hit-Target Resizing
 * - Adaptive Touch Offset
 * - Reset Learned Touch Offsets (with destructive confirm alert)
 */
@Composable
fun TouchAccuracySheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    var dynamicHitTarget by remember { mutableStateOf(prefs.dynamicHitTarget) }
    var adaptiveOffset by remember { mutableStateOf(prefs.adaptiveTouchOffset) }

    SubSheetScaffold(
        title = "Touch Accuracy",
        testTag = "touch_accuracy_sheet",
        onDone = onDone
    ) {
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
                                Toast.makeText(context, tr("Learned touch offsets reset"), Toast.LENGTH_SHORT).show()
                            }
                        )
                    )
                }
            )
        }
    }
}

// ------------------------------------------------------------------ 5. Emoji Tools Sheet

/**
 * Full-screen Emoji Tools sub-sheet preserving 100% of existing emoji font functionality:
 * - Jboard Emoji in Keyboard (`iosEmojiFont`) with on-demand font pack download
 * - zFont 3 Auto-Apply & OEM Guide on non-Nothing Android devices
 * - Export Jboard Emoji Font to Downloads
 * - Nothing OS 3-step rootless guide on Nothing Phone
 */
@Composable
fun EmojiToolsSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    var iosEmojiOn by remember { mutableStateOf(prefs.iosEmojiFont) }
    var emojiFontHere by remember { mutableStateOf(Packs.isAvailable(context, Packs.EMOJI_FONT)) }
    var emojiFontBusy by remember { mutableStateOf(Packs.isDownloading(Packs.EMOJI_FONT)) }

    val isNothing = DeviceDetector.isNothingPhone()
    val brandDisplay = DeviceDetector.getBrandDisplayName()
    val shortBrand = DeviceDetector.getShortBrandName()

    fun downloadEmojiFont(then: () -> Unit) {
        emojiFontBusy = true
        Packs.download(context, Packs.EMOJI_FONT) { ok ->
            emojiFontBusy = false
            emojiFontHere = ok
            EmojiTextView.reset()
            if (ok) {
                then()
            } else {
                Toast.makeText(
                    context,
                    tr("Download failed. Check your connection and try again."),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun runIosEmojiApply() {
        when (ZFontAutomator.apply(context)) {
            ZFontAutomator.ApplyResult.NEEDS_FONT -> dialogs.alert(
                IOSAlertSpec(
                    title = "Download Jboard Emoji?",
                    message = "The Jboard emoji font ({0} MB) is downloaded once, then zFont 3 can apply it."
                        .replace("{0}", Packs.sizeMb(context, Packs.EMOJI_FONT).toString()),
                    confirmText = "Download",
                    dismissText = "Cancel",
                    onConfirm = { downloadEmojiFont { runIosEmojiApply() } }
                )
            )
            ZFontAutomator.ApplyResult.ALREADY_IOS -> dialogs.alert(
                IOSAlertSpec(
                    title = "Already Jboard Emoji",
                    message = "Your phone already shows Jboard emoji, so nothing was changed.",
                    confirmText = "OK"
                )
            )
            ZFontAutomator.ApplyResult.NEEDS_ZFONT -> dialogs.alert(
                IOSAlertSpec(
                    title = "Get zFont 3",
                    message = "zFont 3 (free on Google Play) applies the Jboard emoji to every app, without root, on Samsung, Xiaomi, OPPO, realme, OnePlus and vivo. Install it, then tap Auto-Apply again.",
                    confirmText = "Install zFont 3",
                    dismissText = "Cancel",
                    neutralText = "How It Works",
                    onNeutral = {
                        dialogs.alert(
                            IOSAlertSpec(
                                title = "Jboard Emoji Guide",
                                message = DeviceDetector.getOEMGuideDetails(),
                                confirmText = "Got It"
                            )
                        )
                    },
                    onConfirm = { ZFontAutomator.openPlayStore(context) }
                )
            )
            ZFontAutomator.ApplyResult.OPENED_ZFONT -> dialogs.alert(
                IOSAlertSpec(
                    title = "Finish in zFont 3",
                    message = "If zFont 3 doesn't show the Jboard emoji font by itself: open its Local tab (or the folder icon), go to Downloads and pick {0}, then tap Apply and follow its steps for your phone.\n\nzFont 3 can change emoji on Samsung, Xiaomi, OPPO, realme, OnePlus and vivo. Pixel and other stock Android phones don't allow it without root; there, the emoji inside this keyboard are still Classic style."
                        .replace("{0}", ZFontAutomator.FONT_FILE_NAME),
                    confirmText = "Got It"
                )
            )
            ZFontAutomator.ApplyResult.FAILED -> dialogs.alert(
                IOSAlertSpec(
                    title = "Couldn't Open zFont 3",
                    message = "Open zFont 3 yourself, go to its Local tab and pick {0} from Downloads."
                        .replace("{0}", ZFontAutomator.FONT_FILE_NAME),
                    confirmText = "OK"
                )
            )
        }
    }

    SubSheetScaffold(
        title = "Emoji Tools",
        testTag = "emoji_tools_sheet",
        onDone = onDone
    ) {
        JboardSectionHeader(
            title = if (isNothing) "Jboard 26.4 Emojis (Nothing Phone)" else "Jboard 26.4 Emojis ($shortBrand)"
        )
        JboardGroupedCard {
            JboardSettingsToggleRow(
                title = "Jboard Emoji in Keyboard",
                subtitle = when {
                    emojiFontBusy -> "Downloading… ({0} MB)"
                        .replace("{0}", Packs.sizeMb(context, Packs.EMOJI_FONT).toString())
                    iosEmojiOn && !emojiFontHere -> "Not downloaded yet. Tap to download ({0} MB)"
                        .replace("{0}", Packs.sizeMb(context, Packs.EMOJI_FONT).toString())
                    else -> "High-resolution color emoji in the emoji keyboard and predictions"
                },
                checked = iosEmojiOn,
                onCheckedChange = { on ->
                    iosEmojiOn = on
                    prefs.iosEmojiFont = on
                    EmojiTextView.reset()
                    if (on && !emojiFontHere) downloadEmojiFont {}
                }
            )

            if (!isNothing) {
                val isZFontInstalled = ZFontAutomator.isZFontInstalled(context)
                JboardSettingsActionRow(
                    title = "🚀 Auto-Apply Jboard Emojis on $shortBrand",
                    subtitle = if (isZFontInstalled) {
                        "Open Jboard color emoji font in zFont 3 1-tap installer"
                    } else {
                        "Install zFont 3 & auto-apply font in 1 tap"
                    },
                    onClick = { runIosEmojiApply() }
                )
                JboardSettingsActionRow(
                    title = "How 1-Tap Jboard Emoji Apply Works on $shortBrand",
                    subtitle = "Rootless system guide for $brandDisplay",
                    onClick = {
                        dialogs.alert(
                            IOSAlertSpec(
                                title = "$brandDisplay Jboard Emoji Guide",
                                message = DeviceDetector.getOEMGuideDetails(),
                                confirmText = "Got It",
                                neutralText = "Install zFont 3",
                                onNeutral = { ZFontAutomator.openPlayStore(context) }
                            )
                        )
                    }
                )
            }

            JboardSettingsActionRow(
                title = "Export Jboard Emoji Font",
                subtitle = "Saves the bundled color emoji font directly to Downloads",
                onClick = {
                    if (!emojiFontHere) {
                        runIosEmojiApply()
                        return@JboardSettingsActionRow
                    }
                    val path = EmojiStickerHelper.exportEmojiFontToDownloads(context)
                    if (path != null) {
                        dialogs.alert(
                            IOSAlertSpec(
                                title = "Font Exported Successfully",
                                message = "The color emoji font was saved to:\n\n$path\n\n${
                                    if (isNothing) {
                                        "You can now apply it using zFont 3 with Shizuku (no root needed on Nothing OS) or Magisk."
                                    } else {
                                        "You can now apply it via zFont 3 in 1 tap."
                                    }
                                }"
                            )
                        )
                    } else {
                        Toast.makeText(context, tr("Failed to export font"), Toast.LENGTH_SHORT).show()
                    }
                },
                showDivider = isNothing
            )

            if (isNothing) {
                JboardSettingsActionRow(
                    title = "How to Apply Jboard Emojis on Nothing Phone",
                    subtitle = "3-step rootless guide for Nothing OS & all apps",
                    onClick = {
                        dialogs.alert(
                            IOSAlertSpec(
                                title = "Nothing Phone Jboard Emoji Guide (No Root)",
                                message = "To get Jboard emojis inside Notes, Instagram, and all apps system-wide:\n\n1. Tap 'Export Jboard Emoji Font' above.\n\n2. Install zFont 3 and Shizuku from Google Play.\n\n3. In zFont 3, tap 'Load Custom Font', pick the exported emoji font from your Downloads folder, and tap 'Apply (Shizuku)'.\n\nAll apps across Nothing OS (Notes, Instagram, WhatsApp) will now render color emojis natively!",
                                confirmText = "Got It"
                            )
                        )
                    },
                    showDivider = false
                )
            }
        }
    }
}
