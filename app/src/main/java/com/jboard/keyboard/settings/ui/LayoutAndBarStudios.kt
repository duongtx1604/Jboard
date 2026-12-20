package com.jboard.keyboard.settings.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jboard.keyboard.i18n.tr
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.settings.KeyCustomizationActivity
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.BottomBarSlotCatalog
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.theme.AppearanceStore

// ------------------------------------------------------------------ Interlock models & helpers

internal data class TopBarSlotUiMeta(
    val index: Int,
    val shortLabel: String,
    val rowLabel: String
)

internal val TOP_BAR_SLOT_UI_META: List<TopBarSlotUiMeta> = listOf(
    TopBarSlotUiMeta(TopBarSlotCatalog.LEFT_OUTER, "Left 1", "Left 1 (Outer)"),
    TopBarSlotUiMeta(TopBarSlotCatalog.LEFT_INNER, "Left 2", "Left 2 (Inner)"),
    TopBarSlotUiMeta(TopBarSlotCatalog.RIGHT_INNER, "Right 2", "Right 2 (Inner)"),
    TopBarSlotUiMeta(TopBarSlotCatalog.RIGHT_OUTER, "Right 1", "Right 1 (Outer)")
)

internal val BOTTOM_BAR_SLOT_UI_META: List<TopBarSlotUiMeta> = listOf(
    TopBarSlotUiMeta(BottomBarSlotCatalog.LEFT, "Left", "Left Button (Globe)"),
    TopBarSlotUiMeta(BottomBarSlotCatalog.RIGHT, "Right", "Right Button (Mic)")
)

internal enum class TopBarSlotWarningKind {
    DICTATION_DISABLED,
    CLIPBOARD_DISABLED,
    SINGLE_LANGUAGE
}

internal data class TopBarSlotWarning(
    val slotIndex: Int,
    val actionId: String,
    val kind: TopBarSlotWarningKind,
    val badgeText: String,
    val message: String,
    val quickFixLabel: String
)

/**
 * Inspects the 4 configured [slots] and returns interlock warnings whenever an assigned slot
 * depends on a disabled feature (`dictation`, `clipboard`, or `language` with <= 1 keyboard).
 */
internal fun computeTopBarSlotWarnings(
    slots: List<String>,
    dictationEnabled: Boolean,
    clipboardHistoryEnabled: Boolean,
    enabledLanguageCount: Int
): List<TopBarSlotWarning> {
    val result = mutableListOf<TopBarSlotWarning>()
    for (index in 0 until TopBarSlotCatalog.SLOT_COUNT) {
        val action = TopBarSlotCatalog.normalizeAction(slots.getOrNull(index))
        val slotName = TOP_BAR_SLOT_UI_META.getOrNull(index)?.shortLabel ?: "Slot ${index + 1}"
        when (action) {
            TopBarSlotCatalog.ACTION_DICTATION -> if (!dictationEnabled) {
                result.add(
                    TopBarSlotWarning(
                        slotIndex = index,
                        actionId = action,
                        kind = TopBarSlotWarningKind.DICTATION_DISABLED,
                        badgeText = "Dictation Off",
                        message = "$slotName uses Voice Dictation, which is currently turned off.",
                        quickFixLabel = "Enable Dictation"
                    )
                )
            }
            TopBarSlotCatalog.ACTION_CLIPBOARD -> if (!clipboardHistoryEnabled) {
                result.add(
                    TopBarSlotWarning(
                        slotIndex = index,
                        actionId = action,
                        kind = TopBarSlotWarningKind.CLIPBOARD_DISABLED,
                        badgeText = "Clipboard Off",
                        message = "$slotName uses Clipboard, but Clipboard History is currently turned off.",
                        quickFixLabel = "Enable Clipboard"
                    )
                )
            }
            TopBarSlotCatalog.ACTION_LANGUAGE -> if (enabledLanguageCount <= 1) {
                result.add(
                    TopBarSlotWarning(
                        slotIndex = index,
                        actionId = action,
                        kind = TopBarSlotWarningKind.SINGLE_LANGUAGE,
                        badgeText = "1 Keyboard",
                        message = "$slotName switches languages, but only 1 keyboard language is enabled.",
                        quickFixLabel = "Add 2nd Language"
                    )
                )
            }
        }
    }
    return result
}

/** Applies the 1-tap quick-enable action for a [TopBarSlotWarningKind]. */
internal fun quickEnableTopBarSlotRequirement(
    prefs: KeyboardPreferences,
    kind: TopBarSlotWarningKind
) {
    when (kind) {
        TopBarSlotWarningKind.DICTATION_DISABLED -> {
            prefs.dictationEnabled = true
        }
        TopBarSlotWarningKind.CLIPBOARD_DISABLED -> {
            prefs.clipboardHistoryEnabled = true
        }
        TopBarSlotWarningKind.SINGLE_LANGUAGE -> {
            val current = prefs.enabledLanguages
            if (current.size <= 1) {
                val extra = KeyboardPreferences.DEFAULT_ENABLED_LANGUAGES.firstOrNull { it !in current }
                    ?: LanguageLayout.entries.firstOrNull { it !in current }
                if (extra != null) {
                    prefs.enabledLanguages = current + extra
                }
            }
        }
    }
}

