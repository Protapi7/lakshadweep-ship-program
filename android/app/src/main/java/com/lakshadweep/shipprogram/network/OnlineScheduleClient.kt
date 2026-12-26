package com.lakshadweep.shipprogram.network

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.lakshadweep.shipprogram.model.DateTimeHelper
import com.lakshadweep.shipprogram.model.ProgramStatus
import com.lakshadweep.shipprogram.model.ShipProgram
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class OnlineScheduleResult(
    val updatedIso: String,
    val bookingUrl: String,
    val programs: List<ShipProgram>
)

object OnlineScheduleClient {
    const val WEB_APP_URL = "https://protapi7.github.io/lakshadweep-ship-program/"
    const val SCHEDULE_JSON_URL = "https://protapi7.github.io/lakshadweep-ship-program/data/schedule.json"
    const val RAW_SCHEDULE_JSON_URL =
        "https://raw.githubusercontent.com/Protapi7/lakshadweep-ship-program/main/docs/data/schedule.json"
    const val ONLINE_SOURCE_TAG = "Online"

    private data class StopEntry(
        val port: String,
        val arr: String?,
        val dep: String?,
        val note: String?,
        val release: String?
    )

    private data class DatedStop(
        val date: String,
        val stop: StopEntry
    )

    private data class MutableVoyage(
        val originPort: String,
        val departureDateTime: String,
        val legs: MutableList<DatedStop> = mutableListOf(),
        var arrivalDateTime: String = "",
        var releaseDateTime: String = "",
        var closed: Boolean = false,
        var hasNcc: Boolean = false,
        val additional: Boolean = false
    )

    fun fetchLatestSchedule(): OnlineScheduleResult {
        // Newest data comes straight from GitHub; the website copy is the fallback.
        return try {
            fetchFrom(RAW_SCHEDULE_JSON_URL)
        } catch (e: Exception) {
            fetchFrom(SCHEDULE_JSON_URL)
        }
    }

