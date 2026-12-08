package com.lakshadweep.shipprogram.storage

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.lakshadweep.shipprogram.model.ProgramStatus
import com.lakshadweep.shipprogram.model.SavedPdfDoc
import com.lakshadweep.shipprogram.model.ShipProgram
import com.lakshadweep.shipprogram.network.OnlineScheduleClient
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class ProgramRepository(private val context: Context) {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
    private val programsFile = File(context.filesDir, "ship_programs.json")
    private val pdfsFile = File(context.filesDir, "saved_pdfs.json")
    private val prefs = context.getSharedPreferences("lakshadweep_ship_prefs", Context.MODE_PRIVATE)
    val pdfStorageDir = File(context.filesDir, "uploaded_pdfs").apply { mkdirs() }

    fun loadPrograms(): MutableList<ShipProgram> {
        if (!programsFile.exists()) {
            return mutableListOf()
        }
        return try {
            val json = programsFile.readText()
            val type = object : TypeToken<List<ShipProgram>>() {}.type
            (gson.fromJson<List<ShipProgram>>(json, type) ?: emptyList()).toMutableList()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun replaceOnlinePrograms(
        current: MutableList<ShipProgram>,
        onlinePrograms: List<ShipProgram>,
        updatedIso: String,
        bookingUrl: String
    ) {
        val localOnly = current.filter { !it.sourcePdfName.equals(OnlineScheduleClient.ONLINE_SOURCE_TAG, ignoreCase = true) }
        current.clear()
        current.addAll(onlinePrograms)
        current.addAll(localOnly)
        savePrograms(current)
        prefs.edit()
            .putString("online_updated_iso", updatedIso)
            .putString("online_booking_url", bookingUrl)
            .putLong("online_synced_epoch_ms", System.currentTimeMillis())
            .apply()
    }

    fun getOnlineUpdatedIso(): String = prefs.getString("online_updated_iso", "") ?: ""

    fun getOnlineBookingUrl(): String = prefs.getString("online_booking_url", "") ?: ""

    fun getLastOnlineSyncMs(): Long = prefs.getLong("online_synced_epoch_ms", 0L)

    fun savePrograms(list: List<ShipProgram>) {
        programsFile.writeText(gson.toJson(list))
    }

    fun exportProgramsJson(list: List<ShipProgram>): String = gson.toJson(list)

    fun importProgramsJson(json: String): List<ShipProgram> {
        val type = object : TypeToken<List<ShipProgram>>() {}.type
        return gson.fromJson<List<ShipProgram>>(json, type) ?: emptyList()
    }

    fun loadSavedPdfs(): MutableList<SavedPdfDoc> {
        if (!pdfsFile.exists()) return mutableListOf()
        return try {
            val json = pdfsFile.readText()
            val type = object : TypeToken<List<SavedPdfDoc>>() {}.type
            (gson.fromJson<List<SavedPdfDoc>>(json, type) ?: emptyList()).toMutableList()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun saveSavedPdfs(list: List<SavedPdfDoc>) {
        pdfsFile.writeText(gson.toJson(list))
    }

    fun createSamplePrograms(): List<ShipProgram> {
        val today = LocalDate.now()
        val fmt = DateTimeFormatter.ISO_LOCAL_DATE
        return listOf(
            ShipProgram(
                shipName = "M.V. Kavaratti",
                voyageNumber = "VOY-114",
                originPort = "Kochi",
                route = "Kochi → Agatti → Kavaratti → Kochi",
                departureDate = "${today.plusDays(6).format(fmt)} 15:00",
                arrivalDate = "${today.plusDays(9).format(fmt)} 08:30",
                releaseDate = "${today.plusDays(2).format(fmt)} 10:00",
                status = ProgramStatus.RELEASING_SOON.label,
                classes = "1st Class, 2nd Class, Bunk",
                notes = "Sample schedule — edit, update release date, or upload official PDF.",
                sourcePdfName = "Sample"
            ),
            ShipProgram(
                shipName = "M.V. Corals",
                voyageNumber = "VOY-209",
                originPort = "Kochi",
                route = "Kochi → Minicoy → Kavaratti → Kochi",
                departureDate = "${today.plusDays(4).format(fmt)} 14:30",
                arrivalDate = "${today.plusDays(7).format(fmt)} 09:00",
                releaseDate = "${today.format(fmt)} 10:00",
                status = ProgramStatus.BOOKING_OPEN.label,
                classes = "1st Class, 2nd Class, Bunk",
                notes = "Embarkation at Ernakulam Wharf.",
                sourcePdfName = "Sample"
            ),
            ShipProgram(
                shipName = "M.V. Lagoons",
                voyageNumber = "VOY-318",
                originPort = "Beypore",
                route = "Beypore → Kadmat → Amini → Andrott → Beypore",
                departureDate = "${today.plusDays(10).format(fmt)} 16:00",
                arrivalDate = "${today.plusDays(13).format(fmt)} 07:30",
                releaseDate = "${today.plusDays(5).format(fmt)} 10:00",
                status = ProgramStatus.SCHEDULED.label,
                classes = "1st Class, 2nd Class, Bunk",
                notes = "Subject to weather conditions.",
                sourcePdfName = "Sample"
            )
        )
    }
}
