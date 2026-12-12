package com.lakshadweep.shipprogram.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Fires at (or just before) the moment ticket booking opens. */
class ReleaseAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: return
        val text = intent.getStringExtra("text") ?: ""
        val id = intent.getIntExtra("id", 0)
        Notifier.post(context, id, Notifier.CH_BOOKING, title, text)
    }
}