    private fun fetchFrom(baseUrl: String): OnlineScheduleResult {
        val url = URL("$baseUrl?t=${System.currentTimeMillis()}")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate")
            setRequestProperty("Pragma", "no-cache")
            setRequestProperty("Accept", "application/json")
        }

        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Server returned HTTP $code")
            }
            val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
                it.readText()
            }
            parseScheduleJson(body)
        } finally {
            conn.disconnect()
        }
    }

    fun parseScheduleJson(jsonText: String): OnlineScheduleResult {
        val root = JsonParser.parseString(jsonText).asJsonObject
        val updatedIso = root.optString("updated")
        val bookingUrl = root.optString("bookingUrl")
        val shipsObj = root.getAsJsonObject("ships") ?: JsonObject()

        val programs = mutableListOf<ShipProgram>()
        val now = LocalDateTime.now()
        val today = LocalDate.now()

        for ((shipName, shipElem) in shipsObj.entrySet()) {
            if (!shipElem.isJsonObject) continue
            val shipObj = shipElem.asJsonObject
            val kind = shipObj.optString("kind").ifBlank {
                if (shipName.startsWith("HSC", ignoreCase = true)) "hsc" else "ship"
            }
            val daysObj = shipObj.getAsJsonObject("days") ?: continue
            val sortedDates = daysObj.keySet().sorted()

            if (kind.equals("hsc", ignoreCase = true)) {
                programs.addAll(parseHscVessel(shipName, sortedDates, daysObj, bookingUrl, today))
            } else {
                programs.addAll(parseShipVessel(shipName, sortedDates, daysObj, bookingUrl, now, today))
            }
        }

        // live position (unofficial) goes on each vessel's next voyage
        root.getAsJsonObject("live")?.entrySet()?.forEach { (name, info) ->
            val text = info.asJsonObject.optString("s")
            val i = programs.indices
                .filter { programs[it].shipName == name && programs[it].status != ProgramStatus.COMPLETED.label }
                .minByOrNull { programs[it].departureDate }
            if (i != null && text.isNotBlank()) {
                programs[i] = programs[i].copy(notes = "Live (Telegram, unofficial): $text • ${programs[i].notes}")
            }
        }

        return OnlineScheduleResult(
            updatedIso = updatedIso,
            bookingUrl = bookingUrl,
            programs = programs
        )
    }

    private fun parseShipVessel(
        shipName: String,
        sortedDates: List<String>,
        daysObj: JsonObject,
        bookingUrl: String,
        now: LocalDateTime,
        today: LocalDate
    ): List<ShipProgram> {
        val voyages = mutableListOf<MutableVoyage>()
        var current: MutableVoyage? = null

        for (date in sortedDates) {
            val stops = parseStopsArray(daysObj.get(date))
            for (stop in stops) {
                if (stop.port.equals("LAY UP", ignoreCase = true) ||
                    stop.port.equals("CANCELLED", ignoreCase = true) ||
                    stop.port.equals("STANDBY", ignoreCase = true)
                ) {
                    continue
                }
                if (stop.port.equals("Kochi", ignoreCase = true)) {
                    if (!stop.arr.isNullOrBlank() && current != null) {
                        current.arrivalDateTime = "$date ${stop.arr}".trim()
                        current.closed = true
                        if (stop.note == "NCC") current.hasNcc = true
                        if (current.releaseDateTime.isBlank() && !stop.release.isNullOrBlank()) {
                            current.releaseDateTime = stop.release
                        }
                        voyages.add(current)
                        current = null
                    }
                    val additionalSailing = stop.dep.isNullOrBlank() &&
                        stop.note?.contains("Additional", ignoreCase = true) == true
                    if (!stop.dep.isNullOrBlank() || additionalSailing) {
                        if (current != null) {
                            voyages.add(current)
                        }
                        current = MutableVoyage(
                            originPort = "Kochi",
                            departureDateTime = "$date ${stop.dep.orEmpty()}".trim(),
                            releaseDateTime = stop.release.orEmpty(),
                            hasNcc = stop.note == "NCC",
                            additional = additionalSailing
                        )
                    }
                } else {
                    val active = current
                    if (active != null) {
                        active.legs.add(DatedStop(date, stop))
                        if (stop.note == "NCC") active.hasNcc = true
                        if (active.releaseDateTime.isBlank() && !stop.release.isNullOrBlank()) {
                            active.releaseDateTime = stop.release
                        }
                    } else if (!stop.dep.isNullOrBlank() || !stop.arr.isNullOrBlank()) {
                        val depTime = stop.dep ?: stop.arr ?: ""
                        current = MutableVoyage(
                            originPort = stop.port,
                            departureDateTime = "$date $depTime".trim(),
                            releaseDateTime = stop.release.orEmpty(),
                            hasNcc = stop.note == "NCC"
                        )
                    }
                }
            }
        }
        if (current != null) {
            voyages.add(current)
        }

        return voyages.map { v ->
            val routeParts = mutableListOf(v.originPort)
            for (leg in v.legs) {
                if (!routeParts.last().equals(leg.stop.port, ignoreCase = true)) {
                    routeParts.add(leg.stop.port)
                }
            }
            if (v.closed && !routeParts.last().equals("Kochi", ignoreCase = true)) {
                routeParts.add("Kochi")
            }

            val legDetails = v.legs.joinToString(" • ") { leg ->
                val shortDate = formatShortDate(leg.date)
                val timeStr = formatTimeSpan(leg.stop.arr, leg.stop.dep)
                val nccTag = if (leg.stop.note == "NCC") " (NCC)" else ""
                if (timeStr.isNotBlank()) "${leg.stop.port} $shortDate ($timeStr)$nccTag"
                else "${leg.stop.port} $shortDate$nccTag"
            }

            val noteParts = mutableListOf<String>()
            if (v.additional) noteParts.add("Additional sailing - departure time to be announced")
            if (legDetails.isNotBlank()) noteParts.add(legDetails)
            if (v.hasNcc && !legDetails.contains("(NCC)")) noteParts.add("NCC")
            if (bookingUrl.isNotBlank()) noteParts.add("Book: $bookingUrl")

            val status = computeShipStatus(v.departureDateTime, v.arrivalDateTime, v.releaseDateTime, now, today)
            val idSeed = "online|$shipName|${v.departureDateTime}|${routeParts.joinToString("-")}"

            ShipProgram(
                id = java.util.UUID.nameUUIDFromBytes(idSeed.toByteArray(Charsets.UTF_8)).toString(),
                shipName = shipName,
                voyageNumber = "",
                originPort = v.originPort,
                route = routeParts.joinToString(" → "),
                departureDate = v.departureDateTime,
                arrivalDate = v.arrivalDateTime,
                releaseDate = v.releaseDateTime,
                status = status,
                classes = "1st Class, 2nd Class, Bunk",
                notes = noteParts.joinToString(" • "),
                sourcePdfName = ONLINE_SOURCE_TAG
            )
        }
    }

    private fun parseHscVessel(
        shipName: String,
        sortedDates: List<String>,
        daysObj: JsonObject,
        bookingUrl: String,
        today: LocalDate
    ): List<ShipProgram> {
        val result = mutableListOf<ShipProgram>()

        for (date in sortedDates) {
            val dayStops = parseStopsArray(daysObj.get(date))
            val cancelStop = dayStops.firstOrNull { it.port.equals("CANCELLED", ignoreCase = true) }
            val stops = dayStops.filter {
                !it.port.equals("LAY UP", ignoreCase = true) &&
                    !it.port.equals("CANCELLED", ignoreCase = true) &&
                    !it.port.equals("STANDBY", ignoreCase = true)
            }
            if (stops.isEmpty()) continue
            if (stops.size == 1 && stops[0].arr.isNullOrBlank() && stops[0].dep.isNullOrBlank()) {
                continue
            }

            val first = stops.first()
            val last = stops.last()
            val depTime = first.dep ?: first.arr ?: ""
            val arrTime = if (stops.size > 1) (last.arr ?: last.dep ?: "") else ""
            val departureDateTime = "$date $depTime".trim()
            val arrivalDateTime = if (arrTime.isNotBlank()) "$date $arrTime".trim() else date

            val legDetails = stops.joinToString(" • ") { s ->
                val t = formatTimeSpan(s.arr, s.dep)
                if (t.isNotBlank()) "${s.port} ($t)" else s.port
            }
            val noteParts = mutableListOf(legDetails)
            if (cancelStop != null) noteParts.add(0, "CANCELLED" + (cancelStop.note?.let { " - $it" } ?: ""))
            if (bookingUrl.isNotBlank()) noteParts.add("Book: $bookingUrl")

            val releaseDate = stops.firstNotNullOfOrNull { it.release?.takeIf(String::isNotBlank) }.orEmpty()
            val parsedDay = try { LocalDate.parse(date) } catch (_: Exception) { null }
            val releaseDt = if (releaseDate.isNotBlank()) DateTimeHelper.parseDateTime(releaseDate) else null
            val now = LocalDateTime.now()
            val status = when {
                cancelStop != null -> ProgramStatus.CANCELLED.label
                parsedDay != null && parsedDay.isBefore(today) -> ProgramStatus.COMPLETED.label
                releaseDt != null && releaseDt.isAfter(now) -> ProgramStatus.RELEASING_SOON.label
                parsedDay != null && parsedDay.isEqual(today) -> ProgramStatus.SAILING.label
                releaseDt != null -> ProgramStatus.BOOKING_OPEN.label
                else -> ProgramStatus.SCHEDULED.label
            }

            val routeStr = stops.joinToString(" → ") { it.port }
            val idSeed = "online|$shipName|$date|$routeStr"

            result.add(
                ShipProgram(
                    id = java.util.UUID.nameUUIDFromBytes(idSeed.toByteArray(Charsets.UTF_8)).toString(),
                    shipName = shipName,
                    voyageNumber = "",
                    originPort = first.port,
                    route = routeStr,
                    departureDate = departureDateTime,
                    arrivalDate = arrivalDateTime,
                    releaseDate = releaseDate,
                    status = status,
                    classes = "HSC Passenger",
                    notes = noteParts.joinToString(" • "),
                    sourcePdfName = ONLINE_SOURCE_TAG
                )
            )
        }

        return result
    }

    private fun parseStopsArray(element: JsonElement?): List<StopEntry> {
        if (element == null || !element.isJsonArray) return emptyList()
        val list = mutableListOf<StopEntry>()
        for (item in element.asJsonArray) {
            if (!item.isJsonObject) continue
            val obj = item.asJsonObject
            val port = obj.optString("p")
            if (port.isBlank()) continue
            list.add(
                StopEntry(
                    port = port,
                    arr = obj.optString("a").ifBlank { null },
                    dep = obj.optString("d").ifBlank { null },
                    note = obj.optString("n").ifBlank { null },
                    release = obj.optString("r").ifBlank { null }
                )
            )
        }
        return list
    }

    private fun computeShipStatus(
        departure: String,
        arrival: String,
        release: String,
        now: LocalDateTime,
        today: LocalDate
    ): String {
        val arrDt = if (arrival.isNotBlank()) DateTimeHelper.parseDateTime(arrival) else null
        val depDt = if (departure.isNotBlank()) DateTimeHelper.parseDateTime(departure) else null
        val relDt = if (release.isNotBlank()) DateTimeHelper.parseDateTime(release) else null
        return when {
            arrDt != null && arrDt.isBefore(now) -> ProgramStatus.COMPLETED.label
            relDt != null && relDt.isAfter(now) -> ProgramStatus.RELEASING_SOON.label
            depDt != null && !depDt.isAfter(now) && (arrDt == null || !arrDt.isBefore(now)) -> {
                if (arrDt == null && depDt.toLocalDate().isBefore(today.minusDays(5))) {
                    ProgramStatus.COMPLETED.label
                } else {
                    ProgramStatus.SAILING.label
                }
            }
            relDt != null -> ProgramStatus.BOOKING_OPEN.label
            else -> ProgramStatus.SCHEDULED.label
        }
    }

    private fun formatShortDate(isoDate: String): String {
        return try {
            val d = LocalDate.parse(isoDate)
            d.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
        } catch (_: Exception) {
            isoDate
        }
    }

    private fun formatTimeSpan(arr: String?, dep: String?): String {
        return when {
            !arr.isNullOrBlank() && !dep.isNullOrBlank() -> "$arr–$dep"
            !arr.isNullOrBlank() -> "Arr $arr"
            !dep.isNullOrBlank() -> "Dep $dep"
            else -> ""
        }
    }

    fun formatUpdatedTimestamp(isoString: String): String {
        if (isoString.isBlank()) return ""
        return try {
            val instant = Instant.parse(isoString)
            val local = instant.atZone(ZoneId.systemDefault())
            local.format(DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH))
        } catch (_: Exception) {
            isoString
        }
    }

    private fun JsonObject.optString(key: String): String {
        val elem = get(key) ?: return ""
        return if (elem.isJsonNull) "" else try { elem.asString } catch (_: Exception) { "" }
    }
}
