package com.lakshadweep.shipprogram

import com.lakshadweep.shipprogram.notify.NotificationSettingsDialog
import com.lakshadweep.shipprogram.notify.NotifyScheduler
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lakshadweep.shipprogram.databinding.ActivityMainBinding
import com.lakshadweep.shipprogram.model.ParsedProgramDraft
import com.lakshadweep.shipprogram.model.ProgramStatus
import com.lakshadweep.shipprogram.model.SavedPdfDoc
import com.lakshadweep.shipprogram.model.ShipProgram
import com.lakshadweep.shipprogram.network.OnlineScheduleClient
import com.lakshadweep.shipprogram.pdf.PdfExtractionResult
import com.lakshadweep.shipprogram.pdf.PdfProgramParser
import com.lakshadweep.shipprogram.storage.ProgramRepository
import com.lakshadweep.shipprogram.ui.ParsedPreviewAdapter
import com.lakshadweep.shipprogram.ui.PdfViewerDialog
import com.lakshadweep.shipprogram.ui.ProgramAdapter
import com.lakshadweep.shipprogram.ui.ProgramEditorDialog
import com.lakshadweep.shipprogram.ui.SavedPdfAdapter
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var repo: ProgramRepository
    private lateinit var programAdapter: ProgramAdapter
    private lateinit var parsedAdapter: ParsedPreviewAdapter
    private lateinit var savedPdfAdapter: SavedPdfAdapter

    private val allPrograms = mutableListOf<ShipProgram>()
    private val savedPdfs = mutableListOf<SavedPdfDoc>()
    private var currentExtractedText: String = ""
    private var currentPdfResult: PdfExtractionResult? = null
    private var currentFilter: String = "All"
    private var sortMode: Int = 0 // 0 = Departure, 1 = Release, 2 = Ship Name
    @Volatile
    private var isSyncingOnline: Boolean = false
    private val autoSyncHandler = Handler(Looper.getMainLooper())
    private val autoSyncRunnable = object : Runnable {
        override fun run() {
            syncOnlineSchedule(force = false)
            autoSyncHandler.postDelayed(this, 60_000L)
        }
    }

    private val pickPdfLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) processIncomingPdfUri(uri)
    }

    private val exportJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(repo.exportProgramsJson(allPrograms).toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(this, "Exported ${allPrograms.size} programs", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val importJsonLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val json = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val imported = repo.importProgramsJson(json)
                if (imported.isNotEmpty()) {
                    allPrograms.addAll(0, imported)
                    repo.savePrograms(allPrograms)
                    refreshProgramsList()
                    Toast.makeText(this, "Imported ${imported.size} programs", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "No programs found in JSON", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotifyScheduler.ensure(applicationContext)
        PDFBoxResourceLoader.init(applicationContext)

        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        repo = ProgramRepository(this)
        allPrograms.addAll(repo.loadPrograms())
        savedPdfs.addAll(repo.loadSavedPdfs())

        setupAdapters()
        setupListeners()
        refreshProgramsList()
        refreshSavedPdfs()
        updateSyncSubtitle()
        syncOnlineSchedule(force = true)

        if (intent?.action == Intent.ACTION_VIEW && intent.data != null) {
            b.bottomNavigation.selectedItemId = R.id.nav_upload_pdf
            processIncomingPdfUri(intent.data!!)
        }
    }

    override fun onResume() {
        super.onResume()
        val elapsed = System.currentTimeMillis() - repo.getLastOnlineSyncMs()
        if (elapsed > 30_000L || allPrograms.none { it.sourcePdfName.equals(OnlineScheduleClient.ONLINE_SOURCE_TAG, ignoreCase = true) }) {
            syncOnlineSchedule(force = false)
        }
        autoSyncHandler.removeCallbacks(autoSyncRunnable)
        autoSyncHandler.postDelayed(autoSyncRunnable, 60_000L)
    }

    override fun onPause() {
        super.onPause()
        autoSyncHandler.removeCallbacks(autoSyncRunnable)
    }

    private fun setupAdapters() {
        programAdapter = ProgramAdapter(
            onEdit = { program ->
                ProgramEditorDialog.showEditor(this, program) { updated ->
                    val idx = allPrograms.indexOfFirst { it.id == updated.id }
                    if (idx >= 0) {
                        allPrograms[idx] = updated
                        repo.savePrograms(allPrograms)
                        refreshProgramsList()
                    }
                }
            },
            onQuickEditRelease = { program ->
                ProgramEditorDialog.showQuickReleaseDateEditor(this, program) { newReleaseDate ->
                    val idx = allPrograms.indexOfFirst { it.id == program.id }
                    if (idx >= 0) {
                        allPrograms[idx].releaseDate = newReleaseDate
                        allPrograms[idx].updatedAt = System.currentTimeMillis()
                        repo.savePrograms(allPrograms)
                        refreshProgramsList()
                        Toast.makeText(this, "Release date updated", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDelete = { program ->
                MaterialAlertDialogBuilder(this)
                    .setTitle("Delete Program?")
                    .setMessage("Remove ${program.shipName} (${program.route}) from the list?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        allPrograms.removeAll { it.id == program.id }
                        repo.savePrograms(allPrograms)
                        refreshProgramsList()
                    }
                    .show()
            },
            onShare = { program ->
                shareText(program.toShareText(), "Share Ship Program")
            }
        )
        b.rvPrograms.layoutManager = LinearLayoutManager(this)
        b.rvPrograms.adapter = programAdapter

        parsedAdapter = ParsedPreviewAdapter { pos, draft ->
            ProgramEditorDialog.showEditor(this, draft.program) { updated ->
                parsedAdapter.drafts[pos].program = updated
                parsedAdapter.notifyItemChanged(pos)
            }
        }
        b.rvParsedPreview.layoutManager = LinearLayoutManager(this)
        b.rvParsedPreview.adapter = parsedAdapter

        savedPdfAdapter = SavedPdfAdapter(
            onView = { doc -> PdfViewerDialog.show(this, doc) },
            onReparse = { doc -> reparseSavedPdf(doc) },
            onDelete = { doc ->
                MaterialAlertDialogBuilder(this)
                    .setTitle("Delete Saved PDF?")
                    .setMessage("Delete ${doc.fileName} from app storage?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        File(doc.localFilePath).delete()
                        savedPdfs.removeAll { it.id == doc.id }
                        repo.saveSavedPdfs(savedPdfs)
                        refreshSavedPdfs()
                    }
                    .show()
            }
        )
        b.rvSavedPdfs.layoutManager = LinearLayoutManager(this)
        b.rvSavedPdfs.adapter = savedPdfAdapter
    }

    private fun setupListeners() {
        b.bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_programs -> {
                    b.tabProgramsView.visibility = View.VISIBLE
                    b.tabUploadPdfView.visibility = View.GONE
                    b.tabSavedPdfsView.visibility = View.GONE
                    b.fabAddProgram.show()
                    true
                }
                R.id.nav_upload_pdf -> {
                    b.tabProgramsView.visibility = View.GONE
                    b.tabUploadPdfView.visibility = View.VISIBLE
                    b.tabSavedPdfsView.visibility = View.GONE
                    b.fabAddProgram.hide()
                    true
                }
                R.id.nav_saved_pdfs -> {
                    b.tabProgramsView.visibility = View.GONE
                    b.tabUploadPdfView.visibility = View.GONE
                    b.tabSavedPdfsView.visibility = View.VISIBLE
                    b.fabAddProgram.hide()
                    true
                }
                else -> false
            }
        }

        b.fabAddProgram.setOnClickListener {
            ProgramEditorDialog.showEditor(this, null) { newProgram ->
                allPrograms.add(0, newProgram)
                repo.savePrograms(allPrograms)
                refreshProgramsList()
                Toast.makeText(this, "Added ${newProgram.shipName}", Toast.LENGTH_SHORT).show()
            }
        }

        b.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                refreshProgramsList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        b.chipGroupFilter.setOnCheckedStateChangeListener { group, checkedIds ->
            val checkedId = checkedIds.firstOrNull()
            val chip = checkedId?.let { group.findViewById<Chip>(it) }
            currentFilter = chip?.text?.toString() ?: "All"
            refreshProgramsList()
        }

        b.btnPickPdf.setOnClickListener {
            pickPdfLauncher.launch(arrayOf("application/pdf"))
        }

        b.btnPasteProgramText.setOnClickListener {
            showPasteTextDialog()
        }

        b.btnViewExtractedText.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Raw Extracted PDF Text")
                .setMessage(currentExtractedText.ifBlank { "No text extracted. If this is a scanned image PDF, use + Add Row or Edit." })
                .setPositiveButton("Close", null)
                .show()
        }

        b.btnAddManualFromPdf.setOnClickListener {
            val sourceName = currentPdfResult?.fileName ?: "PDF Manual Entry"
            val seed = ShipProgram(
                shipName = "M.V. Kavaratti",
                route = "Kochi → Kavaratti → Kochi",
                sourcePdfName = sourceName
            )
            ProgramEditorDialog.showEditor(this, seed) { created ->
                val updated = parsedAdapter.drafts.toMutableList()
                updated.add(ParsedProgramDraft(true, created))
                parsedAdapter.setDrafts(updated)
                b.parsedPreviewSection.visibility = View.VISIBLE
            }
        }

        b.btnImportSelected.setOnClickListener {
            val chosen = parsedAdapter.drafts.filter { it.selected }.map { it.program }
            if (chosen.isEmpty()) {
                Toast.makeText(this, "Select at least one program to add", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            allPrograms.addAll(0, chosen)
            repo.savePrograms(allPrograms)

            currentPdfResult?.let { res ->
                val alreadySaved = savedPdfs.any { it.localFilePath == res.localFile.absolutePath }
                if (!alreadySaved) {
                    savedPdfs.add(
                        0,
                        SavedPdfDoc(
                            fileName = res.fileName,
                            localFilePath = res.localFile.absolutePath,
                            pageCount = res.pageCount,
                            extractedText = res.rawText,
                            importedCount = chosen.size,
                            uploadedAt = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
                        )
                    )
                    repo.saveSavedPdfs(savedPdfs)
                    refreshSavedPdfs()
                }
            }

            refreshProgramsList()
            b.parsedPreviewSection.visibility = View.GONE
            b.tvPdfStatus.text = "Imported ${chosen.size} program(s) into your Ship Program list!"
            b.bottomNavigation.selectedItemId = R.id.nav_programs
            Toast.makeText(this, "Imported ${chosen.size} ship programs", Toast.LENGTH_SHORT).show()
        }

        b.swipeRefreshPrograms.setColorSchemeResources(R.color.lagoon_primary, R.color.lagoon_secondary)
        b.swipeRefreshPrograms.setOnRefreshListener {
            syncOnlineSchedule(force = true)
        }

        b.topAppBar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_sync_online -> {
                    syncOnlineSchedule(force = true)
                    true
                }
                R.id.action_book_tickets -> {
                    val url = repo.getOnlineBookingUrl().ifBlank { "https://lakshadweep.irctc.co.in" }
                    openBrowserUrl(url)
                    true
                }
                R.id.action_notifications -> {
                    NotificationSettingsDialog.show(this)
                    true
                }
                R.id.action_open_web -> {
                    openBrowserUrl(OnlineScheduleClient.WEB_APP_URL)
                    true
                }
                R.id.action_sort -> {
                    val options = arrayOf("Departure Date", "Ticket Release Date", "Ship Name")
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Sort Ship Programs")
                        .setSingleChoiceItems(options, sortMode) { dlg, which ->
                            sortMode = which
                            refreshProgramsList()
                            dlg.dismiss()
                        }
                        .show()
                    true
                }
                R.id.action_share_all -> {
                    if (allPrograms.isEmpty()) {
                        Toast.makeText(this, "No programs to share", Toast.LENGTH_SHORT).show()
                    } else {
                        val combined = allPrograms.joinToString("\n\n──────────\n\n") { it.toShareText() }
                        shareText("🚢 *Lakshadweep Ship Program*\n\n$combined", "Share Full Schedule")
                    }
                    true
                }
                R.id.action_export_json -> {
                    exportJsonLauncher.launch("lakshadweep_ship_programs.json")
                    true
                }
                R.id.action_import_json -> {
                    importJsonLauncher.launch(arrayOf("application/json", "text/plain"))
                    true
                }
                R.id.action_load_samples -> {
                    val samples = repo.createSamplePrograms()
                    allPrograms.addAll(0, samples)
                    repo.savePrograms(allPrograms)
                    refreshProgramsList()
                    Toast.makeText(this, "Added sample schedules", Toast.LENGTH_SHORT).show()
                    true
                }
                else -> false
            }
        }
    }

    private fun processIncomingPdfUri(uri: Uri) {
        b.tvPdfStatus.text = "Reading and parsing PDF..."
        Thread {
            try {
                val res = PdfProgramParser.extractAndParse(this, uri, repo.pdfStorageDir)
                runOnUiThread {
                    showPdfParseResult(res)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    b.tvPdfStatus.text = "Error reading PDF: ${e.message}"
                    Toast.makeText(this, "Failed to parse PDF", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun reparseSavedPdf(doc: SavedPdfDoc) {
        val file = File(doc.localFilePath)
        if (!file.exists()) {
            Toast.makeText(this, "PDF file missing on device", Toast.LENGTH_SHORT).show()
            return
        }
        b.bottomNavigation.selectedItemId = R.id.nav_upload_pdf
        b.tvPdfStatus.text = "Re-parsing ${doc.fileName}..."
        Thread {
            try {
                val res = PdfProgramParser.parseSavedFile(file, doc.fileName)
                runOnUiThread { showPdfParseResult(res) }
            } catch (e: Exception) {
                runOnUiThread {
                    b.tvPdfStatus.text = "Error re-parsing PDF: ${e.message}"
                }
            }
        }.start()
    }

    private fun showPdfParseResult(res: PdfExtractionResult) {
        currentPdfResult = res
        currentExtractedText = res.rawText
        val drafts = res.programs.map { ParsedProgramDraft(selected = true, program = it) }
        parsedAdapter.setDrafts(drafts)
        b.parsedPreviewSection.visibility = View.VISIBLE
        b.tvParsedHeader.text = "Extracted ${drafts.size} Program(s) from ${res.fileName}"
        b.tvPdfStatus.text = if (drafts.isNotEmpty()) {
            "Loaded ${res.fileName} (${res.pageCount} pages). Review, edit release dates if needed, and tap Add Selected."
        } else {
            "Loaded ${res.fileName} (${res.pageCount} pages), but no structured rows were auto-detected. Tap 'Raw PDF Text' or '+ Add Row'."
        }
    }

    private fun showPasteTextDialog() {
        val input = EditText(this).apply {
            hint = "Paste ship schedule text from PDF or WhatsApp..."
            minLines = 6
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Parse Ship Program Text")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Parse") { _, _ ->
                val text = input.text?.toString().orEmpty()
                val programs = PdfProgramParser.parseTextToPrograms(text, "Pasted Text")
                currentPdfResult = null
                currentExtractedText = text
                parsedAdapter.setDrafts(programs.map { ParsedProgramDraft(true, it) })
                b.parsedPreviewSection.visibility = View.VISIBLE
                b.tvParsedHeader.text = "Extracted ${programs.size} Program(s) from Text"
                b.tvPdfStatus.text = "Parsed ${programs.size} row(s). Review and add to your list."
            }
            .show()
    }

    private fun refreshProgramsList() {
        val query = b.etSearch.text?.toString()?.trim().orEmpty()
        val filtered = allPrograms.filter { p ->
            val matchesFilter = when (currentFilter) {
                "All" -> true
                "Booking Open" -> p.status.equals(ProgramStatus.BOOKING_OPEN.label, ignoreCase = true)
                "Releasing Soon" -> p.status.equals(ProgramStatus.RELEASING_SOON.label, ignoreCase = true)
                else -> p.route.contains(currentFilter, ignoreCase = true) ||
                    p.originPort.contains(currentFilter, ignoreCase = true)
            }
            val matchesQuery = query.isBlank() ||
                p.shipName.contains(query, ignoreCase = true) ||
                p.route.contains(query, ignoreCase = true) ||
                p.voyageNumber.contains(query, ignoreCase = true) ||
                p.notes.contains(query, ignoreCase = true) ||
                p.releaseDate.contains(query, ignoreCase = true)
            matchesFilter && matchesQuery
        }.let { list ->
            when (sortMode) {
                0 -> list.sortedWith(
                    compareBy<ShipProgram> { it.status.equals(ProgramStatus.COMPLETED.label, ignoreCase = true) }
                        .thenBy {
                            val d = it.departureDate.ifBlank { "9999" }
                            if (it.status.equals(ProgramStatus.COMPLETED.label, ignoreCase = true)) "" else d
                        }
                        .thenByDescending {
                            if (it.status.equals(ProgramStatus.COMPLETED.label, ignoreCase = true)) it.departureDate else ""
                        }
                )
                1 -> list.sortedBy { it.releaseDate.ifBlank { "9999" } }
                else -> list.sortedBy { it.shipName }
            }
        }

        programAdapter.submitList(filtered)
        b.emptyProgramsLayout.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        b.rvPrograms.visibility = if (filtered.isEmpty()) View.GONE else View.VISIBLE

        b.tvStatTotal.text = allPrograms.size.toString()
        b.tvStatOpen.text = allPrograms.count {
            it.status.equals(ProgramStatus.BOOKING_OPEN.label, ignoreCase = true)
        }.toString()
        b.tvStatUpcomingRelease.text = allPrograms.count {
            it.status.equals(ProgramStatus.RELEASING_SOON.label, ignoreCase = true)
        }.toString()
    }

    private fun refreshSavedPdfs() {
        savedPdfAdapter.submitList(savedPdfs)
        b.tvEmptySavedPdfs.visibility = if (savedPdfs.isEmpty()) View.VISIBLE else View.GONE
        b.rvSavedPdfs.visibility = if (savedPdfs.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun syncOnlineSchedule(force: Boolean) {
        if (isSyncingOnline) return
        isSyncingOnline = true
        b.swipeRefreshPrograms.isRefreshing = force || allPrograms.isEmpty()
        b.topAppBar.subtitle = "Syncing latest online schedule..."

        Thread {
            try {
                val res = OnlineScheduleClient.fetchLatestSchedule()
                runOnUiThread {
                    isSyncingOnline = false
                    b.swipeRefreshPrograms.isRefreshing = false
                    repo.replaceOnlinePrograms(allPrograms, res.programs, res.updatedIso, res.bookingUrl)
                    refreshProgramsList()
                    updateSyncSubtitle()
                    if (force) {
                        Toast.makeText(
                            this,
                            "Synced ${res.programs.size} online schedule entries",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    isSyncingOnline = false
                    b.swipeRefreshPrograms.isRefreshing = false
                    updateSyncSubtitle(offlineError = e.message)
                    if (force) {
                        Toast.makeText(
                            this,
                            "Online sync failed: ${e.message ?: "Check internet connection"}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }.start()
    }

    private fun updateSyncSubtitle(offlineError: String? = null) {
        val updatedIso = repo.getOnlineUpdatedIso()
        val formatted = OnlineScheduleClient.formatUpdatedTimestamp(updatedIso)
        b.topAppBar.subtitle = when {
            offlineError != null && formatted.isNotBlank() -> "Offline • Cached ($formatted)"
            offlineError != null -> "Offline • Connect to internet & tap Sync"
            formatted.isNotBlank() -> "Online • Updated $formatted"
            else -> "Online • Connecting..."
        }
    }

    private fun openBrowserUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open link: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareText(text: String, title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, title))
    }
}
