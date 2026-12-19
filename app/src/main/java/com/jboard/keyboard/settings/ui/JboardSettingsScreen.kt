package com.jboard.keyboard.settings.ui

import androidx.lifecycle.repeatOnLifecycle
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.emoji.DeviceDetector
import com.jboard.keyboard.emoji.ZFontAutomator
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.settings.AppUpdateChecker
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.ThemeMode

/**
 * Settings, in the app language chosen at the top (App Language). Changing it re-draws
 * every screen right away, right-to-left for Arabic.
 */
@Composable
fun JboardSettingsScreen(prefs: KeyboardPreferences, onAutoUpdateChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    var lang by remember { mutableStateOf(com.jboard.keyboard.i18n.I18n.current) }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides
            if (lang == "ar") androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr
    ) {
        androidx.compose.runtime.key(lang) {
            JboardSettingsScreenContent(prefs, onAutoUpdateChanged) { choice ->
                prefs.appLanguage = choice
                com.jboard.keyboard.i18n.I18n.load(context, com.jboard.keyboard.i18n.I18n.resolve(choice))
                prefs.followAppLanguage(com.jboard.keyboard.i18n.I18n.current)
                lang = com.jboard.keyboard.i18n.I18n.current
            }
        }
    }
}

/** Settings was opened from the keyboard's emoji long-press button: run the Jboard emoji flow. */
const val WEBSITE_URL = "https://qxmcu.github.io/ios-keyboard-android/"

