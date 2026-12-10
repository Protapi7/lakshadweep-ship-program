import Foundation
import PDFKit

struct PdfExtractionResult {
    let fileName: String
    let localFileName: String
    let pageCount: Int
    let rawText: String
    let programs: [ShipProgram]
}

enum PdfParser {

    static func extractAndParse(from sourceURL: URL, storageFolder: URL) throws -> PdfExtractionResult {
        let accessed = sourceURL.startAccessingSecurityScopedResource()
        defer { if accessed { sourceURL.stopAccessingSecurityScopedResource() } }

        let fileName = sourceURL.lastPathComponent
        let safeFileName = "\(Int(Date().timeIntervalSince1970))_\(fileName.replacingOccurrences(of: " ", with: "_"))"
        let destURL = storageFolder.appendingPathComponent(safeFileName)

        if FileManager.default.fileExists(atPath: destURL.path) {
            try FileManager.default.removeItem(at: destURL)
        }
        try FileManager.default.copyItem(at: sourceURL, to: destURL)

        return try parseLocalPDF(at: destURL, displayName: fileName, localFileName: safeFileName)
    }

    static func parseLocalPDF(at fileURL: URL, displayName: String, localFileName: String) throws -> PdfExtractionResult {
        guard let document = PDFDocument(url: fileURL) else {
            throw NSError(domain: "PdfParser", code: 1, userInfo: [NSLocalizedDescriptionKey: "Unable to open PDF document."])
        }

        var pagesText: [String] = []
        for idx in 0..<document.pageCount {
            if let pageText = document.page(at: idx)?.string {
                pagesText.append(pageText)
            }
        }

        let rawText = pagesText.joined(separator: "\n\n")
        let parsed = parseTextToPrograms(rawText: rawText, sourceName: displayName)
        return PdfExtractionResult(
            fileName: displayName,
            localFileName: localFileName,
            pageCount: document.pageCount,
            rawText: rawText,
            programs: parsed
        )
    }

    static func parseTextToPrograms(rawText: String, sourceName: String) -> [ShipProgram] {
        let lines = rawText
            .components(separatedBy: .newlines)
            .map { $0.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression).trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        guard !lines.isEmpty else { return [] }

        var blocks: [[String]] = []
        var currentBlock: [String] = []

        for line in lines {
            let hasVessel = detectShipName(in: line) != nil
            let hasDateOrIsland = !extractAllDates(in: line).isEmpty || !detectIslands(in: line).isEmpty
            if hasVessel && !currentBlock.isEmpty {
                let prevText = currentBlock.joined(separator: " ")
                if !extractAllDates(in: prevText).isEmpty || detectIslands(in: prevText).count >= 2 {
                    blocks.append(currentBlock)
                    currentBlock = []
                }
            }
            if hasVessel || hasDateOrIsland || !currentBlock.isEmpty {
                currentBlock.append(line)
            }
        }
        if !currentBlock.isEmpty {
            blocks.append(currentBlock)
        }

        var parsed: [ShipProgram] = []
        for block in blocks {
            let blockText = block.joined(separator: "\n")
            guard let ship = detectShipName(in: blockText) else { continue }
            let islands = detectIslands(in: blockText)
            let route = islands.isEmpty ? "Kochi → Lakshadweep" : islands.joined(separator: " → ")
            let origin = islands.first(where: { ["Kochi", "Beypore", "Mangalore"].contains($0) }) ?? "Kochi"

            let releaseDate = detectTaggedDate(in: block, keywords: ["release", "booking", "ticket", "open", "sale", "counter"]) ?? ""
            let allDates = extractAllDates(in: blockText)
            let depDate = detectTaggedDate(in: block, keywords: ["dep", "departure", "sail", "etd", "from"]) ?? allDates.first ?? ""
            let arrDate = detectTaggedDate(in: block, keywords: ["arr", "arrival", "return", "eta"]) ?? allDates.dropFirst().first(where: { $0 != releaseDate }) ?? ""
            let voyage = extractVoyageNumber(in: blockText) ?? ""
            let status = releaseDate.isEmpty ? ProgramStatus.scheduled.rawValue : ProgramStatus.releasingSoon.rawValue

            parsed.append(
                ShipProgram(
                    shipName: ship,
                    voyageNumber: voyage,
                    originPort: origin,
                    route: route,
                    departureDate: depDate,
                    arrivalDate: arrDate,
                    releaseDate: releaseDate,
                    status: status,
                    notes: block.prefix(3).joined(separator: " | "),
                    sourcePdfName: sourceName
                )
            )
        }

        if parsed.isEmpty {
            for line in lines {
                let dates = extractAllDates(in: line)
                let islands = detectIslands(in: line)
                if !dates.isEmpty || !islands.isEmpty {
                    parsed.append(
                        ShipProgram(
                            shipName: detectShipName(in: line) ?? "Lakshadweep Vessel",
                            route: islands.isEmpty ? "Kochi → Lakshadweep" : islands.joined(separator: " → "),
                            departureDate: dates.first ?? "",
                            arrivalDate: dates.count > 1 ? dates[1] : "",
                            releaseDate: dates.count > 2 ? dates[2] : "",
                            notes: line,
                            sourcePdfName: sourceName
                        )
                    )
                }
            }
        }

        return parsed
    }

