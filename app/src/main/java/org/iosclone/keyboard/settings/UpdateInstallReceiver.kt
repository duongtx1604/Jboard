package org.iosclone.keyboard.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import android.widget.Toast
import androidx.core.content.IntentCompat
import java.io.File

/** Receives PackageInstaller session results for in-app updates. */
class UpdateInstallReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_INSTALL_STATUS = "org.iosclone.keyboard.UPDATE_INSTALL_STATUS"
        const val EXTRA_APK_PATH = "apk_path"
        const val EXTRA_BACKGROUND = "background"
        private const val TAG = "UpdateInstallReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_STATUS) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val background = intent.getBooleanExtra(EXTRA_BACKGROUND, false)
        val apk = intent.getStringExtra(EXTRA_APK_PATH)?.let(::File)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.i(TAG, "Install status=$status background=$background msg=$message")

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (background) {
                    // Android blocks activity starts from the background: ask via notification.
                    UpdateNotifier.notifyReadyToInstall(context, confirm)
                } else {
                    try {
                        context.startActivity(confirm)
                    } catch (e: Exception) {
                        UpdateNotifier.notifyReadyToInstall(context, confirm)
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                // Normally our process is replaced before this arrives.
                UpdateNotifier.cancel(context)
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                // Installed copy is signed with a different key / conflicting package.
                if (apk == null || !apk.exists()) return
                if (background) {
                    UpdateNotifier.notifyConflict(context)
                } else {
                    val saved = AppUpdateChecker.startConflictResolution(context, apk)
                    Toast.makeText(
                        context,
                        if (saved != null) "Settings backed up. Update saved to $saved — open it after uninstalling, then tap Restore Backup."
                        else "Old version must be removed first. Download the update again from GitHub after uninstalling.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> { /* user cancelled */ }
            else -> {
                if (!background) {
                    Toast.makeText(context, "Update failed: ${message ?: "unknown error"}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
