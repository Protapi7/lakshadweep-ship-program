package com.lakshadweep.shipprogram.pdf

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.lakshadweep.shipprogram.model.DateTimeHelper
import com.lakshadweep.shipprogram.model.LakshadweepConstants
import com.lakshadweep.shipprogram.model.ProgramStatus
import com.lakshadweep.shipprogram.model.ShipProgram
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class PdfExtractionResult(
    val fileName: String,
    val localFile: File,
    val pageCount: Int,
    val rawText: String,
    val programs: List<ShipProgram>
)

object PdfProgramParser {

    private val vesselRegex = Regex(
        """\b((?:M\.?\s*V\.?|MV|H\.?\s*S\.?\s*C\.?|HSC)\s+[A-Za-z][A-Za-z\s]{2,24}|Kavaratti|Corals|Lagoons|Arabian Sea|Lakshadweep Sea|Minicoy|Amindivi|Bharath Seema|Dweep Setu|Parali|Valiyapanniyam|Cheriyam)\b""",
        RegexOption.IGNORE_CASE
    )

    private val dateNumericRegex = Regex("""\b(\d{1,2}[./-]\d{1,2}[./-]\d{2,4}|\d{4}-\d{2}-\d{2})\b""")
    private val dateMonthNameRegex = Regex(
        """\b(\d{1,2}[\s-]+(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*[\s,-]+\d{2,4})\b""",
        RegexOption.IGNORE_CASE
    )
    private val timeRegex = Regex("""\b(\d{1,2}:\d{2}(?:\s*[AP]M)?|\d{4}\s*hrs)\b""", RegexOption.IGNORE_CASE)
    private val voyageRegex = Regex("""\b(?:VOY(?:AGE)?[\s:#.-]*([A-Z0-9-]{2,12}))\b""", RegexOption.IGNORE_CASE)

    fun extractAndParse(context: Context, uri: Uri, storageDir: File): PdfExtractionResult {
        val fileName = resolveFileName(context, uri)
        val safeName = "${System.currentTimeMillis()}_${fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
        val destFile = File(storageDir, safeName)

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Could not open selected PDF")

        return parseSavedFile(destFile, fileName)
    }

    fun parseSavedFile(pdfFile: File, displayName: String): PdfExtractionResult {
        var pageCount = 0
        var rawText = ""
        PDDocument.load(pdfFile).use { document ->
            pageCount = document.numberOfPages
            val stripper = PDFTextStripper().apply {
                sortByPosition = true
            }
            rawText = stripper.getText(document) ?: ""
        }

        val programs = parseTextToPrograms(rawText, displayName)
        return PdfExtractionResult(
            fileName = displayName,
            localFile = pdfFile,
            pageCount = pageCount,
            rawText = rawText,
            programs = programs
        )
    }

    fun parseTextToPrograms(rawText: String, sourceName: String): List<ShipProgram> {
        val lines = rawText.lines()
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }

        if (lines.isEmpty()) return emptyList()

        // Group lines into logical voyage blocks whenever a vessel name appears
        val blocks = mutableListOf<MutableList<String>>()
        var currentBlock = mutableListOf<String>()

        for (line in lines) {
            val hasVessel = detectShipName(line) != null
            val hasDateOrIsland = extractAllDates(line).isNotEmpty() || detectIslands(line).isNotEmpty()
            if (hasVessel && currentBlock.isNotEmpty()) {
                // Start a new block if previous block already had meaningful details
                val prevText = currentBlock.joinToString(" ")
                if (extractAllDates(prevText).isNotEmpty() || detectIslands(prevText).size >= 2) {
                    blocks.add(currentBlock)
                    currentBlock = mutableListOf()
                }
            }
            if (hasVessel || hasDateOrIsland || currentBlock.isNotEmpty()) {
                currentBlock.add(line)
            }
        }
        if (currentBlock.isNotEmpty()) {
            blocks.add(currentBlock)
        }

        val parsed = mutableListOf<ShipProgram>()
        for (block in blocks) {
            val blockText = block.joinToString("\n")
            val ship = detectShipName(blockText) ?: continue
            val islands = detectIslands(blockText)
            val route = if (islands.isNotEmpty()) {
                islands.joinToString(" → ")
            } else {
                "Kochi → Lakshadweep"
            }
            val origin = islands.firstOrNull { it in listOf("Kochi", "Beypore", "Mangalore") } ?: "Kochi"

            val releaseDate = detectTaggedDate(block, listOf("release", "booking", "ticket", "open", "sale", "counter")).orEmpty()
            val depDate = detectTaggedDate(block, listOf("dep", "departure", "sail", "etd", "from"))
                ?: extractAllDates(blockText).firstOrNull().orEmpty()
            val arrDate = detectTaggedDate(block, listOf("arr", "arrival", "return", "eta"))
                ?: extractAllDates(blockText).drop(1).firstOrNull { it != releaseDate }.orEmpty()

            val voyage = voyageRegex.find(blockText)?.groupValues?.getOrNull(1).orEmpty()
            val status = if (releaseDate.isNotBlank()) {
                ProgramStatus.RELEASING_SOON.label
            } else {
                ProgramStatus.SCHEDULED.label
            }

            parsed.add(
                ShipProgram(
                    shipName = ship,
                    voyageNumber = voyage,
                    originPort = origin,
                    route = route,
                    departureDate = depDate,
                    arrivalDate = arrDate,
                    releaseDate = releaseDate,
                    status = status,
                    notes = block.take(3).joinToString(" | "),
                    sourcePdfName = sourceName
                )
            )
        }

