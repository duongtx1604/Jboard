package org.iosclone.keyboard.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme

class SettingsActivity : ComponentActivity() {

    private lateinit var preferences: KeyboardPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = KeyboardPreferences(this)
        org.iosclone.keyboard.i18n.I18n.init(this)
        preferences.setUpKeyboardLanguageOnce()
        UpdateJobService.sync(this)
        if (preferences.autoUpdateEnabled) requestNotificationPermissionIfNeeded()

        setContent {
            IOSSettingsTheme {
                IOSSettingsScreen(
                    prefs = preferences,
                    onAutoUpdateChanged = { enabled ->
                        UpdateJobService.sync(this)
                        if (enabled) requestNotificationPermissionIfNeeded()
                    }
                )
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 42)
        }
    }
}
