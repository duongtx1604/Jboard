package org.iosclone.keyboard

import org.iosclone.keyboard.settings.AppUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun testVersionComparison() {
        assertTrue(AppUpdateChecker.compareVersions("1.2.5", "1.2.1") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.3.0", "1.2.5") > 0)
        assertTrue(AppUpdateChecker.compareVersions("2.0.0", "1.9.9") > 0)
        assertEquals(0, AppUpdateChecker.compareVersions("1.2.5", "1.2.5"))
        assertTrue(AppUpdateChecker.compareVersions("1.2.1", "1.2.5") < 0)
    }

    @Test
    fun testVersionComparisonWithSuffixes() {
        assertTrue(AppUpdateChecker.compareVersions("1.3.0", "1.2.8") > 0)
        assertEquals(0, AppUpdateChecker.compareVersions("1.3.0", "1.3.0-debug"))
        assertTrue(AppUpdateChecker.compareVersions("1.10.0", "1.9.9") > 0)
    }

    @Test
    fun testParseReleasePrefersReleaseApk() {
        val json = """
            {"tag_name":"v1.3.0","body":"notes","assets":[
              {"name":"iOSKeyboard-1.3.0-debug.apk","browser_download_url":"https://x/debug.apk"},
              {"name":"iOSKeyboard-1.3.0.apk","browser_download_url":"https://x/release.apk"}
            ]}
        """.trimIndent()
        val info = AppUpdateChecker.parseRelease(json, "1.2.8")
        assertTrue(info.hasUpdate)
        assertEquals("v1.3.0", info.latestVersion)
        assertEquals("https://x/release.apk", info.apkDownloadUrl)
        assertEquals(false, AppUpdateChecker.parseRelease(json, "1.3.0").hasUpdate)
    }

    @Test
    fun testParseReleaseRecordsApkSize() {
        val json = """
            {"tag_name":"v1.5.8","body":"notes","assets":[
              {"name":"iOSKeyboard-1.5.8.apk","browser_download_url":"https://x/release.apk","size":15234567}
            ]}
        """.trimIndent()
        assertEquals(15234567L, AppUpdateChecker.parseRelease(json, "1.5.7").apkSizeBytes)
        val noSize = json.replace(",\"size\":15234567", "")
        assertEquals(0L, AppUpdateChecker.parseRelease(noSize, "1.5.7").apkSizeBytes)
    }
}
