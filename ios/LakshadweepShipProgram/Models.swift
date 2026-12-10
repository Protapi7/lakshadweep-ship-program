import Foundation
import SwiftUI

enum ProgramStatus: String, CaseIterable, Codable, Identifiable {
    case scheduled = "Scheduled"
    case releasingSoon = "Releasing Soon"
    case bookingOpen = "Booking Open"
    case sailing = "Sailing"
    case delayed = "Delayed"
    case cancelled = "Cancelled"
    case completed = "Completed"

    var id: String { rawValue }

    var badgeColor: Color {
        switch self {
        case .bookingOpen: return Color(red: 0.11, green: 0.50, blue: 0.36)
        case .releasingSoon: return Color(red: 0.60, green: 0.36, blue: 0.0)
        case .delayed, .cancelled: return Color(red: 0.68, green: 0.13, blue: 0.07)
        default: return Color(red: 0.0, green: 0.37, blue: 0.45)
        }
    }

    var badgeBackground: Color {
        switch self {
        case .bookingOpen: return Color(red: 0.89, green: 0.96, blue: 0.93)
        case .releasingSoon: return Color(red: 1.0, green: 0.96, blue: 0.87)
        case .delayed, .cancelled: return Color(red: 0.99, green: 0.92, blue: 0.92)
        default: return Color(red: 0.91, green: 0.96, blue: 0.97)
        }
    }
}

struct ShipProgram: Identifiable, Codable, Equatable {
    var id: UUID = UUID()
    var shipName: String
    var voyageNumber: String = ""
    var originPort: String = "Kochi"
    var route: String
    var departureDate: String = ""
    var arrivalDate: String = ""
    var releaseDate: String = ""
    var status: String = ProgramStatus.scheduled.rawValue
    var classes: String = "1st Class, 2nd Class, Bunk"
    var notes: String = ""
    var sourcePdfName: String = "Manual"
    var updatedAt: Date = Date()

    var statusEnum: ProgramStatus {
        ProgramStatus(rawValue: status) ?? .scheduled
    }

    func releaseCountdownText() -> String {
        let trimmed = releaseDate.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "Not set" }
        guard let date = DateHelper.parseDateTime(trimmed) else { return trimmed }
        let minutes = Int(date.timeIntervalSinceNow / 60)
        if minutes < -1440 {
            return "\(trimmed) (Released)"
        } else if minutes < 0 {
            return "\(trimmed) (Open Now)"
        } else if minutes < 60 {
            return "\(trimmed) (In \(minutes)m)"
        } else if minutes < 1440 {
            return "\(trimmed) (In \(minutes / 60)h \(minutes % 60)m)"
        } else {
            return "\(trimmed) (In \(minutes / 1440)d)"
        }
    }

    func shareText() -> String {
        var lines: [String] = []
        let v = voyageNumber.isEmpty ? "" : " (\(voyageNumber))"
        lines.append("🚢 *\(shipName)*\(v)")
        lines.append("📍 Route: \(route)")
        if !departureDate.isEmpty { lines.append("🗓 Departure: \(departureDate)") }
        if !arrivalDate.isEmpty { lines.append("🏁 Arrival: \(arrivalDate)") }
        if !releaseDate.isEmpty { lines.append("🎫 Ticket Release: \(releaseDate)") }
        lines.append("📌 Status: \(status)")
        if !classes.isEmpty { lines.append("💺 Classes: \(classes)") }
        if !notes.isEmpty { lines.append("📝 Notes: \(notes)") }
        return lines.joined(separator: "\n")
    }
}

struct ParsedProgramDraft: Identifiable {
    let id: UUID = UUID()
    var selected: Bool = true
    var program: ShipProgram
}

struct SavedPdfDoc: Identifiable, Codable {
    var id: UUID = UUID()
    var fileName: String
    var localFileName: String
    var pageCount: Int
    var extractedText: String
    var importedCount: Int
    var uploadedAt: String
}

enum LakshadweepConstants {
    static let ships: [String] = [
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
    ]

    static let islandsAndPorts: [String] = [
        "Kochi", "Beypore", "Mangalore",
        "Kavaratti", "Agatti", "Minicoy",
        "Amini", "Andrott", "Kadmat",
        "Kalpeni", "Kiltan", "Chetlat",
        "Bitra", "Bangaram"
    ]

    static let filterChips: [String] = [
        "All", "Booking Open", "Releasing Soon",
        "Kavaratti", "Agatti", "Minicoy", "Kadmat", "Andrott", "Kalpeni"
    ]
}

enum DateHelper {
    private static let patterns = [
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy-MM-dd'T'HH:mm",
        "yyyy-MM-dd H:mm",
        "dd/MM/yyyy HH:mm",
        "dd-MM-yyyy HH:mm",
        "dd.MM.yyyy HH:mm",
        "yyyy-MM-dd",
        "dd/MM/yyyy",
        "dd-MM-yyyy",
        "dd.MM.yyyy"
    ]

    static func parseDateTime(_ raw: String) -> Date? {
        let clean = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        for p in patterns {
            df.dateFormat = p
            if let d = df.date(from: clean) { return d }
        }
        return nil
    }

    static func formatStandard(_ date: Date) -> String {
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "yyyy-MM-dd HH:mm"
        return df.string(from: date)
    }

    static func formatDateOnly(_ date: Date) -> String {
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "yyyy-MM-dd"
        return df.string(from: date)
    }
}
