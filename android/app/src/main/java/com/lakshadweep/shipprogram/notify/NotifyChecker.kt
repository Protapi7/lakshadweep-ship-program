package com.lakshadweep.shipprogram.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.lakshadweep.shipprogram.network.OnlineScheduleClient
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Reads the latest schedule data, posts notifications for new alerts and sets reminders for booking times. */
object NotifyChecker {
    private val IST: ZoneId = ZoneId.of("Asia/Kolkata")
    private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    private class AlertItem(val id: String, val title: String, val text: String)

    private class ReleaseItem(
        val vessel: String,
        val sail: String,
        val opens: LocalDateTime,
        val route: String
    ) {
        val key: String get() = "$vessel|$sail|$opens"
    }

    private fun JsonObject.str(name: String): String {
        val e = get(name)
        return if (e == null || e.isJsonNull) "" else e.asString
    }

    private fun download(baseUrl: String): String? {
        return try {
            val url = URL("$baseUrl?t=${System.currentTimeMillis()}")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.useCaches = false
            conn.setRequestProperty("Cache-Control", "no-cache")
            try {
                if (conn.responseCode !in 200..299) return null
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            null
        }
    }

    fun check(ctx: Context) {
        val prefs = NotifPrefs(ctx)
        if (!prefs.enabled) {
            cancelAll(ctx, prefs)
            return
        }
        val text = download(OnlineScheduleClient.RAW_SCHEDULE_JSON_URL)
            ?: download(OnlineScheduleClient.SCHEDULE_JSON_URL)
            ?: return
        val root = JsonParser.parseString(text).asJsonObject
        val ships = root.getAsJsonObject("ships")
        if (ships != null) prefs.knownVessels = ships.keySet().toSet()
        handleAlerts(ctx, prefs, root)
        handleReleases(ctx, prefs, root)
    }

    private fun handleAlerts(ctx: Context, prefs: NotifPrefs, root: JsonObject) {
        val arr = root.getAsJsonArray("alerts") ?: return
        val all = mutableListOf<AlertItem>()
        for (e in arr) {
            if (!e.isJsonObject) continue
            val o = e.asJsonObject
            val id = o.str("id")
            if (id.isBlank()) continue
            all.add(AlertItem(id, o.str("title"), o.str("text")))
        }
        val seen = prefs.seenAlertIds
        val fresh = all.filter { it.id !in seen }
        // First check only records what already exists, so old alerts do not flood the phone.
        if (prefs.baselined && prefs.newAlerts && fresh.isNotEmpty()) {
            if (fresh.size <= 3) {
                for (a in fresh) {
                    Notifier.post(ctx, a.id.hashCode(), Notifier.CH_ALERTS, a.title.ifBlank { "New alert" }, a.text.lines().firstOrNull().orEmpty())
                }
            } else {
                Notifier.post(
                    ctx, 7001, Notifier.CH_ALERTS, "${fresh.size} new alerts",
                    fresh.take(4).joinToString("\n") { it.title }
                )
            }
        }
        prefs.seenAlertIds = (seen + all.map { it.id }).toList().takeLast(300).toSet()
        prefs.baselined = true
    }

    private fun parseOpens(r: String): LocalDateTime? {
        return try {
            LocalDateTime.parse(r.trim().replace(' ', 'T'))
        } catch (e: Exception) {
            null
        }
    }

    private fun handleReleases(ctx: Context, prefs: NotifPrefs, root: JsonObject) {
        val old = prefs.scheduledKeys
        if (!prefs.bookingOpens) {
            cancelKeys(ctx, old)
            prefs.scheduledKeys = emptySet()
            return
        }
        val ships = root.getAsJsonObject("ships") ?: return
        val wanted = prefs.vessels
        val nowIst = LocalDateTime.now(IST)
        val found = LinkedHashMap<String, ReleaseItem>()
        for ((name, el) in ships.entrySet()) {
            if (wanted.isNotEmpty() && name !in wanted) continue
            if (!el.isJsonObject) continue
            val days = el.asJsonObject.getAsJsonObject("days") ?: continue
            for ((date, stopsEl) in days.entrySet()) {
                if (!stopsEl.isJsonArray) continue
                val stops = stopsEl.asJsonArray
                val ports = stops.filter { it.isJsonObject }
                    .map { it.asJsonObject.str("p") }
                    .filter { it.isNotBlank() && it != "CANCELLED" && it != "STANDBY" && it != "LAY UP" }
                    .distinct()
                for (se in stops) {
                    if (!se.isJsonObject) continue
                    val r = se.asJsonObject.str("r")
                    if (r.isBlank()) continue
                    val opens = parseOpens(r) ?: continue
                    if (!opens.isAfter(nowIst)) continue
                    if (opens.isAfter(nowIst.plusDays(14))) continue
                    val item = ReleaseItem(name, date, opens, ports.joinToString(" → "))
                    found[item.key] = item
                }
            }
        }
        val lead = prefs.leadMinutes
        val nowMs = System.currentTimeMillis()
        for (item in found.values) {
            var trigger = item.opens.minusMinutes(lead.toLong()).atZone(IST).toInstant().toEpochMilli()
            if (trigger < nowMs + 3000) trigger = nowMs + 3000
            val sailShort = try {
                java.time.LocalDate.parse(item.sail).format(SHORT_DATE)
            } catch (e: Exception) {
                item.sail
            }
            val time = item.opens.toLocalTime().toString()
            val whenText = if (lead > 0) "Booking opens at $time (in $lead min)" else "Booking opens now ($time)"
            val body = buildString {
                append(whenText)
                append("\nSailing: ")
                append(sailShort)
                if (item.route.isNotBlank()) {
                    append(" · ")
                    append(item.route)
                }
            }
            schedule(ctx, item.key, trigger, "Booking opens: ${item.vessel}", body)
        }
        cancelKeys(ctx, old - found.keys)
        prefs.scheduledKeys = found.keys.toSet()
    }

    private fun pendingFor(ctx: Context, key: String, title: String, text: String): PendingIntent {
        val i = Intent(ctx, ReleaseAlarmReceiver::class.java)
        i.action = "release:$key"
        i.putExtra("title", title)
        i.putExtra("text", text)
        i.putExtra("id", key.hashCode())
        return PendingIntent.getBroadcast(
            ctx, key.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun schedule(ctx: Context, key: String, triggerMs: Long, title: String, text: String) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingFor(ctx, key, title, text))
    }

    private fun cancelKeys(ctx: Context, keys: Set<String>) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (k in keys) am.cancel(pendingFor(ctx, k, "", ""))
    }

    fun cancelAll(ctx: Context, prefs: NotifPrefs) {
        cancelKeys(ctx, prefs.scheduledKeys)
        prefs.scheduledKeys = emptySet()
    }
}
