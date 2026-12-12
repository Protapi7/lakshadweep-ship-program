import SwiftUI
import UniformTypeIdentifiers

struct JsonBackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    var text: String

    init(text: String) {
        self.text = text
    }

    init(configuration: ReadConfiguration) throws {
        if let data = configuration.file.regularFileContents,
           let str = String(data: data, encoding: .utf8) {
            self.text = str
        } else {
            self.text = "[]"
        }
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: Data(text.utf8))
    }
}

enum SortMode: String, CaseIterable {
    case departure = "Departure Date"
    case release = "Release Date"
    case ship = "Ship Name"
}

struct ContentView: View {
    @EnvironmentObject var store: ProgramStore
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL
    @Binding var incomingPdfURL: URL?

    @State private var selectedTab = 0
    @State private var searchText = ""
    @State private var selectedFilter = "All"
    @State private var sortMode: SortMode = .departure

    @State private var showAddSheet = false
    @State private var showNotifSettings = false
    @State private var editingProgram: ShipProgram?
    @State private var quickReleaseProgram: ShipProgram?

    // PDF Import state
    @State private var showPdfPicker = false
    @State private var pdfStatusMessage = "No PDF selected yet."
    @State private var parsedDrafts: [ParsedProgramDraft] = []
    @State private var currentPdfResult: PdfExtractionResult?
    @State private var editingDraftIndex: Int?
    @State private var showRawTextAlert = false
    @State private var showPasteTextSheet = false
    @State private var pastedText = ""

    // Saved PDF viewer
    @State private var viewingPdfDoc: SavedPdfDoc?

    // JSON backup
    @State private var showExportJson = false
    @State private var showImportJson = false
    @State private var toastMessage: String?

    private let lagoonPrimary = Color(red: 0.0, green: 0.37, blue: 0.45)
    private let lagoonSurface = Color(red: 0.95, green: 0.97, blue: 0.98)

    var filteredPrograms: [ShipProgram] {
        let filtered = store.programs.filter { p in
            let matchesFilter: Bool
            switch selectedFilter {
            case "All":
                matchesFilter = true
            case "Booking Open":
                matchesFilter = p.status.caseInsensitiveCompare(ProgramStatus.bookingOpen.rawValue) == .orderedSame
            case "Releasing Soon":
                matchesFilter = p.status.caseInsensitiveCompare(ProgramStatus.releasingSoon.rawValue) == .orderedSame
            default:
                matchesFilter = p.route.localizedCaseInsensitiveContains(selectedFilter) ||
                    p.originPort.localizedCaseInsensitiveContains(selectedFilter)
            }

            let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
            let matchesQuery = q.isEmpty ||
                p.shipName.localizedCaseInsensitiveContains(q) ||
                p.route.localizedCaseInsensitiveContains(q) ||
                p.voyageNumber.localizedCaseInsensitiveContains(q) ||
                p.notes.localizedCaseInsensitiveContains(q) ||
                p.releaseDate.localizedCaseInsensitiveContains(q)

            return matchesFilter && matchesQuery
        }

        return filtered.sorted { a, b in
            switch sortMode {
            case .departure:
                let aDone = a.statusEnum == .completed
                let bDone = b.statusEnum == .completed
                if aDone != bDone { return !aDone }
                let da = a.departureDate.isEmpty ? "9999" : a.departureDate
                let db = b.departureDate.isEmpty ? "9999" : b.departureDate
                return aDone ? (da > db) : (da < db)
            case .release:
                return (a.releaseDate.isEmpty ? "9999" : a.releaseDate) < (b.releaseDate.isEmpty ? "9999" : b.releaseDate)
            case .ship:
                return a.shipName < b.shipName
            }
        }
    }

