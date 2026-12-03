package org.iosclone.keyboard.settings

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Battery-friendly background auto-update: runs at most every 12 h, only with network,
 * only when the battery isn't low, and (by default) only on unmetered Wi-Fi.
 */
class UpdateJobService : JobService() {

    companion object {
        private const val JOB_ID = 4200
        private const val TAG = "UpdateJobService"

        /** Schedules or cancels the periodic job to match the user's toggle. Cheap to call often. */
        fun sync(context: Context) {
            val prefs = KeyboardPreferences(context)
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (!prefs.autoUpdateEnabled) {
                scheduler.cancel(JOB_ID)
                return
            }
            val network = if (prefs.autoUpdateWifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY
            val existing = scheduler.getPendingJob(JOB_ID)
            if (existing != null && existing.networkType == network) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJobService::class.java))
                .setRequiredNetworkType(network)
                .setRequiresBatteryNotLow(true)
                .setPersisted(true)
                .setPeriodic(TimeUnit.HOURS.toMillis(12), TimeUnit.HOURS.toMillis(2))
                .build()
            try {
                scheduler.schedule(job)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule update job", e)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val prefs = KeyboardPreferences(this)
        if (!prefs.autoUpdateEnabled) return false
        work = scope.launch {
            try {
                val info = AppUpdateChecker.checkBlocking(AppUpdateChecker.currentVersionName(this@UpdateJobService), AppUpdateChecker.isDebugBuild(this@UpdateJobService))
                prefs.lastKnownLatestVersion = info.latestVersion
                prefs.lastUpdateCheckAt = System.currentTimeMillis()
                val url = info.apkDownloadUrl
                if (info.hasUpdate && url != null) {
                    val apk = AppUpdateChecker.downloadApk(this@UpdateJobService, url)
                    when {
                        AppUpdateChecker.signaturesMatch(this@UpdateJobService, apk) == false ->
                            UpdateNotifier.notifyConflict(this@UpdateJobService)
                        AppUpdateChecker.needsInstallPermission(this@UpdateJobService) -> { /* wait for user to grant in Settings */ }
                        else -> AppUpdateChecker.installWithSession(this@UpdateJobService, apk, background = true)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Background update check failed: ${e.message}")
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true // retry later
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
