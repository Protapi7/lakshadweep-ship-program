package com.lakshadweep.shipprogram.model

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

enum class ProgramStatus(val label: String) {
    SCHEDULED("Scheduled"),
    RELEASING_SOON("Releasing Soon"),
    BOOKING_OPEN("Booking Open"),
    SAILING("Sailing"),
    DELAYED("Delayed"),
    CANCELLED("Cancelled"),
    COMPLETED("Completed");

    companion object {
        fun fromLabel(label: String): ProgramStatus {
            return entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: SCHEDULED
        }
    }
}

data class ShipProgram(
    val id: String = UUID.randomUUID().toString(),
    var shipName: String,
    var voyageNumber: String = "",
    var originPort: String = "Kochi",
    var route: String,
    var departureDate: String = "",
    var arrivalDate: String = "",
    var releaseDate: String = "",
    var status: String = ProgramStatus.SCHEDULED.label,
    var classes: String = "1st Class, 2nd Class, Bunk",
    var notes: String = "",
    var sourcePdfName: String = "Manual",
    var updatedAt: Long = System.currentTimeMillis()
) {
    fun releaseCountdownText(): String {
        if (releaseDate.isBlank()) return "Not set"
        val parsed = DateTimeHelper.parseDateTime(releaseDate) ?: return releaseDate
        val now = LocalDateTime.now()
        val diff = Duration.between(now, parsed)
        val minutes = diff.toMinutes()
        return when {
            minutes < -1440 -> "$releaseDate (Released)"
            minutes < 0 -> "$releaseDate (Open Now)"
            minutes < 60 -> "$releaseDate (In ${minutes}m)"
            minutes < 1440 -> "$releaseDate (In ${minutes / 60}h ${minutes % 60}m)"
            else -> {
                val days = minutes / 1440
                "$releaseDate (In ${days}d)"
            }
        }
    }

    fun toShareText(): String {
        val sb = StringBuilder()
        sb.append("🚢 *").append(shipName).append("*")
        if (voyageNumber.isNotBlank()) sb.append(" (").append(voyageNumber).append(")")
        sb.append("\n📍 Route: ").append(route)
        if (departureDate.isNotBlank()) sb.append("\n🗓 Departure: ").append(departureDate)
        if (arrivalDate.isNotBlank()) sb.append("\n🏁 Arrival: ").append(arrivalDate)
        if (releaseDate.isNotBlank()) sb.append("\n🎫 Ticket Release: ").append(releaseDate)
        sb.append("\n📌 Status: ").append(status)
        if (classes.isNotBlank()) sb.append("\n💺 Classes: ").append(classes)
        if (notes.isNotBlank()) sb.append("\n📝 Notes: ").append(notes)
        return sb.toString()
    }
}

data class ParsedProgramDraft(
    var selected: Boolean = true,
    var program: ShipProgram
)

data class SavedPdfDoc(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val localFilePath: String,
    val pageCount: Int,
    val extractedText: String,
    val importedCount: Int,
    val uploadedAt: String
)

object LakshadweepConstants {
    val SHIPS = listOf(
        "M.V. Kavaratti",
        "M.V. Corals",
        "M.V. Lagoons",
        "M.V. Arabian Sea",
        "M.V. Lakshadweep Sea",
        "M.V. Minicoy",
        "M.V. Amindivi",
        "M.V. Bharath Seema",
        "M.V. Dweep Setu",
        "HSC Parali",
        "HSC Valiyapanniyam",
        "HSC Cheriyam"
    )

    val ISLANDS_AND_PORTS = listOf(
        "Kochi",
        "Beypore",
        "Mangalore",
        "Kavaratti",
        "Agatti",
        "Minicoy",
        "Amini",
        "Andrott",
        "Kadmat",
        "Kalpeni",
        "Kiltan",
        "Chetlat",
        "Bitra",
        "Bangaram"
    )
}

object DateTimeHelper {
    private val dateTimePatterns = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd H:mm"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
    )

    private val dateOnlyPatterns = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy"),
        DateTimeFormatter.ofPattern("dd.MM.yyyy")
    )

    fun parseDateTime(input: String): LocalDateTime? {
        val clean = input.trim()
        for (fmt in dateTimePatterns) {
            try {
                return LocalDateTime.parse(clean, fmt)
            } catch (_: Exception) {
            }
        }
        for (fmt in dateOnlyPatterns) {
            try {
                return LocalDate.parse(clean, fmt).atStartOfDay()
            } catch (_: Exception) {
            }
        }
        return null
    }

    fun normalizeToStandardDateTime(rawDate: String, rawTime: String? = null): String {
        val parsed = parseDateTime(rawDate)
        if (parsed != null) {
            val base = parsed.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)
            val timePart = if (!rawTime.isNullOrBlank()) {
                rawTime.trim()
            } else if (parsed.hour != 0 || parsed.minute != 0) {
                String.format("%02d:%02d", parsed.hour, parsed.minute)
            } else {
                ""
            }
            return if (timePart.isNotBlank()) "$base $timePart" else base
        }
        return rawDate.trim()
    }
}
