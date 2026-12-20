package com.jboard.keyboard.settings

import android.content.Context

/** The installed app version, for About and backups (there is no online update check). */
object AppVersion {
    fun name(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    } catch (_: Exception) {
        "0"
    }
}
