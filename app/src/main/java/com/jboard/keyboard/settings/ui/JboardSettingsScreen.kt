package com.jboard.keyboard.settings.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.dictionary.DictionaryEngine
import com.jboard.keyboard.dictionary.ImportedDictionaries
import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.dictionary.UserDictionaryBackupHelper
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.dictation.VoiceDictationEngine
import com.jboard.keyboard.i18n.I18n
import com.jboard.keyboard.i18n.tr
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.settings.AppVersion
import com.jboard.keyboard.settings.CustomFonts
import com.jboard.keyboard.settings.FullBackupManager
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ShareSetup
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.AppearanceStore
import com.jboard.keyboard.theme.KeyboardBackgrounds
import com.jboard.keyboard.theme.ThemeMode
import com.jboard.keyboard.theme.ThemePreset
import com.jboard.keyboard.view.Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

// ------------------------------------------------------------------ Interlock & summary helpers

internal fun smartFixViKoSubtitle(autocorrectEnabled: Boolean): String =
    if (autocorrectEnabled) {
        "Fix adjacent-key typos in Vietnamese and Korean only when confident"
    } else {
        "Disabled: turn on Auto-Correction above to enable Vietnamese & Korean smart fix"
    }

internal fun clipboardSuggestSubtitle(
    clipboardHistoryEnabled: Boolean,
    showTopBar: Boolean
): String = when {
    !clipboardHistoryEnabled ->
        "Disabled: turn on Clipboard History above to suggest copied text"
    !showTopBar ->
        "Note: Show Top Bar is currently off, so clipboard suggestions will not appear until Top Bar is enabled"
    else ->
        "Show recently copied text or OTP codes as a quick chip in the top bar"
}

internal fun clipboardExpirySubtitle(clipboardHistoryEnabled: Boolean): String =
    if (clipboardHistoryEnabled) {
        "Pinned items always stay"
    } else {
        "Disabled: turn on Clipboard History above to manage auto-deletion"
    }

internal fun dictationAutoCapSubtitle(dictationEnabled: Boolean): String =
    if (dictationEnabled) {
        "Capitalize the first word of each dictated sentence"
    } else {
        "Disabled: turn on Enable Dictation above to configure voice auto-capitalization"
    }

internal const val INCOGNITO_ACTIVE_BANNER_TEXT: String =
    "Incognito Mode is active: Clipboard capture, vocabulary learning, and Adaptive Touch Offset calibration are paused while you type."

internal fun formatTopBarSlotsSummary(
    showTopBar: Boolean,
    topSpacingDp: Int,
    predictiveText: Boolean,
    slots: List<String>
): String {
    if (!showTopBar) {
        return "Top Bar Off · Top Padding ${topSpacingDp}dp"
    }
    val activeCount = slots.count { it != TopBarSlotCatalog.ACTION_NONE }
    if (activeCount == 0) {
        return if (predictiveText) {
            "Suggestions only · 0 corner buttons"
        } else {
            "Empty bar · 0 corner buttons"
        }
    }
    fun labelAt(index: Int): String {
        val id = slots.getOrNull(index) ?: TopBarSlotCatalog.ACTION_NONE
        return if (id == TopBarSlotCatalog.ACTION_NONE) "—" else TopBarSlotCatalog.actionFor(id).label
    }
    return "${labelAt(0)} · ${labelAt(1)} | ${labelAt(2)} · ${labelAt(3)}"
}

private class OverlayEntry(
    val onBack: () -> Unit,
    val content: @Composable () -> Unit
)

/**
 * Settings, in the app language chosen at the top (App Language). Changing it re-draws
 * every screen right away, right-to-left for Arabic.
 */