internal fun topBarPredictiveSubtitle(showTopBar: Boolean): String =
    if (showTopBar) {
        "Show 3-column word predictions in the center of the top bar"
    } else {
        "Turn on Show Top Bar above to display word predictions"
    }

// ---- Bottom Bar & Menus interlock helpers

internal fun isEmojiKeyInKeyboardEnabled(keysBelow: Boolean): Boolean = keysBelow

internal fun isToolsKeyEnabled(keysBelow: Boolean): Boolean = !keysBelow

internal fun effectiveEmojiKeyInKeyboardChecked(
    keysBelow: Boolean,
    emojiKeyInRow: Boolean,
    toolsKey: Boolean
): Boolean = if (keysBelow) emojiKeyInRow else !toolsKey

internal fun effectiveToolsKeyChecked(
    keysBelow: Boolean,
    toolsKey: Boolean
): Boolean = !keysBelow && toolsKey

internal fun emojiKeyInKeyboardSubtitle(
    keysBelow: Boolean,
    emojiKeyInRow: Boolean,
    toolsKey: Boolean,
    languageCount: Int
): String = when {
    !keysBelow && toolsKey ->
        "Emoji and Globe are grouped inside the ⋮ Tools key while Keys Below the Keyboard is off"
    !keysBelow ->
        "Already placed in the bottom key row while Keys Below the Keyboard is off"
    emojiKeyInRow && languageCount > 1 ->
        "Emoji sits next to 123 in the keyboard; Globe stays below the keys to switch your $languageCount languages"
    emojiKeyInRow ->
        "Emoji sits next to 123 in the keyboard; Globe stays below the keys (add 2+ languages to switch on tap)"
    languageCount > 1 ->
        "Globe sits below the keys for your $languageCount languages; turn on to keep Emoji next to 123"
    else ->
        "Move Emoji next to 123 in the bottom row instead of below the keys"
}

internal fun toolsKeySubtitle(keysBelow: Boolean, toolsKey: Boolean): String = when {
    keysBelow ->
        "Turn off Keys Below the Keyboard to replace bottom-row Globe/Emoji with one ⋮ Tools key"
    toolsKey ->
        "One ⋮ key replaces Globe and Emoji in the bottom row and opens your quick tools strip"
    else ->
        "Replace bottom-row Globe/Emoji keys with a single ⋮ key that opens quick tools"
}

// ---- Keys & Content interlock & preset helpers

internal val POPUP_ORDER_OPTIONS: List<Pair<String, String>> = listOf(
    "hint" to "Hint First",
    "accents" to "Accents First",
    "mine" to "Yours First"
)

internal fun linkAndEmailKeysSubtitle(
    webKeys: Boolean,
    showCommaKey: Boolean,
    showPeriodKey: Boolean
): String = when {
    webKeys && (showCommaKey || showPeriodKey) ->
        "Overrides Comma (,) and Period (.) near the space bar in URL (/ .) and email (@ .) fields. Hold . for .com, .org, .net…"
    webKeys ->
        "Shows / and . in URL fields and @ and . in email fields (overrides Comma/Period near space bar there). Hold . for .com, .org, .net…"
    else ->
        "Off: keeps your standard Comma (,) and Period (.) keys in URL and email fields"
}

internal fun longPressNumbersSubtitle(
    showNumberRow: Boolean,
    longPressNumbers: Boolean
): String = when {
    showNumberRow && longPressNumbers ->
        "Dedicated Number Row is already on above QWERTY — long-press numbers on q–p are optional while it is visible"
    showNumberRow ->
        "Dedicated Number Row is already shown above QWERTY; turn on only if you also want numbers on holding q–p"
    else ->
        "Hold top-row letters (q–p) for numbers 1–0, with small corner hints"
}

internal fun applyNumbersAndSymbolsPreset(prefs: KeyboardPreferences) {
    prefs.longPressNumbers = true
    prefs.symbolHints = true
    prefs.longPressDelayMs = 200
}

private fun barStudioToast(context: android.content.Context, text: String) =
    Toast.makeText(context, tr(text), Toast.LENGTH_SHORT).show()

@Composable
private fun StudioWarningCard(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    actionTag: String? = null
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
        Spacer(Modifier.height(8.dp))
        GlassCapsuleButton(
            text = actionLabel,
            prominent = true,
            modifier = if (actionTag != null) Modifier.testTag(actionTag) else Modifier,
            onClick = onAction
        )
    }
}

// ------------------------------------------------------------------ 1. Top Bar Studio

/**
 * Full-screen Top Bar Studio with a pinned live [TopBarKeyboardPreview]:
 * - `Show Top Bar` master interlock (dims Predictive Text & 4 Corner Slots when OFF, explains
 *   temporary reveal for Accent Bar / Quick Paste + button to adjust Top Padding in Size Studio)
 * - `Predictive Text` (ONLY place in Settings)
 * - Visual 4-Corner Slot Editor (`[ Left 1 ] [ Left 2 ] ··· [ Right 2 ] [ Right 1 ]` + 4 rows
 *   opening [TopBarSlotPickerSheet] with all 18 actions and auto-swap on duplicate)
 * - Interlock warning badges + 1-tap quick-enable for `dictation`, `clipboard`, and `language`
 * - `Toolbar Tools (⋮)` opening [ToolbarToolsSheet]
 */
