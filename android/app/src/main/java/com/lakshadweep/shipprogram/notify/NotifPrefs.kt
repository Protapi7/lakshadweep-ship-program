package com.lakshadweep.shipprogram.notify

import android.content.Context

/** Notification settings chosen by the user (stored on the phone). */
class NotifPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("notif_prefs", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) { sp.edit().putBoolean("enabled", v).apply() }

    /** Notify for every new IRCTC alert. */
    var newAlerts: Boolean
        get() = sp.getBoolean("new_alerts", true)
        set(v) { sp.edit().putBoolean("new_alerts", v).apply() }

    /** Notify when ticket booking opens for a schedule. */
    var bookingOpens: Boolean
        get() = sp.getBoolean("booking_opens", true)
        set(v) { sp.edit().putBoolean("booking_opens", v).apply() }

    var leadMinutes: Int
        get() = sp.getInt("lead_minutes", 10)
        set(v) { sp.edit().putInt("lead_minutes", v).apply() }

    /** Vessels to watch for booking times. Empty means all vessels. */
    var vessels: Set<String>
        get() = (sp.getStringSet("vessels", emptySet()) ?: emptySet()).toSet()
        set(v) { sp.edit().putStringSet("vessels", v.toSet()).apply() }

    var knownVessels: Set<String>
        get() = (sp.getStringSet("known_vessels", emptySet()) ?: emptySet()).toSet()
        set(v) { sp.edit().putStringSet("known_vessels", v.toSet()).apply() }

    var seenAlertIds: Set<String>
        get() = (sp.getStringSet("seen_alerts", emptySet()) ?: emptySet()).toSet()
        set(v) { sp.edit().putStringSet("seen_alerts", v.toSet()).apply() }

    var baselined: Boolean
        get() = sp.getBoolean("baselined", false)
        set(v) { sp.edit().putBoolean("baselined", v).apply() }

    var scheduledKeys: Set<String>
        get() = (sp.getStringSet("scheduled_keys", emptySet()) ?: emptySet()).toSet()
        set(v) { sp.edit().putStringSet("scheduled_keys", v.toSet()).apply() }
}