@Composable
fun JboardSettingsScreen(prefs: KeyboardPreferences, onAutoUpdateChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    var lang by remember { mutableStateOf(I18n.current) }
    CompositionLocalProvider(
        LocalLayoutDirection provides
            if (lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        key(lang) {
            JboardSettingsScreenContent(prefs, onAutoUpdateChanged) { choice ->
                prefs.appLanguage = choice
                I18n.load(context, I18n.resolve(choice))
                prefs.followAppLanguage(I18n.current)
                lang = I18n.current
            }
        }
    }
}

/** Kept for compatibility with tests referencing the upstream website constant. */

/** Settings was opened from the keyboard's emoji long-press button: open Emoji Tools. */
object IosEmojiStart { @Volatile var pending = false }

@Composable
private fun JboardSettingsScreenContent(
    prefs: KeyboardPreferences,
    @Suppress("UNUSED_PARAMETER") onAutoUpdateChanged: (Boolean) -> Unit,
    onLanguage: (String) -> Unit
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scope = rememberCoroutineScope()

    val appearanceStore = remember { AppearanceStore(context) }
    val replacements = remember { TextReplacementManager(context) }
    val currentVersion = remember { AppVersion.name(context) }

    // Migrate legacy OFFLINE (Vosk) dictation engine cleanly on open.
    LaunchedEffect(Unit) {
        if (prefs.dictationEngine == VoiceDictationEngine.Engine.OFFLINE) {
            prefs.dictationEngine = VoiceDictationEngine.Engine.AUTO
        }
    }

    // Tab 1: Look & Size state
    var appearance by remember { mutableStateOf(appearanceStore.load()) }
    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    var blueAccents by remember { mutableStateOf(prefs.blueAccents) }
    var keyHeight by remember { mutableFloatStateOf(prefs.keyboardHeightFactor) }
    var topSpacing by remember { mutableIntStateOf(prefs.topSpacingDp) }
    var topCornerRadius by remember { mutableIntStateOf(prefs.topCornerRadiusDp) }
    var sizeSummaryTick by remember { mutableIntStateOf(0) }
    var styleSummaryTick by remember { mutableIntStateOf(0) }
    var feelSummaryTick by remember { mutableIntStateOf(0) }
    var fontChoice by remember { mutableStateOf(prefs.keyFont) }
    var soundEnabled by remember { mutableStateOf(prefs.soundEnabled) }
    var soundPackChoice by remember { mutableStateOf(prefs.soundPack) }
    var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
    var hapticPatternChoice by remember { mutableStateOf(prefs.hapticPattern) }

    val soundPackNames = remember {
        linkedMapOf(
            "ios" to "Jboard",
            "soft" to "Soft",
            "typewriter" to "Typewriter",
            "mechanical" to "Mechanical",
            "bubble" to "Bubble"
        )
    }
    val hapticPatternNames = remember {
        linkedMapOf(
            "ios" to "Jboard Tick",
            "crisp" to "Crisp",
            "soft" to "Soft",
            "strong" to "Strong",
            "double" to "Double Tap",
            "custom" to "Custom"
        )
    }
    fun fontName(id: String): String =
        Motion.FONTS[id]
            ?: CustomFonts.fileFor(context, id)?.let { CustomFonts.displayName(it) }
            ?: "Default"

    // Tab 2: Layout, Bars & Languages state
    var showTopBar by remember { mutableStateOf(prefs.showTopBar) }
    var predictiveText by remember { mutableStateOf(prefs.predictiveTextEnabled) }
    var topBarSlots by remember { mutableStateOf(prefs.topBarSlots) }
    var keysBelow by remember { mutableStateOf(prefs.keysBelowKeyboard) }
    var toolsKey by remember { mutableStateOf(prefs.toolsKey) }
    var globeMenuItems by remember { mutableStateOf(prefs.globeMenuItems) }
    var periodMenuItems by remember { mutableStateOf(prefs.periodMenuItems) }
    var showNumberRow by remember { mutableStateOf(prefs.showNumberRow) }
    var longPressDelay by remember { mutableIntStateOf(prefs.longPressDelayMs) }
    var keysSummaryTick by remember { mutableIntStateOf(0) }
    var enabledLanguages by remember { mutableStateOf(prefs.enabledLanguages) }
    var viInputMethod by remember { mutableStateOf(prefs.viInputMethod) }
    var viModernIosTone by remember { mutableStateOf(prefs.viModernIosTone) }
    var bilingualEnVi by remember { mutableStateOf(prefs.bilingualEnViEnabled) }
    var koLayoutStyle by remember { mutableStateOf(prefs.koLayoutStyle) }
    var koHanjaSuggestions by remember { mutableStateOf(prefs.koHanjaSuggestions) }
    var multilingual by remember { mutableStateOf(prefs.multilingualTyping) }

    // Tab 3: Typing, Gestures & Shortcuts state
    var autocorrect by remember { mutableStateOf(prefs.autocorrectEnabled) }
    var viKoSpatialAutocorrect by remember { mutableStateOf(prefs.viKoSpatialAutocorrectEnabled) }
    var autoCapitalization by remember { mutableStateOf(prefs.autoCapitalizationEnabled) }
    var doubleSpacePeriod by remember { mutableStateOf(prefs.doubleSpacePeriodEnabled) }
    var autoSpaceAfterPunctuation by remember { mutableStateOf(prefs.autoSpaceAfterPunctuation) }
    var dynamicHitTarget by remember { mutableStateOf(prefs.dynamicHitTarget) }
    var adaptiveTouchOffset by remember { mutableStateOf(prefs.adaptiveTouchOffset) }
    var gestureTyping by remember { mutableStateOf(prefs.gestureTypingEnabled) }
    var spaceSwipeAction by remember { mutableStateOf(prefs.spaceSwipeAction) }
    var spacebarTrackpad by remember { mutableStateOf(prefs.spacebarTrackpadEnabled) }
    var shortcutCount by remember { mutableIntStateOf(replacements.getAllEntries().size) }
    var globalInstant by remember { mutableStateOf(prefs.globalInstantExpand) }
    var hiddenIgnoredTick by remember { mutableIntStateOf(0) }
    var hiddenIgnoredCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(hiddenIgnoredTick) {
        hiddenIgnoredCount = withContext(Dispatchers.IO) { countHiddenAndIgnoredWords(context) }
    }
    var wordListCount by remember { mutableIntStateOf(ImportedDictionaries.list(context).size) }

    // Tab 4: Tools, Privacy & Backup state
    var clipboardHistory by remember { mutableStateOf(prefs.clipboardHistoryEnabled) }
    var clipboardAutoSuggest by remember { mutableStateOf(prefs.clipboardAutoSuggest) }
    var clipboardExpiryMinutes by remember { mutableIntStateOf(prefs.clipboardExpiryMinutes) }
    var dictationEnabled by remember { mutableStateOf(prefs.dictationEnabled) }
    var dictationAutoPunctuation by remember { mutableStateOf(prefs.dictationAutoPunctuation) }
    var incognitoMode by remember { mutableStateOf(prefs.incognitoMode) }
    var autoIncognito by remember { mutableStateOf(prefs.autoIncognito) }
    var learnedCount by remember {
        mutableIntStateOf(UserDictionaryDb.getInstance(context).learnedWordCount())
    }

    // Dialogs, sheets, and overlay stack
    var sheetSpec by remember { mutableStateOf<JboardActionSheetSpec?>(null) }
    var alertSpec by remember { mutableStateOf<IOSAlertSpec?>(null) }
    var showLanguagePicker by remember { mutableStateOf(false) }
    var shareSummary by remember { mutableStateOf<ShareSetup.Summary?>(null) }
    val overlayStack = remember { mutableStateListOf<OverlayEntry>() }
    var pendingOverlayBack by remember { mutableStateOf<(() -> Unit)?>(null) }

    val dialogs = remember {
        SettingsDialogs(
            sheet = { sheetSpec = it },
            alert = { alertSpec = it },
            overlay = { content ->
                if (content == null) {
                    pendingOverlayBack = null
                    if (overlayStack.isNotEmpty()) {
                        overlayStack.removeAt(overlayStack.lastIndex)
                    }
                } else {
                    val back = pendingOverlayBack ?: {
                        if (overlayStack.isNotEmpty()) {
                            overlayStack.removeAt(overlayStack.lastIndex)
                        }
                    }
                    pendingOverlayBack = null
                    overlayStack.add(OverlayEntry(onBack = back, content = content))
                }
            },
            setOverlayBack = { pendingOverlayBack = it }
        )
    }

    // SAF launchers: Shortcuts & Dictionary JSON + Full Backup JSON
    val exportShortcutsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val userDb = UserDictionaryDb.getInstance(context)
            val payload = replacements.exportToJson(userDb)
            context.contentResolver.openOutputStream(uri)?.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            Toast.makeText(context, tr("Shortcuts & dictionary exported"), Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(
                context,
                tr("Export failed: {0}").replace("{0}", e.message ?: ""),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val importShortcutsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val json = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: error("Unable to read file")
            val userDb = UserDictionaryDb.getInstance(context)
            val summary = replacements.importFromJson(json, userDb)
            globalInstant = replacements.globalInstantExpand
            shortcutCount = replacements.getAllEntries().size
            Toast.makeText(
                context,
                tr("Imported {0} shortcuts and {1} words")
                    .replace("{0}", summary.shortcutsImported.toString())
                    .replace("{1}", summary.personalWordsImported.toString()),
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            alertSpec = IOSAlertSpec(
                title = "Import Failed",
                message = tr("Pick a valid Jboard JSON export file. ({0})")
                    .replace("{0}", e.message ?: "parse error"),
                confirmText = "OK"
            )
        }
    }

    val fullBackupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    FullBackupManager.exportToUri(context, uri)
                }
                Toast.makeText(
                    context,
                    tr(if (ok) "Full backup exported" else "Couldn't save the backup"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val fullBackupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val res = withContext(Dispatchers.IO) {
                        FullBackupManager.importFromUri(context, uri)
                    }
                    val msg = tr("Backup restored ({0} settings, {1} shortcuts)")
                        .replace("{0}", res.settingsRestored.toString())
                        .replace("{1}", res.shortcutsRestored.toString())
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    (context as? android.app.Activity)?.recreate()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    alertSpec = IOSAlertSpec(
                        title = "Restore Failed",
                        message = tr("Pick a valid Jboard full backup JSON file. ({0})")
                            .replace("{0}", e.message ?: "parse error"),
                        confirmText = "OK"
                    )
                }
            }
        }
    }

    fun refreshSizeState() {
        keyHeight = prefs.keyboardHeightFactor
        topSpacing = prefs.topSpacingDp
        topCornerRadius = prefs.topCornerRadiusDp
        sizeSummaryTick++
    }

    fun refreshStyleState() {
        appearance = appearanceStore.load()
        themeMode = prefs.themeMode
        blueAccents = prefs.blueAccents
        styleSummaryTick++
    }

    fun refreshFeelState() {
        fontChoice = prefs.keyFont
        soundEnabled = prefs.soundEnabled
        soundPackChoice = prefs.soundPack
        hapticsEnabled = prefs.hapticsEnabled
        hapticPatternChoice = prefs.hapticPattern
        feelSummaryTick++
    }

    fun refreshTopBarState() {
        showTopBar = prefs.showTopBar
        predictiveText = prefs.predictiveTextEnabled
        topBarSlots = prefs.topBarSlots
        dictationEnabled = prefs.dictationEnabled
        clipboardHistory = prefs.clipboardHistoryEnabled
        enabledLanguages = prefs.enabledLanguages
        topSpacing = prefs.topSpacingDp
    }

    fun refreshSharedSetupState() {
        refreshStyleState()
        refreshSizeState()
        refreshFeelState()
        refreshTopBarState()
        keysBelow = prefs.keysBelowKeyboard
        globeMenuItems = prefs.globeMenuItems
        periodMenuItems = prefs.periodMenuItems
        showNumberRow = prefs.showNumberRow
        keysSummaryTick++
        viInputMethod = prefs.viInputMethod
        bilingualEnVi = prefs.bilingualEnViEnabled
        koLayoutStyle = prefs.koLayoutStyle
        koHanjaSuggestions = prefs.koHanjaSuggestions
    }

    fun openSizePositionStudio() {
        val closeSize = {
            refreshSizeState()
            dialogs.close()
        }
        dialogs.showOverlay(onBack = closeSize) {
            SizePositionStudioSheet(prefs = prefs, appearance = appearance, onDone = closeSize)
        }
    }

    fun openEmojiToolsSheet() {
        val closeEmoji = {
            feelSummaryTick++
            dialogs.close()
        }
        dialogs.showOverlay(onBack = closeEmoji) {
            EmojiToolsSheet(prefs = prefs, dialogs = dialogs, onDone = closeEmoji)
        }
    }

    /** A setup from a link: ask first, apply, then offer Undo. */
    fun offerImport(code: String?) {
        val setup = code?.let { ShareSetup.parse(it) }
        if (setup == null) {
            alertSpec = IOSAlertSpec(
                title = "Not a Setup Link",
                message = "Copy a whole Jboard Keyboard setup link (it starts with jboard://setup) and try again.",
                confirmText = "OK"
            )
            return
        }
        val sm = ShareSetup.summarize(setup)
        alertSpec = IOSAlertSpec(
            title = "Use This Setup?",
            message = importMessage(sm),
            confirmText = "Use Setup",
            dismissText = "Cancel"
        ) {
            val before = ShareSetup.apply(context, setup)
            refreshSharedSetupState()
            alertSpec = IOSAlertSpec(
                title = "Setup Imported",
                message = "The keyboard uses it now. Open the keyboard to see it.",
                confirmText = "Done",
                neutralText = "Undo",
                onNeutral = {
                    ShareSetup.apply(context, before)
                    refreshSharedSetupState()
                }
            )
        }
    }

    LaunchedEffect(Unit) {
        SharedSetupStart.pendingCode?.let {
            SharedSetupStart.pendingCode = null
            offerImport(it)
        }
    }

    // 5 clean categories in the floating Frosted Glass tab bar, each with its own scroll position.
    val sectionJumps = remember { SectionJumps() }
    var tab by rememberSaveable {
        mutableStateOf(SettingsStart.tab?.also { SettingsStart.tab = null } ?: SettingsTab.KEYBOARD)
    }
    val scrollStates = SettingsTab.entries.associateWith { rememberScrollState() }

    LaunchedEffect(Unit) {
        if (IosEmojiStart.pending) {
            IosEmojiStart.pending = false
            tab = SettingsTab.KEYBOARD
            openEmojiToolsSheet()
        }
    }

    CompositionLocalProvider(LocalSectionJumps provides sectionJumps) {
        Box(Modifier.fillMaxSize()) {
            GlassBackdrop(dark)
            CompositionLocalProvider(LocalRowIcons provides true) {
                val t = tab
                key(t) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollStates.getValue(t))
                            .statusBarsPadding()
                            .testTag("page_${t.name}")
                    ) {
                        SettingsLargeTitle(t.label)

                        // ==============================================================
                        // TAB 1: KEYBOARD (Look & Size)
                        // ==============================================================
                        if (t == SettingsTab.KEYBOARD) {
                            JboardSectionHeader(title = "App Language")
                            JboardGroupedCard {
                                val langs = I18n.LANGUAGES
                                val choice = prefs.appLanguage
                                JboardSettingsActionRow(
                                    title = "🌐  App Language",
                                    trailingText = if (choice == "system") {
                                        "System Language"
                                    } else {
                                        langs.firstOrNull { it.first == choice }?.second ?: "English"
                                    },
                                    onClick = {
                                        sheetSpec = JboardActionSheetSpec(
                                            title = "App Language",
                                            options = listOf("System Language") + langs.map { it.second },
                                            selectedIndex = if (choice == "system") 0 else langs.indexOfFirst { it.first == choice } + 1
                                        ) { which ->
                                            onLanguage(if (which == 0) "system" else langs[which - 1].first)
                                        }
                                    },
                                    showDivider = false
                                )
                            }

                            KeyboardStatusCard()
                            Spacer(modifier = Modifier.height(4.dp))

                            // Keyboard type and colour set
                            JboardSectionHeader(title = "Themes")
                            JboardGroupedCard {
                                styleSummaryTick.hashCode()
                                val typeName = com.jboard.keyboard.theme.ThemeCatalog.find(context, com.jboard.keyboard.theme.ThemeLibrary.activeId(context))?.name ?: "Jboard"
                                val setName = com.jboard.keyboard.theme.ColorSets.active(context)?.title()
                                JboardSettingsActionRow(
                                    title = "Themes & Colours",
                                    subtitle = "Keyboard type and colour sets, solid or gradient",
                                    trailingText = if (setName == null) typeName else setName,
                                    onClick = {
                                        dialogs.showOverlay(onBack = { dialogs.close() }) {
                                            ThemesSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onApplied = {
                                                    refreshStyleState()
                                                    topCornerRadius = prefs.topCornerRadiusDp
                                                    keysSummaryTick++
                                                    sizeSummaryTick++
                                                },
                                                onDone = { dialogs.close() }
                                            )
                                        }
                                    },
                                    showDivider = false
                                )
                            }

                            // Studio 1: Size & Position (incl. Top Corner Radius)
                            JboardSectionHeader(title = "Size & Position")
                            JboardGroupedCard {
                                sizeSummaryTick.hashCode()
                                val landHLabel = if (prefs.landscapeHeightFactor <= 0f) {
                                    "Auto"
                                } else {
                                    "${(prefs.landscapeHeightFactor * 100).toInt()}%"
                                }
                                val modeTag = when {
                                    prefs.floatingKeyboard -> "Floating Keyboard"
                                    prefs.splitKeyboard -> "Split Keyboard"
                                    prefs.oneHandedMode == OneHandedMode.LEFT_DOCKED -> "Left"
                                    prefs.oneHandedMode == OneHandedMode.RIGHT_DOCKED -> "Right"
                                    else -> "Full"
                                }
                                JboardSettingsActionRow(
                                    title = "Adjust Keyboard Size & Position",
                                    subtitle = "Portrait ${(keyHeight * 100).toInt()}% · Landscape $landHLabel · $modeTag · Radius ${topCornerRadius}dp",
                                    onClick = { openSizePositionStudio() },
                                    showDivider = false
                                )
                            }

                            // Studio 2: Appearance & Style
                            JboardSectionHeader(title = "Appearance & Style")
                            JboardGroupedCard {
                                styleSummaryTick.hashCode()
                                val themeLabel = when (themeMode) {
                                    ThemeMode.SYSTEM -> "Match System"
                                    ThemeMode.LIGHT -> "Classic Light"
                                    ThemeMode.DARK -> "Classic Dark"
                                }
                                val styleLabel = when {
                                    appearance.glassBackground -> "Liquid Glass"
                                    appearance.customEnabled && appearance.preset != ThemePreset.STOCK -> appearance.preset.title
                                    else -> "Classic"
                                }
                                val finishLabel = when {
                                    KeyboardBackgrounds.has(context, false) -> "Custom Background"
                                    appearance.colorsLight.isNotEmpty() || appearance.colorsDark.isNotEmpty() -> "Custom Colours"
                                    blueAccents -> "Blue Accents"
                                    else -> "Graphite Accents"
                                }
                                JboardSettingsActionRow(
                                    title = "Keyboard Style & Colours",
                                    subtitle = "Theme: $themeLabel · Style: $styleLabel · $finishLabel",
                                    onClick = {
                                        val closeStyle = {
                                            refreshStyleState()
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeStyle) {
                                            StyleStudioSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onThemeChanged = { refreshStyleState() },
                                                onDone = closeStyle
                                            )
                                        }
                                    },
                                    showDivider = false
                                )
                            }

                            // Studio 3: Fonts, Effects & Sound
                            JboardSectionHeader(title = "Fonts, Effects & Sound")
                            JboardGroupedCard {
                                feelSummaryTick.hashCode()
                                val soundLabel = if (soundEnabled) (soundPackNames[soundPackChoice] ?: "Jboard") else "Off"
                                val hapticLabel = if (hapticsEnabled) (hapticPatternNames[hapticPatternChoice] ?: "Jboard Tick") else "Off"
                                JboardSettingsActionRow(
                                    title = "Fonts, Emoji, Sound & Haptics",
                                    subtitle = "Font: ${fontName(fontChoice)} · Sound: $soundLabel · Haptics: $hapticLabel",
                                    onClick = {
                                        val closeFeel = {
                                            refreshFeelState()
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeFeel) {
                                            FeelStudioSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onOpenEmojiTools = { openEmojiToolsSheet() },
                                                onDone = closeFeel
                                            )
                                        }
                                    },
                                    showDivider = false
                                )
                            }
                        }

                        // ==============================================================
                        // TAB 2: LANGUAGES (Layout, Bars & Languages)
                        // ==============================================================
                        if (t == SettingsTab.LANGUAGES) {
                            // Top Bar
                            JboardSectionHeader(title = "Top Bar")
                            JboardGroupedCard {
                                val activeSlotCount = topBarSlots.count { it != TopBarSlotCatalog.ACTION_NONE }
                                JboardSettingsActionRow(
                                    title = "Top Bar & 4 Corner Buttons",
                                    subtitle = formatTopBarSlotsSummary(
                                        showTopBar = showTopBar,
                                        topSpacingDp = topSpacing,
                                        predictiveText = predictiveText,
                                        slots = topBarSlots
                                    ),
                                    trailingText = if (showTopBar) "$activeSlotCount/4" else "Off",
                                    onClick = {
                                        val closeTopBar = {
                                            refreshTopBarState()
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeTopBar) {
                                            TopBarStudioSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onOpenSizeStudio = { openSizePositionStudio() },
                                                onDone = closeTopBar
                                            )
                                        }
                                    },
                                    showDivider = false
                                )
                            }

                            // Bottom Bar
                            JboardSectionHeader(title = "Bottom Bar")
                            JboardGroupedCard {
                                val bottomSummary = when {
                                    keysBelow -> "Bottom Bar On · Quick Menus: ${globeMenuItems.size} / ${periodMenuItems.size}"
                                    toolsKey -> "Bottom Bar Off (Tools Key ⋮) · Quick Menus: ${globeMenuItems.size} / ${periodMenuItems.size}"
                                    else -> "Bottom Bar Off · Quick Menus: ${globeMenuItems.size} / ${periodMenuItems.size}"
                                }
                                JboardSettingsActionRow(
                                    title = "Bottom Bar & Quick Menus",
                                    subtitle = bottomSummary,
                                    onClick = {
                                        val closeBottomBar = {
                                            keysBelow = prefs.keysBelowKeyboard
                                            toolsKey = prefs.toolsKey
                                            globeMenuItems = prefs.globeMenuItems
                                            periodMenuItems = prefs.periodMenuItems
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeBottomBar) {
                                            BottomBarMenusSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onDone = closeBottomBar
                                            )
                                        }
                                    },
                                    showDivider = false
                                )
                            }

                            // Keys & Layouts
                            JboardSectionHeader(title = "Keys & Layouts")
                            JboardGroupedCard {
                                keysSummaryTick.hashCode()
                                val hasCustomLayout = prefs.keyRemap.isNotEmpty() ||
                                    LanguageLayout.entries.any { prefs.customLetterRows(it) != null }
                                JboardSettingsActionRow(
                                    title = "Keys, Symbols & Custom Layouts",
                                    subtitle = "Number Row: ${if (showNumberRow) "On" else "Off"} · Long-Press: ${longPressDelay}ms",
                                    trailingText = if (hasCustomLayout) "Custom" else null,
                                    onClick = {
                                        val closeKeys = {
                                            showNumberRow = prefs.showNumberRow
                                            longPressDelay = prefs.longPressDelayMs
                                            keysSummaryTick++
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeKeys) {
                                            KeysContentSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onDone = closeKeys
                                            )
                                        }
                                    },
                                    showDivider = false
                                )
                            }

                            // Languages & Input Methods
                            JboardSectionHeader(title = "Languages & Input Methods")
                            JboardGroupedCard {
                                JboardSettingsActionRow(
                                    title = "Keyboards",
                                    subtitle = if (enabledLanguages.size <= 1) {
                                        "Add more than one to get the globe key"
                                    } else {
                                        enabledLanguages.joinToString(", ") { it.localName }
                                    },
                                    trailingText = "${enabledLanguages.size}",
                                    onClick = { showLanguagePicker = true }
                                )
                                val viMethodLabel = if (viInputMethod == KeyboardPreferences.VI_INPUT_VNI) "VNI" else "Telex"
                                val viToneLabel = if (viModernIosTone) "Modern Tone" else "Classic Tone"
                                JboardSettingsActionRow(
                                    title = "Vietnamese",
                                    subtitle = if (bilingualEnVi) "$viMethodLabel · $viToneLabel · EN+VI" else "$viMethodLabel · $viToneLabel",
                                    trailingText = viMethodLabel,
                                    onClick = {
                                        val closeVi = {
                                            viInputMethod = prefs.viInputMethod
                                            viModernIosTone = prefs.viModernIosTone
                                            bilingualEnVi = prefs.bilingualEnViEnabled
                                            showNumberRow = prefs.showNumberRow
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeVi) {
                                            VietnameseSettingsSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onDone = closeVi
                                            )
                                        }
                                    }
                                )
                                val koLayoutLabel = if (koLayoutStyle == KeyboardPreferences.KO_LAYOUT_CHEONJIIN) "Cheonjiin" else "2-Beolsik"
                                val koLayoutFull = if (koLayoutStyle == KeyboardPreferences.KO_LAYOUT_CHEONJIIN) "Cheonjiin 3×4" else "2-Beolsik"
                                JboardSettingsActionRow(
                                    title = "Korean",
                                    subtitle = if (koHanjaSuggestions) "$koLayoutFull · Hanja" else koLayoutFull,
                                    trailingText = koLayoutLabel,
                                    onClick = {
                                        val closeKo = {
                                            koLayoutStyle = prefs.koLayoutStyle
                                            koHanjaSuggestions = prefs.koHanjaSuggestions
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeKo) {
                                            KoreanSettingsSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onDone = closeKo
                                            )
                                        }
                                    }
                                )
                                JboardSettingsToggleRow(
                                    title = "Multilingual Typing (Latin)",
                                    subtitle = "Type across enabled Latin keyboards without switching (does not apply to Vietnamese Telex/VNI)",
                                    checked = multilingual,
                                    onCheckedChange = {
                                        multilingual = it
                                        prefs.multilingualTyping = it
                                    },
                                    showDivider = false
                                )
                            }
                        }

                        // ==============================================================
                        // TAB 3: TYPING (Typing, Gestures & Shortcuts)
                        // ==============================================================
                        if (t == SettingsTab.TYPING) {
                            JboardSectionHeader(title = "Typing & Autocorrect")
                            JboardGroupedCard {
                                JboardSettingsToggleRow(
                                    title = "Auto-Correction",
                                    subtitle = "Automatically corrects typos using offline dictionary",
                                    checked = autocorrect,
                                    onCheckedChange = {
                                        autocorrect = it
                                        prefs.autocorrectEnabled = it
                                    }
                                )
                                JboardSettingsToggleRow(
                                    title = "Smart Fix for Vietnamese & Korean",
                                    subtitle = smartFixViKoSubtitle(autocorrect),
                                    checked = viKoSpatialAutocorrect,
                                    enabled = autocorrect,
                                    onCheckedChange = {
                                        viKoSpatialAutocorrect = it
                                        prefs.viKoSpatialAutocorrectEnabled = it
                                    }
                                )
                                JboardSettingsToggleRow(
                                    title = "Auto-Capitalization",
                                    subtitle = "Capitalize the first word of each sentence",
                                    checked = autoCapitalization,
                                    onCheckedChange = {
                                        autoCapitalization = it
                                        prefs.autoCapitalizationEnabled = it
                                    }
                                )
                                JboardSettingsToggleRow(
                                    title = "Double-Tap Space for Period",
                                    checked = doubleSpacePeriod,
                                    onCheckedChange = {
                                        doubleSpacePeriod = it
                                        prefs.doubleSpacePeriodEnabled = it
                                    }
                                )
                                JboardSettingsToggleRow(
                                    title = "Auto-Space After Punctuation",
                                    subtitle = "Automatically insert a space after punctuation like , . ! ? ; :",
                                    checked = autoSpaceAfterPunctuation,
                                    onCheckedChange = {
                                        autoSpaceAfterPunctuation = it
                                        prefs.autoSpaceAfterPunctuation = it
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Spell Check in Apps",
                                    subtitle = "Red underlines and fixes in other apps: choose Jboard Keyboard as Android's spell checker",
                                    onClick = {
                                        val intents = listOf(
                                            Intent("android.settings.SPELL_CHECKER_SETTINGS"),
                                            Intent(Settings.ACTION_INPUT_METHOD_SETTINGS),
                                            Intent(Settings.ACTION_LOCALE_SETTINGS)
                                        )
                                        for (intent in intents) {
                                            try {
                                                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                                break
                                            } catch (_: Exception) {}
                                        }
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Touch Accuracy",
                                    subtitle = "Hit-Target: ${if (dynamicHitTarget) "On" else "Off"} · Touch Offset: ${if (adaptiveTouchOffset) "On" else "Off"}",
                                    onClick = {
                                        val closeTouch = {
                                            dynamicHitTarget = prefs.dynamicHitTarget
                                            adaptiveTouchOffset = prefs.adaptiveTouchOffset
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeTouch) {
                                            TouchAccuracySheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onDone = closeTouch
                                            )
                                        }
                                    },
                                    showDivider = false
                                )
                            }

                            // Gestures & Trackpad
                            JboardSectionHeader(title = "Gestures & Trackpad")
                            JboardGroupedCard {
                                val spaceLabel = when (spaceSwipeAction) {
                                    KeyboardPreferences.SPACE_SWIPE_LANGUAGE -> "Switch Language"
                                    KeyboardPreferences.SPACE_SWIPE_CURSOR -> "Move Cursor"
                                    else -> "Off"
                                }
                                JboardSettingsActionRow(
                                    title = "Swipe & Cursor Gestures",
                                    subtitle = "Glide: ${if (gestureTyping) "On" else "Off"} · Spacebar: $spaceLabel · Trackpad: ${if (spacebarTrackpad) "On" else "Off"}",
                                    onClick = {
                                        val closeGestures = {
                                            gestureTyping = prefs.gestureTypingEnabled
                                            spaceSwipeAction = prefs.spaceSwipeAction
                                            spacebarTrackpad = prefs.spacebarTrackpadEnabled
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeGestures) {
                                            GesturesSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onDone = closeGestures
                                            )
                                        }
                                    },
                                    showDivider = false
                                )
                            }

                            // Text Replacement & Dictionaries
                            JboardSectionHeader(title = "Text Replacement & Dictionaries")
                            JboardGroupedCard {
                                JboardSettingsActionRow(
                                    title = "Text Replacement",
                                    subtitle = "Manage shortcuts and per-shortcut Instant Expand",
                                    trailingText = "$shortcutCount",
                                    onClick = {
                                        val closeReplacements = {
                                            shortcutCount = replacements.getAllEntries().size
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeReplacements) {
                                            TextReplacementSheet(
                                                replacements = replacements,
                                                dialogs = dialogs,
                                                onChanged = { shortcutCount = replacements.getAllEntries().size },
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
                                    title = "Hidden & Ignored Words",
                                    subtitle = "View, unblock individual words, or clear blocked suggestions and ignored autocorrect words",
                                    trailingText = "$hiddenIgnoredCount",
                                    onClick = {
                                        val closeHidden = {
                                            hiddenIgnoredTick++
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeHidden) {
                                            HiddenAndIgnoredWordsSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onChanged = { hiddenIgnoredTick++ },
                                                onDone = closeHidden
                                            )
                                        }
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Export/Import Shortcuts & Dictionary",
                                    subtitle = "Save or restore Text Replacement rules and personal dictionary (JSON)",
                                    onClick = {
                                        sheetSpec = JboardActionSheetSpec(
                                            title = "Export/Import Shortcuts & Dictionary",
                                            options = listOf(
                                                "Export Shortcuts & Dictionary (JSON)",
                                                "Import Shortcuts & Dictionary (JSON)",
                                                "Load 100 Vietnamese Shortcuts"
                                            )
                                        ) { which ->
                                            when (which) {
                                                0 -> exportShortcutsLauncher.launch("jboard-shortcuts-dictionary.json")
                                                1 -> importShortcutsLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                                2 -> {
                                                    val loaded = replacements.importVietnamesePreset()
                                                    shortcutCount = replacements.getAllEntries().size
                                                    Toast.makeText(
                                                        context,
                                                        tr("Loaded {0} Vietnamese shortcuts").replace("{0}", loaded.toString()),
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        }
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Word Lists",
                                    subtitle = "Import custom word lists (.txt) for keyboard languages",
                                    trailingText = wordListCount.takeIf { it > 0 }?.toString(),
                                    onClick = {
                                        val closeWordLists = {
                                            wordListCount = ImportedDictionaries.list(context).size
                                            dialogs.close()
                                        }
                                        dialogs.showOverlay(onBack = closeWordLists) {
                                            WordListsSheet(
                                                prefs = prefs,
                                                dialogs = dialogs,
                                                onDone = closeWordLists
                                            )
                                        }
                                    },
                                    showDivider = false
                                )
                            }
                        }

                        // ==============================================================
                        // TAB 4: TOOLS (Tools, Privacy & Backup)
                        // ==============================================================
                        if (t == SettingsTab.TOOLS) {
                            // Clipboard Manager (NO duplicate Clipboard Button!)
                            JboardSectionHeader(title = "Clipboard Manager")
                            JboardGroupedCard {
                                JboardSettingsToggleRow(
                                    title = "Clipboard History",
                                    subtitle = "Save recent clips with pin and delete options",
                                    checked = clipboardHistory,
                                    onCheckedChange = {
                                        clipboardHistory = it
                                        prefs.clipboardHistoryEnabled = it
                                    }
                                )
                                JboardSettingsToggleRow(
                                    title = "Suggest Recent Clipboard in Strip",
                                    subtitle = clipboardSuggestSubtitle(clipboardHistory, showTopBar),
                                    checked = clipboardAutoSuggest,
                                    enabled = clipboardHistory,
                                    onCheckedChange = {
                                        clipboardAutoSuggest = it
                                        prefs.clipboardAutoSuggest = it
                                    }
                                )
                                val expiryChoices = remember {
                                    listOf(
                                        0 to "Never",
                                        5 to "After 5 Minutes",
                                        15 to "After 15 Minutes",
                                        60 to "After 1 Hour",
                                        1440 to "After 1 Day",
                                        10080 to "After 1 Week"
                                    )
                                }
                                InterlockActionRow(
                                    title = "Delete Old Clipboard Items",
                                    subtitle = clipboardExpirySubtitle(clipboardHistory),
                                    trailingText = expiryChoices.firstOrNull { it.first == clipboardExpiryMinutes }?.second
                                        ?: "$clipboardExpiryMinutes min",
                                    enabled = clipboardHistory,
                                    modifier = Modifier.testTag("clipboard_expiry_row"),
                                    onClick = {
                                        sheetSpec = JboardActionSheetSpec(
                                            title = "Delete Old Clipboard Items",
                                            options = expiryChoices.map { it.second },
                                            selectedIndex = expiryChoices.indexOfFirst { it.first == clipboardExpiryMinutes }
                                        ) { which ->
                                            clipboardExpiryMinutes = expiryChoices[which].first
                                            prefs.clipboardExpiryMinutes = clipboardExpiryMinutes
                                        }
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Clear Clipboard History",
                                    showChevron = false,
                                    onClick = {
                                        ClipboardDatabase(context).clearAll()
                                        Toast.makeText(context, tr("Clipboard history cleared"), Toast.LENGTH_SHORT).show()
                                    },
                                    showDivider = false
                                )
                            }

                            // Dictation
                            JboardSectionHeader(title = "Dictation")
                            JboardGroupedCard {
                                JboardSettingsToggleRow(
                                    title = "Enable Dictation",
                                    subtitle = "Voice typing using Android's system speech recognition",
                                    checked = dictationEnabled,
                                    onCheckedChange = {
                                        dictationEnabled = it
                                        prefs.dictationEnabled = it
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Engine",
                                    trailingText = "System Speech Recognition",
                                    onClick = {
                                        sheetSpec = JboardActionSheetSpec(
                                            title = "Dictation Engine",
                                            options = listOf("System Speech Recognition"),
                                            selectedIndex = 0
                                        ) {
                                            prefs.dictationEngine = VoiceDictationEngine.Engine.AUTO
                                        }
                                    }
                                )
                                JboardSettingsToggleRow(
                                    title = "Auto-Capitalization",
                                    subtitle = dictationAutoCapSubtitle(dictationEnabled),
                                    checked = dictationAutoPunctuation,
                                    enabled = dictationEnabled,
                                    onCheckedChange = {
                                        dictationAutoPunctuation = it
                                        prefs.dictationAutoPunctuation = it
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Dictation Commands",
                                    showDivider = false,
                                    onClick = {
                                        alertSpec = IOSAlertSpec(
                                            title = "Dictation Commands",
                                            message = "Punctuation: period, comma, exclamation point, question mark, dollar sign, open / close parenthesis, quote / end quote, colon, semicolon, hashtag.\n\nFormatting: cap, caps on / off, all caps, all caps on / off, no caps on / off, no space, no space on / off, new line, new paragraph.\n\nEditing: delete word, select all, clear all.\n\nStop: tap the mic, say “stop dictation”, or stay silent for 30 seconds."
                                        )
                                    }
                                )
                            }

                            // Incognito & Privacy
                            JboardSectionHeader(title = "Incognito & Privacy")
                            JboardGroupedCard {
                                JboardSettingsToggleRow(
                                    title = "Incognito Mode",
                                    subtitle = "Learns nothing you type: no new words, no word history, no recent emoji. Also in the ⋮ toolbar",
                                    checked = incognitoMode,
                                    onCheckedChange = {
                                        incognitoMode = it
                                        prefs.incognitoMode = it
                                    },
                                    showDivider = !incognitoMode
                                )
                                if (incognitoMode) {
                                    IncognitoActiveBanner(modifier = Modifier.testTag("incognito_active_banner"))
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 16.dp + RowIconInset),
                                        thickness = 0.5.dp,
                                        color = (if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.55f)
                                    )
                                }
                                JboardSettingsToggleRow(
                                    title = "Private Fields Go Incognito",
                                    subtitle = "Turns Incognito on by itself in apps that ask for it, like private browser tabs",
                                    checked = autoIncognito,
                                    onCheckedChange = {
                                        autoIncognito = it
                                        prefs.autoIncognito = it
                                    },
                                    showDivider = false
                                )
                            }

                            // Backup & Share
                            JboardSectionHeader(title = "Backup & Share")
                            JboardGroupedCard {
                                JboardSettingsActionRow(
                                    title = "Export Full Backup (JSON)",
                                    subtitle = "Save all settings, shortcuts, dictionary, pinned clips and blocked words to a JSON file",
                                    onClick = { fullBackupExportLauncher.launch("jboard-full-backup.json") }
                                )
                                JboardSettingsActionRow(
                                    title = "Restore Full Backup (JSON)",
                                    subtitle = "Restore all settings, shortcuts, dictionary and pinned clips from a JSON backup",
                                    onClick = { fullBackupImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                                )
                                JboardSettingsActionRow(
                                    title = "Share My Setup",
                                    subtitle = "Your theme, layout, key pictures and sounds as one link",
                                    onClick = {
                                        shareSummary = ShareSetup.summarize(ShareSetup.exportJson(context))
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Import a Setup",
                                    subtitle = "Use a setup link someone sent you",
                                    onClick = {
                                        val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                                            ?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                                        val found = ShareSetup.findCode(clip)
                                        if (found != null) {
                                            offerImport(found)
                                        } else {
                                            alertSpec = IOSAlertSpec(
                                                title = "Import a Setup",
                                                message = "Paste the setup link:",
                                                inputInitial = "",
                                                inputHint = "jboard://setup?d=…",
                                                confirmText = "Import",
                                                dismissText = "Cancel"
                                            ) { v -> offerImport(ShareSetup.findCode(v)) }
                                        }
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Backup Learned Data",
                                    subtitle = "Saves learned vocabulary and habits to Documents/JboardKeyboard",
                                    onClick = {
                                        val count = UserDictionaryBackupHelper.backup(
                                            context,
                                            UserDictionaryDb.getInstance(context)
                                        )
                                        Toast.makeText(
                                            context,
                                            tr("Backed up {0} learned items to Documents/JboardKeyboard")
                                                .replace("{0}", count.toString()),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Reset Keyboard Dictionary",
                                    subtitle = "Deletes every word and phrase the keyboard has learned, and corrections you undid ({0} words)"
                                        .replace("{0}", learnedCount.toString()),
                                    titleColor = Color(0xFFFF3B30),
                                    showDivider = false,
                                    onClick = {
                                        alertSpec = IOSAlertSpec(
                                            title = "Reset Keyboard Dictionary?",
                                            message = "Autocorrect and predictions go back to how they were when you installed the app. Tip: Backup Learned Data first if you might want them back.",
                                            confirmText = "Reset Dictionary",
                                            dismissText = "Cancel",
                                            destructive = true,
                                            onConfirm = {
                                                DictionaryEngine.shared(context).forgetEverythingLearned()
                                                learnedCount = 0
                                                Toast.makeText(context, tr("Learned words deleted"), Toast.LENGTH_SHORT).show()
                                            }
                                        )
                                    }
                                )
                            }
                        }

                        // ==============================================================
                        // TAB 5: ABOUT
                        // ==============================================================
                        if (t == SettingsTab.ABOUT) {
                            JboardSectionHeader(title = "About & Privacy")
                            JboardGroupedCard {
                                JboardSettingsActionRow(
                                    title = "Privacy",
                                    subtitle = "100% offline, no keylogging, no telemetry",
                                    onClick = {
                                        alertSpec = IOSAlertSpec(
                                            title = "Privacy Guarantee",
                                            message = "Jboard is 100% offline with zero network permissions. Typing, learned words, text replacements and clipboard history stay strictly on your device. No analytics, no tracking."
                                        )
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Made by Duong Truong",
                                    subtitle = "jboard.kapydo.me",
                                    onClick = {
                                        try {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://jboard.kapydo.me/"))
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        } catch (_: Exception) {}
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Credits",
                                    subtitle = "Includes fixes from Coopsec161's fork",
                                    onClick = {
                                        alertSpec = IOSAlertSpec(
                                            title = "Credits",
                                            message = "Built by qxmcu.\n\nThe bottom-gap fix, German keyboard, auto-capitalization and settings dialog work come from Coopsec161's fork (github.com/Coopsec161/ios-keyboard-android). Thank you!\n\nAutocorrect uses SymSpell by Wolf Garbe (MIT) with word frequencies from Google Books Ngram (CC BY 3.0) and SCOWL.",
                                            confirmText = "OK",
                                            neutralText = "Open Fork",
                                            onNeutral = {
                                                try {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Coopsec161/ios-keyboard-android"))
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    )
                                                } catch (_: Exception) {}
                                            }
                                        )
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Legal",
                                    subtitle = "Independent open-source software (Apache-2.0)",
                                    onClick = {
                                        alertSpec = IOSAlertSpec(
                                            title = "Disclaimer",
                                            message = "Jboard is an independent, 100% offline open-source keyboard for Android licensed under Apache License 2.0.\n\nAll keyboard code, Rust native core, and UI rendering are provided as is, without warranty.",
                                            confirmText = "OK"
                                        )
                                    }
                                )
                                JboardSettingsActionRow(
                                    title = "Version",
                                    trailingText = currentVersion,
                                    showChevron = false,
                                    onClick = {}
                                )
                                JboardSettingsActionRow(
                                    title = "Open Source License",
                                    trailingText = "Apache 2.0",
                                    showChevron = false,
                                    onClick = {}
                                )
                                JboardSettingsActionRow(
                                    title = "Uninstall Jboard Keyboard",
                                    subtitle = "Safely uninstalls app with automatic data backup",
                                    titleColor = Color(0xFFFF3B30),
                                    showChevron = true,
                                    showDivider = false,
                                    onClick = {
                                        alertSpec = IOSAlertSpec(
                                            title = "Uninstall Jboard Keyboard?",
                                            message = "Your learned vocabulary, autocorrect habits, and custom dictionaries will be safely backed up to Documents/JboardKeyboard so you will NOT lose them if you reinstall.\n\nProceed to uninstall?",
                                            confirmText = "Backup & Uninstall",
                                            dismissText = "Cancel",
                                            destructive = true,
                                            onConfirm = {
                                                UserDictionaryBackupHelper.backup(
                                                    context,
                                                    UserDictionaryDb.getInstance(context)
                                                )
                                                Toast.makeText(
                                                    context,
                                                    tr("Autocorrect data preserved. Launching uninstaller..."),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                                val uninstallIntent = Intent(Intent.ACTION_DELETE).apply {
                                                    data = Uri.parse("package:${context.packageName}")
                                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                                }
                                                context.startActivity(uninstallIntent)
                                            }
                                        )
                                    }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.navigationBarsPadding().height(118.dp))
                    }
                }
            }

            SettingsTabBar(
                selected = tab,
                onSelect = { picked ->
                    if (picked == tab) {
                        scope.launch { scrollStates.getValue(picked).animateScrollTo(0) }
                    } else {
                        tab = picked
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp)
            )

            // Keyboards multi-select sheet
            if (showLanguagePicker) {
                BackHandler { showLanguagePicker = false }
                IOSMultiSelectSheet(
                    title = "Keyboards",
                    options = LanguageLayout.entries.map { it.localName },
                    selected = enabledLanguages.map { LanguageLayout.entries.indexOf(it) }.toSet(),
                    onDone = { picked ->
                        val list = picked.sorted().map { LanguageLayout.entries[it] }.ifEmpty { listOf(LanguageLayout.QWERTY) }
                        enabledLanguages = list
                        prefs.enabledLanguages = list
                        if (prefs.activeLanguage !in list) prefs.activeLanguage = list.first()
                        showLanguagePicker = false
                    }
                )
            }

            // Share Setup sheet
            shareSummary?.let { sm ->
                val closeShare = { shareSummary = null }
                BackHandler { closeShare() }
                ShareSetupSheet(
                    summary = sm,
                    onCopy = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Jboard Keyboard setup", ShareSetup.exportLink(context)))
                        Toast.makeText(context, tr("Link copied"), Toast.LENGTH_SHORT).show()
                    },
                    onShare = {
                        val send = Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, ShareSetup.shareText(context))
                        try {
                            context.startActivity(
                                Intent.createChooser(send, tr("Share My Setup")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {}
                    },
                    onDone = closeShare
                )
            }

            // Full-screen Studios & sub-sheets stack (each BackHandler invokes the active sheet's onDone)
            overlayStack.lastOrNull()?.let { top ->
                BackHandler { top.onBack() }
                top.content()
            }

            // Action sheets & alerts on top of overlays
            sheetSpec?.let { spec ->
                BackHandler { sheetSpec = null }
                JboardActionSheet(spec) { sheetSpec = null }
            }
            alertSpec?.let { spec ->
                BackHandler { if (alertSpec === spec) alertSpec = null }
                IOSAlertDialog(spec) { if (alertSpec === spec) alertSpec = null }
            }
        }
    }
}

// ------------------------------------------------------------------ Interlock UI helpers

/** Action row that supports an explicit disabled interlock state (dimmed, non-clickable, disabled semantics). */
@Composable
private fun InterlockActionRow(
    title: String,
    subtitle: String? = null,
    trailingText: String? = null,
    enabled: Boolean,
    showDivider: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val primaryText = (if (dark) IOSDarkText else IOSLightText).let { if (enabled) it else it.copy(alpha = 0.38f) }
    val secondaryText = (if (dark) IOSDarkTextSecondary else IOSLightTextSecondary).let { if (enabled) it else it.copy(alpha = 0.65f) }
    val separatorColor = if (dark) IOSDarkSeparator else IOSLightSeparator

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { if (!enabled) disabled() }
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (LocalRowIcons.current) {
                RowIconView(rowIconFor(title), primaryText)
            }
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = if (LocalRowIcons.current) withoutLeadingEmoji(tr(title)) else tr(title),
                    fontSize = 16.sp,
                    color = primaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        text = tr(subtitle),
                        fontSize = 13.sp,
                        color = secondaryText,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            if (trailingText != null) {
                Text(
                    text = tr(trailingText),
                    fontSize = 14.5.sp,
                    color = secondaryText,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 4.dp).widthIn(max = 136.dp)
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = secondaryText,
                modifier = Modifier.size(20.dp).alpha(if (enabled) 1f else 0.4f)
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = if (LocalRowIcons.current) 16.dp + RowIconInset else 16.dp),
                thickness = 0.5.dp,
                color = separatorColor.copy(alpha = 0.55f)
            )
        }
    }
}

@Composable
private fun IncognitoActiveBanner(modifier: Modifier = Modifier) {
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
            text = INCOGNITO_ACTIVE_BANNER_TEXT,
            fontSize = 13.sp,
            color = text
        )
    }
}

// ------------------------------------------------------------------ Word Lists Sub-Sheet

@Composable
private fun WordListsSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onDone: () -> Unit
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
            .testTag("word_lists_sheet")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Word Lists",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Text(
                text = "Done",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                modifier = Modifier
                    .testTag("word_lists_sheet_done")
                    .clickable { onDone() }
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            WordListsSection(prefs = prefs, dialogs = dialogs)
        }
    }
}

// ------------------------------------------------------------------ Helpers & Setup Card

/** Only the newest version's notes, as plain text (the release body holds the whole history). */
internal fun latestNotes(notes: String): String {
    val sections = notes.split(Regex("(?m)^## ")).filter { it.isNotBlank() }
    val first = sections.firstOrNull()?.substringAfter('\n') ?: notes
    val plain = first
        .replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")
        .replace(Regex("[*`>]"), "")
        .replace(Regex("(?m)^#+ *"), "")
        .replace(Regex("(?m)^ *- "), "• ")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
    return if (plain.length > 1400) plain.take(1400).substringBeforeLast('\n') + "\n…" else plain
}

/** Is the keyboard turned on in Android settings, and is it the one in use? */
private fun keyboardState(context: Context): Pair<Boolean, Boolean> {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    val enabled = imm?.enabledInputMethodList?.any { it.packageName == context.packageName } == true
    val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
    return enabled to current.startsWith(context.packageName + "/")
}

/**
 * Top of Settings: live setup status (turn on → choose → done) and a field to try
 * the keyboard without leaving the app. Re-checks every second while visible, so it
 * updates as soon as the user comes back from Android's settings or the picker.
 */
@Composable
private fun KeyboardStatusCard() {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    var state by remember { mutableStateOf(keyboardState(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                state = keyboardState(context)
                kotlinx.coroutines.delay(1000)
            }
        }
    }
    val (enabled, selected) = state
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary

    JboardSectionHeader(title = "Setup")
    JboardGroupedCard {
        @Composable
        fun step(n: Int, title: String, done: Boolean, action: String, onClick: () -> Unit, divider: Boolean) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (!done) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (done) glassAccent(dark) else glassCapsule(dark)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (done) "✓" else "$n",
                        color = if (done) (if (dark) Color.Black else Color.White) else text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(title, fontSize = 16.sp, color = text, modifier = Modifier.weight(1f).padding(start = 12.dp))
                if (!done) GlassCapsuleButton(action, onClick = onClick)
                else Text("Done", fontSize = 15.sp, color = sub)
            }
            if (divider) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 54.dp),
                    thickness = 0.5.dp,
                    color = if (dark) IOSDarkSeparator else IOSLightSeparator
                )
            }
        }
        step(1, "Turn on Jboard Keyboard", enabled, "Open Settings", {
            context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, true)
        step(2, "Choose it as your keyboard", selected, "Choose", {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
        }, true)
        var sample by remember { mutableStateOf("") }
        BasicTextField(
            value = sample,
            onValueChange = { sample = it },
            textStyle = TextStyle(color = text, fontSize = 16.sp),
            cursorBrush = SolidColor(glassAccent(dark)),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(glassCapsule(dark))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    if (sample.isEmpty()) Text("Try the keyboard here…", fontSize = 16.sp, color = sub)
                    inner()
                }
            }
        )
    }
}

