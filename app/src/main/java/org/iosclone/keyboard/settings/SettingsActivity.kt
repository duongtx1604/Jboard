package org.iosclone.keyboard.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme

class SettingsActivity : ComponentActivity() {

    private lateinit var preferences: KeyboardPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = KeyboardPreferences(this)
        // Before anything writes settings: new install or update (tiny APK, 1.6.0).
        FirstRun.decide(this, preferences)
        org.iosclone.keyboard.i18n.I18n.init(this)
        preferences.setUpKeyboardLanguageOnce()
        FirstRun.restoreAfterUpdate(this, preferences)
        if (intent?.getBooleanExtra("apply_ios_emoji", false) == true) org.iosclone.keyboard.settings.ui.IosEmojiStart.pending = true
        UpdateJobService.sync(this)
        if (preferences.autoUpdateEnabled) requestNotificationPermissionIfNeeded()

        setContent {
            IOSSettingsTheme {
                var setup by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(FirstRun.needsSetup(preferences)) }
                androidx.compose.foundation.layout.Box {
                    IOSSettingsScreen(
                        prefs = preferences,
                        onAutoUpdateChanged = { enabled ->
                            UpdateJobService.sync(this@SettingsActivity)
                            if (enabled) requestNotificationPermissionIfNeeded()
                        }
                    )
                    if (setup) org.iosclone.keyboard.settings.ui.SetupSheet(
                        choices = setupChoices(),
                        onContinue = { v ->
                            setup = false
                            FirstRun.applySetup(this@SettingsActivity, preferences, iosEmoji = v[0], wordLists = v[1], translate = v[2]) { ok ->
                                if (!ok) android.widget.Toast.makeText(this@SettingsActivity,
                                    org.iosclone.keyboard.i18n.tr("Some downloads didn't finish. They'll retry from Settings."), android.widget.Toast.LENGTH_LONG).show()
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
        if (intent.getBooleanExtra("apply_ios_emoji", false)) { org.iosclone.keyboard.settings.ui.IosEmojiStart.pending = true; recreate() }
    }

    private fun setupChoices(): List<org.iosclone.keyboard.settings.ui.SetupChoice> {
        val mb = org.iosclone.keyboard.i18n.tr("{0} MB download")
        val langMb = FirstRun.languagePacks(preferences).sumOf { Packs.sizeMb(this, it) }
        return listOf(
            org.iosclone.keyboard.settings.ui.SetupChoice("iOS Emoji",
                org.iosclone.keyboard.i18n.tr("Apple-style emoji inside the keyboard") + " · " + mb.replace("{0}", Packs.sizeMb(this, Packs.EMOJI_FONT).toString()), true),
            org.iosclone.keyboard.settings.ui.SetupChoice("Autocorrect for Your Languages",
                if (langMb == 0) org.iosclone.keyboard.i18n.tr("English is built in") else org.iosclone.keyboard.i18n.tr("Word lists for your keyboards") + " · " + mb.replace("{0}", langMb.toString()), langMb > 0),
            org.iosclone.keyboard.settings.ui.SetupChoice("Translate",
                org.iosclone.keyboard.i18n.tr("On-device translation; each language downloads when you first use it"), false)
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