@Composable
fun TopBarStudioSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onOpenSizeStudio: () -> Unit = {},
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val accent = glassAccent(dark)
    val sep = (if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.55f)

    var showTopBar by remember { mutableStateOf(prefs.showTopBar) }
    var predictiveText by remember { mutableStateOf(prefs.predictiveTextEnabled) }
    var slots by remember { mutableStateOf(prefs.topBarSlots) }
    var dictationEnabled by remember { mutableStateOf(prefs.dictationEnabled) }
    var clipboardHistoryEnabled by remember { mutableStateOf(prefs.clipboardHistoryEnabled) }
    var enabledLanguageCount by remember { mutableIntStateOf(prefs.enabledLanguages.size) }
    var toolbarTools by remember { mutableStateOf(prefs.toolbarTools) }

    var editingSlotIndex by remember { mutableStateOf<Int?>(null) }
    var showToolbarTools by remember { mutableStateOf(false) }

    val warnings = computeTopBarSlotWarnings(
        slots = slots,
        dictationEnabled = dictationEnabled,
        clipboardHistoryEnabled = clipboardHistoryEnabled,
        enabledLanguageCount = enabledLanguageCount
    )
    val warningBySlot = warnings.associateBy { it.slotIndex }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bg)
                .systemBarsPadding()
                .keepTapsInside()
                .testTag("top_bar_studio")
        ) {
            // Header: Reset | Top Bar | Done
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
                        .testTag("top_bar_studio_reset")
                        .clickable {
                            prefs.showTopBar = true
                            prefs.predictiveTextEnabled = true
                            prefs.topBarSlots = TopBarSlotCatalog.DEFAULT_SLOTS
                            showTopBar = true
                            predictiveText = true
                            slots = prefs.topBarSlots
                            PreviewTick.bump()
                        }
                )
                Text(
                    text = "Top Bar",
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
                TopBarKeyboardPreview(
                    prefs = prefs,
                    showBarOverride = showTopBar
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

                // 1. Master Toggle & Predictive Text
                JboardSectionHeader(title = "Top Bar")
                JboardGroupedCard {
                    JboardSettingsToggleRow(
                        title = "Show Top Bar",
                        subtitle = if (showTopBar) {
                            "Shows predictions and your 4 corner action buttons above the keys"
                        } else {
                            "Hidden cleanly above the keys to maximize screen space"
                        },
                        checked = showTopBar,
                        onCheckedChange = {
                            showTopBar = it
                            prefs.showTopBar = it
                            PreviewTick.bump()
                        }
                    )
                    if (!showTopBar) {
                        StudioWarningCard(
                            message = "Even when hidden, the Top Bar still reveals temporarily for the Accent Bar (holding keys). Clipboard suggestions stay off until it is shown. You can fine-tune Top Padding above the keys in Size & Position Studio.",
                            actionLabel = "Adjust Top Padding in Size Studio",
                            onAction = onOpenSizeStudio,
                            modifier = Modifier.testTag("top_bar_hidden_note"),
                            actionTag = "open_size_studio_from_top_bar"
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 16.dp),
                            thickness = 0.5.dp,
                            color = sep
                        )
                    }
                    JboardSettingsToggleRow(
                        title = "Predictive Text",
                        subtitle = topBarPredictiveSubtitle(showTopBar),
                        checked = predictiveText,
                        enabled = showTopBar,
                        onCheckedChange = {
                            predictiveText = it
                            prefs.predictiveTextEnabled = it
                            PreviewTick.bump()
                        },
                        showDivider = false
                    )
                }

                // 2. Visual 4-Corner Slot Editor
                JboardSectionHeader(title = "Corner Action Slots")
                JboardGroupedCard {
                    // Visual schematic bar: [ Left 1 ] [ Left 2 ] ··· [ Right 2 ] [ Right 1 ]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .alpha(if (showTopBar) 1f else 0.42f)
                            .semantics { if (!showTopBar) disabled() }
                            .testTag("top_bar_visual_strip"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val slotIndices = listOf(
                            TopBarSlotCatalog.LEFT_OUTER,
                            TopBarSlotCatalog.LEFT_INNER,
                            -1, // center predictions divider
                            TopBarSlotCatalog.RIGHT_INNER,
                            TopBarSlotCatalog.RIGHT_OUTER
                        )
                        for (idx in slotIndices) {
                            if (idx < 0) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(54.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (dark) Color(0xFF1F1F22) else Color(0xFFEBEBF0)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "···",
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = sub
                                    )
                                }
                            } else {
                                val meta = TOP_BAR_SLOT_UI_META[idx]
                                val action = TopBarSlotCatalog.actionFor(slots.getOrNull(idx))
                                val hasWarn = showTopBar && warningBySlot.containsKey(idx)
                                val tileBg = if (action.id == TopBarSlotCatalog.ACTION_NONE) {
                                    if (dark) Color(0xFF232326) else Color(0xFFF2F2F7)
                                } else {
                                    if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
                                }
                                val tileBorder = if (hasWarn) Color(0xFFFF9F0A) else glassEdge(dark)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(54.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(tileBg)
                                        .border(if (hasWarn) 1.2.dp else 0.6.dp, tileBorder, RoundedCornerShape(10.dp))
                                        .clickable(enabled = showTopBar) { editingSlotIndex = idx }
                                        .padding(horizontal = 4.dp, vertical = 5.dp)
                                        .testTag("top_bar_slot_tile_$idx"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    val resId = action.drawableName?.let {
                                        context.resources.getIdentifier(it, "drawable", context.packageName)
                                    } ?: 0
                                    if (resId != 0) {
                                        Icon(
                                            painter = painterResource(resId),
                                            contentDescription = action.label,
                                            tint = text,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    } else {
                                        Text(
                                            text = "—",
                                            fontSize = 14.sp,
                                            color = sub
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = meta.shortLabel,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (hasWarn) Color(0xFFFF9F0A) else sub,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(start = 16.dp),
                        thickness = 0.5.dp,
                        color = sep
                    )

                    // 4 clickable rows
                    TOP_BAR_SLOT_UI_META.forEachIndexed { listIdx, meta ->
                        val action = TopBarSlotCatalog.actionFor(slots.getOrNull(meta.index))
                        val warning = if (showTopBar) warningBySlot[meta.index] else null
                        val isLast = listIdx == TOP_BAR_SLOT_UI_META.lastIndex && (!showTopBar || warnings.isEmpty())
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (showTopBar) 1f else 0.42f)
                                .semantics { if (!showTopBar) disabled() }
                                .clickable(enabled = showTopBar) { editingSlotIndex = meta.index }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .testTag("top_bar_slot_row_${meta.index}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val resId = action.drawableName?.let {
                                context.resources.getIdentifier(it, "drawable", context.packageName)
                            } ?: 0
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (dark) Color(0xFF2C2C2E) else Color(0xFFEFEFF4)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (resId != 0) {
                                    Icon(
                                        painter = painterResource(resId),
                                        contentDescription = null,
                                        tint = text,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Text("∅", fontSize = 14.sp, color = sub)
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = meta.rowLabel,
                                        fontSize = 15.5.sp,
                                        color = text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (warning != null) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (dark) Color(0x38FF9F0A) else Color(0x28FF9500))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                .testTag("top_bar_warning_badge_${warning.kind.name.lowercase()}")
                                        ) {
                                            Text(
                                                text = warning.badgeText,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (dark) Color(0xFFFFB340) else Color(0xFFC96A00),
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = action.label,
                                    fontSize = 13.sp,
                                    color = sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = sub,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (!isLast) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 58.dp),
                                thickness = 0.5.dp,
                                color = sep
                            )
                        }
                    }

                    // Interlock warning cards + 1-tap quick-enable
                    if (showTopBar && warnings.isNotEmpty()) {
                        for (warning in warnings) {
                            StudioWarningCard(
                                message = warning.message,
                                actionLabel = warning.quickFixLabel,
                                modifier = Modifier.testTag("top_bar_warning_${warning.kind.name.lowercase()}"),
                                actionTag = "top_bar_quick_fix_${warning.kind.name.lowercase()}",
                                onAction = {
                                    quickEnableTopBarSlotRequirement(prefs, warning.kind)
                                    dictationEnabled = prefs.dictationEnabled
                                    clipboardHistoryEnabled = prefs.clipboardHistoryEnabled
                                    enabledLanguageCount = prefs.enabledLanguages.size
                                    PreviewTick.bump()
                                }
                            )
                        }
                    }
                }

                // 3. Toolbar Tools (⋮)
                JboardSectionHeader(title = "Toolbar")
                JboardGroupedCard {
                    JboardSettingsActionRow(
                        title = "Toolbar Tools (⋮)",
                        subtitle = "Choose and reorder the tools inside the ⋮ toolbar drawer",
                        trailingText = "${toolbarTools.size}",
                        onClick = { showToolbarTools = true },
                        showDivider = false
                    )
                }
            }
        }

        // Nested Slot Picker Sheet (18 actions, auto-swapping on duplicate)
        editingSlotIndex?.let { slotIdx ->
            BackHandler { editingSlotIndex = null }
            TopBarSlotPickerSheet(
                slotIndex = slotIdx,
                currentSlots = slots,
                onPick = { actionId ->
                    slots = prefs.setTopBarSlotWithSwap(slotIdx, actionId)
                    PreviewTick.bump()
                    editingSlotIndex = null
                },
                onDismiss = { editingSlotIndex = null }
            )
        }

        // Nested Toolbar Tools Sheet
        if (showToolbarTools) {
            BackHandler { showToolbarTools = false }
            ToolbarToolsSheet(
                current = toolbarTools,
                onDone = { picked ->
                    toolbarTools = picked
                    prefs.toolbarTools = picked
                    showToolbarTools = false
                }
            )
        }
    }
}

