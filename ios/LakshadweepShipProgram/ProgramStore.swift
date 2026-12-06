import Foundation
import SwiftUI

final class ProgramStore: ObservableObject {
    @Published var programs: [ShipProgram] = []
    @Published var savedPdfs: [SavedPdfDoc] = []

    private let fm = FileManager.default
    private let seededKey = "lakshadweep_ship_seeded_v1"

    private var docsDir: URL {
        fm.urls(for: .documentDirectory, in: .userDomainMask)[0]
    }

    var pdfsFolder: URL {
        let dir = docsDir.appendingPathComponent("uploaded_pdfs", isDirectory: true)
        if !fm.fileExists(atPath: dir.path) {
            try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        return dir
    }

    private var programsURL: URL { docsDir.appendingPathComponent("ship_programs.json") }
    private var savedPdfsURL: URL { docsDir.appendingPathComponent("saved_pdfs.json") }

    init() {
        load()
    }

    func load() {
        if let data = try? Data(contentsOf: programsURL),
           let decoded = try? JSONDecoder().decode([ShipProgram].self, from: data) {
            programs = decoded
        } else if !UserDefaults.standard.bool(forKey: seededKey) {
            programs = Self.samplePrograms()
            UserDefaults.standard.set(true, forKey: seededKey)
            savePrograms()
        }

        if let pdfData = try? Data(contentsOf: savedPdfsURL),
           let decodedPdfs = try? JSONDecoder().decode([SavedPdfDoc].self, from: pdfData) {
            savedPdfs = decodedPdfs
        }
    }

    func savePrograms() {
        if let data = try? JSONEncoder().encode(programs) {
            try? data.write(to: programsURL)
        }
    }

    func savePdfs() {
        if let data = try? JSONEncoder().encode(savedPdfs) {
            try? data.write(to: savedPdfsURL)
        }
    }

    func addProgram(_ program: ShipProgram) {
        programs.insert(program, at: 0)
        savePrograms()
    }

    func updateProgram(_ program: ShipProgram) {
        if let idx = programs.firstIndex(where: { $0.id == program.id }) {
            var updated = program
            updated.updatedAt = Date()
            programs[idx] = updated
            savePrograms()
        }
    }

    func updateReleaseDate(id: UUID, newReleaseDate: String) {
        if let idx = programs.firstIndex(where: { $0.id == id }) {
            programs[idx].releaseDate = newReleaseDate
            programs[idx].updatedAt = Date()
            savePrograms()
        }
    }

    func deleteProgram(_ program: ShipProgram) {
        programs.removeAll { $0.id == program.id }
        savePrograms()
    }

    func addSamplePrograms() {
        programs.insert(contentsOf: Self.samplePrograms(), at: 0)
        savePrograms()
    }

    func deleteSavedPdf(_ doc: SavedPdfDoc) {
        let fileURL = pdfsFolder.appendingPathComponent(doc.localFileName)
        try? fm.removeItem(at: fileURL)
        savedPdfs.removeAll { $0.id == doc.id }
        savePdfs()
    }

    func exportJSON() -> String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        guard let data = try? encoder.encode(programs),
              let str = String(data: data, encoding: .utf8) else {
            return "[]"
        }
        return str
    }

    func importJSON(from url: URL) -> Int {
        let accessed = url.startAccessingSecurityScopedResource()
        defer { if accessed { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: url),
              let decoded = try? JSONDecoder().decode([ShipProgram].self, from: data) else {
            return 0
        }
        programs.insert(contentsOf: decoded, at: 0)
        savePrograms()
        return decoded.count
    }

    static func samplePrograms() -> [ShipProgram] {
        let cal = Calendar.current
        let now = Date()
        func dayOffset(_ days: Int, time: String) -> String {
            let d = cal.date(byAdding: .day, value: days, to: now) ?? now
            return "\(DateHelper.formatDateOnly(d)) \(time)"
        }
        return [
            ShipProgram(
                shipName: "M.V. Kavaratti",
                voyageNumber: "VOY-114",
                originPort: "Kochi",
                route: "Kochi → Agatti → Kavaratti → Kochi",
                departureDate: dayOffset(6, time: "15:00"),
                arrivalDate: dayOffset(9, time: "08:30"),
                releaseDate: dayOffset(2, time: "10:00"),
                status: ProgramStatus.releasingSoon.rawValue,
                classes: "1st Class, 2nd Class, Bunk",
                notes: "Sample schedule — edit, update release date, or upload official PDF.",
                sourcePdfName: "Sample"
            ),
            ShipProgram(
                shipName: "M.V. Corals",
                voyageNumber: "VOY-209",
                originPort: "Kochi",
                route: "Kochi → Minicoy → Kavaratti → Kochi",
                departureDate: dayOffset(4, time: "14:30"),
                arrivalDate: dayOffset(7, time: "09:00"),
                releaseDate: dayOffset(0, time: "10:00"),
                status: ProgramStatus.bookingOpen.rawValue,
                classes: "1st Class, 2nd Class, Bunk",
                notes: "Embarkation at Ernakulam Wharf.",
                sourcePdfName: "Sample"
            ),
            ShipProgram(
                shipName: "M.V. Lagoons",
                voyageNumber: "VOY-318",
                originPort: "Beypore",
                route: "Beypore → Kadmat → Amini → Andrott → Beypore",
                departureDate: dayOffset(10, time: "16:00"),
                arrivalDate: dayOffset(13, time: "07:30"),
                releaseDate: dayOffset(5, time: "10:00"),
                status: ProgramStatus.scheduled.rawValue,
                classes: "1st Class, 2nd Class, Bunk",
                notes: "Subject to weather conditions.",
                sourcePdfName: "Sample"
            )
        ]
    }
}
