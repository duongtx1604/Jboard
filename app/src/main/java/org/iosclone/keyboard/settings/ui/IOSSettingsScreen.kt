package org.iosclone.keyboard.settings.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.foundation.background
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
    var inlinePredictions by remember { mutableStateOf(prefs.inlinePredictionsEnabled) }

    var activeLanguage by remember { mutableStateOf(prefs.activeLanguage) }
    var showNumberRow by remember { mutableStateOf(prefs.showNumberRow) }
    var showPeriodKey by remember { mutableStateOf(prefs.showPeriodKey) }
    var bottomSpacing by remember { mutableIntStateOf(prefs.bottomSpacingDp) }

    var isCheckingUpdate by remember { mutableStateOf(false) }
    val currentVersion = remember { AppUpdateChecker.currentVersionName(context) }
    var updateSubtitle by remember { mutableStateOf("v$currentVersion (Current)") }
    var autoUpdate by remember { mutableStateOf(prefs.autoUpdateEnabled) }
    var autoUpdateWifiOnly by remember { mutableStateOf(prefs.autoUpdateWifiOnly) }
    var backgroundBlur by remember { mutableStateOf(prefs.backgroundBlurEnabled) }
    var updateProgress by remember { mutableIntStateOf(-1) }
    var geminiApiKey by remember { mutableStateOf(prefs.geminiApiKey) }

    var clipboardHistory by remember { mutableStateOf(prefs.clipboardHistoryEnabled) }
    var clipboardAutoSuggest by remember { mutableStateOf(prefs.clipboardAutoSuggest) }

    var translationEnabled by remember { mutableStateOf(prefs.translationEnabled) }
    var targetLanguage by remember { mutableStateOf(prefs.translationTargetLang) }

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
            // Section 1: Activation
            IOSSectionHeader(title = "Activation")
            IOSGroupedCard {
                IOSSettingsActionRow(
                    title = "Enable Keyboard",
                    subtitle = "Enable iOS Keyboard in system settings",
                    onClick = {
                        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        context.startActivity(intent)
                    }
                )
                IOSSettingsActionRow(
                    title = "Switch Active Keyboard",
                    subtitle = "Select iOS Keyboard as default",
                    onClick = {
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.showInputMethodPicker()
                    },
                    showDivider = false
                )
            }

            // Section 2: Appearance
            IOSSectionHeader(title = "Appearance")
            IOSGroupedCard {
                IOSSettingsActionRow(
                    title = "Theme",
                    trailingText = themeMode.name.lowercase().replaceFirstChar { it.uppercase() },
                    onClick = {
                        val options = arrayOf("Match System", "iOS Light", "iOS Dark")
                        val currentIdx = when (themeMode) {
                            ThemeMode.SYSTEM -> 0
                            ThemeMode.LIGHT -> 1
                            ThemeMode.DARK -> 2
                        }
                        AlertDialog.Builder(context)
                            .setTitle("Select Theme")
                            .setSingleChoiceItems(options, currentIdx) { dialog, which ->
                                val newMode = when (which) {
                                    1 -> ThemeMode.LIGHT
                                    2 -> ThemeMode.DARK
                                    else -> ThemeMode.SYSTEM
                                }
                                themeMode = newMode
                                prefs.themeMode = newMode
                                dialog.dismiss()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                )
                IOSSettingsSliderRow(
                    title = "Keyboard Height Scale",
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
                    title = "Bottom Spacing / Offset",
                    value = bottomSpacing.toFloat(),
                    valueRange = 0f..32f,
                    onValueChange = {
                        bottomSpacing = it.toInt()
                        prefs.bottomSpacingDp = it.toInt()
                    },
                    valueDisplay = "${bottomSpacing}dp"
                )
                IOSSettingsToggleRow(
                    title = "Background Blur",
                    subtitle = "Frosted-glass blur behind the keyboard. Turn off to save battery (auto-off in Battery Saver)",
                    checked = backgroundBlur,
                    onCheckedChange = {
                        backgroundBlur = it
                        prefs.backgroundBlurEnabled = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Key Popups",
                    subtitle = "Show enlarged magnifier bubble above finger",
                    checked = keyPopups,
                    onCheckedChange = {
                        keyPopups = it
                        prefs.keyPopupsEnabled = it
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
                IOSSettingsToggleRow(
                    title = "Inline Predictions",
                    subtitle = "Suggest word completions inline while typing",
                    checked = inlinePredictions,
                    onCheckedChange = {
                        inlinePredictions = it
                        prefs.inlinePredictionsEnabled = it
                    }
                )
                IOSSettingsToggleRow(
                    title = "Apple Intelligence Writing Tools",
                    subtitle = "Powered by Google Gemini Flash-Lite",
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
                        val input = android.widget.EditText(context).apply {
                            setText(prefs.geminiApiKey)
                            hint = "Paste Gemini API Key"
                            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        }
                        AlertDialog.Builder(context)
                            .setTitle("Gemini API Key")
                            .setMessage("Enter your Google Gemini API key to power Apple Intelligence Writing Tools with zero battery drain.")
                            .setView(input)
                            .setPositiveButton("Save") { _, _ ->
                                val key = input.text.toString().trim()
                                prefs.geminiApiKey = key
                                geminiApiKey = key
                                prefs.writingToolsSetupDeclined = false
                                android.widget.Toast.makeText(context, "API Key saved", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            .setNegativeButton("Cancel", null)
                            .setNeutralButton("Get Key") { _, _ ->
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey")).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {}
                            }
                            .show()
                    }
                )
                IOSSettingsToggleRow(
                    title = "Dictation Auto-Punctuation",
                    subtitle = "Automatically insert punctuation while speaking",
                    checked = dictationAutoPunctuation,
                    onCheckedChange = {
                        dictationAutoPunctuation = it
                        prefs.dictationAutoPunctuation = it
                    }
                )
                IOSSettingsActionRow(
                    title = "Text Replacement",
                    trailingText = "Shortcuts",
                    onClick = {
                        AlertDialog.Builder(context)
                            .setTitle("Text Replacement")
                            .setMessage("Shortcuts like 'omw' expand into 'On my way!' automatically upon pressing space.")
                            .setPositiveButton("OK", null)
                            .show()
                    },
                    showDivider = false
                )
            }

            // Section 5: Languages & Layouts
            IOSSectionHeader(title = "Languages & Layouts")
            IOSGroupedCard {
                IOSSettingsActionRow(
                    title = "Primary Layout",
                    trailingText = activeLanguage.displayName,
                    onClick = {
                        val layouts = LanguageLayout.entries.toTypedArray()
                        val names = layouts.map { it.displayName }.toTypedArray()
                        val currentIdx = layouts.indexOf(activeLanguage)

                        AlertDialog.Builder(context)
                            .setTitle("Select Keyboard Layout")
                            .setSingleChoiceItems(names, currentIdx) { dialog, which ->
                                val selected = layouts[which]
                                activeLanguage = selected
                                prefs.activeLanguage = selected
                                dialog.dismiss()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    },
                    showDivider = true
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

            // Section 7: Inline Translation
            IOSSectionHeader(title = "Inline Translation")
            IOSGroupedCard {
                IOSSettingsToggleRow(
                    title = "Inline Translation Bar",
                    subtitle = "Real-time translation inside keyboard strip",
                    checked = translationEnabled,
                    onCheckedChange = {
                        translationEnabled = it
                        prefs.translationEnabled = it
                    }
                )
                IOSSettingsActionRow(
                    title = "Target Language",
                    trailingText = targetLanguage.uppercase(),
                    onClick = {
                        val targets = arrayOf("Spanish (es)", "French (fr)", "German (de)", "Russian (ru)", "Arabic (ar)")
                        val codes = arrayOf("es", "fr", "de", "ru", "ar")
                        val currentIdx = codes.indexOf(targetLanguage).coerceAtLeast(0)

                        AlertDialog.Builder(context)
                            .setTitle("Select Target Language")
                            .setSingleChoiceItems(targets, currentIdx) { dialog, which ->
                                targetLanguage = codes[which]
                                prefs.translationTargetLang = codes[which]
                                dialog.dismiss()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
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
                            ZFontAutomator.showOEMInstructionsDialog(context)
                        }
                    )
                }

                IOSSettingsActionRow(
                    title = "Export iOS 26.4 Emoji Font",
                    subtitle = "Saves AppleColorEmoji.ttf directly to Downloads",
                    onClick = {
                        val path = org.iosclone.keyboard.emoji.EmojiStickerHelper.exportEmojiFontToDownloads(context)
                        if (path != null) {
                            AlertDialog.Builder(context)
                                .setTitle("Font Exported Successfully")
                                .setMessage("AppleColorEmoji.ttf was saved to:\n\n$path\n\n${if (isNothing) "You can now apply it using zFont 3 with Shizuku (no root needed on Nothing OS) or Magisk." else "You can now apply it via zFont 3 in 1 tap."}")
                                .setPositiveButton("OK", null)
                                .show()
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
                            AlertDialog.Builder(context)
                                .setTitle("Nothing Phone iOS Emoji Guide (No Root)")
                                .setMessage(
                                    "To get authentic iOS emojis inside Notes, Instagram, and all apps system-wide:\n\n" +
                                    "1. Tap 'Export iOS 26.4 Emoji Font' above.\n\n" +
                                    "2. Install zFont 3 and Shizuku from Google Play.\n\n" +
                                    "3. In zFont 3, tap 'Load Custom Font', pick 'iOS_26.4_AppleColorEmoji.ttf' from your Downloads folder, and tap 'Apply (Shizuku)'.\n\n" +
                                    "All apps across Nothing OS (Notes, Instagram, WhatsApp) will now render Apple iOS emojis natively!"
                                )
                                .setPositiveButton("Got It", null)
                                .show()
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
                                            AlertDialog.Builder(context)
                                                .setTitle("Remove Old Version First")
                                                .setMessage(
                                                    "The installed copy of iOS Keyboard was signed with a different key " +
                                                        "(builds before 1.3.0 used a random key), so Android can't update it in place.\n\n" +
                                                        "Tap Continue: the update is saved to your Downloads folder and Android will ask to " +
                                                        "uninstall the old copy. Then open the saved APK to install the new version. " +
                                                        "This is a one-time step — future updates install normally."
                                                )
                                                .setPositiveButton("Continue") { _, _ ->
                                                    val saved = AppUpdateChecker.startConflictResolution(context, apk)
                                                    Toast.makeText(
                                                        context,
                                                        if (saved != null) "Saved to $saved" else "After uninstalling, download the APK from GitHub Releases",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                                .setNegativeButton("Cancel", null)
                                                .show()
                                        },
                                        onError = { err ->
                                            updateProgress = -1
                                            updateSubtitle = "Download failed"
                                            AlertDialog.Builder(context)
                                                .setTitle("Update Download Failed")
                                                .setMessage("In-app download was interrupted: $err\n\nWould you like to open your browser to download the APK directly?")
                                                .setPositiveButton("Open Browser") { _, _ ->
                                                    AppUpdateChecker.openInBrowser(context, url)
                                                }
                                                .setNegativeButton("Cancel", null)
                                                .show()
                                        }
                                    )
                                }

                                if (info.hasUpdate && info.apkDownloadUrl != null) {
                                    updateSubtitle = "Update available: ${info.latestVersion}"
                                    AlertDialog.Builder(context)
                                        .setTitle("Software Update Available")
                                        .setMessage("A new version (${info.latestVersion}) of iOS Keyboard is available.\n\nRelease Notes:\n${info.releaseNotes}\n\nWould you like to download and install now?")
                                        .setPositiveButton("Update Now") { _, _ ->
                                            downloadAction(info.apkDownloadUrl)
                                        }
                                        .setNeutralButton("Browser") { _, _ ->
                                            AppUpdateChecker.openInBrowser(context, info.apkDownloadUrl)
                                        }
                                        .setNegativeButton("Later", null)
                                        .show()
                                } else if (info.apkDownloadUrl != null) {
                                    updateSubtitle = "iOS Keyboard is up to date (${info.latestVersion})"
                                    AlertDialog.Builder(context)
                                        .setTitle("Latest Version Installed")
                                        .setMessage("You have the latest version (${info.latestVersion}). Would you like to reinstall or update from the latest build?")
                                        .setPositiveButton("Reinstall") { _, _ ->
                                            downloadAction(info.apkDownloadUrl)
                                        }
                                        .setNeutralButton("Browser") { _, _ ->
                                            AppUpdateChecker.openInBrowser(context, info.apkDownloadUrl)
                                        }
                                        .setNegativeButton("Cancel", null)
                                        .show()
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
                    title = "100% Offline Privacy Guarantee",
                    subtitle = "No keylogging, zero telemetry, full offline guarantee",
                    onClick = {
                        AlertDialog.Builder(context)
                            .setTitle("Privacy Guarantee")
                            .setMessage("iOS Keyboard for Android is engineered with privacy as a foundational principle. Keystrokes, passwords, and clipboard data are processed entirely on-device and never leave your phone. Zero network analytics or tracking.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                )
                IOSSettingsActionRow(
                    title = "Version",
                    trailingText = "$currentVersion (Apple Intelligence)",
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
                        AlertDialog.Builder(context)
                            .setTitle("Uninstall iOS Keyboard?")
                            .setMessage("Your learned vocabulary, autocorrect habits, and custom dictionaries will be safely backed up to Documents/iOSKeyboard so you will NOT lose them if you reinstall.\n\nProceed to uninstall?")
                            .setPositiveButton("Backup & Uninstall") { _, _ ->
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
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                )
            }

            Spacer(modifier = Modifier.height(36.dp))
        }
    }
}