/**
 * Clean bottom sheet listing all 18 [TopBarSlotCatalog.ACTIONS] with icons and descriptions.
 * Shows which slot already holds a non-`none` action so the user sees auto-swap behavior clearly.
 */
@Composable
fun TopBarSlotPickerSheet(
    slotIndex: Int,
    currentSlots: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    title: String? = null,
    actions: List<TopBarSlotCatalog.ActionSpec> = TopBarSlotCatalog.ACTIONS,
    normalize: (String?) -> String = TopBarSlotCatalog::normalizeAction,
    slotShortLabel: (Int) -> String? = { TOP_BAR_SLOT_UI_META.getOrNull(it)?.shortLabel },
    hint: String = "Pick any action. Choosing an action already in another corner swaps the two slots automatically."
) = CompactDialogText {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val accent = glassAccent(dark)
    val sep = (if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.55f)
    val slotTitle = title ?: TOP_BAR_SLOT_UI_META.getOrNull(slotIndex)?.rowLabel ?: "Top Bar Slot"
    val currentAction = normalize(currentSlots.getOrNull(slotIndex))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .tapOutsideToClose(onDismiss),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .systemBarsPadding()
                .padding(8.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside()
                .testTag("top_bar_slot_picker")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = slotTitle,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Cancel",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    modifier = Modifier.clickable { onDismiss() }
                )
            }
            Text(
                text = hint,
                fontSize = 12.sp,
                color = sub,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            )
            HorizontalDivider(thickness = 0.5.dp, color = sep)
            Column(
                modifier = Modifier
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.62f).dp)
                    .verticalScroll(rememberScrollState())
            ) {
                actions.forEachIndexed { idx, spec ->
                    val isSelectedHere = spec.id == currentAction
                    val otherSlotIdx = if (spec.id != TopBarSlotCatalog.ACTION_NONE && spec.id != BottomBarSlotCatalog.ACTION_AUTO) {
                        currentSlots.indexOfFirst { it == spec.id }.takeIf { it >= 0 && it != slotIndex }
                    } else null
                    val otherSlotShort = otherSlotIdx?.let { slotShortLabel(it) }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(spec.id) }
                            .padding(horizontal = 16.dp, vertical = 11.dp)
                            .testTag("slot_action_${spec.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val resId = spec.drawableName?.let {
                            context.resources.getIdentifier(it, "drawable", context.packageName)
                        } ?: 0
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (dark) Color(0xFF2C2C2E) else Color(0xFFEFEFF4)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (resId != 0) {
                                Icon(
                                    painter = painterResource(resId),
                                    contentDescription = null,
                                    tint = if (isSelectedHere) accent else text,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Text("∅", fontSize = 14.sp, color = sub)
                            }
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp)
                        ) {
                            Text(
                                text = spec.label,
                                fontSize = 15.5.sp,
                                fontWeight = if (isSelectedHere) FontWeight.SemiBold else FontWeight.Normal,
                                color = text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = spec.subtitle,
                                fontSize = 12.sp,
                                color = sub,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (otherSlotShort != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "Swap · $otherSlotShort",
                                    fontSize = 11.sp,
                                    color = sub,
                                    maxLines = 1
                                )
                            }
                        } else if (isSelectedHere) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (idx < actions.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 58.dp),
                            thickness = 0.5.dp,
                            color = sep
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