/**
 * "Settings: 6 · Custom layouts: 1 · Key font: Gloock", then what stays. Only what the link
 * really has is listed; the parts come from one translated message, so every language reads right.
 */
private fun importMessage(sm: ShareSetup.Summary): String {
    val full = tr("Settings: {0} · Key pictures: {1} · Custom layouts: {2}\n\nYour keyboard's look and layout are replaced. Your words, AI keys and clipboard stay as they are.")
    val head = full.substringBefore("\n\n")
    val tail = full.substringAfter("\n\n", "")
    val settings = head.substring(0, (head.indexOf("{0}") + 3).coerceAtMost(head.length)).replace("{0}", sm.settings.toString())
    val parts = listOfNotNull(
        settings,
        sm.layouts.takeIf { it > 0 }?.let { tr("Custom layouts: {0}").replace("{0}", it.toString()) },
        sm.images.takeIf { it > 0 }?.let { tr("Key pictures: {0}").replace("{0}", it.toString()) },
        sm.font?.let { tr("Key font: {0}").replace("{0}", it) }
    )
    return parts.joinToString("\n") + if (tail.isNotEmpty()) "\n\n" + tail else ""
}

// ------------------------------------------------------------------ Hidden & Ignored Words Sheet

private data class BlockedSuggestionItem(val lang: String, val word: String)

