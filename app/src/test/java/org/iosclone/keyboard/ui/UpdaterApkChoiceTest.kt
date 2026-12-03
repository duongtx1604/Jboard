package org.iosclone.keyboard.ui

import org.iosclone.keyboard.settings.AppUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdaterApkChoiceTest {
    private val v155 = listOf(
        "iOSKeyboard-1.5.5-arm64.apk" to "a64", "iOSKeyboard-1.5.5-armv7.apk" to "a32",
        "iOSKeyboard-1.5.5-arm64-debug.apk" to "d64", "iOSKeyboard-1.5.5-armv7-debug.apk" to "d32"
    )
    private val v154 = listOf("iOSKeyboard-1.5.4-debug.apk" to "dbg", "iOSKeyboard-1.5.4.apk" to "uni")

    @Test fun picksTheApkForThisPhone() {
        assertEquals("a64", AppUpdateChecker.pickApk(v155, arrayOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals("a32", AppUpdateChecker.pickApk(v155, arrayOf("armeabi-v7a", "armeabi")))
        assertEquals("uni", AppUpdateChecker.pickApk(v154, arrayOf("arm64-v8a")))   // older single-APK releases
    }

    /** 1.6.0: the debug app only ever takes debug APKs, the normal app never does. */
    @Test fun debugBuildTakesOnlyDebugApks() {
        assertEquals("d64", AppUpdateChecker.pickApk(v155, arrayOf("arm64-v8a"), debug = true))
        assertEquals("d32", AppUpdateChecker.pickApk(v155, arrayOf("armeabi-v7a"), debug = true))
        assertEquals("dbg", AppUpdateChecker.pickApk(v154, arrayOf("arm64-v8a"), debug = true))
        val onlyRelease = listOf("iOSKeyboard-1.6.0-arm64.apk" to "r")
        val onlyDebug = listOf("iOSKeyboard-1.6.0-debug.apk" to "d")
        org.junit.Assert.assertNull("debug never installs the normal app", AppUpdateChecker.pickApk(onlyRelease, arrayOf("arm64-v8a"), debug = true))
        org.junit.Assert.assertNull("normal app never installs debug", AppUpdateChecker.pickApk(onlyDebug, arrayOf("arm64-v8a")))
    }

    @Test fun debugUpdater_seesTestPreReleases() {
        fun rel(tag: String, pre: Boolean, vararg assets: String) = org.json.JSONObject().put("tag_name", tag).put("prerelease", pre).put("body", "notes $tag")
            .put("assets", org.json.JSONArray(assets.map { org.json.JSONObject().put("name", it).put("browser_download_url", "https://x/$it").put("size", 1000) }))
        val list = org.json.JSONArray()
            .put(rel("v1.6.1", false, "iOSKeyboard-1.6.1-arm64.apk"))                       // newest, no debug APK: skipped
            .put(rel("v1.6.0-test", true, "iOSKeyboard-1.6.0-test-debug.apk"))
            .put(rel("v1.5.8", false, "iOSKeyboard-1.5.8-arm64.apk", "iOSKeyboard-1.5.8-arm64-debug.apk"))
        val info = AppUpdateChecker.parseDebugReleases(list.toString(), "1.5.8")
        org.junit.Assert.assertTrue(info.hasUpdate)
        assertEquals("v1.6.0-test", info.latestVersion)
        assertEquals("https://x/iOSKeyboard-1.6.0-test-debug.apk", info.apkDownloadUrl)
        // Already on it: no update offered.
        org.junit.Assert.assertFalse(AppUpdateChecker.parseDebugReleases(list.toString(), "1.6.0").hasUpdate)
        // Nothing with a debug APK: nothing offered.
        val none = AppUpdateChecker.parseDebugReleases(org.json.JSONArray().put(rel("v2.0", false, "a-arm64.apk")).toString(), "1.6.0")
        org.junit.Assert.assertFalse(none.hasUpdate)
        org.junit.Assert.assertNull(none.apkDownloadUrl)
    }
}

