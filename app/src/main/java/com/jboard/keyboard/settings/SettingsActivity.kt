package com.jboard.keyboard.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.jboard.keyboard.settings.ui.JboardSettingsScreen
import com.jboard.keyboard.settings.ui.IOSSettingsTheme

class SettingsActivity : ComponentActivity() {

    private lateinit var preferences: KeyboardPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = KeyboardPreferences(this)
        com.jboard.keyboard.view.Motion.fontDir = CustomFonts.dir(this)
        // Before anything writes settings: new install or update (tiny APK, 1.6.0).
        FirstRun.decide(this, preferences)
        com.jboard.keyboard.i18n.I18n.init(this)
        preferences.setUpKeyboardLanguageOnce()
        FirstRun.restoreAfterUpdate(this, preferences)
        if (intent?.getBooleanExtra("apply_ios_emoji", false) == true) com.jboard.keyboard.settings.ui.IosEmojiStart.pending = true
        sharedSetupFrom(intent)?.let { com.jboard.keyboard.settings.ui.SharedSetupStart.pendingCode = it }
        UpdateJobService.sync(this)
        if (preferences.autoUpdateEnabled) requestNotificationPermissionIfNeeded()

        setContent {
            IOSSettingsTheme {
                var setup by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(FirstRun.needsSetup(preferences)) }
                androidx.compose.foundation.layout.Box {
                    JboardSettingsScreen(
                        prefs = preferences,
                        onAutoUpdateChanged = { enabled ->
                            UpdateJobService.sync(this@SettingsActivity)
                            if (enabled) requestNotificationPermissionIfNeeded()
                        }
                    )
                    if (setup) com.jboard.keyboard.settings.ui.SetupSheet(
                        choices = setupChoices(),
                        onContinue = { v ->
                            setup = false
                            FirstRun.applySetup(this@SettingsActivity, preferences, iosEmoji = v[0], wordLists = false, translate = v[1]) { ok ->
                                if (!ok) android.widget.Toast.makeText(this@SettingsActivity,
                                    com.jboard.keyboard.i18n.tr("Some downloads didn't finish. They'll retry from Settings."), android.widget.Toast.LENGTH_LONG).show()
                            }
                        },
                        onSkip = {
                            setup = false
                            FirstRun.applySetup(this@SettingsActivity, preferences, iosEmoji = false, wordLists = false, translate = false)
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // From the keyboard while Settings was open: run the flow now (recreate keeps it simple).
        if (intent.getBooleanExtra("apply_ios_emoji", false)) { com.jboard.keyboard.settings.ui.IosEmojiStart.pending = true; recreate() }
        sharedSetupFrom(intent)?.let { com.jboard.keyboard.settings.ui.SharedSetupStart.pendingCode = it; recreate() }
    }

    /** A setup link opened (jboard://setup?d=…) or a message with one shared to the app. */
    private fun sharedSetupFrom(intent: android.content.Intent?): String? = when (intent?.action) {
        android.content.Intent.ACTION_VIEW -> ShareSetup.findCode(intent.dataString)
        android.content.Intent.ACTION_SEND -> ShareSetup.findCode(intent.getStringExtra(android.content.Intent.EXTRA_TEXT))
        else -> null
    }

    private fun setupChoices(): List<com.jboard.keyboard.settings.ui.SetupChoice> {
        val mb = com.jboard.keyboard.i18n.tr("{0} MB download")
        return listOf(
            com.jboard.keyboard.settings.ui.SetupChoice("Jboard Emoji",
                com.jboard.keyboard.i18n.tr("High-resolution color emoji inside the keyboard") + " · " + mb.replace("{0}", Packs.sizeMb(this, Packs.EMOJI_FONT).toString()), true),
            com.jboard.keyboard.settings.ui.SetupChoice("Translate",
                com.jboard.keyboard.i18n.tr("On-device translation; each language downloads when you first use it"), false)
        )
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 42)
        }
    }
}
