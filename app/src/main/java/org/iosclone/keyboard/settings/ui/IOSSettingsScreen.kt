package org.iosclone.keyboard.settings.ui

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.launch
import org.iosclone.keyboard.clipboard.ClipboardDatabase
import org.iosclone.keyboard.emoji.DeviceDetector
import org.iosclone.keyboard.emoji.ZFontAutomator
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.AppUpdateChecker
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IOSSettingsScreen(prefs: KeyboardPreferences, onAutoUpdateChanged: (Boolean) -> Unit = {}) {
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

    var autocorrect by remember { mutableStateOf(prefs.autocorrectEnabled) }
    var autoCapitalization by remember { mutableStateOf(prefs.autoCapitalizationEnabled) }
    var predictiveText by remember { mutableStateOf(prefs.predictiveTextEnabled) }
    var gestureTyping by remember { mutableStateOf(prefs.gestureTypingEnabled) }
    var doubleSpacePeriod by remember { mutableStateOf(prefs.doubleSpacePeriodEnabled) }
    var spacebarTrackpad by remember { mutableStateOf(prefs.spacebarTrackpadEnabled) }
    var writingTools by remember { mutableStateOf(prefs.writingToolsEnabled) }
    var dictationAutoPunctuation by remember { mutableStateOf(prefs.dictationAutoPunctuation) }
    var dictationEnabled by remember { mutableStateOf(prefs.dictationEnabled) }
    var dictationEngine by remember { mutableStateOf(prefs.dictationEngine) }
    val voiceLocale = prefs.activeLanguage.localeCode
    var voiceHq by remember { mutableStateOf(prefs.voskHighAccuracy.also { org.iosclone.keyboard.dictation.VoskModels.preferHighAccuracy = it }) }
    var voiceModelReady by remember { mutableStateOf(org.iosclone.keyboard.dictation.VoskModels.isReady(context, voiceLocale)) }
    var voiceModelProgress by remember { mutableIntStateOf(-1) }
    val uiScope = androidx.compose.runtime.rememberCoroutineScope()
    var showClipboardButton by remember { mutableStateOf(prefs.showClipboardButton) }
    var enabledLanguages by remember { mutableStateOf(prefs.enabledLanguages) }
    var widthPercent by remember { mutableIntStateOf(prefs.keyboardWidthPercent) }
    var horizontalBias by remember { mutableIntStateOf(prefs.keyboardHorizontalBias) }
    var oneHanded by remember { mutableStateOf(prefs.oneHandedMode) }
    var splitKeyboard by remember { mutableStateOf(prefs.splitKeyboard) }
    val appearanceStore = remember { org.iosclone.keyboard.theme.AppearanceStore(context) }
    var appearance by remember { mutableStateOf(appearanceStore.load()) }
    var showLanguagePicker by remember { mutableStateOf(false) }
    val replacements = remember { org.iosclone.keyboard.dictionary.TextReplacementManager(context) }
    val restoreLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val msg = try {
                org.iosclone.keyboard.settings.FullBackup.restoreFromUri(context, uri)
            } catch (e: Exception) {
                "Restore failed: ${e.message}"
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            (context as? android.app.Activity)?.recreate()
        }
    }

    var showNumberRow by remember { mutableStateOf(prefs.showNumberRow) }
    var showPeriodKey by remember { mutableStateOf(prefs.showPeriodKey) }
    var showMicKey by remember { mutableStateOf(prefs.showMicKey) }
    var multilingual by remember { mutableStateOf(prefs.multilingualTyping) }
    var keysBelow by remember { mutableStateOf(prefs.keysBelowKeyboard) }
    var swipeDelete by remember { mutableStateOf(prefs.swipeToDeleteWords) }
    var spaceSwipe by remember { mutableStateOf(prefs.spaceSwipeCursor) }
    var longPressNumbers by remember { mutableStateOf(prefs.longPressNumbers) }
    var emojiKeyInRow by remember { mutableStateOf(prefs.emojiKeyInRow) }
    var bottomSpacing by remember { mutableIntStateOf(prefs.bottomSpacingDp) }

    var isCheckingUpdate by remember { mutableStateOf(false) }
    val currentVersion = remember { AppUpdateChecker.currentVersionName(context) }
    var updateSubtitle by remember { mutableStateOf("v$currentVersion (Current)") }
    var autoUpdate by remember { mutableStateOf(prefs.autoUpdateEnabled) }
    var autoUpdateWifiOnly by remember { mutableStateOf(prefs.autoUpdateWifiOnly) }
    var updateProgress by remember { mutableIntStateOf(-1) }
    var geminiApiKey by remember { mutableStateOf(prefs.geminiApiKey) }

    var clipboardHistory by remember { mutableStateOf(prefs.clipboardHistoryEnabled) }
    var clipboardAutoSuggest by remember { mutableStateOf(prefs.clipboardAutoSuggest) }

    var translationEnabled by remember { mutableStateOf(prefs.translationEnabled) }
    var targetLanguage by remember { mutableStateOf(prefs.translationTargetLang) }

    // iOS-style action sheets & alerts (replace the old system AlertDialogs)
    var sheetSpec by remember { mutableStateOf<IOSActionSheetSpec?>(null) }
    var alertSpec by remember { mutableStateOf<IOSAlertSpec?>(null) }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "iOS Keyboard",
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        color = if (dark) IOSDarkText else IOSLightText
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (dark) IOSDarkBackground else IOSLightBackground
                )
            )
        },
        containerColor = if (dark) IOSDarkBackground else IOSLightBackground
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(scrollState)
        ) {
            KeyboardStatusCard()
            Spacer(modifier = Modifier.height(4.dp))

            // Section 2: Appearance
            IOSSectionHeader(title = "Appearance")
            IOSGroupedCard {
                IOSSettingsActionRow(
                    title = "Theme",
                    trailingText = themeMode.name.lowercase().replaceFirstChar { it.uppercase() },
                    onClick = {
                        sheetSpec = IOSActionSheetSpec(
                            title = "Select Theme",
                            options = listOf("Match System", "iOS Light", "iOS Dark"),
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
                IOSSettingsToggleRow(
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

            IOSSectionHeader(title = "Size & Position")
            KeyboardPreview(prefs, appearance, sizeKey = listOf(keyHeight, widthPercent, horizontalBias, bottomSpacing, oneHanded, dictationEnabled))
            Spacer(modifier = Modifier.height(10.dp))
            IOSGroupedCard {
                IOSSettingsSliderRow(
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
                IOSSettingsSliderRow(
                    title = "Keyboard Width",
                    value = widthPercent.toFloat(),
                    valueRange = 50f..100f,
                    onValueChange = {
                        widthPercent = it.toInt()
                        prefs.keyboardWidthPercent = it.toInt()
                    },
                    valueDisplay = if (widthPercent >= 100) "Auto" else "$widthPercent%"
                )
                if (widthPercent < 100) {
                    IOSSettingsSliderRow(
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
                IOSSettingsSliderRow(
                    title = "Bottom Offset",
                    value = bottomSpacing.toFloat(),
                    valueRange = 0f..48f,
                    onValueChange = {
                        bottomSpacing = it.toInt()
                        prefs.bottomSpacingDp = it.toInt()
                    },
                    valueDisplay = "${bottomSpacing}dp"
                )
                IOSSettingsActionRow(
                    title = "One-Handed Keyboard",
                    trailingText = when (oneHanded) {
                        org.iosclone.keyboard.layout.OneHandedMode.LEFT_DOCKED -> "Left"
                        org.iosclone.keyboard.layout.OneHandedMode.RIGHT_DOCKED -> "Right"
                        else -> "Off"
                    },
                    onClick = {
                        val modes = org.iosclone.keyboard.layout.OneHandedMode.entries
                        sheetSpec = IOSActionSheetSpec(
                            title = "One-Handed Keyboard",
                            options = listOf("Off", "Left", "Right"),
                            selectedIndex = modes.indexOf(oneHanded)
                        ) { which ->
                            oneHanded = modes[which]
                            prefs.oneHandedMode = modes[which]
                        }
                    }
                )
                IOSSettingsToggleRow(
                    title = "Split Keyboard",
                    subtitle = "On foldables and tablets, splits the keys toward your thumbs. Also in the keyboard's ⋯ menu.",
                    checked = splitKeyboard,
                    onCheckedChange = {
                        splitKeyboard = it
                        prefs.splitKeyboard = it
                    },
                    showDivider = false
                )
            }

            // Section 3: Audio & Haptics
            IOSSectionHeader(title = "Key Sounds & Haptics")
            IOSGroupedCard {
                IOSSettingsToggleRow(
                    title = "Keystroke Sounds",
                    checked = soundEnabled,
                    onCheckedChange = {
                        soundEnabled = it
                        prefs.soundEnabled = it
                    }
                )
                if (soundEnabled) {
                    IOSSettingsSliderRow(
                        title = "Sound Volume",
                        value = soundVolume.toFloat(),
                        valueRange = 10f..100f,
                        onValueChange = {
                            soundVolume = it.toInt()
                            prefs.soundVolume = soundVolume
                        },
                        valueDisplay = "$soundVolume%"
                    )
                }
                IOSSettingsToggleRow(
                    title = "Haptic Feedback",
                    subtitle = "Apple Taptic Engine micro-click replication",
                    checked = hapticsEnabled,
                    onCheckedChange = {
                        hapticsEnabled = it
                        prefs.hapticsEnabled = it
                    }
                )
                if (hapticsEnabled) {
                    IOSSettingsSliderRow(
                        title = "Haptic Intensity",
                        value = hapticsIntensity.toFloat(),
                        valueRange = 10f..100f,
                        onValueChange = {
                            hapticsIntensity = it.toInt()
                            prefs.hapticsIntensity = hapticsIntensity
                        },
                        valueDisplay = "$hapticsIntensity%",
                        showDivider = false
                    )
                }
            }

            // Section 4: Typing & Autocorrect
            IOSSectionHeader(title = "Typing & Autocorrect")
            IOSGroupedCard {
                IOSSettingsToggleRow(
                    title = "Auto-Correction",
                    subtitle = "Automatically corrects typos using offline dictionary",
                    checked = autocorrect,
                    onCheckedChange = {
                        autocorrect = it
                        prefs.autocorrectEnabled = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Auto-Capitalization",
                    subtitle = "Capitalize the first word of each sentence",
                    checked = autoCapitalization,
                    onCheckedChange = {
                        autoCapitalization = it
                        prefs.autoCapitalizationEnabled = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Predictive Text Bar",
                    subtitle = "Show 3-column iOS suggestion strip",
                    checked = predictiveText,
                    onCheckedChange = {
                        predictiveText = it
                        prefs.predictiveTextEnabled = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Glide / Gesture Typing",
                    subtitle = "Continuous swipe gestures across letters",
                    checked = gestureTyping,
                    onCheckedChange = {
                        gestureTyping = it
                        prefs.gestureTypingEnabled = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Double-Tap Space for Period",
                    checked = doubleSpacePeriod,
                    onCheckedChange = {
                        doubleSpacePeriod = it
                        prefs.doubleSpacePeriodEnabled = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Spacebar Cursor Trackpad",
                    subtitle = "Hold spacebar and drag to smoothly move cursor",
                    checked = spacebarTrackpad,
                    onCheckedChange = {
                        spacebarTrackpad = it
                        prefs.spacebarTrackpadEnabled = it
                    }
                )
                IOSSettingsActionRow(
                    title = "Spell Check in Apps",
                    subtitle = "Red underlines and fixes in other apps: choose iOS Keyboard as Android's spell checker",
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
                IOSSettingsToggleRow(
                    title = "Swipe Space Bar to Move Cursor",
                    subtitle = "Slide along the space bar to move the cursor without holding first",
                    checked = spaceSwipe,
                    onCheckedChange = { spaceSwipe = it; prefs.spaceSwipeCursor = it }
                )
                IOSSettingsToggleRow(
                    title = "Swipe Left on ⌫ to Delete Words",
                    subtitle = "Drag left from delete to select whole words, let go to delete them",
                    checked = swipeDelete,
                    onCheckedChange = { swipeDelete = it; prefs.swipeToDeleteWords = it }
                )
                IOSSettingsToggleRow(
                    title = "Writing Tools Button",
                    subtitle = "Siri button in the prediction bar (Proofread, Rewrite, Summarize)",
                    checked = writingTools,
                    onCheckedChange = {
                        writingTools = it
                        prefs.writingToolsEnabled = it
                    }
                )
                IOSSettingsActionRow(
                    title = "Gemini API Key",
                    trailingText = if (geminiApiKey.isNotBlank()) "Configured" else "Not Set",
                    onClick = {
                        alertSpec = IOSAlertSpec(
                            title = "Gemini API Key",
                            message = "Enter your Google Gemini API key to power Apple Intelligence Writing Tools with zero battery drain.",
                            inputInitial = prefs.geminiApiKey,
                            inputHint = "Paste Gemini API Key",
                            inputPassword = true,
                            confirmText = "Save",
                            dismissText = "Cancel",
                            neutralText = "Get Key",
                            onConfirm = { key ->
                                prefs.geminiApiKey = key.trim()
                                geminiApiKey = key.trim()
                                prefs.writingToolsSetupDeclined = false
                                Toast.makeText(context, "API Key saved", Toast.LENGTH_SHORT).show()
                            },
                            onNeutral = {
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey")).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {}
                            }
                        )
                    }
                )
                IOSSettingsActionRow(
                    title = "Text Replacement",
                    trailingText = "${replacements.getAllShortcuts().size}",
                    onClick = {
                        val all = replacements.getAllShortcuts().toList()
                        sheetSpec = IOSActionSheetSpec(
                            title = "Text Replacement",
                            options = listOf("Add Shortcut…") + all.map { (k, v) -> "$k  →  $v" }
                        ) { which ->
                            if (which == 0) {
                                alertSpec = IOSAlertSpec(
                                    title = "New Shortcut",
                                    message = "Type it as  shortcut = phrase  (e.g. omw = On my way!)",
                                    inputHint = "omw = On my way!",
                                    inputInitial = "",
                                    confirmText = "Save",
                                    dismissText = "Cancel",
                                    onConfirm = { raw ->
                                        val parts = raw.split("=", limit = 2).map { it.trim() }
                                        if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) {
                                            replacements.addOrUpdateShortcut(parts[0], parts[1])
                                            Toast.makeText(context, "Shortcut saved", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "Use: shortcut = phrase", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            } else {
                                val (k, v) = all[which - 1]
                                alertSpec = IOSAlertSpec(
                                    title = "Delete “$k”?",
                                    message = v,
                                    confirmText = "Delete",
                                    dismissText = "Cancel",
                                    destructive = true,
                                    onConfirm = { replacements.deleteShortcut(k) }
                                )
                            }
                        }
                    },
                    showDivider = false
                )
            }

            IOSSectionHeader(title = "Dictation")
            IOSGroupedCard {
                IOSSettingsToggleRow(
                    title = "Enable Dictation",
                    subtitle = "Shows the mic under the keys",
                    checked = dictationEnabled,
                    onCheckedChange = {
                        dictationEnabled = it
                        prefs.dictationEnabled = it
                    }
                )
                IOSSettingsActionRow(
                    title = "Engine",
                    trailingText = when (dictationEngine) {
                        org.iosclone.keyboard.dictation.VoiceDictationEngine.Engine.AUTO -> "Automatic"
                        org.iosclone.keyboard.dictation.VoiceDictationEngine.Engine.OFFLINE -> "Offline (Vosk)"
                        org.iosclone.keyboard.dictation.VoiceDictationEngine.Engine.GOOGLE -> "Google"
                    },
                    onClick = {
                        val engines = org.iosclone.keyboard.dictation.VoiceDictationEngine.Engine.entries
                        sheetSpec = IOSActionSheetSpec(
                            title = "Dictation Engine",
                            options = listOf("Automatic (offline model if downloaded, else Google)", "Offline (Vosk, private, no internet)", "Google speech service"),
                            selectedIndex = engines.indexOf(dictationEngine)
                        ) { which ->
                            dictationEngine = engines[which]
                            prefs.dictationEngine = engines[which]
                        }
                    }
                )
                if (org.iosclone.keyboard.dictation.VoskModels.hasHighAccuracy(voiceLocale)) {
                    IOSSettingsToggleRow(
                        title = "High-Accuracy Model",
                        subtitle = "128 MB instead of 40 MB; better with numbers, names and fast speech, uses more memory",
                        checked = voiceHq,
                        onCheckedChange = {
                            voiceHq = it
                            prefs.voskHighAccuracy = it
                            org.iosclone.keyboard.dictation.VoskModels.preferHighAccuracy = it
                            org.iosclone.keyboard.dictation.VoskSession.release()
                            voiceModelReady = org.iosclone.keyboard.dictation.VoskModels.isReady(context, voiceLocale)
                        }
                    )
                }
                val modelInfo = voiceHq.let { org.iosclone.keyboard.dictation.VoskModels.info(voiceLocale) } // re-read when the toggle changes
                if (modelInfo != null) {
                    IOSSettingsActionRow(
                        title = "Offline Voice Model",
                        subtitle = when {
                            voiceModelProgress in 0..99 -> "Downloading… $voiceModelProgress%"
                            voiceModelReady -> "${prefs.activeLanguage.displayName} ready · works without internet"
                            else -> "${prefs.activeLanguage.displayName} · ${modelInfo.sizeMb} MB download (Vosk, open source)"
                        },
                        trailingText = if (voiceModelReady) "Delete" else if (voiceModelProgress >= 0) null else "Download",
                        showChevron = false,
                        onClick = {
                            if (voiceModelProgress in 0..99) return@IOSSettingsActionRow
                            if (voiceModelReady) {
                                org.iosclone.keyboard.dictation.VoskModels.delete(context, voiceLocale)
                                org.iosclone.keyboard.dictation.VoskSession.release()
                                voiceModelReady = false
                            } else {
                                voiceModelProgress = 0
                                uiScope.launch {
                                    val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        org.iosclone.keyboard.dictation.VoskModels.download(context, voiceLocale) { p ->
                                            uiScope.launch { voiceModelProgress = p }
                                        }
                                    }
                                    voiceModelProgress = -1
                                    voiceModelReady = ok
                                    Toast.makeText(context, if (ok) "Offline dictation is ready" else "Download failed — check your connection", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    )
                }
                IOSSettingsToggleRow(
                    title = "Auto-Capitalization",
                    subtitle = "Capitalize the first word of each dictated sentence",
                    checked = dictationAutoPunctuation,
                    onCheckedChange = {
                        dictationAutoPunctuation = it
                        prefs.dictationAutoPunctuation = it
                    }
                )
                IOSSettingsActionRow(
                    title = "Dictation Commands",
                    showDivider = false,
                    onClick = {
                        alertSpec = IOSAlertSpec(
                            title = "Dictation Commands",
                            message = "Punctuation: period, comma, exclamation point, question mark, dollar sign, open / close parenthesis, quote / end quote, colon, semicolon, hashtag.\n\n" +
                                "Formatting: cap, caps on / off, all caps, all caps on / off, no caps on / off, no space, no space on / off, new line, new paragraph.\n\n" +
                                "Editing: delete word, select all, clear all.\n\n" +
                                "Stop: tap the mic, say “stop dictation”, or stay silent for 30 seconds."
                        )
                    }
                )
            }

            // Section 5: Languages & Layouts
            IOSSectionHeader(title = "Languages & Layouts")
            IOSGroupedCard {
                IOSSettingsActionRow(
                    title = "Keyboards",
                    subtitle = "Add more than one to get the globe key",
                    trailingText = "${enabledLanguages.size}",
                    onClick = { showLanguagePicker = true },
                    showDivider = true
                )
                IOSSettingsToggleRow(
                    title = "Multilingual Typing",
                    subtitle = "Type in any of your keyboards' languages without switching",
                    checked = multilingual,
                    onCheckedChange = {
                        multilingual = it
                        prefs.multilingualTyping = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Dedicated Number Row",
                    subtitle = "Display 5th row with numbers 1-0 above QWERTY",
                    checked = showNumberRow,
                    onCheckedChange = {
                        showNumberRow = it
                        prefs.showNumberRow = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Period Key (.) Near Spacebar",
                    subtitle = "Place full-stop key next to spacebar",
                    checked = showPeriodKey,
                    onCheckedChange = {
                        showPeriodKey = it
                        prefs.showPeriodKey = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Keys Below the Keyboard",
                    subtitle = "Globe, emoji and mic under the keys like iOS. Off: they move into the bottom row and the space below goes away",
                    checked = keysBelow,
                    onCheckedChange = { keysBelow = it; prefs.keysBelowKeyboard = it }
                )
                IOSSettingsToggleRow(
                    title = "Long-Press for Numbers",
                    subtitle = "Hold q–p for 1–0, with small hints on the keys",
                    checked = longPressNumbers,
                    onCheckedChange = { longPressNumbers = it; prefs.longPressNumbers = it }
                )
                IOSSettingsToggleRow(
                    title = "Emoji Key in Keyboard",
                    subtitle = "Next to 123 in the bottom row instead of below the keys",
                    checked = emojiKeyInRow,
                    onCheckedChange = {
                        emojiKeyInRow = it
                        prefs.emojiKeyInRow = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Microphone Key",
                    subtitle = "Show the dictation key below the keys",
                    checked = showMicKey,
                    onCheckedChange = {
                        showMicKey = it
                        prefs.showMicKey = it
                    },
                    showDivider = false
                )
            }

            // Section 6: Clipboard Manager
            IOSSectionHeader(title = "Clipboard Manager")
            IOSGroupedCard {
                IOSSettingsToggleRow(
                    title = "Clipboard History",
                    subtitle = "Save recent clips with pin and delete options",
                    checked = clipboardHistory,
                    onCheckedChange = {
                        clipboardHistory = it
                        prefs.clipboardHistoryEnabled = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Clipboard Button",
                    subtitle = "Opens your history from the prediction bar",
                    checked = showClipboardButton,
                    onCheckedChange = {
                        showClipboardButton = it
                        prefs.showClipboardButton = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Suggest Recent Clipboard in Strip",
                    checked = clipboardAutoSuggest,
                    onCheckedChange = {
                        clipboardAutoSuggest = it
                        prefs.clipboardAutoSuggest = it
                    }
                )
                IOSSettingsActionRow(
                    title = "Clear Clipboard History",
                    showChevron = false,
                    onClick = {
                        ClipboardDatabase(context).clearAll()
                        Toast.makeText(context, "Clipboard history cleared", Toast.LENGTH_SHORT).show()
                    },
                    showDivider = false
                )
            }

            // Section 7: Translate (on-device)
            IOSSectionHeader(title = "Translate")
            IOSGroupedCard {
                IOSSettingsToggleRow(
                    title = "Translate in Keyboard",
                    subtitle = "Hold 🌐 or 😀 and choose Translate. Runs on your phone: each language downloads once (about 30 MB), then works offline",
                    checked = translationEnabled,
                    onCheckedChange = {
                        translationEnabled = it
                        prefs.translationEnabled = it
                    }
                )
                IOSSettingsActionRow(
                    title = "Translate To",
                    trailingText = org.iosclone.keyboard.translate.TranslateLanguages.name(targetLanguage),
                    onClick = {
                        val codes = org.iosclone.keyboard.translate.TranslateLanguages.codes
                        sheetSpec = IOSActionSheetSpec(
                            title = "Translate To",
                            options = codes.map { org.iosclone.keyboard.translate.TranslateLanguages.name(it) },
                            selectedIndex = codes.indexOf(targetLanguage).coerceAtLeast(0)
                        ) { which ->
                            targetLanguage = codes[which]
                            prefs.translationTargetLang = codes[which]
                        }
                    },
                    showDivider = false
                )
            }

            // Section 8: iOS 26.4 Emojis (Device Adaptive)
            val isNothing = DeviceDetector.isNothingPhone()
            val brandDisplay = DeviceDetector.getBrandDisplayName()
            val shortBrand = DeviceDetector.getShortBrandName()

            IOSSectionHeader(
                title = if (isNothing) "iOS 26.4 Emojis (Nothing Phone)" else "iOS 26.4 Emojis ($shortBrand)"
            )
            IOSGroupedCard {
                if (!isNothing) {
                    val isZFontInstalled = ZFontAutomator.isZFontInstalled(context)
                    IOSSettingsActionRow(
                        title = "🚀 Auto-Apply iOS Emojis on $shortBrand",
                        subtitle = if (isZFontInstalled) "Open AppleColorEmoji in zFont 3 1-tap installer" else "Install zFont 3 & auto-apply font in 1 tap",
                        onClick = {
                            ZFontAutomator.autoApplyIOSFont(context)
                        }
                    )
                    IOSSettingsActionRow(
                        title = "How 1-Tap iOS Emoji Apply Works on $shortBrand",
                        subtitle = "Rootless system guide for $brandDisplay",
                        onClick = {
                            alertSpec = IOSAlertSpec(
                                title = "$brandDisplay iOS Emoji Guide",
                                message = org.iosclone.keyboard.emoji.DeviceDetector.getOEMGuideDetails(),
                                confirmText = "Got It",
                                neutralText = "Install zFont 3",
                                onNeutral = { ZFontAutomator.openPlayStore(context) }
                            )
                        }
                    )
                }

                IOSSettingsActionRow(
                    title = "Export iOS 26.4 Emoji Font",
                    subtitle = "Saves AppleColorEmoji.ttf directly to Downloads",
                    onClick = {
                        val path = org.iosclone.keyboard.emoji.EmojiStickerHelper.exportEmojiFontToDownloads(context)
                        if (path != null) {
                            alertSpec = IOSAlertSpec(
                                title = "Font Exported Successfully",
                                message = "AppleColorEmoji.ttf was saved to:\n\n$path\n\n${if (isNothing) "You can now apply it using zFont 3 with Shizuku (no root needed on Nothing OS) or Magisk." else "You can now apply it via zFont 3 in 1 tap."}"
                            )
                        } else {
                            Toast.makeText(context, "Failed to export font", Toast.LENGTH_SHORT).show()
                        }
                    },
                    showDivider = isNothing
                )

                if (isNothing) {
                    IOSSettingsActionRow(
                        title = "How to Apply iOS Emojis on Nothing Phone",
                        subtitle = "3-step rootless guide for Nothing OS & all apps",
                        onClick = {
                            alertSpec = IOSAlertSpec(
                                title = "Nothing Phone iOS Emoji Guide (No Root)",
                                message = "To get authentic iOS emojis inside Notes, Instagram, and all apps system-wide:\n\n" +
                                    "1. Tap 'Export iOS 26.4 Emoji Font' above.\n\n" +
                                    "2. Install zFont 3 and Shizuku from Google Play.\n\n" +
                                    "3. In zFont 3, tap 'Load Custom Font', pick 'iOS_26.4_AppleColorEmoji.ttf' from your Downloads folder, and tap 'Apply (Shizuku)'.\n\n" +
                                    "All apps across Nothing OS (Notes, Instagram, WhatsApp) will now render Apple iOS emojis natively!",
                                confirmText = "Got It"
                            )
                        },
                        showDivider = false
                    )
                }
            }

            // Section 9: Software Update
            IOSSectionHeader(title = "Software Update")
            IOSGroupedCard {
                IOSSettingsActionRow(
                    title = "Software Update",
                    subtitle = if (updateProgress in 0..99) "Downloading update: $updateProgress%…" else updateSubtitle,
                    trailingText = when {
                        isCheckingUpdate -> "Checking…"
                        updateProgress in 0..99 -> "$updateProgress%"
                        else -> "Check"
                    },
                    onClick = {
                        if (isCheckingUpdate || updateProgress in 0..99) return@IOSSettingsActionRow
                        isCheckingUpdate = true
                        updateSubtitle = "Checking for releases…"
                        AppUpdateChecker.check(
                            currentVersion = currentVersion,
                            onResult = { info ->
                                isCheckingUpdate = false
                                val downloadAction: (String) -> Unit = { url ->
                                    updateSubtitle = "Downloading update…"
                                    updateProgress = 0
                                    AppUpdateChecker.downloadAndInstall(
                                        context = context,
                                        downloadUrl = url,
                                        onProgress = { p -> updateProgress = p },
                                        onConflict = { apk ->
                                            updateProgress = -1
                                            updateSubtitle = "Reinstall required"
                                            alertSpec = IOSAlertSpec(
                                                title = "Remove Old Version First",
                                                message = "This update is signed with a different key than the installed copy, and Android " +
                                                    "never installs over that. Tap Continue and the app does the rest:\n\n" +
                                                    "1. All your settings, themes, key images, shortcuts and learned words are backed up to Downloads.\n" +
                                                    "2. The update is saved to Downloads.\n" +
                                                    "3. Android asks to remove the old copy.\n\n" +
                                                    "Then open the saved APK, and in the new app tap Settings › Restore Backup.",
                                                confirmText = "Continue",
                                                dismissText = "Cancel"
                                            ) {
                                                val saved = AppUpdateChecker.startConflictResolution(context, apk)
                                                Toast.makeText(
                                                    context,
                                                    if (saved != null) "Backup + update saved to Downloads" else "Backup saved. After uninstalling, download the APK from GitHub Releases",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        },
                                        onError = { err ->
                                            updateProgress = -1
                                            updateSubtitle = "Download failed"
                                            alertSpec = IOSAlertSpec(
                                                title = "Update Download Failed",
                                                message = "In-app download was interrupted: $err\n\nWould you like to open your browser to download the APK directly?",
                                                confirmText = "Open Browser",
                                                dismissText = "Cancel",
                                                onConfirm = { AppUpdateChecker.openInBrowser(context, url) }
                                            )
                                        }
                                    )
                                }

                                if (info.hasUpdate && info.apkDownloadUrl != null) {
                                    updateSubtitle = "Update available: ${info.latestVersion}"
                                    alertSpec = IOSAlertSpec(
                                        title = "Software Update Available",
                                        message = "Version ${info.latestVersion} is available.\n\n${latestNotes(info.releaseNotes)}",
                                        confirmText = "Update Now",
                                        dismissText = "Later",
                                        neutralText = "Browser",
                                        onConfirm = { downloadAction(info.apkDownloadUrl) },
                                        onNeutral = { AppUpdateChecker.openInBrowser(context, info.apkDownloadUrl) }
                                    )
                                } else if (info.apkDownloadUrl != null) {
                                    updateSubtitle = "iOS Keyboard is up to date (${info.latestVersion})"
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
                                    updateSubtitle = "iOS Keyboard is up to date (v$currentVersion)"
                                    Toast.makeText(context, "iOS Keyboard is up to date (v$currentVersion)", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onError = { err ->
                                isCheckingUpdate = false
                                updateSubtitle = "Check failed"
                                Toast.makeText(context, "Unable to check updates: $err", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                )
                IOSSettingsToggleRow(
                    title = "Automatic Updates",
                    subtitle = "Check GitHub for new releases twice a day and install them",
                    checked = autoUpdate,
                    onCheckedChange = {
                        autoUpdate = it
                        prefs.autoUpdateEnabled = it
                        onAutoUpdateChanged(it)
                    },
                    showDivider = autoUpdate
                )
                if (autoUpdate) {
                    IOSSettingsToggleRow(
                        title = "Download on Wi-Fi Only",
                        subtitle = "Saves mobile data (updates are ~40 MB)",
                        checked = autoUpdateWifiOnly,
                        onCheckedChange = {
                            autoUpdateWifiOnly = it
                            prefs.autoUpdateWifiOnly = it
                            onAutoUpdateChanged(autoUpdate)
                        },
                        showDivider = false
                    )
                }
            }

            // Section 10: About & Privacy
            IOSSectionHeader(title = "About & Privacy")
            IOSGroupedCard {
                IOSSettingsActionRow(
                    title = "Privacy",
                    subtitle = "No keylogging, no telemetry",
                    onClick = {
                        alertSpec = IOSAlertSpec(
                            title = "Privacy Guarantee",
                            message = "Typing, learned words and clipboard history stay on your phone. No analytics, no tracking. The only optional network features are Writing Tools (Gemini, with your own key), the one-time Translate language downloads and update checks — each can be turned off."
                        )
                    }
                )
                IOSSettingsActionRow(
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
                IOSSettingsActionRow(
                    title = "Legal",
                    subtitle = "Not affiliated with Apple Inc.",
                    onClick = {
                        alertSpec = IOSAlertSpec(
                            title = "Disclaimer",
                            message = "iOS Keyboard for Android is an independent, unofficial open-source project. It is not made, endorsed or sponsored by Apple Inc.\n\n" +
                                "Apple, iOS, iPhone, Siri, Apple Intelligence and Liquid Glass are trademarks of Apple Inc. and are used only to describe the style this keyboard follows.\n\n" +
                                "The code, icons and the round Writing Tools symbol are original work, not Apple assets. Writing Tools uses your own Google Gemini key and is not Apple Intelligence.\n\n" +
                                "Provided as is, without warranty (Apache License 2.0).",
                            confirmText = "OK",
                            neutralText = "Full Text",
                            onNeutral = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/qxmcu/ios-keyboard-android/blob/main/DISCLAIMER.md")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                } catch (_: Exception) {}
                            }
                        )
                    }
                )
                IOSSettingsActionRow(
                    title = "Version",
                    trailingText = currentVersion,
                    showChevron = false,
                    onClick = {}
                )
                IOSSettingsActionRow(
                    title = "Open Source License",
                    trailingText = "Apache 2.0",
                    showChevron = false,
                    onClick = {},
                    showDivider = false
                )
            }

            // Section 11: Data Management & Uninstall
            IOSSectionHeader(title = "Data Management & Uninstall")
            IOSGroupedCard {
                IOSSettingsActionRow(
                    title = "Back Up Everything",
                    subtitle = "Settings, themes, key images, shortcuts and learned words → Downloads",
                    onClick = {
                        val saved = org.iosclone.keyboard.settings.FullBackup.saveToDownloads(context)
                        Toast.makeText(context, saved?.let { "Saved to $it" } ?: "Couldn't save the backup", Toast.LENGTH_LONG).show()
                    }
                )
                IOSSettingsActionRow(
                    title = "Restore Backup…",
                    subtitle = "Pick ${org.iosclone.keyboard.settings.FullBackup.FILE_NAME} (e.g. after reinstalling)",
                    onClick = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                )
                IOSSettingsActionRow(
                    title = "Backup Learned Data",
                    subtitle = "Saves learned vocabulary and habits to Documents/iOSKeyboard",
                    onClick = {
                        val count = org.iosclone.keyboard.dictionary.UserDictionaryBackupHelper.backup(
                            context,
                            org.iosclone.keyboard.dictionary.UserDictionaryDb.getInstance(context)
                        )
                        Toast.makeText(context, "Backed up $count learned items to Documents/iOSKeyboard", Toast.LENGTH_LONG).show()
                    }
                )
                IOSSettingsActionRow(
                    title = "Uninstall iOS Keyboard",
                    subtitle = "Safely uninstalls app with automatic data backup",
                    titleColor = Color(0xFFFF3B30),
                    showChevron = true,
                    showDivider = false,
                    onClick = {
                        alertSpec = IOSAlertSpec(
                            title = "Uninstall iOS Keyboard?",
                            message = "Your learned vocabulary, autocorrect habits, and custom dictionaries will be safely backed up to Documents/iOSKeyboard so you will NOT lose them if you reinstall.\n\nProceed to uninstall?",
                            confirmText = "Backup & Uninstall",
                            dismissText = "Cancel",
                            destructive = true,
                            onConfirm = {
                                org.iosclone.keyboard.dictionary.UserDictionaryBackupHelper.backup(
                                    context,
                                    org.iosclone.keyboard.dictionary.UserDictionaryDb.getInstance(context)
                                )
                                Toast.makeText(context, "Autocorrect data preserved. Launching uninstaller...", Toast.LENGTH_SHORT).show()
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

            Spacer(modifier = Modifier.height(36.dp))
        }
    }

        if (showLanguagePicker) {
            IOSMultiSelectSheet(
                title = "Keyboards",
                options = LanguageLayout.entries.map { it.displayName },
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
        sheetSpec?.let { spec ->
            IOSActionSheet(spec) { sheetSpec = null }
        }
        alertSpec?.let { spec ->
            IOSAlertDialog(spec) { alertSpec = null }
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
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            state = keyboardState(context)
            kotlinx.coroutines.delay(1000)
        }
    }
    val (enabled, selected) = state
    val green = Color(0xFF34C759)
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary

    IOSSectionHeader(title = "Setup")
    IOSGroupedCard {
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
                        .background(if (done) green else if (dark) Color(0xFF3A3A3C) else Color(0xFFE5E5EA)),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    Text(if (done) "✓" else "$n", color = if (done) Color.White else text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(title, fontSize = 16.sp, color = text, modifier = Modifier.weight(1f).padding(start = 12.dp))
                if (!done) Text(action, fontSize = 15.sp, color = if (dark) IOSBlueDark else IOSBlue, fontWeight = FontWeight.SemiBold)
                else Text("Done", fontSize = 15.sp, color = sub)
            }
            if (divider) androidx.compose.material3.HorizontalDivider(
                modifier = Modifier.padding(start = 54.dp), thickness = 0.5.dp,
                color = if (dark) IOSDarkSeparator else IOSLightSeparator
            )
        }
        step(1, "Turn on iOS Keyboard", enabled, "Open Settings", {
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
            cursorBrush = androidx.compose.ui.graphics.SolidColor(if (dark) IOSBlueDark else IOSBlue),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (dark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7))
                        .padding(horizontal = 12.dp, vertical = 11.dp)
                ) {
                    if (sample.isEmpty()) Text("Try the keyboard here…", fontSize = 16.sp, color = sub)
                    inner()
                }
            }
        )
    }
}