    private static func detectShipName(in text: String) -> String? {
        let lower = text.lowercased()
        for known in LakshadweepConstants.ships {
            let short = known
                .replacingOccurrences(of: "M.V. ", with: "")
                .replacingOccurrences(of: "HSC ", with: "")
                .lowercased()
            if lower.contains(known.lowercased()) || lower.contains(short) {
                if (short == "kavaratti" || short == "minicoy") &&
                    !lower.contains("m.v") && !lower.contains("mv ") &&
                    !lower.contains("ship") && !lower.contains("vessel") {
                    continue
                }
                return known
            }
        }

        let pattern = "\\b((?:M\\.?\\s*V\\.?|MV|H\\.?\\s*S\\.?\\s*C\\.?|HSC)\\s+[A-Za-z][A-Za-z\\s]{2,24})\\b"
        if let match = firstMatch(pattern: pattern, in: text) {
            return match.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
                .trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return nil
    }

    private static func detectIslands(in text: String) -> [String] {
        var found: [(Int, String)] = []
        let lower = text.lowercased()
        let aliases: [(String, String)] = [
            ("cochin", "Kochi"),
            ("androth", "Andrott"),
            ("ernakulam", "Kochi")
        ]

        for island in LakshadweepConstants.islandsAndPorts {
            if let range = lower.range(of: island.lowercased()) {
                let offset = lower.distance(from: lower.startIndex, to: range.lowerBound)
                found.append((offset, island))
            }
        }
        for (alias, canonical) in aliases {
            if let range = lower.range(of: alias), !found.contains(where: { $0.1 == canonical }) {
                let offset = lower.distance(from: lower.startIndex, to: range.lowerBound)
                found.append((offset, canonical))
            }
        }

        found.sort { $0.0 < $1.0 }
        var seen = Set<String>()
        return found.compactMap { pair in
            if seen.contains(pair.1) { return nil }
            seen.insert(pair.1)
            return pair.1
        }
    }

    private static func detectTaggedDate(in lines: [String], keywords: [String]) -> String? {
        for line in lines {
            let lower = line.lowercased()
            if keywords.contains(where: { lower.contains($0) }) {
                let dates = extractAllDates(in: line)
                if let first = dates.first { return first }
            }
        }
        return nil
    }

    private static func extractAllDates(in text: String) -> [String] {
        var results: [String] = []
        let time = firstMatch(pattern: "\\b(\\d{1,2}:\\d{2}(?:\\s*[APap][Mm])?)\\b", in: text)

        let numericMatches = allMatches(pattern: "\\b(\\d{1,2}[./-]\\d{1,2}[./-]\\d{2,4}|\\d{4}-\\d{2}-\\d{2})\\b", in: text)
        for m in numericMatches {
            let normalized = normalizeNumericDate(m, time: time)
            if !results.contains(normalized) { results.append(normalized) }
        }

        let monthMatches = allMatches(pattern: "\\b(\\d{1,2}[\\s-]+(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*[\\s,-]+\\d{2,4})\\b", in: text)
        for m in monthMatches {
            let normalized = normalizeMonthDate(m, time: time)
            if !results.contains(normalized) { results.append(normalized) }
        }

        return results
    }

    private static func normalizeNumericDate(_ raw: String, time: String?) -> String {
        let clean = raw.replacingOccurrences(of: ".", with: "-").replacingOccurrences(of: "/", with: "-")
        let parts = clean.split(separator: "-").map(String.init)
        var iso = clean
        if parts.count == 3 {
            if parts[0].count == 4 {
                iso = clean
            } else {
                let d = parts[0].count == 1 ? "0\(parts[0])" : parts[0]
                let m = parts[1].count == 1 ? "0\(parts[1])" : parts[1]
                let y = parts[2].count == 2 ? "20\(parts[2])" : parts[2]
                iso = "\(y)-\(m)-\(d)"
            }
        }
        if let t = time, !t.isEmpty {
            return "\(iso) \(t)"
        }
        return iso
    }

    private static func normalizeMonthDate(_ raw: String, time: String?) -> String {
        let clean = raw
            .replacingOccurrences(of: ",", with: " ")
            .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        for fmt in ["d MMM yyyy", "dd MMM yyyy", "d-MMM-yyyy", "d MMMM yyyy"] {
            df.dateFormat = fmt
            if let d = df.date(from: clean) {
                let iso = DateHelper.formatDateOnly(d)
                if let t = time, !t.isEmpty { return "\(iso) \(t)" }
                return iso
            }
        }
        return raw
    }

    private static func extractVoyageNumber(in text: String) -> String? {
        guard let regex = try? NSRegularExpression(pattern: "\\b(?:VOY(?:AGE)?[\\s:#.-]*([A-Z0-9-]{2,12}))\\b", options: .caseInsensitive) else {
            return nil
        }
        let range = NSRange(text.startIndex..., in: text)
        guard let match = regex.firstMatch(in: text, range: range), match.numberOfRanges > 1,
              let r = Range(match.range(at: 1), in: text) else { return nil }
        return String(text[r])
    }

    private static func firstMatch(pattern: String, in text: String) -> String? {
        allMatches(pattern: pattern, in: text).first
    }

    private static func allMatches(pattern: String, in text: String) -> [String] {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: .caseInsensitive) else {
            return []
        }
        let range = NSRange(text.startIndex..., in: text)
        return regex.matches(in: text, range: range).compactMap { m in
            guard let r = Range(m.range, in: text) else { return nil }
            return String(text[r])
        }
    }
}