private fun loadBlockedSuggestions(context: Context): List<BlockedSuggestionItem> {
    val file = FullBackupManager.getPersonalBigramsFile(context)
    if (!file.exists()) return emptyList()
    return try {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val blockedObj = root.optJSONObject("blocked") ?: return emptyList()
        val result = mutableListOf<BlockedSuggestionItem>()
        val keys = blockedObj.keys()
        while (keys.hasNext()) {
            val lang = keys.next()
            val arr = blockedObj.optJSONArray(lang) ?: continue
            for (i in 0 until arr.length()) {
                val word = arr.optString(i).trim()
                if (word.isNotEmpty()) result.add(BlockedSuggestionItem(lang, word))
            }
        }
        result.distinct().sortedWith(compareBy<BlockedSuggestionItem> { it.lang }.thenBy { it.word })
    } catch (_: Exception) {
        emptyList()
    }
}

private fun writePersonalBigramsAtomic(file: File, root: JSONObject) {
    val parent = file.parentFile
    if (parent != null && !parent.exists()) parent.mkdirs()
    val tmp = File(parent, "${file.name}.${UUID.randomUUID()}.tmp")
    try {
        tmp.writeText(root.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(root.toString(2), Charsets.UTF_8)
        }
    } finally {
        if (tmp.exists()) tmp.delete()
    }
}