// ------------------------------------------------------------------ 2. Bottom Bar & Menus Studio

/**
 * Full-screen Bottom Bar & Quick Menus Studio with a pinned live [KeyboardPreview]:
 * - `Keys Below the Keyboard` with clean interlocks for `Emoji Key in Keyboard` & `Tools Key (⋮)`
 * - `Quick Menu (Hold Emoji / Globe)` opening [GlobeMenuEditorSheet]
 * - `Quick Menu (Hold Period .)` opening [PeriodMenuEditorSheet]
 */
@Composable
fun BottomBarMenusSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val text = if (dark) IOSDarkText else IOSLightText
    val accent = glassAccent(dark)

    val appearance = remember(context) { AppearanceStore(context).load() }
    val languageCount = remember { prefs.enabledLanguages.size }

    var keysBelow by remember { mutableStateOf(prefs.keysBelowKeyboard) }
    var emojiKeyInRow by remember { mutableStateOf(prefs.emojiKeyInRow) }
    var toolsKey by remember { mutableStateOf(prefs.toolsKey) }
    var globeMenuItems by remember { mutableStateOf(prefs.globeMenuItems) }
    var periodMenuItems by remember { mutableStateOf(prefs.periodMenuItems) }

    var showGlobeMenuEditor by remember { mutableStateOf(false) }
    var showPeriodMenuEditor by remember { mutableStateOf(false) }
    var bottomSlots by remember { mutableStateOf(prefs.bottomBarSlots) }
    var editingBottomSlot by remember { mutableStateOf<Int?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bg)
                .systemBarsPadding()
                .keepTapsInside()
                .testTag("bottom_bar_studio")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Bottom Bar & Menus",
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
            val previewBlock: @Composable () -> Unit = {
                KeyboardPreview(
                    prefs = prefs,
                    config = appearance,
                    sizeKey = listOf(keysBelow, emojiKeyInRow, toolsKey, globeMenuItems, periodMenuItems, bottomSlots)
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

                JboardSectionHeader(title = "Bottom Bar")
                JboardGroupedCard {
                    JboardSettingsToggleRow(
                        title = "Keys Below the Keyboard",
                        subtitle = "Shows Globe / Emoji in the classic chin bar below the keys. Off: hides the bottom bar and moves keys into the bottom row.",
                        checked = keysBelow,
                        onCheckedChange = {
                            keysBelow = it
                            prefs.keysBelowKeyboard = it
                            PreviewTick.bump()
                        }
                    )
                    JboardSettingsToggleRow(
                        title = "Emoji Key in Keyboard",
                        subtitle = emojiKeyInKeyboardSubtitle(
                            keysBelow = keysBelow,
                            emojiKeyInRow = emojiKeyInRow,
                            toolsKey = toolsKey,
                            languageCount = languageCount
                        ),
                        enabled = isEmojiKeyInKeyboardEnabled(keysBelow),
                        checked = effectiveEmojiKeyInKeyboardChecked(keysBelow, emojiKeyInRow, toolsKey),
                        onCheckedChange = {
                            emojiKeyInRow = it
                            prefs.emojiKeyInRow = it
                            PreviewTick.bump()
                        }
                    )
                    JboardSettingsToggleRow(
                        title = "Tools Key (⋮)",
                        subtitle = toolsKeySubtitle(keysBelow, toolsKey),
                        enabled = isToolsKeyEnabled(keysBelow),
                        checked = effectiveToolsKeyChecked(keysBelow, toolsKey),
                        onCheckedChange = {
                            toolsKey = it
                            prefs.toolsKey = it
                            PreviewTick.bump()
                        },
                        showDivider = false
                    )
                }

                JboardSectionHeader(title = "Bottom Bar Buttons")
                JboardGroupedCard {
                    BOTTOM_BAR_SLOT_UI_META.forEachIndexed { i, meta ->
                        val spec = BottomBarSlotCatalog.actionFor(meta.index, bottomSlots.getOrNull(meta.index))
                        Box(
                            modifier = Modifier
                                .alpha(if (keysBelow) 1f else 0.42f)
                                .testTag("bottom_bar_slot_row_${meta.index}")
                        ) {
                            JboardSettingsActionRow(
                                title = meta.rowLabel,
                                subtitle = if (keysBelow) {
                                    "Below the keys and in the Emoji panel · pick any Top Bar action"
                                } else {
                                    "Turn on Keys Below the Keyboard to show the bottom bar"
                                },
                                trailingText = spec.label,
                                onClick = { if (keysBelow) editingBottomSlot = meta.index },
                                showDivider = i < BOTTOM_BAR_SLOT_UI_META.lastIndex
                            )
                        }
                    }
                }

                JboardSectionHeader(title = "Quick Menus")
                JboardGroupedCard {
                    JboardSettingsActionRow(
                        title = "Quick Menu (Hold Emoji / Globe)",
                        subtitle = "Choose and reorder items shown when holding Emoji or Globe",
                        trailingText = "${globeMenuItems.size}",
                        onClick = { showGlobeMenuEditor = true }
                    )
                    JboardSettingsActionRow(
                        title = "Quick Menu (Hold Period .)",
                        subtitle = "Choose and reorder items shown when holding Period (.)",
                        trailingText = "${periodMenuItems.size}",
                        onClick = { showPeriodMenuEditor = true },
                        showDivider = false
                    )
                }
            }
        }

        editingBottomSlot?.let { slotIdx ->
            BackHandler { editingBottomSlot = null }
            TopBarSlotPickerSheet(
                slotIndex = slotIdx,
                currentSlots = bottomSlots,
                onPick = { actionId ->
                    bottomSlots = prefs.setBottomBarSlotWithSwap(slotIdx, actionId)
                    PreviewTick.bump()
                    editingBottomSlot = null
                },
                onDismiss = { editingBottomSlot = null },
                title = BOTTOM_BAR_SLOT_UI_META.getOrNull(slotIdx)?.rowLabel,
                actions = BottomBarSlotCatalog.actionsFor(slotIdx),
                normalize = BottomBarSlotCatalog::normalizeAction,
                slotShortLabel = { BOTTOM_BAR_SLOT_UI_META.getOrNull(it)?.shortLabel },
                hint = "Pick any action. Choosing the action already on the other side swaps the two buttons."
            )
        }

        if (showGlobeMenuEditor) {
            BackHandler { showGlobeMenuEditor = false }
            GlobeMenuEditorSheet(
                current = globeMenuItems,
                onDone = { picked ->
                    prefs.globeMenuItems = picked
                    globeMenuItems = prefs.globeMenuItems
                    showGlobeMenuEditor = false
                }
            )
        }

        if (showPeriodMenuEditor) {
            BackHandler { showPeriodMenuEditor = false }
            PeriodMenuEditorSheet(
                current = periodMenuItems,
                onDone = { picked ->
                    prefs.periodMenuItems = picked
                    periodMenuItems = prefs.periodMenuItems
                    showPeriodMenuEditor = false
                }
            )
        }
    }
}

