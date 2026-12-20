package com.jboard.keyboard.ui

import android.content.Context
import com.jboard.keyboard.settings.FullBackupManager
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ShareSetup
import com.jboard.keyboard.settings.purgeLegacyNetworkPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** API keys stored by older builds never leave the phone, and are wiped from it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PrivacyTest {
    private fun seedLegacySecrets(ctx: Context) =
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear()
            .putString("gemini_api_key", "AIzaGEMINISECRET").putString("custom_ai_key", "sk-OWNSECRET")
            .putString("custom_ai_base_url", "https://api.example.com/v1").putBoolean("auto_update_enabled", true)
            .putBoolean("haptics_enabled", false).commit()

    @Test fun apiKeysNeverInBackupsOrLinks() {
        val ctx = RuntimeEnvironment.getApplication()
        seedLegacySecrets(ctx)
        val backup = FullBackupManager.exportToJson(ctx)
        assertFalse(backup, "GEMINISECRET" in backup || "OWNSECRET" in backup || "api.example.com" in backup)
        val link = ShareSetup.exportJson(ctx).toString()
        assertFalse(link, "GEMINISECRET" in link || "OWNSECRET" in link)
    }

    @Test fun legacyNetworkPrefsAreWipedButUserSettingsKept() {
        val ctx = RuntimeEnvironment.getApplication()
        seedLegacySecrets(ctx)
        val raw = ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        assertEquals(4, purgeLegacyNetworkPrefs(raw))
        for (k in KeyboardPreferences.LEGACY_NETWORK_PREF_KEYS) assertFalse("$k still stored", raw.contains(k))
        assertFalse("a real user setting must survive", raw.getBoolean("haptics_enabled", true))
        assertEquals("idempotent", 0, purgeLegacyNetworkPrefs(raw))
    }
}