private fun unblockSuggestionWord(context: Context, lang: String, word: String) {
    val file = FullBackupManager.getPersonalBigramsFile(context)
    if (!file.exists()) return
    try {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val blockedObj = root.optJSONObject("blocked") ?: return
        val arr = blockedObj.optJSONArray(lang) ?: return
        val remaining = JSONArray()
        for (i in 0 until arr.length()) {
            val item = arr.optString(i)
            if (item != word) remaining.put(item)
        }
        if (remaining.length() == 0) {
            blockedObj.remove(lang)
        } else {
            blockedObj.put(lang, remaining)
        }
        root.put("blocked", blockedObj)
        writePersonalBigramsAtomic(file, root)
    } catch (_: Exception) {}
}

private fun unblockSuggestionWordAcrossLanguages(context: Context, word: String) {
    val target = word.trim().lowercase()
    if (target.isEmpty()) return
    val file = FullBackupManager.getPersonalBigramsFile(context)
    if (!file.exists()) return
    try {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val blockedObj = root.optJSONObject("blocked") ?: return
        val langs = mutableListOf<String>()
        val keys = blockedObj.keys()
        while (keys.hasNext()) langs.add(keys.next())
        var changed = false
        for (lang in langs) {
            val arr = blockedObj.optJSONArray(lang) ?: continue
            val remaining = JSONArray()
            var langChanged = false
            for (i in 0 until arr.length()) {
                val item = arr.optString(i)
                if (item.trim().lowercase() == target) {
                    langChanged = true
                } else {
                    remaining.put(item)
                }
            }
            if (langChanged) {
                changed = true
                if (remaining.length() == 0) {
                    blockedObj.remove(lang)
                } else {
                    blockedObj.put(lang, remaining)
                }
            }
        }
        if (changed) {
            root.put("blocked", blockedObj)
            writePersonalBigramsAtomic(file, root)
        }
    } catch (_: Exception) {}
}

