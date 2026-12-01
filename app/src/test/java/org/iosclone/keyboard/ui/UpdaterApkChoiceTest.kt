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
}