object IosEmojiStart { @Volatile var pending = false }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JboardSettingsScreenContent(prefs: KeyboardPreferences, onAutoUpdateChanged: (Boolean) -> Unit, onLanguage: (String) -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scrollState = rememberScrollState()

    // State bindings
    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    var keyHeight by remember { mutableFloatStateOf(prefs.keyboardHeightFactor) }
    var keyPopups by remember { mutableStateOf(prefs.keyPopupsEnabled) }

    var soundEnabled by remember { mutableStateOf(prefs.soundEnabled) }
    var soundVolume by remember { mutableIntStateOf(prefs.soundVolume) }
    var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
    var hapticsIntensity by remember { mutableIntStateOf(prefs.hapticsIntensity) }
    var hapticCustomMs by remember { mutableIntStateOf(prefs.hapticCustomMs) }

    var autocorrect by remember { mutableStateOf(prefs.autocorrectEnabled) }
    var viKoSpatialAutocorrect by remember { mutableStateOf(prefs.viKoSpatialAutocorrectEnabled) }
    var autoCapitalization by remember { mutableStateOf(prefs.autoCapitalizationEnabled) }
    var predictiveText by remember { mutableStateOf(prefs.predictiveTextEnabled) }
    var gestureTyping by remember { mutableStateOf(prefs.gestureTypingEnabled) }
    var doubleSpacePeriod by remember { mutableStateOf(prefs.doubleSpacePeriodEnabled) }
    var autoSpaceAfterPunctuation by remember { mutableStateOf(prefs.autoSpaceAfterPunctuation) }
    var spacebarTrackpad by remember { mutableStateOf(prefs.spacebarTrackpadEnabled) }
    var writingTools by remember { mutableStateOf(prefs.writingToolsEnabled) }
    var dictationAutoPunctuation by remember { mutableStateOf(prefs.dictationAutoPunctuation) }
    var dictationEnabled by remember { mutableStateOf(prefs.dictationEnabled) }
    LaunchedEffect(Unit) {
        if (prefs.dictationEngine == com.jboard.keyboard.dictation.VoiceDictationEngine.Engine.OFFLINE) {
            prefs.dictationEngine = com.jboard.keyboard.dictation.VoiceDictationEngine.Engine.AUTO
        }
    }
    var showClipboardButton by remember { mutableStateOf(prefs.showClipboardButton) }
    var enabledLanguages by remember { mutableStateOf(prefs.enabledLanguages) }
    var widthPercent by remember { mutableIntStateOf(prefs.keyboardWidthPercent) }
    var widthManual by remember { mutableStateOf(prefs.keyboardWidthManual) }
    var horizontalBias by remember { mutableIntStateOf(prefs.keyboardHorizontalBias) }
    var oneHanded by remember { mutableStateOf(prefs.oneHandedMode) }
    var splitKeyboard by remember { mutableStateOf(prefs.splitKeyboard) }
    val appearanceStore = remember { com.jboard.keyboard.theme.AppearanceStore(context) }
    var appearance by remember { mutableStateOf(appearanceStore.load()) }
    var showLanguagePicker by remember { mutableStateOf(false) }
    val replacements = remember { com.jboard.keyboard.dictionary.TextReplacementManager(context) }
    val backupScope = rememberCoroutineScope()
    var alertSpec by remember { mutableStateOf<IOSAlertSpec?>(null) }
    val fullBackupExportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            backupScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    com.jboard.keyboard.settings.FullBackupManager.exportToUri(context, uri)
                }
                Toast.makeText(
                    context,
                    com.jboard.keyboard.i18n.tr(if (ok) "Full backup exported" else "Couldn't save the backup"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
    val fullBackupImportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            backupScope.launch {
                try {
                    val res = withContext(Dispatchers.IO) {
                        com.jboard.keyboard.settings.FullBackupManager.importFromUri(context, uri)
                    }
                    val msg = com.jboard.keyboard.i18n.tr("Backup restored ({0} settings, {1} shortcuts)")
                        .replace("{0}", res.settingsRestored.toString())
                        .replace("{1}", res.shortcutsRestored.toString())
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    (context as? android.app.Activity)?.recreate()
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    alertSpec = IOSAlertSpec(
                        title = "Restore Failed",
                        message = com.jboard.keyboard.i18n.tr("Pick a valid Jboard full backup JSON file. ({0})")
                            .replace("{0}", e.message ?: "parse error"),
                        confirmText = "OK"
                    )
                }
            }
        }
    }

    var showNumberRow by remember { mutableStateOf(prefs.showNumberRow) }
    var showPeriodKey by remember { mutableStateOf(prefs.showPeriodKey) }
    var gboardSymbols by remember { mutableStateOf(prefs.gboardSymbols) }
    var showCommaKey by remember { mutableStateOf(prefs.showCommaKey) }
    var showMicKey by remember { mutableStateOf(prefs.showMicKey) }
    var showTopBar by remember { mutableStateOf(prefs.showTopBar) }
    var topSpacing by remember { mutableIntStateOf(prefs.topSpacingDp) }
    var topCornerRadius by remember { mutableIntStateOf(prefs.topCornerRadiusDp) }
    var toolsButtonInBar by remember { mutableStateOf(prefs.toolsButtonInBar) }
    var multilingual by remember { mutableStateOf(prefs.multilingualTyping) }
    var bilingualEnVi by remember { mutableStateOf(prefs.bilingualEnViEnabled) }
    var viInputMethod by remember { mutableStateOf(prefs.viInputMethod) }
    var koLayoutStyle by remember { mutableStateOf(prefs.koLayoutStyle) }
    var hiddenIgnoredTick by remember { mutableIntStateOf(0) }
    var hiddenIgnoredCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(hiddenIgnoredTick) {
        hiddenIgnoredCount = withContext(Dispatchers.IO) { countHiddenAndIgnoredWords(context) }
    }
    var keysBelow by remember { mutableStateOf(prefs.keysBelowKeyboard) }
    var toolsKey by remember { mutableStateOf(prefs.toolsKey) }
    var swipeDelete by remember { mutableStateOf(prefs.swipeToDeleteWords) }
    var spaceSwipeAction by remember { mutableStateOf(prefs.spaceSwipeAction) }
    var globeMenuItems by remember { mutableStateOf(prefs.globeMenuItems) }
    var swipeUndo by remember { mutableStateOf(prefs.swipeUndoRedo) }
    var dragSel by remember { mutableStateOf(prefs.dragSelectedText) }
    var longPressNumbers by remember { mutableStateOf(prefs.longPressNumbers) }
    var symbolHints by remember { mutableStateOf(prefs.symbolHints) }
    var spaceBelow by remember { mutableStateOf(prefs.spaceBelowPercent) }
    var floating by remember { mutableStateOf(prefs.floatingKeyboard) }
    var floatingWidth by remember { mutableStateOf(prefs.floatingWidthPercent) }
    var glideTrail by remember { mutableStateOf(prefs.showGlideTrail) }
    var longPressDelay by remember { mutableStateOf(prefs.longPressDelayMs) }
    var emojiKeyInRow by remember { mutableStateOf(prefs.emojiKeyInRow) }
    var bottomSpacing by remember { mutableIntStateOf(prefs.bottomSpacingDp) }

    var isCheckingUpdate by remember { mutableStateOf(false) }
    val currentVersion = remember { AppUpdateChecker.currentVersionName(context) }
    var updateSubtitle by remember { mutableStateOf("v$currentVersion (Current)") }
    var autoUpdate by remember { mutableStateOf(prefs.autoUpdateEnabled) }
    var autoUpdateWifiOnly by remember { mutableStateOf(prefs.autoUpdateWifiOnly) }
    var updateProgress by remember { mutableIntStateOf(-1) }
    var geminiApiKey by remember { mutableStateOf(prefs.geminiApiKey) }
    var aiProvider by remember { mutableStateOf(prefs.aiProvider) }
    var customUrl by remember { mutableStateOf(prefs.customAiBaseUrl) }
    var customModel by remember { mutableStateOf(prefs.customAiModel) }
    var customKeySet by remember { mutableStateOf(prefs.customAiKey.isNotBlank()) }
    var customSymbols by remember { mutableStateOf(prefs.customSymbols) }
    var blueAccents by remember { mutableStateOf(prefs.blueAccents) }
    var updateState by remember { mutableStateOf<UpdateState?>(null) }
    var retryUpdate by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingApk by remember { mutableStateOf<java.io.File?>(null) }
    var originalKeySize by remember { mutableStateOf(prefs.originalKeySize) }
    var soundPackChoice by remember { mutableStateOf(prefs.soundPack) }
    var hapticPatternChoice by remember { mutableStateOf(prefs.hapticPattern) }
    var animationChoice by remember { mutableStateOf(prefs.keyPressAnimation) }
    var speedChoice by remember { mutableStateOf(prefs.animationSpeed) }
    var fontChoice by remember { mutableStateOf(prefs.keyFont) }
    val previewFeedback = remember { com.jboard.keyboard.audio.AudioHapticFeedback(context) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { previewFeedback.release() } }
    val soundPackNames = remember { linkedMapOf("ios" to "Jboard", "soft" to "Soft", "typewriter" to "Typewriter", "mechanical" to "Mechanical", "bubble" to "Bubble") }
    val hapticPatternNames = remember { linkedMapOf("ios" to "Jboard Tick", "crisp" to "Crisp", "soft" to "Soft", "strong" to "Strong", "double" to "Double Tap", "custom" to "Custom") }
    val speedNames = remember { linkedMapOf("normal" to "Normal (Jboard)", "fast" to "Fast", "slow" to "Slow", "off" to "Off") }
    val animationNames = remember { linkedMapOf("ios" to "Classic (Letter Preview)", "bounce" to "Bounce", "glow" to "Glow", "classic" to "Classic Android") }
    var learnedCount by remember { mutableStateOf(com.jboard.keyboard.dictionary.UserDictionaryDb.getInstance(context).learnedWordCount()) }
    var sheetSpec by remember { mutableStateOf<JboardActionSheetSpec?>(null) }
    var showFontSheet by remember { mutableStateOf(false) }
    var fontListTick by remember { mutableStateOf(0) }
    fun fontOptions(): List<FontOption> =
        com.jboard.keyboard.view.Motion.FONTS.map { (id, name) -> FontOption(id, name, com.jboard.keyboard.view.Motion.typefaceFor(id), false) } +
            com.jboard.keyboard.settings.CustomFonts.list(context).mapNotNull { f ->
                com.jboard.keyboard.settings.CustomFonts.load(f.file)?.let { FontOption(f.id, f.name, it, true) }
            }
    fun fontName(id: String): String = com.jboard.keyboard.view.Motion.FONTS[id]
        ?: com.jboard.keyboard.settings.CustomFonts.fileFor(context, id)?.let { com.jboard.keyboard.settings.CustomFonts.displayName(it) } ?: "Default"
    val fontLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        when (val r = com.jboard.keyboard.settings.CustomFonts.import(context, uri)) {
            is com.jboard.keyboard.settings.CustomFonts.Result.Ok -> { fontChoice = r.font.id; prefs.keyFont = r.font.id; fontListTick++ }
            is com.jboard.keyboard.settings.CustomFonts.Result.Failed -> alertSpec = IOSAlertSpec(
                title = "Couldn't Use This Font",
                message = when (r.problem) {
                    com.jboard.keyboard.settings.CustomFonts.Problem.NOT_A_FONT -> "That file isn't a font Android can use. Pick a .ttf or .otf font file."
                    com.jboard.keyboard.settings.CustomFonts.Problem.TOO_BIG -> "That font is over 10 MB. Pick a smaller font file."
                    com.jboard.keyboard.settings.CustomFonts.Problem.NO_LETTERS -> "That font doesn't have the letters the keys need (it may be a symbol or icon font)."
                    com.jboard.keyboard.settings.CustomFonts.Problem.UNREADABLE -> "Couldn't open that file. Try saving it to your phone first, then import it again."
                },
                confirmText = "OK"
            )
        }
    }
    var geminiModelName by remember { mutableStateOf(prefs.geminiModel) }
    val modelScope = androidx.compose.runtime.rememberCoroutineScope()
    var loadingModels by remember { mutableStateOf<String?>(null) }
    /** Loads the models this key can use and shows them; typing a name stays possible. */
    fun pickModel(provider: String, key: String, url: String, current: String, onPick: (String) -> Unit) {
        fun typeIt(reason: String?) {
            alertSpec = IOSAlertSpec(
                title = "Model",
                message = listOfNotNull(reason?.let { com.jboard.keyboard.i18n.tr(it) }, com.jboard.keyboard.i18n.tr("The model's name on that server, e.g. gpt-4o-mini, llama3.2 or qwen2.5:7b")).joinToString("\n\n"),
                inputInitial = current, inputHint = "gpt-4o-mini",
                confirmText = "Save", dismissText = "Cancel",
                onConfirm = { v -> if (v.isNotBlank()) onPick(v.trim()) }
            )
        }
        if (loadingModels != null) return
        loadingModels = provider
        modelScope.launch {
            val r = com.jboard.keyboard.writingtools.GeminiWritingToolsClient(context).listModels(provider, key, url)
            loadingModels = null
            r.onSuccess { models ->
                val list = models.take(300)
                sheetSpec = JboardActionSheetSpec(
                    title = "Model",
                    options = list + "Type a model name…",
                    selectedIndex = list.indexOf(current)
                ) { which -> if (which < list.size) onPick(list[which]) else typeIt(null) }
            }.onFailure { e -> typeIt(com.jboard.keyboard.writingtools.AiErrors.message(e)) }
        }
    }
    var aiPreset by remember { mutableStateOf(com.jboard.keyboard.writingtools.AiPresets.byId(prefs.aiPreset)) }

    var clipboardHistory by remember { mutableStateOf(prefs.clipboardHistoryEnabled) }
    var clipboardAutoSuggest by remember { mutableStateOf(prefs.clipboardAutoSuggest) }

    var translationEnabled by remember { mutableStateOf(prefs.translationEnabled) }
    var showDownloads by remember { mutableStateOf(false) }
    var showLayoutEditor by remember { mutableStateOf(false) }
    var shareSummary by remember { mutableStateOf<com.jboard.keyboard.settings.ShareSetup.Summary?>(null) }
    /** A setup from a link: ask first, apply, then offer Undo. */
    fun offerImport(code: String?) {
        val setup = code?.let { com.jboard.keyboard.settings.ShareSetup.parse(it) }
        if (setup == null) {
            alertSpec = IOSAlertSpec(title = "Not a Setup Link", message = "Copy a whole Jboard Keyboard setup link (it starts with jboard://setup) and try again.", confirmText = "OK")
            return
        }
        val sm = com.jboard.keyboard.settings.ShareSetup.summarize(setup)
        alertSpec = IOSAlertSpec(
            title = "Use This Setup?",
            message = importMessage(sm),
            confirmText = "Use Setup", dismissText = "Cancel"
        ) {
            val before = com.jboard.keyboard.settings.ShareSetup.apply(context, setup)
            appearance = appearanceStore.load()
            alertSpec = IOSAlertSpec(
                title = "Setup Imported",
                message = "The keyboard uses it now. Open the keyboard to see it.",
                confirmText = "Done", neutralText = "Undo",
                onNeutral = { com.jboard.keyboard.settings.ShareSetup.apply(context, before); appearance = appearanceStore.load() }
            )
        }
    }
    LaunchedEffect(Unit) { SharedSetupStart.pendingCode?.let { SharedSetupStart.pendingCode = null; offerImport(it) } }
    var downloadedItems by remember { mutableStateOf(com.jboard.keyboard.settings.DownloadedPacks.list(context)) }
    var iosEmojiOn by remember { mutableStateOf(prefs.iosEmojiFont) }
    var emojiFontHere by remember { mutableStateOf(com.jboard.keyboard.settings.Packs.isAvailable(context, com.jboard.keyboard.settings.Packs.EMOJI_FONT)) }
    var emojiFontBusy by remember { mutableStateOf(com.jboard.keyboard.settings.Packs.isDownloading(com.jboard.keyboard.settings.Packs.EMOJI_FONT)) }
    fun downloadEmojiFont(then: () -> Unit) {
        emojiFontBusy = true
        com.jboard.keyboard.settings.Packs.download(context, com.jboard.keyboard.settings.Packs.EMOJI_FONT) { ok ->
            emojiFontBusy = false
            emojiFontHere = ok
            com.jboard.keyboard.emoji.EmojiTextView.reset()
            if (ok) then() else Toast.makeText(context, com.jboard.keyboard.i18n.tr("Download failed. Check your connection and try again."), Toast.LENGTH_LONG).show()
        }
    }
    /** zFont flow: never touches a phone that already shows Jboard emoji; glass dialogs only. */
    fun runIosEmojiApply() {
        when (ZFontAutomator.apply(context)) {
            ZFontAutomator.ApplyResult.NEEDS_FONT -> alertSpec = IOSAlertSpec(
                title = "Download Jboard Emoji?",
                message = "The Jboard emoji font ({0} MB) is downloaded once, then zFont 3 can apply it.".replace("{0}", com.jboard.keyboard.settings.Packs.sizeMb(context, com.jboard.keyboard.settings.Packs.EMOJI_FONT).toString()),
                confirmText = "Download", dismissText = "Cancel",
                onConfirm = { _ -> downloadEmojiFont { runIosEmojiApply() } }
            )
            ZFontAutomator.ApplyResult.ALREADY_IOS -> alertSpec = IOSAlertSpec(
                title = "Already Jboard Emoji",
                message = "Your phone already shows Jboard emoji, so nothing was changed.",
                confirmText = "OK"
            )
            ZFontAutomator.ApplyResult.NEEDS_ZFONT -> alertSpec = IOSAlertSpec(
                title = "Get zFont 3",
                message = "zFont 3 (free on Google Play) applies the Jboard emoji to every app, without root, on Samsung, Xiaomi, OPPO, realme, OnePlus and vivo. Install it, then tap Auto-Apply again.",
                confirmText = "Install zFont 3", dismissText = "Cancel",
                neutralText = "How It Works",
                onNeutral = { alertSpec = IOSAlertSpec(title = "Jboard Emoji Guide", message = DeviceDetector.getOEMGuideDetails(), confirmText = "Got It") },
                onConfirm = { _ -> ZFontAutomator.openPlayStore(context) }
            )
            ZFontAutomator.ApplyResult.OPENED_ZFONT -> alertSpec = IOSAlertSpec(
                title = "Finish in zFont 3",
                message = "If zFont 3 doesn't show the Jboard emoji font by itself: open its Local tab (or the folder icon), go to Downloads and pick {0}, then tap Apply and follow its steps for your phone.\n\nzFont 3 can change emoji on Samsung, Xiaomi, OPPO, realme, OnePlus and vivo. Pixel and other stock Android phones don't allow it without root; there, the emoji inside this keyboard are still Classic style."
                    .replace("{0}", ZFontAutomator.FONT_FILE_NAME),
                confirmText = "Got It"
            )
            ZFontAutomator.ApplyResult.FAILED -> alertSpec = IOSAlertSpec(
                title = "Couldn't Open zFont 3",
                message = "Open zFont 3 yourself, go to its Local tab and pick {0} from Downloads.".replace("{0}", ZFontAutomator.FONT_FILE_NAME),
                confirmText = "OK"
            )
        }
    }
    var targetLanguage by remember { mutableStateOf(prefs.translationTargetChoice ?: if (prefs.appLanguage != "system") "app" else "es") }
    var sourceLanguage by remember { mutableStateOf(prefs.translationSourceLang) }
    var translateKey by remember { mutableStateOf(prefs.translateKey) }

    // Classic-style action sheets & alerts (replace the old system AlertDialogs)

    val sectionJumps = remember { SectionJumps() }
    var overlay by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    val dialogs = remember { SettingsDialogs({ sheetSpec = it }, { alertSpec = it }, { overlay = it }) }

    var knownLatest by remember { mutableStateOf(prefs.lastKnownLatestVersion) }
    /** Software Update › Check (also run by the "Update available" banner). */
    fun runUpdateCheck() {
        if (isCheckingUpdate || updateProgress in 0..99) return
            isCheckingUpdate = true
            updateSubtitle = "Checking for releases…"
            AppUpdateChecker.check(
                currentVersion = currentVersion,
                debug = AppUpdateChecker.isDebugBuild(context),
                onResult = { info ->
                    isCheckingUpdate = false
                    val version = info.latestVersion
                    prefs.lastKnownLatestVersion = info.latestVersion
                    prefs.lastUpdateCheckAt = System.currentTimeMillis()
                    knownLatest = info.latestVersion
                    val downloadAction: (String) -> Unit = { url ->
                        updateSubtitle = "Downloading update…"
                        updateProgress = 0
                        updateState = UpdateState.Downloading(version, 0)
                        AppUpdateChecker.downloadAndInstall(
                            context = context,
                            downloadUrl = url,
                            onProgress = { p -> updateProgress = p; updateState = UpdateState.Downloading(version, p) },
                            onConflict = { apk ->
                                updateProgress = -1
                                updateState = null
                                updateSubtitle = "Reinstall required"
                                alertSpec = IOSAlertSpec(
                                    title = "Remove Old Version First",
                                    message = "This update is signed with a different key than the installed copy, and Android never installs over that. Tap Continue and the app does the rest:\n\n1. All your settings, themes, key images, shortcuts and learned words are backed up to Downloads.\n2. The update is saved to Downloads.\n3. Android asks to remove the old copy.\n\nThen open the saved APK, and in the new app tap Settings › Restore Backup.",
                                    confirmText = "Continue",
                                    dismissText = "Cancel",
                                    // (A trailing lambda here went to onNeutral, so Continue did nothing.)
                                    onConfirm = { _ ->
                                    val saved = AppUpdateChecker.startConflictResolution(context, apk)
                                    Toast.makeText(
                                        context,
                                        if (saved != null) "Backup + update saved to Downloads" else "Backup saved. After uninstalling, download the APK from GitHub Releases",
                                        Toast.LENGTH_LONG
                                    ).show()
                                })
                            },
                            onNeedsPermission = { apk ->
                                updateProgress = -1
                                pendingApk = apk
                                updateState = UpdateState.NeedsPermission(version)
                            },
                            onInstalling = {
                                updateProgress = -1
                                updateSubtitle = "Installing update…"
                                updateState = UpdateState.Installing(version)
                            },
                            onError = { err ->
                                updateProgress = -1
                                updateSubtitle = "Download failed"
                                updateState = UpdateState.Failed(version, err)
                            }
                        )
                    }
                    retryUpdate = { info.apkDownloadUrl?.let(downloadAction) }

                    if (info.hasUpdate && info.apkDownloadUrl != null) {
                        updateSubtitle = "Update available: ${info.latestVersion}"
                        updateState = UpdateState.Available(info.latestVersion, info.apkSizeBytes, updateHighlights(info.releaseNotes))
                    } else if (info.apkDownloadUrl != null) {
                        updateSubtitle = "Jboard Keyboard is up to date (${info.latestVersion})"
                        alertSpec = IOSAlertSpec(
                            title = "Latest Version Installed",
                            message = "You have the latest version (${info.latestVersion}). Would you like to reinstall or update from the latest build?",
                            confirmText = "Reinstall",
                            dismissText = "Cancel",
                            neutralText = "Browser",
                            onConfirm = { downloadAction(info.apkDownloadUrl) },
                            onNeutral = { AppUpdateChecker.openInBrowser(context, info.apkDownloadUrl) }
                        )
                    } else {
                        updateSubtitle = "Jboard Keyboard is up to date (v$currentVersion)"
                        Toast.makeText(context, com.jboard.keyboard.i18n.tr("Jboard Keyboard is up to date (v$currentVersion)"), Toast.LENGTH_SHORT).show()
                    }
                },
                onError = { err ->
                    isCheckingUpdate = false
                    updateSubtitle = "Check failed"
                    Toast.makeText(context, com.jboard.keyboard.i18n.tr("Unable to check updates: $err"), Toast.LENGTH_SHORT).show()
                }
            )
    }

    // 1.6.2: categories in the bottom tab bar, each with its own scroll position.
    var tab by rememberSaveable { mutableStateOf(SettingsStart.tab?.also { SettingsStart.tab = null } ?: SettingsTab.KEYBOARD) }
    val scrollStates = SettingsTab.entries.associateWith { rememberScrollState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (IosEmojiStart.pending) { IosEmojiStart.pending = false; tab = SettingsTab.TOOLS; runIosEmojiApply() } }
    /** Opens [section]'s tab and scrolls to its header. */
    fun openSection(section: String) {
        tab = tabOfSection(section)
        scope.launch {
            kotlinx.coroutines.delay(260)
            val y = sectionJumps.offsets[section] ?: return@launch
            scrollStates.getValue(tabOfSection(section)).animateScrollTo((y - 24).toInt().coerceAtLeast(0))
        }
    }
    val banners = listOf(
        SettingsBanner("customize", com.jboard.keyboard.R.drawable.banner_customizable, "Keyboard Style") { openSection("Keyboard Style") }
    )

    androidx.compose.runtime.CompositionLocalProvider(LocalSectionJumps provides sectionJumps) {
    Box(Modifier.fillMaxSize()) {
        GlassBackdrop(dark)
        androidx.compose.runtime.CompositionLocalProvider(LocalRowIcons provides true) {
        val t = tab
        androidx.compose.runtime.key(t) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollStates.getValue(t))
                .statusBarsPadding()
                .testTag("page_${t.name}")
        ) {
            SettingsLargeTitle(t.label)
            if (t == SettingsTab.KEYBOARD) {
            // App Language: first thing in Settings, so anyone can find it without reading English.
            JboardSectionHeader(title = "App Language")
            JboardGroupedCard {
                val langs = com.jboard.keyboard.i18n.I18n.LANGUAGES
                val choice = prefs.appLanguage
                JboardSettingsActionRow(
                    title = "🌐  App Language",
                    trailingText = if (choice == "system") "System Language" else langs.firstOrNull { it.first == choice }?.second ?: "English",
                    onClick = {
                        sheetSpec = JboardActionSheetSpec(
                            title = "App Language",
                            options = listOf("System Language") + langs.map { it.second },
                            selectedIndex = if (choice == "system") 0 else langs.indexOfFirst { it.first == choice } + 1
                        ) { which -> onLanguage(if (which == 0) "system" else langs[which - 1].first) }
                    },
                    showDivider = false
                )
            }

            KeyboardStatusCard()
            Spacer(modifier = Modifier.height(4.dp))

            // Section 2: Appearance
            JboardSectionHeader(title = "Appearance")
            JboardGroupedCard {
                JboardSettingsActionRow(
                    title = "Theme",
                    trailingText = themeMode.name.lowercase().replaceFirstChar { it.uppercase() },
                    onClick = {
                        sheetSpec = JboardActionSheetSpec(
                            title = "Select Theme",
                            options = listOf("Match System", "Classic Light", "Classic Dark"),
                            selectedIndex = when (themeMode) {
                                ThemeMode.SYSTEM -> 0
                                ThemeMode.LIGHT -> 1
                                ThemeMode.DARK -> 2
                            }
                        ) { which ->
                            val newMode = when (which) {
                                1 -> ThemeMode.LIGHT
                                2 -> ThemeMode.DARK
                                else -> ThemeMode.SYSTEM
                            }
                            themeMode = newMode
                            prefs.themeMode = newMode
                        }
                    }
                )
                JboardSettingsToggleRow(
                    title = "Blue Accents",
                    subtitle = "Classic Jboard blue for the action key and the swipe trail, instead of graphite",
                    checked = blueAccents,
                    onCheckedChange = { blueAccents = it; prefs.blueAccents = it }
                )
                JboardSettingsToggleRow(
                    title = "Character Preview",
                    subtitle = "Show the enlarged letter above your finger",
                    checked = keyPopups,
                    onCheckedChange = {
                        keyPopups = it
                        prefs.keyPopupsEnabled = it
                    },
                    showDivider = false
                )
            }

            KeyboardStyleSection(prefs, appearance) {
                appearance = it
                appearanceStore.save(it)
            }
            LookExtrasSection(prefs, appearance, dialogs) {
                appearance = it
                appearanceStore.save(it)
            }

            JboardSectionHeader(title = "Size & Position")
            KeyboardPreview(prefs, appearance, sizeKey = listOf(keyHeight, widthPercent, horizontalBias, bottomSpacing, spaceBelow, oneHanded, dictationEnabled, blueAccents, originalKeySize, fontChoice, showLayoutEditor, keysBelow, toolsKey, emojiKeyInRow))
            Spacer(modifier = Modifier.height(10.dp))
            JboardGroupedCard {
                JboardSettingsSliderRow(
                    title = "Keyboard Height",
                    value = keyHeight * 100f,
                    valueRange = 70f..140f,
                    onValueChange = {
                        val factor = it / 100f
                        keyHeight = factor
                        prefs.keyboardHeightFactor = factor
                    },
                    valueDisplay = "${(keyHeight * 100).toInt()}%"
                )
                JboardSettingsToggleRow(
                    title = "Original Key Size",
                    subtitle = "Keys as in 1.5.6: a little narrower and taller, with more space between them",
                    checked = originalKeySize,
                    onCheckedChange = { originalKeySize = it; prefs.originalKeySize = it }
                )
                JboardSettingsSliderRow(
                    title = "Keyboard Width",
                    value = widthPercent.toFloat(),
                    valueRange = 50f..100f,
                    onValueChange = {
                        widthPercent = it.toInt()
                        prefs.keyboardWidthPercent = it.toInt()
                        widthManual = true
                    },
                    valueDisplay = when {
                        widthPercent >= 100 && !widthManual -> "Auto"
                        widthPercent >= 100 -> "Full Width"
                        else -> "$widthPercent%"
                    }
                )
                if (widthManual) JboardSettingsActionRow(
                    title = "Automatic Width",
                    subtitle = "Let the keyboard pick a comfortable width on wide screens (foldables, tablets, landscape)",
                    showChevron = false,
                    onClick = { prefs.resetKeyboardWidth(); widthPercent = 100; widthManual = false }
                )
                if (widthPercent < 100) {
                    JboardSettingsSliderRow(
                        title = "Horizontal Position",
                        value = horizontalBias.toFloat(),
                        valueRange = -100f..100f,
                        onValueChange = {
                            horizontalBias = it.toInt()
                            prefs.keyboardHorizontalBias = it.toInt()
                        },
                        valueDisplay = when {
                            horizontalBias < -10 -> "Left"
                            horizontalBias > 10 -> "Right"
                            else -> "Center"
                        }
                    )
                }
                JboardSettingsSliderRow(
                    title = "Bottom Offset",
                    value = bottomSpacing.toFloat(),
                    valueRange = 0f..48f,
                    onValueChange = {
                        bottomSpacing = it.toInt()
                        prefs.bottomSpacingDp = it.toInt()
                    },
                    valueDisplay = "${bottomSpacing}dp"
                )
                // The empty chin under the space-bar row (Reddit: "can't remove the space below").
                JboardSettingsSliderRow(
                    title = "Space Below the Keys",
                    value = spaceBelow.toFloat(),
                    valueRange = 0f..100f,
                    onValueChange = {
                        spaceBelow = it.toInt()
                        prefs.spaceBelowPercent = it.toInt()
                    },
                    valueDisplay = if (spaceBelow >= 100) "Normal" else if (spaceBelow <= 0) "None" else "$spaceBelow%"
                )
                Text(
                    if (com.jboard.keyboard.service.JboardInputMethodService.usesGestureNavigation(context))
                        "Lower it to bring the space bar closer to the bottom edge. To remove the bar under the keys completely, turn off Keys Below the Keyboard in Languages & Layouts."
                    else "Lower it to bring the space bar closer to the bottom. The three navigation buttons keep their own space; with gesture navigation the keys can go all the way down.",
                    fontSize = 13.sp, color = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                )
                var oneHandedWidth by remember { mutableIntStateOf(prefs.oneHandedWidthPercent) }
                var splitInLand by remember { mutableStateOf(prefs.splitInLandscape) }
                var splitGap by remember { mutableIntStateOf(prefs.splitGapPercent) }
                var landFloatingWidth by remember { mutableIntStateOf(prefs.landscapeFloatingWidthPercent) }
                var floatingAlpha by remember { mutableIntStateOf(prefs.floatingAlphaPercent) }

                JboardSettingsActionRow(
                    title = "One-Handed Keyboard",
                    trailingText = when (oneHanded) {
                        com.jboard.keyboard.layout.OneHandedMode.LEFT_DOCKED -> "Left"
                        com.jboard.keyboard.layout.OneHandedMode.RIGHT_DOCKED -> "Right"
                        else -> "Off"
                    },
                    onClick = {
                        val modes = com.jboard.keyboard.layout.OneHandedMode.entries
                        sheetSpec = JboardActionSheetSpec(
                            title = "One-Handed Keyboard",
                            options = listOf("Off", "Left", "Right"),
                            selectedIndex = modes.indexOf(oneHanded)
                        ) { which ->
                            oneHanded = modes[which]
                            prefs.oneHandedMode = modes[which]
                        }
                    }
                )
                if (oneHanded != com.jboard.keyboard.layout.OneHandedMode.NORMAL) {
                    JboardSettingsSliderRow(
                        title = "One-Handed Width",
                        value = oneHandedWidth.toFloat(),
                        valueRange = 70f..92f,
                        onValueChange = { oneHandedWidth = it.toInt(); prefs.oneHandedWidthPercent = oneHandedWidth },
                        valueDisplay = "$oneHandedWidth%"
                    )
                }
                JboardSettingsToggleRow(
                    title = "Split Keyboard",
                    subtitle = "Splits keys toward both thumbs on tablets, foldables, and wide landscape screens.",
                    checked = splitKeyboard,
                    onCheckedChange = {
                        splitKeyboard = it
                        prefs.splitKeyboard = it
                    }
                )
                if (splitKeyboard) {
                    JboardSettingsToggleRow(
                        title = "Split in Phone Landscape",
                        subtitle = "Enable split layout automatically when rotating phone horizontally",
                        checked = splitInLand,
                        onCheckedChange = { splitInLand = it; prefs.splitInLandscape = it }
                    )
                    JboardSettingsSliderRow(
                        title = "Split Center Gap",
                        value = splitGap.toFloat(),
                        valueRange = 10f..40f,
                        onValueChange = { splitGap = it.toInt(); prefs.splitGapPercent = splitGap },
                        valueDisplay = "$splitGap%"
                    )
                }
                JboardSettingsToggleRow(
                    title = "Floating Keyboard",
                    subtitle = "Draggable keyboard on phones, landscape, and tablets. Tap ⤓ on the handle to dock back.",
                    checked = floating,
                    onCheckedChange = { floating = it; prefs.floatingKeyboard = it },
                    showDivider = floating
                )
                if (floating) {
                    JboardSettingsSliderRow(
                        title = "Floating Width",
                        value = floatingWidth.toFloat(),
                        valueRange = 55f..100f,
                        onValueChange = { floatingWidth = it.toInt(); prefs.floatingWidthPercent = it.toInt() },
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
            Spacer(modifier = Modifier.height(12.dp))
            SizeExtrasSection(prefs)

            // Section 3: Audio & Haptics
            JboardSectionHeader(title = "Key Sounds & Haptics")
            JboardGroupedCard {
                JboardSettingsToggleRow(
                    title = "Keystroke Sounds",
                    checked = soundEnabled,
                    onCheckedChange = {
                        soundEnabled = it
                        prefs.soundEnabled = it
                    }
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
                        title = "Sound",
                        trailingText = soundPackNames[soundPackChoice] ?: "Jboard",
                        onClick = {
                            val keys = soundPackNames.keys.toList()
                            sheetSpec = JboardActionSheetSpec(
                                title = "Sound",
                                options = keys.map { soundPackNames[it]!! },
                                selectedIndex = keys.indexOf(soundPackChoice)
                            ) { which ->
                                soundPackChoice = keys[which]; prefs.soundPack = soundPackChoice
                                previewFeedback.soundPack = soundPackChoice
                                previewFeedback.preview(sound = true, haptic = false, volumePercent = soundVolume)
                            }
                        }
                    )
                }
                JboardSettingsToggleRow(
                    title = "Haptic Feedback",
                    subtitle = "Crisp micro-click haptic feedback replication",
                    checked = hapticsEnabled,
                    onCheckedChange = {
                        hapticsEnabled = it
                        prefs.hapticsEnabled = it
                    }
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
                        trailingText = hapticPatternNames[hapticPatternChoice] ?: "Jboard Tick",
                        onClick = {
                            val keys = hapticPatternNames.keys.toList()
                            sheetSpec = JboardActionSheetSpec(
                                title = "Vibration Pattern",
                                options = keys.map { hapticPatternNames[it]!! },
                                selectedIndex = keys.indexOf(hapticPatternChoice)
                            ) { which ->
                                hapticPatternChoice = keys[which]; prefs.hapticPattern = hapticPatternChoice
                                previewFeedback.hapticPattern = hapticPatternChoice
                                previewFeedback.customPulseMs = hapticCustomMs
                                previewFeedback.preview(sound = false, haptic = true, intensityPercent = hapticsIntensity)
                            }
                        }
                    )
                    if (hapticPatternChoice == "custom") {
                        JboardSettingsSliderRow(
                            title = "Pulse Length",
                            value = hapticCustomMs.toFloat(),
                            valueRange = 4f..60f,
                            onValueChange = {
                                hapticCustomMs = it.toInt()
                                prefs.hapticCustomMs = hapticCustomMs
                                previewFeedback.hapticPattern = "custom"
                                previewFeedback.customPulseMs = hapticCustomMs
                                previewFeedback.preview(sound = false, haptic = true, intensityPercent = hapticsIntensity)
                            },
                            valueDisplay = "$hapticCustomMs ms"
                        )
                    }
                }
                JboardSettingsActionRow(
                    title = "Typing Animation",
                    subtitle = "What a key does when you tap it",
                    trailingText = animationNames[animationChoice] ?: "Jboard",
                    onClick = {
                        val keys = animationNames.keys.toList()
                        sheetSpec = JboardActionSheetSpec(
                            title = "Typing Animation",
                            options = keys.map { animationNames[it]!! },
                            selectedIndex = keys.indexOf(animationChoice)
                        ) { which -> animationChoice = keys[which]; prefs.keyPressAnimation = animationChoice }
                    }
                )
                JboardSettingsActionRow(
                    title = "Animation Speed",
                    subtitle = "How fast keys, popups and menus animate",
                    trailingText = speedNames[speedChoice] ?: "Normal (Jboard)",
                    onClick = {
                        val keys = speedNames.keys.toList()
                        sheetSpec = JboardActionSheetSpec(
                            title = "Animation Speed",
                            options = keys.map { speedNames[it]!! },
                            selectedIndex = keys.indexOf(speedChoice)
                        ) { which -> speedChoice = keys[which]; prefs.animationSpeed = speedChoice }
                    }
                )
                JboardSettingsActionRow(
                    title = "Key Font",
                    subtitle = "The lettering on the keys",
                    trailingText = fontName(fontChoice),
                    showDivider = false,
                    onClick = { showFontSheet = true }
                )
            }

            }
            if (t == SettingsTab.TYPING) {
            // Section 4: Typing & Autocorrect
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
                    subtitle = "Fix adjacent-key typos in Vietnamese and Korean only when confident",
                    checked = viKoSpatialAutocorrect,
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
                    title = "Predictive Text Bar",
                    subtitle = "Show 3-column Jboard suggestion strip",
                    checked = predictiveText,
                    onCheckedChange = {
                        predictiveText = it
                        prefs.predictiveTextEnabled = it
                    }
                )
                JboardSettingsToggleRow(
                    title = "Glide / Gesture Typing",
                    subtitle = "Continuous swipe gestures across letters",
                    checked = gestureTyping,
                    onCheckedChange = {
                        gestureTyping = it
                        prefs.gestureTypingEnabled = it
                    }
                )
                if (gestureTyping) JboardSettingsToggleRow(
                    title = "Show Swipe Trail",
                    subtitle = "Draw a line behind your finger while you glide",
                    checked = glideTrail,
                    onCheckedChange = { glideTrail = it; prefs.showGlideTrail = it }
                )
                JboardSettingsSliderRow(
                    title = "Long-Press Delay",
                    value = longPressDelay.toFloat(),
                    valueRange = 100f..900f,
                    onValueChange = { longPressDelay = (it / 25f).toInt() * 25; prefs.longPressDelayMs = longPressDelay },
                    valueDisplay = "$longPressDelay ms"
                )
                JboardSettingsActionRow(
                    title = "Your Symbols",
                    subtitle = customSymbols.ifBlank { "An extra row of your own symbols on the #+= page" },
                    onClick = {
                        alertSpec = IOSAlertSpec(
                            title = "Your Symbols",
                            message = "Up to 10 characters or emoji, shown as their own row on the #+= page. Leave empty to remove the row.",
                            inputInitial = customSymbols, inputHint = "→✓°©§¶∞≈",
                            confirmText = "Save", dismissText = "Cancel",
                            onConfirm = { v ->
                                prefs.customSymbols = com.jboard.keyboard.layout.KeyboardLayoutFactory.symbolList(v).joinToString("")
                                customSymbols = prefs.customSymbols
                            }
                        )
                    }
                )
                JboardSettingsActionRow(
                    title = "Remap Keys",
                    subtitle = "Make any letter key type something else: open Customize Keys and pick a key",
                    trailingText = prefs.keyRemap.size.takeIf { it > 0 }?.toString(),
                    onClick = {
                        context.startActivity(Intent(context, com.jboard.keyboard.settings.KeyCustomizationActivity::class.java))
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
                JboardSettingsToggleRow(
                    title = "Spacebar Cursor Trackpad",
                    subtitle = "Hold spacebar and drag to smoothly move cursor",
                    checked = spacebarTrackpad,
                    onCheckedChange = {
                        spacebarTrackpad = it
                        prefs.spacebarTrackpadEnabled = it
                    }
                )
                JboardSettingsActionRow(
                    title = "Spell Check in Apps",
                    subtitle = "Red underlines and fixes in other apps: choose Jboard Keyboard as Android's spell checker",
                    onClick = {
                        val intents = listOf(
                            android.content.Intent("android.settings.SPELL_CHECKER_SETTINGS"),
                            android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS),
                            android.content.Intent(android.provider.Settings.ACTION_LOCALE_SETTINGS)
                        )
                        for (i in intents) {
                            try { context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); break } catch (_: Exception) {}
                        }
                    }
                )
                val spaceSwipeModes = listOf(
                    KeyboardPreferences.SPACE_SWIPE_LANGUAGE to "Switch Language",
                    KeyboardPreferences.SPACE_SWIPE_CURSOR to "Move Cursor",
                    KeyboardPreferences.SPACE_SWIPE_OFF to "Off"
                )
                val spaceSwipeSubtitle = when (spaceSwipeAction) {
                    KeyboardPreferences.SPACE_SWIPE_LANGUAGE ->
                        if (enabledLanguages.size <= 1) {
                            "Swipe spacebar left/right to switch languages (enable 2+ keyboards in Keyboards). Hold spacebar still opens cursor trackpad."
                        } else {
                            "Swipe spacebar left/right to switch languages. Hold spacebar still opens cursor trackpad."
                        }
                    KeyboardPreferences.SPACE_SWIPE_CURSOR ->
                        "Slide along the spacebar to move the cursor immediately, without holding first. Hold spacebar also opens trackpad."
                    else ->
                        "Horizontal spacebar swipe is off. Hold spacebar still opens cursor trackpad when enabled."
                }
                JboardSettingsActionRow(
                    title = "Spacebar Swipe Action",
                    subtitle = spaceSwipeSubtitle,
                    trailingText = spaceSwipeModes.firstOrNull { it.first == spaceSwipeAction }?.second ?: "Move Cursor",
                    onClick = {
                        sheetSpec = JboardActionSheetSpec(
                            title = "Spacebar Swipe Action",
                            options = spaceSwipeModes.map { it.second },
                            selectedIndex = spaceSwipeModes.indexOfFirst { it.first == spaceSwipeAction }.coerceAtLeast(0)
                        ) { which ->
                            spaceSwipeAction = spaceSwipeModes[which].first
                            prefs.spaceSwipeAction = spaceSwipeAction
                        }
                    }
                )
                JboardSettingsToggleRow(
                    title = "Swipe to Undo and Redo",
                    subtitle = "Swipe left across the prediction bar to undo, right to redo",
                    checked = swipeUndo,
                    onCheckedChange = { swipeUndo = it; prefs.swipeUndoRedo = it }
                )
                JboardSettingsToggleRow(
                    title = "Drag Selected Text",
                    subtitle = "With text selected, hold the space bar and slide to move it (no copy or cut). Rest a second finger to select",
                    checked = dragSel,
                    onCheckedChange = { dragSel = it; prefs.dragSelectedText = it }
                )
                JboardSettingsToggleRow(
                    title = "Swipe Left on ⌫ to Delete Words",
                    subtitle = "Drag left from delete to select whole words, let go to delete them",
                    checked = swipeDelete,
                    onCheckedChange = { swipeDelete = it; prefs.swipeToDeleteWords = it },
                    showDivider = false
                )
            }

            TouchAccuracySection(prefs, dialogs)
            TextReplacementSection(prefs, replacements, dialogs)

            PrivacySection(prefs)

            JboardSectionHeader(title = "Dictation")
            JboardGroupedCard {
                JboardSettingsToggleRow(
                    title = "Enable Dictation",
                    subtitle = "Shows the mic under the keys",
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
                            prefs.dictationEngine = com.jboard.keyboard.dictation.VoiceDictationEngine.Engine.AUTO
                        }
                    }
                )
                JboardSettingsToggleRow(
                    title = "Auto-Capitalization",
                    subtitle = "Capitalize the first word of each dictated sentence",
                    checked = dictationAutoPunctuation,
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

            }
            if (t == SettingsTab.LANGUAGES) {
            // Section 5: Languages & Layouts
            JboardSectionHeader(title = "Languages & Layouts")
            JboardGroupedCard {
                JboardSettingsActionRow(
                    title = "Keyboards",
                    subtitle = "Add more than one to get the globe key",
                    trailingText = "${enabledLanguages.size}",
                    onClick = { showLanguagePicker = true },
                    showDivider = true
                )
                JboardSettingsActionRow(
                    title = "Layout Editor",
                    subtitle = "Drag keys to rearrange them, or pick Colemak, Dvorak and more",
                    trailingText = if (LanguageLayout.entries.any { prefs.customLetterRows(it) != null }) "Custom" else "Standard",
                    onClick = { showLayoutEditor = true },
                    showDivider = true
                )
                JboardSettingsActionRow(
                    title = "Downloaded Languages",
                    subtitle = "See and delete autocorrect and prediction downloads",
                    trailingText = downloadedItems.takeIf { it.isNotEmpty() }?.let { com.jboard.keyboard.settings.DownloadedPacks.size(com.jboard.keyboard.settings.DownloadedPacks.totalBytes(it)) },
                    onClick = { downloadedItems = com.jboard.keyboard.settings.DownloadedPacks.list(context); showDownloads = true },
                    showDivider = true
                )
                JboardSettingsToggleRow(
                    title = "Multilingual Typing",
                    subtitle = "Type in any of your keyboards' languages without switching",
                    checked = multilingual,
                    onCheckedChange = {
                        multilingual = it
                        prefs.multilingualTyping = it
                    }
                )
                JboardSettingsToggleRow(
                    title = "Bilingual EN + VI",
                    subtitle = "Type English and Vietnamese together without switching keyboards",
                    checked = bilingualEnVi,
                    onCheckedChange = {
                        bilingualEnVi = it
                        prefs.bilingualEnViEnabled = it
                    }
                )
                JboardSettingsActionRow(
                    title = "Vietnamese Input Method",
                    subtitle = "Choose Telex or VNI for typing Vietnamese accents",
                    trailingText = if (viInputMethod == KeyboardPreferences.VI_INPUT_VNI) "VNI" else "Telex",
                    onClick = {
                        val methods = listOf(
                            KeyboardPreferences.VI_INPUT_TELEX to "Telex",
                            KeyboardPreferences.VI_INPUT_VNI to "VNI"
                        )
                        sheetSpec = JboardActionSheetSpec(
                            title = "Vietnamese Input Method",
                            options = methods.map { it.second },
                            selectedIndex = methods.indexOfFirst { it.first == viInputMethod }.coerceAtLeast(0)
                        ) { which ->
                            viInputMethod = methods[which].first
                            prefs.viInputMethod = viInputMethod
                        }
                    }
                )
                JboardSettingsActionRow(
                    title = "Korean Layout",
                    subtitle = "Choose standard 2-Beolsik or compact 3×4 Cheonjiin",
                    trailingText = if (koLayoutStyle == KeyboardPreferences.KO_LAYOUT_CHEONJIIN) "Cheonjiin" else "2-Beolsik",
                    onClick = {
                        val layouts = listOf(
                            KeyboardPreferences.KO_LAYOUT_2BEOLSIK to "2-Beolsik",
                            KeyboardPreferences.KO_LAYOUT_CHEONJIIN to "Cheonjiin"
                        )
                        sheetSpec = JboardActionSheetSpec(
                            title = "Korean Layout",
                            options = layouts.map { it.second },
                            selectedIndex = layouts.indexOfFirst { it.first == koLayoutStyle }.coerceAtLeast(0)
                        ) { which ->
                            koLayoutStyle = layouts[which].first
                            prefs.koLayoutStyle = koLayoutStyle
                        }
                    }
                )
                JboardSettingsToggleRow(
                    title = "Dedicated Number Row",
                    subtitle = "Display 5th row with numbers 1-0 above QWERTY",
                    checked = showNumberRow,
                    onCheckedChange = {
                        showNumberRow = it
                        prefs.showNumberRow = it
                    }
                )
                JboardSettingsToggleRow(
                    title = "Comma Key (,) Near Spacebar",
                    subtitle = "Place a comma key left of the spacebar",
                    checked = showCommaKey,
                    onCheckedChange = {
                        showCommaKey = it
                        prefs.showCommaKey = it
                    }
                )
                JboardSettingsToggleRow(
                    title = "Period Key (.) Near Spacebar",
                    subtitle = "Place full-stop key next to spacebar",
                    checked = showPeriodKey,
                    onCheckedChange = {
                        showPeriodKey = it
                        prefs.showPeriodKey = it
                    }
                )
                JboardSettingsToggleRow(
                    title = "Gboard-Style Symbols",
                    subtitle = "Number and symbol pages laid out like Gboard instead of Jboard",
                    checked = gboardSymbols,
                    onCheckedChange = { gboardSymbols = it; prefs.gboardSymbols = it }
                )
                JboardSettingsToggleRow(
                    title = "Long-Press for Numbers",
                    subtitle = "Hold q–p for 1–0, with small hints on the keys",
                    checked = longPressNumbers,
                    onCheckedChange = { longPressNumbers = it; prefs.longPressNumbers = it }
                )
                JboardSettingsToggleRow(
                    title = "Long-Press for Symbols",
                    subtitle = "Hold letter keys for symbols, with small hints on the keys",
                    checked = symbolHints,
                    onCheckedChange = { symbolHints = it; prefs.symbolHints = it },
                    showDivider = false
                )
            }
            JboardSectionHeader(title = "Top Bar")
            JboardGroupedCard {
                JboardSettingsToggleRow(
                    title = "Show Top Bar",
                    subtitle = "Show the bar above the keys for suggestions, mic, and clipboard. Off: hides the entire top bar cleanly",
                    checked = showTopBar,
                    onCheckedChange = {
                        showTopBar = it
                        prefs.showTopBar = it
                    }
                )
                if (!showTopBar) {
                    JboardSettingsSliderRow(
                        title = "Top Padding",
                        value = topSpacing.toFloat(),
                        valueRange = 0f..32f,
                        onValueChange = {
                            topSpacing = it.toInt()
                            prefs.topSpacingDp = it.toInt()
                        },
                        valueDisplay = "${topSpacing}dp"
                    )
                }
                JboardSettingsSliderRow(
                    title = "Top Corner Radius",
                    value = topCornerRadius.toFloat(),
                    valueRange = 0f..32f,
                    onValueChange = {
                        topCornerRadius = it.toInt()
                        prefs.topCornerRadiusDp = it.toInt()
                    },
                    valueDisplay = if (topCornerRadius == 0) "0dp" else "${topCornerRadius}dp"
                )
                JboardSettingsToggleRow(
                    title = "Predictive Text",
                    subtitle = "Show word suggestions while typing",
                    enabled = showTopBar,
                    checked = predictiveText,
                    onCheckedChange = {
                        predictiveText = it
                        prefs.predictiveTextEnabled = it
                    }
                )
                JboardSettingsToggleRow(
                    title = "Microphone Button",
                    subtitle = "Show the dictation button on the left of the top bar",
                    enabled = showTopBar,
                    checked = showMicKey,
                    onCheckedChange = {
                        showMicKey = it
                        prefs.showMicKey = it
                    }
                )
                JboardSettingsToggleRow(
                    title = "Clipboard Button",
                    subtitle = "Show the clipboard button on the right of the top bar",
                    enabled = showTopBar,
                    checked = showClipboardButton,
                    onCheckedChange = {
                        showClipboardButton = it
                        prefs.showClipboardButton = it
                    }
                )
                JboardSettingsToggleRow(
                    title = "Tools Button (⋮) in Top Bar",
                    subtitle = "Show a ⋮ button on the top bar for quick tools",
                    enabled = showTopBar,
                    checked = toolsButtonInBar,
                    onCheckedChange = {
                        toolsButtonInBar = it
                        prefs.toolsButtonInBar = it
                    },
                    showDivider = false
                )
            }
            JboardSectionHeader(title = "Bottom Bar")
            JboardGroupedCard {
                JboardSettingsToggleRow(
                    title = "Keys Below the Keyboard",
                    subtitle = "Globe, emoji and mic under the keys like Jboard. Off: hides the bottom bar on both keyboard and emoji",
                    checked = keysBelow,
                    onCheckedChange = { keysBelow = it; prefs.keysBelowKeyboard = it }
                )
                JboardSettingsToggleRow(
                    title = "Emoji Key in Keyboard",
                    subtitle = if (keysBelow) "Next to 123 in the bottom row instead of below the keys"
                        else if (toolsKey) "In the ⋮ Tools key (Keys Below the Keyboard is off)"
                        else "Already in the bottom row (Keys Below the Keyboard is off)",
                    enabled = keysBelow,
                    checked = emojiKeyInRow || !keysBelow,
                    onCheckedChange = {
                        emojiKeyInRow = it
                        prefs.emojiKeyInRow = it
                    }
                )
                JboardSettingsToggleRow(
                    title = "Tools Key (⋮)",
                    subtitle = if (!keysBelow) "One ⋮ key instead of the globe, emoji and mic in the bottom row. Tap it for a small bar with every tool"
                        else "Turn off Keys Below the Keyboard to use it: one ⋮ key then holds the globe, emoji, mic and more",
                    enabled = !keysBelow,
                    checked = toolsKey,
                    onCheckedChange = { toolsKey = it; prefs.toolsKey = it }
                )
                JboardSettingsActionRow(
                    title = "Quick Menu (Hold Emoji / Globe)",
                    subtitle = "Choose and reorder items shown when holding Emoji or Globe",
                    trailingText = "${globeMenuItems.size}",
                    showDivider = false,
                    onClick = {
                        dialogs.overlay {
                            GlobeMenuEditorSheet(
                                current = globeMenuItems,
                                onDone = { picked ->
                                    prefs.globeMenuItems = picked
                                    globeMenuItems = prefs.globeMenuItems
                                    dialogs.close()
                                }
                            )
                        }
                    }
                )
            }
            VietnameseTelexSection(prefs)
            KoreanKeyboardSection(prefs)
            KeysPopupsSection(prefs, dialogs, popupDelay = longPressDelay,
                onPopupDelay = { longPressDelay = it; prefs.longPressDelayMs = it },
                symbolHints = symbolHints,
                onSymbolHints = { symbolHints = it; prefs.symbolHints = it },
                onQuickSymbols = { longPressNumbers = true; symbolHints = true; longPressDelay = prefs.longPressDelayMs })
            WordListsSection(prefs, dialogs)

            }
            if (t == SettingsTab.TOOLS) {
            // Section 6: Clipboard Manager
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
                    title = "Clipboard Button",
                    subtitle = "Opens your history from the prediction bar",
                    checked = showClipboardButton,
                    onCheckedChange = {
                        showClipboardButton = it
                        prefs.showClipboardButton = it
                    }
                )
                JboardSettingsToggleRow(
                    title = "Suggest Recent Clipboard in Strip",
                    checked = clipboardAutoSuggest,
                    onCheckedChange = {
                        clipboardAutoSuggest = it
                        prefs.clipboardAutoSuggest = it
                    }
                )
                ClipboardExpiryRow(prefs, dialogs)
                JboardSettingsActionRow(
                    title = "Clear Clipboard History",
                    showChevron = false,
                    onClick = {
                        ClipboardDatabase(context).clearAll()
                        Toast.makeText(context, com.jboard.keyboard.i18n.tr("Clipboard history cleared"), Toast.LENGTH_SHORT).show()
                    },
                    showDivider = false
                )
            }
            ToolbarSection(prefs, dialogs)

            }
            if (t == SettingsTab.TOOLS) {
            // Section 8: Jboard 26.4 Emojis (Device Adaptive)
            val isNothing = DeviceDetector.isNothingPhone()
            val brandDisplay = DeviceDetector.getBrandDisplayName()
            val shortBrand = DeviceDetector.getShortBrandName()

            JboardSectionHeader(
                title = if (isNothing) "Jboard 26.4 Emojis (Nothing Phone)" else "Jboard 26.4 Emojis ($shortBrand)"
            )
            JboardGroupedCard {
                // 1.6.0: the font is an optional download (tiny APK).
                JboardSettingsToggleRow(
                    title = "Jboard Emoji in Keyboard",
                    subtitle = when {
                        emojiFontBusy -> "Downloading… ({0} MB)".replace("{0}", com.jboard.keyboard.settings.Packs.sizeMb(context, com.jboard.keyboard.settings.Packs.EMOJI_FONT).toString())
                        iosEmojiOn && !emojiFontHere -> "Not downloaded yet. Tap to download ({0} MB)".replace("{0}", com.jboard.keyboard.settings.Packs.sizeMb(context, com.jboard.keyboard.settings.Packs.EMOJI_FONT).toString())
                        else -> "High-resolution color emoji in the emoji keyboard and predictions"
                    },
                    checked = iosEmojiOn,
                    onCheckedChange = { on ->
                        iosEmojiOn = on; prefs.iosEmojiFont = on
                        com.jboard.keyboard.emoji.EmojiTextView.reset()
                        if (on && !emojiFontHere) downloadEmojiFont {}
                    }
                )
                if (!isNothing) {
                    val isZFontInstalled = ZFontAutomator.isZFontInstalled(context)
                    JboardSettingsActionRow(
                        title = "🚀 Auto-Apply Jboard Emojis on $shortBrand",
                        subtitle = if (isZFontInstalled) "Open Jboard color emoji font in zFont 3 1-tap installer" else "Install zFont 3 & auto-apply font in 1 tap",
                        onClick = { runIosEmojiApply() }
                    )
                    JboardSettingsActionRow(
                        title = "How 1-Tap Jboard Emoji Apply Works on $shortBrand",
                        subtitle = "Rootless system guide for $brandDisplay",
                        onClick = {
                            alertSpec = IOSAlertSpec(
                                title = "$brandDisplay Jboard Emoji Guide",
                                message = com.jboard.keyboard.emoji.DeviceDetector.getOEMGuideDetails(),
                                confirmText = "Got It",
                                neutralText = "Install zFont 3",
                                onNeutral = { ZFontAutomator.openPlayStore(context) }
                            )
                        }
                    )
                }

                JboardSettingsActionRow(
                    title = "Export Jboard Emoji Font",
                    subtitle = "Saves the bundled color emoji font directly to Downloads",
                    onClick = {
                        if (!emojiFontHere) { runIosEmojiApply(); return@JboardSettingsActionRow }
                        val path = com.jboard.keyboard.emoji.EmojiStickerHelper.exportEmojiFontToDownloads(context)
                        if (path != null) {
                            alertSpec = IOSAlertSpec(
                                title = "Font Exported Successfully",
                                message = "The color emoji font was saved to:\n\n$path\n\n${if (isNothing) "You can now apply it using zFont 3 with Shizuku (no root needed on Nothing OS) or Magisk." else "You can now apply it via zFont 3 in 1 tap."}"
                            )
                        } else {
                            Toast.makeText(context, com.jboard.keyboard.i18n.tr("Failed to export font"), Toast.LENGTH_SHORT).show()
                        }
                    },
                    showDivider = isNothing
                )

                if (isNothing) {
                    JboardSettingsActionRow(
                        title = "How to Apply Jboard Emojis on Nothing Phone",
                        subtitle = "3-step rootless guide for Nothing OS & all apps",
                        onClick = {
                            alertSpec = IOSAlertSpec(
                                title = "Nothing Phone Jboard Emoji Guide (No Root)",
                                message = "To get Jboard emojis inside Notes, Instagram, and all apps system-wide:\n\n1. Tap 'Export Jboard Emoji Font' above.\n\n2. Install zFont 3 and Shizuku from Google Play.\n\n3. In zFont 3, tap 'Load Custom Font', pick the exported emoji font from your Downloads folder, and tap 'Apply (Shizuku)'.\n\nAll apps across Nothing OS (Notes, Instagram, WhatsApp) will now render color emojis natively!",
                                confirmText = "Got It"
                            )
                        },
                        showDivider = false
                    )
                }
            }

            // Section 9: Software Update
            JboardSectionHeader(title = "Share Setup")
            JboardGroupedCard {
                JboardSettingsActionRow(
                    title = "Share My Setup",
                    subtitle = "Your theme, layout, key pictures and sounds as one link",
                    onClick = { shareSummary = com.jboard.keyboard.settings.ShareSetup.summarize(com.jboard.keyboard.settings.ShareSetup.exportJson(context)) }
                )
                JboardSettingsActionRow(
                    title = "Import a Setup",
                    subtitle = "Use a setup link someone sent you",
                    onClick = {
                        val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)
                            ?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                        val found = com.jboard.keyboard.settings.ShareSetup.findCode(clip)
                        if (found != null) offerImport(found)
                        else alertSpec = IOSAlertSpec(
                            title = "Import a Setup", message = "Paste the setup link:",
                            inputInitial = "", inputHint = "jboard://setup?d=…",
                            confirmText = "Import", dismissText = "Cancel"
                        ) { v -> offerImport(com.jboard.keyboard.settings.ShareSetup.findCode(v)) }
                    },
                    showDivider = false
                )
            }

            }
            if (t == SettingsTab.ABOUT) {
            // Section 10: About & Privacy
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
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Coopsec161/ios-keyboard-android")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
                    onClick = {},
                    showDivider = false
                )
            }

            // Section 11: Data Management & Uninstall
            JboardSectionHeader(title = "Data Management & Uninstall")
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
                    title = "Hidden & Ignored Words",
                    subtitle = "View, unblock individual words, or clear blocked suggestions and ignored autocorrect words",
                    trailingText = hiddenIgnoredCount.toString(),
                    onClick = {
                        dialogs.overlay {
                            HiddenAndIgnoredWordsSheet(
                                prefs = prefs,
                                dialogs = dialogs,
                                onChanged = { hiddenIgnoredTick++ },
                                onDone = {
                                    hiddenIgnoredTick++
                                    dialogs.close()
                                }
                            )
                        }
                    }
                )
                JboardSettingsActionRow(
                    title = "Backup Learned Data",
                    subtitle = "Saves learned vocabulary and habits to Documents/JboardKeyboard",
                    onClick = {
                        val count = com.jboard.keyboard.dictionary.UserDictionaryBackupHelper.backup(
                            context,
                            com.jboard.keyboard.dictionary.UserDictionaryDb.getInstance(context)
                        )
                        Toast.makeText(context, com.jboard.keyboard.i18n.tr("Backed up $count learned items to Documents/JboardKeyboard"), Toast.LENGTH_LONG).show()
                    }
                )
                JboardSettingsActionRow(
                    title = "Reset Keyboard Dictionary",
                    subtitle = "Deletes every word and phrase the keyboard has learned, and corrections you undid ({0} words)"
                        .replace("{0}", learnedCount.toString()),
                    titleColor = Color(0xFFFF3B30),
                    onClick = {
                        alertSpec = IOSAlertSpec(
                            title = "Reset Keyboard Dictionary?",
                            message = "Autocorrect and predictions go back to how they were when you installed the app. Tip: Backup Learned Data first if you might want them back.",
                            confirmText = "Reset Dictionary",
                            dismissText = "Cancel",
                            destructive = true,
                            onConfirm = {
                                com.jboard.keyboard.dictionary.DictionaryEngine.shared(context).forgetEverythingLearned()
                                learnedCount = 0
                                Toast.makeText(context, com.jboard.keyboard.i18n.tr("Learned words deleted"), Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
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
                                com.jboard.keyboard.dictionary.UserDictionaryBackupHelper.backup(
                                    context,
                                    com.jboard.keyboard.dictionary.UserDictionaryDb.getInstance(context)
                                )
                                Toast.makeText(context, com.jboard.keyboard.i18n.tr("Autocorrect data preserved. Launching uninstaller..."), Toast.LENGTH_SHORT).show()
                                val uninstallIntent = Intent(Intent.ACTION_DELETE).apply {
                                    data = android.net.Uri.parse("package:${context.packageName}")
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
        SettingsTabBar(tab, { picked ->
            // Like Jboard: tapping the tab you are on scrolls it back to the top.
            if (picked == tab) scope.launch { scrollStates.getValue(picked).animateScrollTo(0) } else tab = picked
        }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))

        if (showLanguagePicker) {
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
        if (showFontSheet) {
            val opts = remember(fontListTick) { fontOptions() }
            KeyFontSheet(
                fonts = opts,
                selected = fontChoice.takeIf { c -> opts.any { it.id == c } } ?: "system",
                onPick = { f -> fontChoice = f.id; prefs.keyFont = f.id },
                onDelete = { f ->
                    alertSpec = IOSAlertSpec(
                        title = com.jboard.keyboard.i18n.tr("Delete {0}?").replace("{0}", f.name),
                        message = if (f.id == fontChoice) "The keys go back to the Default font." else null,
                        confirmText = "Delete", dismissText = "Cancel", destructive = true
                    ) {
                        com.jboard.keyboard.settings.CustomFonts.list(context).firstOrNull { it.id == f.id }?.let { com.jboard.keyboard.settings.CustomFonts.delete(context, it) }
                        if (fontChoice == f.id) { fontChoice = "system"; prefs.keyFont = "system" }
                        fontListTick++
                    }
                },
                onImport = { fontLauncher.launch(arrayOf("font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/vnd.ms-opentype", "application/octet-stream")) },
                onDone = { showFontSheet = false }
            )
        }
        shareSummary?.let { sm ->
            ShareSetupSheet(
                summary = sm,
                onCopy = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Jboard Keyboard setup", com.jboard.keyboard.settings.ShareSetup.exportLink(context)))
                    Toast.makeText(context, com.jboard.keyboard.i18n.tr("Link copied"), Toast.LENGTH_SHORT).show()
                },
                onShare = {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_TEXT, com.jboard.keyboard.settings.ShareSetup.shareText(context))
                    try { context.startActivity(android.content.Intent.createChooser(send, com.jboard.keyboard.i18n.tr("Share My Setup")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                },
                onDone = { shareSummary = null }
            )
        }
        if (showLayoutEditor) {
            LayoutEditorSheet(prefs, appearance) { showLayoutEditor = false }
        }
        if (showDownloads) {
            DownloadedLanguagesSheet(
                items = downloadedItems,
                onDelete = { item ->
                    val name = item.language?.shortName ?: com.jboard.keyboard.i18n.tr("Jboard Emoji")
                    val inUse = item.language != null && item.language in enabledLanguages
                    alertSpec = IOSAlertSpec(
                        title = com.jboard.keyboard.i18n.tr("Delete {0}?").replace("{0}", name),
                        message = when {
                            item.isEmojiFont -> "The keyboard goes back to your phone's own emoji. You can download the Jboard emoji again any time."
                            inUse -> "{0} stays in your keyboards. Its autocorrect and predictions download again the next time you switch to it."
                            else -> "Frees {0}. It downloads again if you add this language back."
                        }.let { com.jboard.keyboard.i18n.tr(it) }
                            .replace("{0}", if (inUse) name else com.jboard.keyboard.settings.DownloadedPacks.size(item.bytes)),
                        confirmText = "Delete", dismissText = "Cancel", destructive = true
                    ) {
                        com.jboard.keyboard.settings.DownloadedPacks.delete(context, item)
                        if (item.isEmojiFont) { iosEmojiOn = false; emojiFontHere = false }
                        downloadedItems = com.jboard.keyboard.settings.DownloadedPacks.list(context)
                    }
                },
                onDone = { showDownloads = false }
            )
        }
        // 1.6.3 sheets (Colour Editor, Toolbar Tools, Custom Layouts, Text Replacement) over the whole screen.
        overlay?.let { sheet ->
            androidx.activity.compose.BackHandler { overlay = null }
            sheet()
        }
        sheetSpec?.let { spec ->
            JboardActionSheet(spec) { sheetSpec = null }
        }
        alertSpec?.let { spec ->
            // Only close this alert: a button may already have opened the next one.
            IOSAlertDialog(spec) { if (alertSpec === spec) alertSpec = null }
        }
    }
    }
}

/** Only the newest version's notes, as plain text (the release body holds the whole history). */
internal fun latestNotes(notes: String): String {
    val sections = notes.split(Regex("(?m)^## ")).filter { it.isNotBlank() }
    val first = sections.firstOrNull()?.substringAfter('\n') ?: notes
    val plain = first
        .replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")   // [text](url) -> text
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
    // Only while the screen is showing (no polling in the background).
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                state = keyboardState(context)
                kotlinx.coroutines.delay(1000)
            }
        }
    }
    val (enabled, selected) = state
    val green = Color(0xFF34C759)
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary

    JboardSectionHeader(title = "Setup")
    JboardGroupedCard {
        @Composable
        fun step(n: Int, title: String, done: Boolean, action: String, onClick: () -> Unit, divider: Boolean) {
            androidx.compose.foundation.layout.Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (!done) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(if (done) glassAccent(dark) else glassCapsule(dark)),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    Text(if (done) "✓" else "$n", color = if (done) (if (dark) Color.Black else Color.White) else text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(title, fontSize = 16.sp, color = text, modifier = Modifier.weight(1f).padding(start = 12.dp))
                if (!done) GlassCapsuleButton(action, onClick = onClick)
                else Text("Done", fontSize = 15.sp, color = sub)
            }
            if (divider) androidx.compose.material3.HorizontalDivider(
                modifier = Modifier.padding(start = 54.dp), thickness = 0.5.dp,
                color = if (dark) IOSDarkSeparator else IOSLightSeparator
            )
        }
        step(1, "Turn on Jboard Keyboard", enabled, "Open Settings", {
            context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, true)
        step(2, "Choose it as your keyboard", selected, "Choose", {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
        }, true)
        // 3. Try it here
        var sample by remember { mutableStateOf("") }
        androidx.compose.foundation.text.BasicTextField(
            value = sample,
            onValueChange = { sample = it },
            textStyle = androidx.compose.ui.text.TextStyle(color = text, fontSize = 16.sp),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(glassAccent(dark)),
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
private fun importMessage(sm: com.jboard.keyboard.settings.ShareSetup.Summary): String {
    val full = com.jboard.keyboard.i18n.tr("Settings: {0} · Key pictures: {1} · Custom layouts: {2}\n\nYour keyboard's look and layout are replaced. Your words, AI keys and clipboard stay as they are.")
    val head = full.substringBefore("\n\n")
    val tail = full.substringAfter("\n\n", "")
    val settings = head.substring(0, (head.indexOf("{0}") + 3).coerceAtMost(head.length)).replace("{0}", sm.settings.toString())
    val parts = listOfNotNull(
        settings,
        sm.layouts.takeIf { it > 0 }?.let { com.jboard.keyboard.i18n.tr("Custom layouts: {0}").replace("{0}", it.toString()) },
        sm.images.takeIf { it > 0 }?.let { com.jboard.keyboard.i18n.tr("Key pictures: {0}").replace("{0}", it.toString()) },
        sm.font?.let { com.jboard.keyboard.i18n.tr("Key font: {0}").replace("{0}", it) }
    )
    return parts.joinToString("\n") + if (tail.isNotEmpty()) "\n\n" + tail else ""
}

private data class BlockedSuggestionItem(val lang: String, val word: String)

private fun loadBlockedSuggestions(context: Context): List<BlockedSuggestionItem> {
    val file = com.jboard.keyboard.settings.FullBackupManager.getPersonalBigramsFile(context)
    if (!file.exists()) return emptyList()
    return try {
        val root = org.json.JSONObject(file.readText(Charsets.UTF_8))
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

private fun writePersonalBigramsAtomic(file: java.io.File, root: org.json.JSONObject) {
    val parent = file.parentFile
    if (parent != null && !parent.exists()) parent.mkdirs()
    val tmp = java.io.File(parent, "${file.name}.${java.util.UUID.randomUUID()}.tmp")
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
    val file = com.jboard.keyboard.settings.FullBackupManager.getPersonalBigramsFile(context)
    if (!file.exists()) return
    try {
        val root = org.json.JSONObject(file.readText(Charsets.UTF_8))
        val blockedObj = root.optJSONObject("blocked") ?: return
        val arr = blockedObj.optJSONArray(lang) ?: return
        val remaining = org.json.JSONArray()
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

private fun clearAllBlockedSuggestions(context: Context) {
    val file = com.jboard.keyboard.settings.FullBackupManager.getPersonalBigramsFile(context)
    if (!file.exists()) return
    try {
        val root = org.json.JSONObject(file.readText(Charsets.UTF_8))
        root.put("blocked", org.json.JSONObject())
        writePersonalBigramsAtomic(file, root)
    } catch (_: Exception) {}
}

private fun clearAllIgnoredAutocorrectWords(context: Context) {
    val userDb = com.jboard.keyboard.dictionary.UserDictionaryDb.getInstance(context)
    for (word in userDb.getAllIgnoredWords()) {
        userDb.removeIgnoredWord(word)
    }
}

private fun countHiddenAndIgnoredWords(context: Context): Int {
    val blockedCount = loadBlockedSuggestions(context).size
    val ignoredCount = com.jboard.keyboard.dictionary.UserDictionaryDb.getInstance(context).getAllIgnoredWords().size
    return blockedCount + ignoredCount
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
    val userDb = remember { com.jboard.keyboard.dictionary.UserDictionaryDb.getInstance(context) }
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
            androidx.compose.foundation.layout.Row(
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
                                                clearAllBlockedSuggestions(context)
                                                clearAllIgnoredAutocorrectWords(context)
                                            }
                                            prefs.notifyPersonalNgramsChanged()
                                            tick++
                                            onChanged()
                                            Toast.makeText(
                                                context,
                                                com.jboard.keyboard.i18n.tr("Hidden & ignored words cleared"),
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
            androidx.compose.material3.HorizontalDivider(thickness = 0.5.dp, color = sep)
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
                            androidx.compose.foundation.layout.Row(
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
                                                unblockSuggestionWord(context, item.lang, item.word)
                                            }
                                            prefs.notifyPersonalNgramsChanged()
                                            tick++
                                            onChanged()
                                        }
                                    }.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            androidx.compose.material3.HorizontalDivider(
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
                            androidx.compose.foundation.layout.Row(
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
                                                userDb.removeIgnoredWord(word)
                                            }
                                            tick++
                                            onChanged()
                                        }
                                    }.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            androidx.compose.material3.HorizontalDivider(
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