private fun clearAllBlockedSuggestions(context: Context) {
    val file = FullBackupManager.getPersonalBigramsFile(context)
    if (!file.exists()) return
    try {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        root.put("blocked", JSONObject())
        writePersonalBigramsAtomic(file, root)
    } catch (_: Exception) {}
}

private fun clearAllIgnoredAutocorrectWords(context: Context) {
    val userDb = UserDictionaryDb.getInstance(context)
    for (word in userDb.getAllIgnoredWords()) {
        userDb.removeIgnoredWord(word)
    }
}

internal fun unblockHiddenSuggestion(context: Context, prefs: KeyboardPreferences, lang: String, word: String) {
    unblockSuggestionWord(context, lang, word)
    UserDictionaryDb.getInstance(context).removeIgnoredWord(word)
    prefs.notifyPersonalNgramsChanged()
}

internal fun unblockIgnoredAutocorrectWord(context: Context, prefs: KeyboardPreferences, word: String) {
    unblockSuggestionWordAcrossLanguages(context, word)
    UserDictionaryDb.getInstance(context).removeIgnoredWord(word)
    prefs.notifyPersonalNgramsChanged()
}

internal fun clearAllHiddenAndIgnoredWords(context: Context, prefs: KeyboardPreferences) {
    clearAllBlockedSuggestions(context)
    clearAllIgnoredAutocorrectWords(context)
    prefs.notifyPersonalNgramsChanged()
}

