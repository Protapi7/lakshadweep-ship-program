package com.lakshadweep.shipprogram.notify

import android.Manifest
import android.app.Activity
import android.os.Build
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat

/** Notification options screen: new alerts, booking-opening reminders, and which vessels to watch. */
object NotificationSettingsDialog {
    private val LEAD_OPTIONS = listOf(0, 5, 10, 15, 30, 60)
    private val DEFAULT_VESSELS = listOf(
        "MV Corals", "MV Arabian Sea", "MV Lakshadweep Sea", "MV Lagoons", "HSC Valiyapani", "HSC Parali",
        "HSC Cheriyapani", "HSC Black Marlin", "HSC Blue Marlin", "HSC Skip Jack"
    )

    private fun requestPermissionIfNeeded(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(activity)) {
            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    fun show(activity: Activity) {
        val prefs = NotifPrefs(activity)
        val pad = (16 * activity.resources.displayMetrics.density).toInt()

        val root = LinearLayout(activity)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(pad, pad / 2, pad, 0)

        fun makeSwitch(label: String, checked: Boolean): SwitchCompat {
            val s = SwitchCompat(activity)
            s.text = label
            s.isChecked = checked
            s.textSize = 16f
            s.setPadding(0, pad / 2, 0, pad / 2)
            return s
        }

        val swMaster = makeSwitch("Notifications", prefs.enabled)
        val swAlerts = makeSwitch("All new alerts (cancellations, weather warnings, changes)", prefs.newAlerts)
        val swBooking = makeSwitch("Ticket booking opening time", prefs.bookingOpens)

        val leadLabel = TextView(activity)
        leadLabel.text = "Remind me"
        leadLabel.setPadding(0, pad / 2, 0, 0)
        val spinner = Spinner(activity)
        spinner.adapter = ArrayAdapter(
            activity,
            android.R.layout.simple_spinner_dropdown_item,
            LEAD_OPTIONS.map { if (it == 0) "At booking opening time" else "$it minutes before" }
        )
        spinner.setSelection(LEAD_OPTIONS.indexOf(prefs.leadMinutes).coerceAtLeast(0))

        var chosen: Set<String> = prefs.vessels
        val vesselBtn = Button(activity)
        fun refreshVesselButton() {
            vesselBtn.text = if (chosen.isEmpty()) "Vessels: all" else "Vessels: ${chosen.size} selected"
        }
        refreshVesselButton()
        vesselBtn.setOnClickListener {
            val names = prefs.knownVessels.ifEmpty { DEFAULT_VESSELS.toSet() }.sorted()
            val checked = BooleanArray(names.size) { names[it] in chosen }
            AlertDialog.Builder(activity)
                .setTitle("Booking times for (none selected = all)")
                .setMultiChoiceItems(names.toTypedArray(), checked) { _, index, isOn -> checked[index] = isOn }
                .setPositiveButton("OK") { _, _ ->
                    chosen = names.filterIndexed { index, _ -> checked[index] }.toSet()
                    refreshVesselButton()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        val testBtn = Button(activity)
        testBtn.text = "Send test notification"
        testBtn.setOnClickListener {
            requestPermissionIfNeeded(activity)
            Notifier.post(activity, 1, Notifier.CH_ALERTS, "Test notification", "Notifications are working.")
        }

        val note = TextView(activity)
        note.text = "Booking-time reminders are set on your phone and fire at the right time. " +
            "New alerts are checked in the background about every 15 minutes."
        note.textSize = 12f
        note.setPadding(0, pad / 2, 0, pad / 2)

        for (v in listOf(swMaster, swAlerts, swBooking, leadLabel, spinner, vesselBtn, testBtn, note)) {
            root.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val scroll = ScrollView(activity)
        scroll.addView(root)

        AlertDialog.Builder(activity)
            .setTitle("Notifications")
            .setView(scroll)
            .setPositiveButton("Save") { _, _ ->
                prefs.enabled = swMaster.isChecked
                prefs.newAlerts = swAlerts.isChecked
                prefs.bookingOpens = swBooking.isChecked
                prefs.leadMinutes = LEAD_OPTIONS[spinner.selectedItemPosition]
                prefs.vessels = chosen
                if (prefs.enabled) requestPermissionIfNeeded(activity)
                NotifyScheduler.apply(activity)
                Toast.makeText(activity, if (prefs.enabled) "Notifications saved" else "Notifications off", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