// ------------------------------------------------------------------ 3. Keys & Content Studio

/**
 * Full-screen Keys & Content Studio with a pinned live [KeyboardPreview]:
 * - Dedicated Number Row, Comma Key (,), Period Key (.), Link & Email Keys (interlock over , / .),
 *   Gboard-Style Symbols, Space Bar Text, Your Symbols (#+=)
 * - 1-tap Numbers & Symbols on Letters, Long-Press Delay (100..900ms, ONLY place),
 *   Long-Press for Numbers (interlock note with showNumberRow), Symbol Hints (ONLY place), Popup Order
 * - Layout Editor, Custom Layouts, Remap & Custom Keys ([KeyCustomizationActivity])
 */
@Composable
fun KeysContentSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val text = if (dark) IOSDarkText else IOSLightText
    val accent = glassAccent(dark)

    val appearanceStore = remember(context) { AppearanceStore(context) }
    var appearance by remember { mutableStateOf(appearanceStore.load()) }

    var showNumberRow by remember { mutableStateOf(prefs.showNumberRow) }
    var showCommaKey by remember { mutableStateOf(prefs.showCommaKey) }
    var showPeriodKey by remember { mutableStateOf(prefs.showPeriodKey) }
    var webKeys by remember { mutableStateOf(prefs.webKeys) }
    var gboardSymbols by remember { mutableStateOf(prefs.gboardSymbols) }
    var spaceBarText by remember { mutableStateOf(prefs.spaceBarText) }
    var customSymbols by remember { mutableStateOf(prefs.customSymbols) }

    var longPressDelay by remember { mutableIntStateOf(prefs.longPressDelayMs) }
    var longPressNumbers by remember { mutableStateOf(prefs.longPressNumbers) }
    var symbolHints by remember { mutableStateOf(prefs.symbolHints) }
    var popupOrder by remember { mutableStateOf(prefs.popupOrder) }

    var layoutTick by remember { mutableIntStateOf(0) }
    var remapCount by remember { mutableIntStateOf(prefs.keyRemap.size) }
    var showLayoutEditor by remember { mutableStateOf(false) }
    var showCustomLayouts by remember { mutableStateOf(false) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                appearance = appearanceStore.load()
                remapCount = prefs.keyRemap.size
                layoutTick++
                PreviewTick.bump()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bg)
                .systemBarsPadding()
                .keepTapsInside()
                .testTag("keys_content_studio")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Keys & Content",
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
            val previewBlock: @Composable () -> Unit = {
                KeyboardPreview(
                    prefs = prefs,
                    config = appearance,
                    sizeKey = listOf(
                        showNumberRow, showCommaKey, showPeriodKey, webKeys,
                        gboardSymbols, spaceBarText, customSymbols, longPressNumbers,
                        symbolHints, layoutTick
                    )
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

                // 1. Keys & Rows
                JboardSectionHeader(title = "Keys & Rows")
                JboardGroupedCard {
                    JboardSettingsToggleRow(
                        title = "Dedicated Number Row",
                        subtitle = "Display a 5th row with numbers 1–0 above QWERTY",
                        checked = showNumberRow,
                        onCheckedChange = {
                            showNumberRow = it
                            prefs.showNumberRow = it
                            PreviewTick.bump()
                        }
                    )
                    JboardSettingsToggleRow(
                        title = "Comma Key (,)",
                        subtitle = "Place a comma key left of the space bar on letter pages",
                        checked = showCommaKey,
                        onCheckedChange = {
                            showCommaKey = it
                            prefs.showCommaKey = it
                            PreviewTick.bump()
                        }
                    )
                    JboardSettingsToggleRow(
                        title = "Period Key (.)",
                        subtitle = "Place a period key right of the space bar on letter pages",
                        checked = showPeriodKey,
                        onCheckedChange = {
                            showPeriodKey = it
                            prefs.showPeriodKey = it
                            PreviewTick.bump()
                        }
                    )
                    JboardSettingsToggleRow(
                        title = "Link & Email Keys",
                        subtitle = linkAndEmailKeysSubtitle(webKeys, showCommaKey, showPeriodKey),
                        checked = webKeys,
                        onCheckedChange = {
                            webKeys = it
                            prefs.webKeys = it
                        }
                    )
                    JboardSettingsToggleRow(
                        title = "Gboard-Style Symbols",
                        subtitle = "Use ?123 and =\\< symbol pages laid out like Gboard instead of Jboard",
                        checked = gboardSymbols,
                        onCheckedChange = {
                            gboardSymbols = it
                            prefs.gboardSymbols = it
                        }
                    )
                    JboardSettingsActionRow(
                        title = "Space Bar Text",
                        subtitle = spaceBarText.ifBlank { "Your own label on the space bar (empty like Jboard)" },
                        onClick = {
                            dialogs.alert(
                                IOSAlertSpec(
                                    title = "Space Bar Text",
                                    message = "Up to 24 characters. Leave empty for a plain space bar.",
                                    inputInitial = spaceBarText,
                                    inputHint = "space",
                                    confirmText = "Save",
                                    dismissText = "Cancel"
                                ) { v ->
                                    prefs.spaceBarText = v.trim()
                                    spaceBarText = prefs.spaceBarText
                                    PreviewTick.bump()
                                }
                            )
                        }
                    )
                    JboardSettingsActionRow(
                        title = "Your Symbols (#+=)",
                        subtitle = customSymbols.ifBlank { "An extra row of up to 10 custom symbols on the #+= page" },
                        onClick = {
                            dialogs.alert(
                                IOSAlertSpec(
                                    title = "Your Symbols (#+=)",
                                    message = "Up to 10 characters or emoji, shown as their own row on the #+= page. Leave empty to remove the row.",
                                    inputInitial = customSymbols,
                                    inputHint = "→✓°©§¶∞≈",
                                    confirmText = "Save",
                                    dismissText = "Cancel"
                                ) { v ->
                                    prefs.customSymbols = KeyboardLayoutFactory.symbolList(v).joinToString("")
                                    customSymbols = prefs.customSymbols
                                }
                            )
                        },
                        showDivider = false
                    )
                }

                // 2. Long-Press & Popups
                JboardSectionHeader(title = "Long-Press & Popups")
                JboardGroupedCard {
                    JboardSettingsActionRow(
                        title = "Numbers & Symbols on Letters",
                        subtitle = "One tap: hold q–p for 1–0 and letters for symbols (@ # & ! ?), with 200 ms delay",
                        showChevron = false,
                        onClick = {
                            applyNumbersAndSymbolsPreset(prefs)
                            longPressNumbers = true
                            symbolHints = true
                            longPressDelay = 200
                            PreviewTick.bump()
                            barStudioToast(context, "Numbers and symbols are now on the letter keys")
                        }
                    )
                    StudioSliderRow(
                        title = "Long-Press Delay",
                        subtitle = "How long to hold a key before accents, numbers, or popups appear",
                        value = longPressDelay.toFloat(),
                        valueRange = 100f..900f,
                        onValueChange = { raw ->
                            val snapped = ((raw / 25f).toInt() * 25).coerceIn(100, 900)
                            longPressDelay = snapped
                            prefs.longPressDelayMs = snapped
                        },
                        valueDisplay = "$longPressDelay ms",
                        modifier = Modifier.testTag("slider_long_press_delay")
                    )
                    JboardSettingsToggleRow(
                        title = "Long-Press for Numbers",
                        subtitle = longPressNumbersSubtitle(showNumberRow, longPressNumbers),
                        checked = longPressNumbers,
                        onCheckedChange = {
                            longPressNumbers = it
                            prefs.longPressNumbers = it
                        }
                    )
                    JboardSettingsToggleRow(
                        title = "Symbol Hints",
                        subtitle = "Small symbols on the letter keys; hold a key for its symbol (Gboard style)",
                        checked = symbolHints,
                        onCheckedChange = {
                            symbolHints = it
                            prefs.symbolHints = it
                        }
                    )
                    JboardSettingsActionRow(
                        title = "Popup Order",
                        subtitle = "What comes first when holding a key",
                        trailingText = POPUP_ORDER_OPTIONS.firstOrNull { it.first == popupOrder }?.second ?: "Hint First",
                        onClick = {
                            dialogs.sheet(
                                JboardActionSheetSpec(
                                    title = "Popup Order",
                                    options = POPUP_ORDER_OPTIONS.map { it.second },
                                    selectedIndex = POPUP_ORDER_OPTIONS.indexOfFirst { it.first == popupOrder }.coerceAtLeast(0)
                                ) { which ->
                                    popupOrder = POPUP_ORDER_OPTIONS[which].first
                                    prefs.popupOrder = popupOrder
                                }
                            )
                        },
                        showDivider = false
                    )
                }

                // 3. Layouts & Key Remapping
                JboardSectionHeader(title = "Layouts & Key Remapping")
                JboardGroupedCard {
                    layoutTick.hashCode()
                    val hasCustomOrder = LanguageLayout.entries.any { prefs.customLetterRows(it) != null }
                    JboardSettingsActionRow(
                        title = "Layout Editor",
                        subtitle = "Drag keys to rearrange them, or pick Colemak, Dvorak and more",
                        trailingText = if (hasCustomOrder) "Custom" else "Standard",
                        onClick = { showLayoutEditor = true }
                    )
                    JboardSettingsActionRow(
                        title = "Custom Layouts",
                        subtitle = "Your own letters, 123 and #+= pages from text or a JSON file",
                        trailingText = if (customPages(prefs).isNotEmpty()) "Custom" else "Standard",
                        onClick = { showCustomLayouts = true }
                    )
                    val totalCustomized = remapCount + appearance.perKey.size
                    JboardSettingsActionRow(
                        title = "Remap & Custom Keys",
                        subtitle = "Remap any key, customize long-press hints, or style individual keys",
                        trailingText = totalCustomized.takeIf { it > 0 }?.toString(),
                        onClick = {
                            context.startActivity(Intent(context, KeyCustomizationActivity::class.java))
                        },
                        showDivider = false
                    )
                }
            }
        }

        if (showLayoutEditor) {
            BackHandler {
                showLayoutEditor = false
                layoutTick++
                PreviewTick.bump()
            }
            LayoutEditorSheet(
                prefs = prefs,
                config = appearance,
                onDone = {
                    showLayoutEditor = false
                    layoutTick++
                    PreviewTick.bump()
                }
            )
        }

        if (showCustomLayouts) {
            BackHandler {
                showCustomLayouts = false
                layoutTick++
                PreviewTick.bump()
            }
            CustomLayoutsSheet(
                prefs = prefs,
                dialogs = dialogs,
                onDone = {
                    showCustomLayouts = false
                    layoutTick++
                    PreviewTick.bump()
                }
            )
        }
    }
}
