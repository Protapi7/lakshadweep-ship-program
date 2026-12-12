package com.lakshadweep.shipprogram.notify

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

class AlertWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        try {
            NotifyChecker.check(applicationContext)
        } catch (e: Exception) {
            // try again at the next scheduled check
        }
        return Result.success()
    }
}
