package org.iosclone.keyboard.ui

import android.content.Context
import org.iosclone.keyboard.settings.FullBackup
import org.iosclone.keyboard.settings.ShareSetup
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 1.6.0 privacy pass: API keys never leave the phone (backup in Downloads, share links). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PrivacyTest {
    @Test fun apiKeysNeverInBackupsOrLinks() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear()
            .putString("gemini_api_key", "AIzaGEMINISECRET").putString("custom_ai_key", "sk-OWNSECRET").commit()
        val backup = FullBackup.export(ctx).toString()
        assertFalse(backup, "GEMINISECRET" in backup || "OWNSECRET" in backup)
        val link = ShareSetup.exportJson(ctx).toString()
        assertFalse(link, "GEMINISECRET" in link || "OWNSECRET" in link)
    }
}