        // Fallback: if no vessel blocks were detected, split lines containing dates
        if (parsed.isEmpty()) {
            for (line in lines) {
                val dates = extractAllDates(line)
                val islands = detectIslands(line)
                if (dates.isNotEmpty() || islands.isNotEmpty()) {
                    parsed.add(
                        ShipProgram(
                            shipName = detectShipName(line) ?: "Lakshadweep Vessel",
                            route = if (islands.isNotEmpty()) islands.joinToString(" → ") else "Kochi → Lakshadweep",
                            departureDate = dates.firstOrNull().orEmpty(),
                            arrivalDate = dates.getOrNull(1).orEmpty(),
                            releaseDate = dates.getOrNull(2).orEmpty(),
                            notes = line,
                            sourcePdfName = sourceName
                        )
                    )
                }
            }
        }

        return parsed
    }

    private fun detectShipName(text: String): String? {
        for (known in LakshadweepConstants.SHIPS) {
            val shortName = known.removePrefix("M.V. ").removePrefix("HSC ")
            if (text.contains(known, ignoreCase = true) || text.contains(shortName, ignoreCase = true)) {
                // Avoid matching island name "Kavaratti" / "Minicoy" unless preceded by M.V./MV or alone as ship header
                if ((shortName == "Kavaratti" || shortName == "Minicoy") &&
                    !text.contains("M.V", ignoreCase = true) &&
                    !text.contains("MV ", ignoreCase = true) &&
                    !text.contains("SHIP", ignoreCase = true) &&
                    !text.contains("VESSEL", ignoreCase = true)
                ) {
                    continue
                }
                return known
            }
        }
        val match = vesselRegex.find(text) ?: return null
        val raw = match.value.replace(Regex("\\s+"), " ").trim()
        return if (raw.startsWith("MV", ignoreCase = true) || raw.startsWith("M.V", ignoreCase = true)) {
            "M.V. " + raw.replace(Regex("^M\\.?\\s*V\\.?\\s*", RegexOption.IGNORE_CASE), "")
        } else {
            raw
        }
    }

    private fun detectIslands(text: String): List<String> {
        val found = mutableListOf<Pair<Int, String>>()
        val aliases = mapOf(
            "Cochin" to "Kochi",
            "Androth" to "Andrott",
            "Ernakulam" to "Kochi"
        )
        for (island in LakshadweepConstants.ISLANDS_AND_PORTS) {
            val idx = text.indexOf(island, ignoreCase = true)
            if (idx >= 0) found.add(idx to island)
        }
        for ((alias, canonical) in aliases) {
            val idx = text.indexOf(alias, ignoreCase = true)
            if (idx >= 0 && found.none { it.second == canonical }) {
                found.add(idx to canonical)
            }
        }
        return found.sortedBy { it.first }.map { it.second }.distinct()
    }

    private fun detectTaggedDate(lines: List<String>, keywords: List<String>): String? {
        for (line in lines) {
            if (keywords.any { line.contains(it, ignoreCase = true) }) {
                val dates = extractAllDates(line)
                if (dates.isNotEmpty()) return dates.first()
            }
        }
        return null
    }

    private fun extractAllDates(text: String): List<String> {
        val results = mutableListOf<String>()
        val time = timeRegex.find(text)?.value?.let { normalizeTime(it) }
        for (match in dateNumericRegex.findAll(text)) {
            results.add(normalizeDateString(match.value, time))
        }
        for (match in dateMonthNameRegex.findAll(text)) {
            results.add(normalizeMonthNameDate(match.value, time))
        }
        return results.distinct()
    }

    private fun normalizeDateString(raw: String, time: String?): String {
        val normalized = raw.replace('.', '-').replace('/', '-')
        val parts = normalized.split('-')
        val isoDate = if (parts.size == 3) {
            if (parts[0].length == 4) {
                normalized
            } else {
                val day = parts[0].padStart(2, '0')
                val month = parts[1].padStart(2, '0')
                val year = if (parts[2].length == 2) "20${parts[2]}" else parts[2]
                "$year-$month-$day"
            }
        } else raw
        return DateTimeHelper.normalizeToStandardDateTime(isoDate, time)
    }

    private fun normalizeMonthNameDate(raw: String, time: String?): String {
        val clean = raw.replace(",", " ").replace(Regex("\\s+"), " ").trim()
        val formats = listOf(
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d-MMM-yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
        )
        for (fmt in formats) {
            try {
                val date = LocalDate.parse(clean, fmt)
                val iso = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
                return if (!time.isNullOrBlank()) "$iso $time" else iso
            } catch (_: Exception) {
            }
        }
        return raw
    }

    private fun normalizeTime(raw: String): String {
        val upper = raw.uppercase(Locale.ENGLISH).replace("HRS", "").trim()
        if (upper.length == 4 && upper.all { it.isDigit() }) {
            return "${upper.substring(0, 2)}:${upper.substring(2, 4)}"
        }
        return upper
    }

    private fun resolveFileName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(idx) ?: "ship_program.pdf"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "ship_program.pdf"
    }
}