    var body: some View {
        TabView(selection: $selectedTab) {
            programsTab
                .tabItem {
                    Label("Programs", systemImage: "ferry.fill")
                }
                .tag(0)

            pdfImportTab
                .tabItem {
                    Label("PDF Import", systemImage: "doc.text.fill")
                }
                .tag(1)

            savedPdfsTab
                .tabItem {
                    Label("Saved PDFs", systemImage: "folder.fill")
                }
                .tag(2)
        }
        .tint(lagoonPrimary)
        .sheet(isPresented: $showNotifSettings) {
            NotificationSettingsView()
        }
        .sheet(isPresented: $showAddSheet) {
            ProgramEditorSheet(program: nil) { created in
                store.addProgram(created)
            }
        }
        .sheet(item: $editingProgram) { program in
            ProgramEditorSheet(program: program) { updated in
                store.updateProgram(updated)
            }
        }
        .sheet(item: $quickReleaseProgram) { program in
            QuickReleaseDateSheet(program: program) { newRelease in
                store.updateReleaseDate(id: program.id, newReleaseDate: newRelease)
            }
        }
        .sheet(item: $viewingPdfDoc) { doc in
            let url = store.pdfsFolder.appendingPathComponent(doc.localFileName)
            PdfViewerSheet(doc: doc, pdfURL: url)
        }
        .sheet(isPresented: $showPasteTextSheet) {
            NavigationStack {
                VStack {
                    TextEditor(text: $pastedText)
                        .padding(8)
                        .overlay(RoundedRectangle(cornerRadius: 8).stroke(Color.gray.opacity(0.3)))
                        .padding()
                }
                .navigationTitle("Paste Ship Program Text")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { showPasteTextSheet = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Parse") {
                            let parsed = PdfParser.parseTextToPrograms(rawText: pastedText, sourceName: "Pasted Text")
                            currentPdfResult = PdfExtractionResult(
                                fileName: "Pasted Text",
                                localFileName: "",
                                pageCount: 1,
                                rawText: pastedText,
                                programs: parsed
                            )
                            parsedDrafts = parsed.map { ParsedProgramDraft(selected: true, program: $0) }
                            pdfStatusMessage = "Parsed \(parsed.count) program(s) from pasted text."
                            showPasteTextSheet = false
                        }
                    }
                }
            }
        }
        .fileImporter(
            isPresented: $showPdfPicker,
            allowedContentTypes: [.pdf],
            allowsMultipleSelection: false
        ) { result in
            switch result {
            case .success(let urls):
                if let url = urls.first {
                    handlePdfURL(url)
                }
            case .failure(let err):
                pdfStatusMessage = "Failed to pick PDF: \(err.localizedDescription)"
            }
        }
        .fileExporter(
            isPresented: $showExportJson,
            document: JsonBackupDocument(text: store.exportJSON()),
            contentType: .json,
            defaultFilename: "lakshadweep_ship_programs"
        ) { result in
            if case .success = result {
                toastMessage = "Exported JSON backup"
            }
        }
        .fileImporter(
            isPresented: $showImportJson,
            allowedContentTypes: [.json],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let url = urls.first {
                let count = store.importJSON(from: url)
                toastMessage = "Imported \(count) program(s)"
            }
        }
        .onChange(of: incomingPdfURL) { newURL in
            if let url = newURL {
                selectedTab = 1
                handlePdfURL(url)
                incomingPdfURL = nil
            }
        }
        .task {
            await store.syncOnline(force: true)
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 60_000_000_000)
                if scenePhase == .active {
                    await store.syncOnline(force: true)
                }
            }
        }
        .onChange(of: scenePhase) { newPhase in
            if newPhase == .active {
                Task { await store.syncOnline(force: false) }
            }
        }
        .alert("Status", isPresented: Binding(
            get: { toastMessage != nil },
            set: { if !$0 { toastMessage = nil } }
        )) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(toastMessage ?? "")
        }
    }

    // MARK: - Tab 1: Programs List
    private var programsTab: some View {
        NavigationStack {
            VStack(spacing: 0) {
                statsBanner
                onlineSyncBanner

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(LakshadweepConstants.filterChips, id: \.self) { chip in
                            Button(chip) {
                                selectedFilter = chip
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(selectedFilter == chip ? lagoonPrimary : Color(.systemGray5))
                            .foregroundStyle(selectedFilter == chip ? .white : .primary)
                            .font(.caption.weight(.semibold))
                        }
                    }
                    .padding(.horizontal)
                    .padding(.vertical, 8)
                }

                if filteredPrograms.isEmpty {
                    ScrollView {
                        VStack(spacing: 12) {
                            Spacer(minLength: 60)
                            Image(systemName: store.isSyncing ? "arrow.triangle.2.circlepath" : "ferry")
                                .font(.system(size: 46))
                                .foregroundStyle(lagoonPrimary.opacity(0.6))
                            Text(store.isSyncing ? "Connecting Online..." : "No Ship Programs Found")
                                .font(.headline)
                            Text(store.isSyncing
                                 ? "Fetching the latest Lakshadweep ship & HSC schedules."
                                 : "Pull down to sync latest online schedules, upload a PDF, or tap + to add a voyage.")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                                .multilineTextAlignment(.center)
                                .padding(.horizontal, 32)
                            if !store.isSyncing {
                                Button("Sync Online Now") {
                                    Task { await store.syncOnline(force: true) }
                                }
                                .buttonStyle(.borderedProminent)
                                .tint(lagoonPrimary)
                            }
                            Spacer()
                        }
                        .frame(maxWidth: .infinity)
                    }
                    .refreshable {
                        await store.syncOnline(force: true)
                    }
                } else {
                    ScrollView {
                        LazyVStack(spacing: 12) {
                            ForEach(filteredPrograms) { program in
                                programCard(program)
                            }
                        }
                        .padding()
                    }
                    .refreshable {
                        await store.syncOnline(force: true)
                    }
                }
            }
            .background(lagoonSurface)
            .navigationTitle("Lakshadweep Ship")
            .searchable(text: $searchText, prompt: "Search ship, island, port, voyage...")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Menu {
                        Picker("Sort By", selection: $sortMode) {
                            ForEach(SortMode.allCases, id: \.self) { mode in
                                Text(mode.rawValue).tag(mode)
                            }
                        }
                        Divider()
                        Button {
                            Task { await store.syncOnline(force: true) }
                        } label: {
                            Label("Sync Latest Online", systemImage: "arrow.clockwise")
                        }
                        Button {
                            let target = store.onlineBookingUrl.isEmpty ? "https://lakshadweep.irctc.co.in" : store.onlineBookingUrl
                            if let url = URL(string: target) {
                                openURL(url)
                            }
                        } label: {
                            Label("Book Tickets Online", systemImage: "ticket")
                        }
                        Button {
                            openURL(OnlineScheduleService.webAppURL)
                        } label: {
                            Label("Open Live Web App", systemImage: "safari")
                        }
                        Divider()
                        let allShareText = store.programs.map { $0.shareText() }.joined(separator: "\n\n──────────\n\n")
                        ShareLink(item: "🚢 *Lakshadweep Ship Program*\n\n\(allShareText)") {
                            Label("Share Full Schedule", systemImage: "square.and.arrow.up")
                        }
                        Button {
                            showExportJson = true
                        } label: {
                            Label("Export JSON Backup", systemImage: "arrow.up.doc")
                        }
                        Button {
                            showImportJson = true
                        } label: {
                            Label("Import JSON Backup", systemImage: "arrow.down.doc")
                        }
                        Button {
                            store.addSamplePrograms()
                        } label: {
                            Label("Load Sample Schedule", systemImage: "sparkles")
                        }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                    }
                }

                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button {
                        showNotifSettings = true
                    } label: {
                        Image(systemName: "bell.badge")
                    }

                    Button {
                        Task { await store.syncOnline(force: true) }
                    } label: {
                        Image(systemName: "arrow.clockwise")
                    }
                    .disabled(store.isSyncing)

                    Button {
                        showAddSheet = true
                    } label: {
                        Label("Add Program", systemImage: "plus.circle.fill")
                    }
                }
            }
        }
    }

    private var statsBanner: some View {
        HStack(spacing: 10) {
            statTile(title: "Voyages", value: "\(store.programs.count)", color: .white)
            statTile(
                title: "Open",
                value: "\(store.programs.filter { $0.statusEnum == .bookingOpen }.count)",
                color: Color(red: 0.65, green: 0.95, blue: 0.82)
            )
            statTile(
                title: "Releasing",
                value: "\(store.programs.filter { $0.statusEnum == .releasingSoon }.count)",
                color: Color(red: 0.99, green: 0.83, blue: 0.30)
            )
        }
        .padding(.horizontal)
        .padding(.vertical, 10)
        .background(lagoonPrimary)
    }

    private var onlineSyncBanner: some View {
        HStack(spacing: 8) {
            if store.isSyncing {
                ProgressView()
                    .scaleEffect(0.75)
                Text("Syncing latest online schedule...")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Spacer()
            } else if let err = store.lastSyncError {
                Image(systemName: "wifi.exclamationmark")
                    .foregroundStyle(.orange)
                    .font(.caption)
                Text(store.onlineUpdatedDisplay.isEmpty ? "Offline: \(err)" : "Offline • Cached (\(store.onlineUpdatedDisplay))")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                Spacer()
                Button("Retry") {
                    Task { await store.syncOnline(force: true) }
                }
                .font(.caption.bold())
            } else {
                Image(systemName: "checkmark.circle.fill")
                    .foregroundStyle(Color(red: 0.11, green: 0.50, blue: 0.36))
                    .font(.caption)
                Text(store.onlineUpdatedDisplay.isEmpty ? "Online • Connected" : "Online • Updated \(store.onlineUpdatedDisplay)")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                Spacer()
                if !store.onlineBookingUrl.isEmpty, let url = URL(string: store.onlineBookingUrl) {
                    Button("Book Tickets") {
                        openURL(url)
                    }
                    .font(.caption.bold())
                    .tint(lagoonPrimary)
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 7)
        .background(Color.white)
        .overlay(
            Rectangle()
                .fill(Color(red: 0.84, green: 0.90, blue: 0.91))
                .frame(height: 0.5),
            alignment: .bottom
        )
    }

    private func statTile(title: String, value: String, color: Color) -> some View {
        VStack(spacing: 2) {
            Text(value)
                .font(.title3.bold())
                .foregroundStyle(color)
            Text(title)
                .font(.caption2)
                .foregroundStyle(.white.opacity(0.85))
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 6)
        .background(Color.white.opacity(0.14))
        .clipShape(RoundedRectangle(cornerRadius: 10))
    }

    private func programCard(_ p: ShipProgram) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Image(systemName: "ferry.fill")
                    .foregroundStyle(lagoonPrimary)
                Text(p.shipName)
                    .font(.headline)
                Spacer()
                Text(p.status)
                    .font(.caption2.bold())
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .foregroundStyle(p.statusEnum.badgeColor)
                    .background(p.statusEnum.badgeBackground)
                    .clipShape(Capsule())
            }

            let voyagePrefix = p.voyageNumber.isEmpty ? "" : "Voyage \(p.voyageNumber) • "
            Text("\(voyagePrefix)Source: \(p.sourcePdfName)")
                .font(.caption2)
                .foregroundStyle(.secondary)

            Text(p.route)
                .font(.subheadline.bold())
                .foregroundStyle(lagoonPrimary)

            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("DEPARTURE")
                        .font(.caption2.bold())
                        .foregroundStyle(.secondary)
                    Text(p.departureDate.isEmpty ? "TBD" : p.departureDate)
                        .font(.caption.bold())
                }
                Spacer()
                VStack(alignment: .leading, spacing: 2) {
                    Text("ARRIVAL / RETURN")
                        .font(.caption2.bold())
                        .foregroundStyle(.secondary)
                    Text(p.arrivalDate.isEmpty ? "TBD" : p.arrivalDate)
                        .font(.caption.bold())
                }
            }

            // Highlighted Release Date row with 1-tap Edit
            HStack {
                Image(systemName: "calendar.badge.clock")
                    .foregroundStyle(.orange)
                VStack(alignment: .leading, spacing: 2) {
                    Text("TICKET RELEASE DATE")
                        .font(.caption2.bold())
                        .foregroundStyle(Color(red: 0.60, green: 0.36, blue: 0.0))
                    Text(p.releaseCountdownText())
                        .font(.caption.bold())
                }
                Spacer()
                Button("Edit Date") {
                    quickReleaseProgram = p
                }
                .buttonStyle(.bordered)
                .tint(.orange)
                .font(.caption.bold())
            }
            .padding(10)
            .background(Color(red: 1.0, green: 0.96, blue: 0.87))
            .clipShape(RoundedRectangle(cornerRadius: 10))

            if !p.classes.isEmpty || !p.notes.isEmpty {
                let text = [p.classes.isEmpty ? nil : "Classes: \(p.classes)", p.notes.isEmpty ? nil : p.notes]
                    .compactMap { $0 }
                    .joined(separator: " • ")
                Text(text)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            HStack {
                Spacer()
                ShareLink(item: p.shareText()) {
                    Label("Share", systemImage: "square.and.arrow.up")
                        .font(.caption)
                }
                .buttonStyle(.bordered)

                Button {
                    editingProgram = p
                } label: {
                    Label("Edit", systemImage: "pencil")
                        .font(.caption)
                }
                .buttonStyle(.bordered)

                Button(role: .destructive) {
                    store.deleteProgram(p)
                } label: {
                    Label("Delete", systemImage: "trash")
                        .font(.caption)
                }
                .buttonStyle(.bordered)
            }
        }
        .padding(14)
        .background(Color.white)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(
            RoundedRectangle(cornerRadius: 14)
                .stroke(Color(red: 0.84, green: 0.90, blue: 0.91), lineWidth: 1)
        )
        .shadow(color: .black.opacity(0.03), radius: 3, x: 0, y: 1)
    }

    // MARK: - Tab 2: PDF Upload & Parse
    private var pdfImportTab: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Upload Ship Program PDF")
                            .font(.headline)
                        Text("Select an official Lakshadweep Shipping / SPORTS PDF. The app extracts vessels, islands, departure/arrival dates, and ticket release dates into an editable preview.")
                            .font(.caption)
                            .foregroundStyle(.secondary)

                        HStack(spacing: 10) {
                            Button {
                                showPdfPicker = true
                            } label: {
                                Label("Choose PDF File", systemImage: "doc.badge.plus")
                                    .frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(lagoonPrimary)

                            Button("Paste Text") {
                                showPasteTextSheet = true
                            }
                            .buttonStyle(.bordered)
                        }

                        Text(pdfStatusMessage)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .padding(10)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(lagoonSurface)
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                    }
                    .padding()
                    .background(Color.white)
                    .clipShape(RoundedRectangle(cornerRadius: 14))

                    if !parsedDrafts.isEmpty || currentPdfResult != nil {
                        VStack(alignment: .leading, spacing: 10) {
                            HStack {
                                Text("Extracted Programs (\(parsedDrafts.count))")
                                    .font(.headline)
                                Spacer()
                                Button("Raw PDF Text") {
                                    showRawTextAlert = true
                                }
                                .font(.caption)
                            }

                            ForEach($parsedDrafts) { $draft in
                                HStack(alignment: .top, spacing: 10) {
                                    Toggle("", isOn: $draft.selected)
                                        .labelsHidden()
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(draft.program.shipName)
                                            .font(.subheadline.bold())
                                        Text("\(draft.program.route) • Dep: \(draft.program.departureDate.isEmpty ? "TBD" : draft.program.departureDate)")
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                        Text("Release: \(draft.program.releaseDate.isEmpty ? "Not detected (tap Edit)" : draft.program.releaseDate)")
                                            .font(.caption2.bold())
                                            .foregroundStyle(.orange)
                                    }
                                    Spacer()
                                    Button("Edit") {
                                        if let idx = parsedDrafts.firstIndex(where: { $0.id == draft.id }) {
                                            editingDraftIndex = idx
                                        }
                                    }
                                    .font(.caption)
                                    .buttonStyle(.bordered)
                                }
                                .padding(10)
                                .background(Color.white)
                                .clipShape(RoundedRectangle(cornerRadius: 10))
                            }

                            HStack(spacing: 10) {
                                Button {
                                    importSelectedDrafts()
                                } label: {
                                    Text("Add Selected to Program List")
                                        .frame(maxWidth: .infinity)
                                }
                                .buttonStyle(.borderedProminent)
                                .tint(Color(red: 0.11, green: 0.50, blue: 0.36))

                                Button("+ Add Row") {
                                    let seed = ShipProgram(
                                        shipName: "M.V. Kavaratti",
                                        route: "Kochi → Kavaratti → Kochi",
                                        sourcePdfName: currentPdfResult?.fileName ?? "PDF Entry"
                                    )
                                    parsedDrafts.append(ParsedProgramDraft(selected: true, program: seed))
                                }
                                .buttonStyle(.bordered)
                            }
                        }
                    }
                }
                .padding()
            }
            .background(lagoonSurface)
            .navigationTitle("PDF Import")
            .sheet(isPresented: Binding(
                get: { editingDraftIndex != nil },
                set: { if !$0 { editingDraftIndex = nil } }
            )) {
                if let idx = editingDraftIndex, parsedDrafts.indices.contains(idx) {
                    ProgramEditorSheet(program: parsedDrafts[idx].program) { updated in
                        parsedDrafts[idx].program = updated
                    }
                }
            }
            .sheet(isPresented: $showRawTextAlert) {
                NavigationStack {
                    ScrollView {
                        Text(currentPdfResult?.rawText ?? "No text extracted.")
                            .font(.system(.caption, design: .monospaced))
                            .textSelection(.enabled)
                            .padding()
                    }
                    .navigationTitle("Raw PDF Text")
                    .toolbar {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button("Close") { showRawTextAlert = false }
                        }
                    }
                }
            }
        }
    }

    // MARK: - Tab 3: Saved PDFs
    private var savedPdfsTab: some View {
        NavigationStack {
            Group {
                if store.savedPdfs.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "folder")
                            .font(.system(size: 44))
                            .foregroundStyle(.secondary)
                        Text("No Saved PDFs Yet")
                            .font(.headline)
                        Text("Upload a PDF in the PDF Import tab to keep a local copy and view it anytime.")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 32)
                    }
                } else {
                    List {
                        ForEach(store.savedPdfs) { doc in
                            VStack(alignment: .leading, spacing: 6) {
                                Text(doc.fileName)
                                    .font(.headline)
                                Text("\(doc.pageCount) pages • \(doc.importedCount) imported • \(doc.uploadedAt)")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                HStack {
                                    Button("View PDF") {
                                        viewingPdfDoc = doc
                                    }
                                    .buttonStyle(.bordered)
                                    Button("Re-parse") {
                                        let url = store.pdfsFolder.appendingPathComponent(doc.localFileName)
                                        if let res = try? PdfParser.parseLocalPDF(at: url, displayName: doc.fileName, localFileName: doc.localFileName) {
                                            currentPdfResult = res
                                            parsedDrafts = res.programs.map { ParsedProgramDraft(selected: true, program: $0) }
                                            pdfStatusMessage = "Re-parsed \(doc.fileName): found \(res.programs.count) program(s)."
                                            selectedTab = 1
                                        }
                                    }
                                    .buttonStyle(.bordered)
                                    Spacer()
                                    Button(role: .destructive) {
                                        store.deleteSavedPdf(doc)
                                    } label: {
                                        Image(systemName: "trash")
                                    }
                                    .buttonStyle(.bordered)
                                }
                                .padding(.top, 4)
                            }
                            .padding(.vertical, 4)
                        }
                    }
                }
            }
            .navigationTitle("Saved PDFs")
        }
    }

    private func handlePdfURL(_ url: URL) {
        do {
            let res = try PdfParser.extractAndParse(from: url, storageFolder: store.pdfsFolder)
            currentPdfResult = res
            parsedDrafts = res.programs.map { ParsedProgramDraft(selected: true, program: $0) }
            pdfStatusMessage = res.programs.isEmpty
                ? "Loaded \(res.fileName) (\(res.pageCount) pages). No structured rows auto-detected; tap Raw PDF Text or + Add Row."
                : "Loaded \(res.fileName) (\(res.pageCount) pages). Review, edit release dates if needed, and tap Add Selected."
        } catch {
            pdfStatusMessage = "Error reading PDF: \(error.localizedDescription)"
        }
    }

    private func importSelectedDrafts() {
        let selected = parsedDrafts.filter { $0.selected }.map { $0.program }
        guard !selected.isEmpty else {
            toastMessage = "Select at least one program to add."
            return
        }
        for item in selected.reversed() {
            store.addProgram(item)
        }
        if let res = currentPdfResult, !res.localFileName.isEmpty {
            if !store.savedPdfs.contains(where: { $0.localFileName == res.localFileName }) {
                let doc = SavedPdfDoc(
                    fileName: res.fileName,
                    localFileName: res.localFileName,
                    pageCount: res.pageCount,
                    extractedText: res.rawText,
                    importedCount: selected.count,
                    uploadedAt: DateHelper.formatDateOnly(Date())
                )
                store.savedPdfs.insert(doc, at: 0)
                store.savePdfs()
            }
        }
        parsedDrafts = []
        currentPdfResult = nil
        pdfStatusMessage = "Imported \(selected.count) program(s) into your Ship Program list!"
        selectedTab = 0
        toastMessage = "Imported \(selected.count) ship program(s)"
    }
}
