package com.lakshadweep.shipprogram.notify

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object NotifyScheduler {
    private const val WORK_NAME = "notify_check"

    private fun periodic(wm: WorkManager, policy: ExistingPeriodicWorkPolicy) {
        val req = PeriodicWorkRequestBuilder<AlertWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, policy, req)
    }

    /** Called whenever the user saves settings: re-plans checks and runs one right away. */
    fun apply(ctx: Context) {
        val prefs = NotifPrefs(ctx)
        val wm = WorkManager.getInstance(ctx.applicationContext)
        if (prefs.enabled && (prefs.newAlerts || prefs.bookingOpens)) {
            Notifier.ensureChannels(ctx)
            periodic(wm, ExistingPeriodicWorkPolicy.UPDATE)
            wm.enqueue(OneTimeWorkRequestBuilder<AlertWorker>().build())
        } else {
            wm.cancelUniqueWork(WORK_NAME)
            NotifyChecker.cancelAll(ctx, prefs)
        }
    }

    /** Called when the app starts: makes sure background checks are running. */
    fun ensure(ctx: Context) {
        val prefs = NotifPrefs(ctx)
        if (prefs.enabled && (prefs.newAlerts || prefs.bookingOpens)) {
            periodic(WorkManager.getInstance(ctx.applicationContext), ExistingPeriodicWorkPolicy.KEEP)
        }
    }
}