internal fun countHiddenAndIgnoredWords(context: Context): Int {
    val union = HashSet<String>()
    for (item in loadBlockedSuggestions(context)) {
        val norm = item.word.trim().lowercase()
        if (norm.isNotEmpty()) union.add(norm)
    }
    for (word in UserDictionaryDb.getInstance(context).getAllIgnoredWords()) {
        val norm = word.trim().lowercase()
        if (norm.isNotEmpty()) union.add(norm)
    }
    return union.size
}

/** Full-screen overlay to view, unblock individual words, or clear blocked suggestions & ignored autocorrect words. */
@Composable
private fun HiddenAndIgnoredWordsSheet(
    prefs: KeyboardPreferences,
    dialogs: SettingsDialogs,
    onChanged: () -> Unit,
    onDone: () -> Unit
) = CompactDialogText {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = isSystemInDarkTheme()
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val sep = if (dark) IOSDarkSeparator else IOSLightSeparator
    val userDb = remember { UserDictionaryDb.getInstance(context) }
    var tick by remember { mutableIntStateOf(0) }
    var blockedWords by remember { mutableStateOf<List<BlockedSuggestionItem>>(emptyList()) }
    var ignoredWords by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(tick) {
        val (loadedBlocked, loadedIgnored) = withContext(Dispatchers.IO) {
            loadBlockedSuggestions(context) to userDb.getAllIgnoredWords().distinct().sorted()
        }
        blockedWords = loadedBlocked
        ignoredWords = loadedIgnored
    }
    val totalCount = blockedWords.size + ignoredWords.size

    BackHandler { onDone() }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).tapOutsideToClose(onDone),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(8.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (dark) IOSDarkCardBackground else IOSLightCardBackground)
                .keepTapsInside()
                .testTag("hidden_ignored_words_sheet")
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Hidden & Ignored Words",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = text,
                    modifier = Modifier.weight(1f)
                )
                if (totalCount > 0) {
                    Text(
                        "Clear All",
                        fontSize = 15.sp,
                        color = Color(0xFFFF3B30),
                        modifier = Modifier.clickable {
                            dialogs.alert(
                                IOSAlertSpec(
                                    title = "Clear All Hidden & Ignored Words?",
                                    message = "All blocked suggestions and ignored autocorrect words will be restored.",
                                    confirmText = "Clear All",
                                    dismissText = "Cancel",
                                    destructive = true,
                                    onConfirm = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                clearAllHiddenAndIgnoredWords(context, prefs)
                                            }
                                            tick++
                                            onChanged()
                                            Toast.makeText(
                                                context,
                                                tr("Hidden & ignored words cleared"),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                )
                            )
                        }.padding(end = 16.dp)
                    )
                }
                Text(
                    "Done",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = glassAccent(dark),
                    modifier = Modifier.clickable { onDone() }
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = sep)
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .padding(bottom = 12.dp)
            ) {
                if (totalCount == 0) {
                    item(key = "empty_all") {
                        Text(
                            "No hidden suggestions or ignored autocorrect words.",
                            fontSize = 14.sp,
                            color = sub,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    item(key = "header_blocked") {
                        Text(
                            "Hidden Suggestions",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = sub,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                        )
                    }
                    if (blockedWords.isEmpty()) {
                        item(key = "empty_blocked") {
                            Text(
                                "No hidden suggestions",
                                fontSize = 14.sp,
                                color = sub,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    } else {
                        items(blockedWords, key = { "blocked:${it.lang}:${it.word}" }) { item ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.material3.Text(
                                    text = "${item.word} (${item.lang.uppercase()})",
                                    fontSize = 15.sp,
                                    color = text,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "Unblock",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = glassAccent(dark),
                                    modifier = Modifier.clickable {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                unblockHiddenSuggestion(context, prefs, item.lang, item.word)
                                            }
                                            tick++
                                            onChanged()
                                        }
                                    }.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 16.dp),
                                thickness = 0.5.dp,
                                color = sep
                            )
                        }
                    }

                    item(key = "header_ignored") {
                        Text(
                            "Ignored Autocorrect Words",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = sub,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)
                        )
                    }
                    if (ignoredWords.isEmpty()) {
                        item(key = "empty_ignored") {
                            Text(
                                "No ignored autocorrect words",
                                fontSize = 14.sp,
                                color = sub,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    } else {
                        items(ignoredWords, key = { "ignored:$it" }) { word ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.material3.Text(
                                    text = word,
                                    fontSize = 15.sp,
                                    color = text,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "Unblock",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = glassAccent(dark),
                                    modifier = Modifier.clickable {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                unblockIgnoredAutocorrectWord(context, prefs, word)
                                            }
                                            tick++
                                            onChanged()
                                        }
                                    }.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 16.dp),
                                thickness = 0.5.dp,
                                color = sep
                            )
                        }
                    }
                }
            }
        }
    }
}
